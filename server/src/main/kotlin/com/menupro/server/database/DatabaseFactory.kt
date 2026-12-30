package com.menupro.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import java.io.File
import java.util.Properties

object DatabaseFactory {

    fun loadEnv(): Map<String, String> {
        val envFile = listOf(File(".env"), File("server/.env")).firstOrNull { it.exists() }
        if (envFile == null) {
            return emptyMap()
        }

        val props = Properties()
        envFile.inputStream().use { props.load(it) }
        return props.entries.associate { it.key.toString() to it.value.toString() }
    }

    fun init() {
        val env = loadEnv()
        if (env.isEmpty()) {
            println("⚠️  .env file not found, using system environment variables")
        }

        val rawDbUrl = System.getenv("DATABASE_URL")
            ?: env["DATABASE_URL"]
            ?: "jdbc:postgresql://localhost:5432/mesadigital"
        val isLocalDb = rawDbUrl.contains("localhost", ignoreCase = true) ||
            rawDbUrl.contains("127.0.0.1")
        val dbUrl = if (!isLocalDb && !rawDbUrl.contains("sslmode=", ignoreCase = true)) {
            val sep = if (rawDbUrl.contains("?")) "&" else "?"
            "${rawDbUrl}${sep}sslmode=require"
        } else {
            rawDbUrl
        }
        val dbUser = System.getenv("DATABASE_USER")
            ?: env["DATABASE_USER"]
            ?: "postgres"
        val dbPassword = System.getenv("DATABASE_PASSWORD")
            ?: env["DATABASE_PASSWORD"]
            ?: "postgres"

        val config = HikariConfig().apply {
            jdbcUrl = dbUrl
            username = dbUser
            password = dbPassword
            driverClassName = "org.postgresql.Driver"
            maximumPoolSize = 10
            minimumIdle = 2
            connectionTimeout = 20_000L
            idleTimeout = 180_000L
            maxLifetime = 300_000L
            keepaliveTime = 120_000L
            validationTimeout = 5_000L
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_REPEATABLE_READ"
            validate()
        }

        val dataSource = HikariDataSource(config)
        Database.connect(dataSource)

        // Ensure new operational tables exist idempotently (safe for Supabase)
        dataSource.connection.use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS expedientes (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        data_referencia DATE NOT NULL DEFAULT CURRENT_DATE,
                        aberto_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        encerrado_em TIMESTAMP,
                        aberto_por UUID REFERENCES usuarios(id),
                        encerrado_por UUID REFERENCES usuarios(id),
                        total_pedidos INTEGER NOT NULL DEFAULT 0,
                        faturamento_total DECIMAL(10,2) NOT NULL DEFAULT 0,
                        gorjetas_total DECIMAL(10,2) NOT NULL DEFAULT 0,
                        pendencias_no_fechamento INTEGER NOT NULL DEFAULT 0,
                        observacao TEXT,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_expedientes_loja_aberto
                    ON expedientes(loja_id, aberto_em DESC)
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS clientes_delivery (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        telefone VARCHAR(30) NOT NULL,
                        telefone_normalizado VARCHAR(20) NOT NULL,
                        nome VARCHAR(255) NOT NULL,
                        cep VARCHAR(20),
                        rua VARCHAR(255) NOT NULL,
                        numero VARCHAR(30) NOT NULL,
                        bairro VARCHAR(120),
                        complemento VARCHAR(150),
                        referencia VARCHAR(255),
                        ultimo_pedido_em TIMESTAMP,
                        total_pedidos INTEGER NOT NULL DEFAULT 0,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT uq_clientes_delivery_loja_tel UNIQUE (loja_id, telefone_normalizado)
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_clientes_delivery_loja_nome
                    ON clientes_delivery(loja_id, nome)
                    """.trimIndent()
                )
            }
            conn.commit()

            // Step 1: Add 'entregador' and 'colaborador' enum values in committed transactions (required by PostgreSQL)
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TYPE perfil_usuario ADD VALUE IF NOT EXISTS 'entregador'")
                stmt.execute("ALTER TYPE perfil_usuario ADD VALUE IF NOT EXISTS 'colaborador'")
            }
            conn.commit()

            // Step 2: Add courier FIFO / linking / batch capacity columns idempotently
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE entregadores ADD COLUMN IF NOT EXISTS usuario_id UUID REFERENCES usuarios(id) ON DELETE SET NULL")
                stmt.execute("ALTER TABLE entregadores ADD COLUMN IF NOT EXISTS disponivel_desde TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP")
                stmt.execute("ALTER TABLE entregadores ADD COLUMN IF NOT EXISTS max_pedidos_simultaneos INTEGER NOT NULL DEFAULT 3")
            }
            conn.commit()

            // Step 3: Idempotent demo courier user & linked entregadores record (committed separately after enum addition)
            val demoPasswordHash = "\$2a\$10\$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y"
            var lojaIdStr: String? = null
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT id FROM lojas ORDER BY created_at ASC LIMIT 1").use { rs ->
                    if (rs.next()) lojaIdStr = rs.getString("id")
                }
            }
            if (lojaIdStr != null) {
                var courierUserId: String? = null
                conn.prepareStatement(
                    "SELECT id FROM usuarios WHERE loja_id = ?::uuid AND LOWER(email) = 'entregador@restaurante.com' LIMIT 1"
                ).use { ps ->
                    ps.setString(1, lojaIdStr)
                    ps.executeQuery().use { rs ->
                        if (rs.next()) courierUserId = rs.getString("id")
                    }
                }
                if (courierUserId == null) {
                    val newUserId = java.util.UUID.randomUUID().toString()
                    conn.prepareStatement(
                        """
                        INSERT INTO usuarios (id, loja_id, email, nome, perfil, senha_hash, ativo)
                        VALUES (?::uuid, ?::uuid, 'entregador@restaurante.com', 'Entregador Demo', 'entregador'::perfil_usuario, ?, true)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, newUserId)
                        ps.setString(2, lojaIdStr)
                        ps.setString(3, demoPasswordHash)
                        ps.executeUpdate()
                    }
                    courierUserId = newUserId
                }

                var hasLinkedCourier = false
                conn.prepareStatement(
                    "SELECT id FROM entregadores WHERE loja_id = ?::uuid AND usuario_id = ?::uuid LIMIT 1"
                ).use { ps ->
                    ps.setString(1, lojaIdStr)
                    ps.setString(2, courierUserId)
                    ps.executeQuery().use { rs ->
                        hasLinkedCourier = rs.next()
                    }
                }
                if (!hasLinkedCourier) {
                    conn.prepareStatement(
                        """
                        INSERT INTO entregadores (id, loja_id, usuario_id, nome, telefone, email, tipo_veiculo, ativo, disponivel, disponivel_desde, max_pedidos_simultaneos)
                        VALUES (?::uuid, ?::uuid, ?::uuid, 'Entregador Demo', '(11) 99999-0001', 'entregador@restaurante.com', 'Moto', true, true, CURRENT_TIMESTAMP, 3)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, java.util.UUID.randomUUID().toString())
                        ps.setString(2, lojaIdStr)
                        ps.setString(3, courierUserId)
                        ps.executeUpdate()
                    }
                }
            }
            conn.commit()

            // Step 4: Idempotent 2nd multi-tenant store "London Met" (UK EN-GB / GBP £ — zero products so user adds their own café menu)
            var londonLojaId: String? = null
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT id FROM lojas WHERE LOWER(email) = 'admin@londonmet.co.uk' LIMIT 1").use { rs ->
                    if (rs.next()) londonLojaId = rs.getString("id")
                }
            }
            if (londonLojaId == null) {
                val newLojaId = java.util.UUID.randomUUID().toString()
                conn.prepareStatement(
                    """
                    INSERT INTO lojas (id, nome, endereco, telefone, email, ativa)
                    VALUES (?::uuid, 'London Met', '166-220 Holloway Rd, London N7 8DB, UK', '+44 20 7133 4200', 'admin@londonmet.co.uk', true)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, newLojaId)
                    ps.executeUpdate()
                }
                londonLojaId = newLojaId
            }

            val lmLoja = londonLojaId!!
            var hasLmConfig = false
            conn.prepareStatement(
                "SELECT id FROM configuracoes_sistema WHERE loja_id = ?::uuid LIMIT 1"
            ).use { ps ->
                ps.setString(1, lmLoja)
                ps.executeQuery().use { rs ->
                    hasLmConfig = rs.next()
                }
            }
            if (!hasLmConfig) {
                val ukRegionJson = """{"regiao":{"pais":"UK","idioma":"en-GB","moeda":"GBP","simbolo_moeda":"£","fuso_horario":"Europe/London","metodos_pagamento":["credito","debito","dinheiro","voucher"]}}"""
                conn.prepareStatement(
                    """
                    INSERT INTO configuracoes_sistema (id, loja_id, nome_estabelecimento, mensagem_rodape_ticket, gorjeta_padrao_sugerida, permite_desconto_maximo_percentual, integracoes_json)
                    VALUES (?::uuid, ?::uuid, 'London Met', 'Thank you for visiting London Met!', 10, 20.00, ?::jsonb)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, java.util.UUID.randomUUID().toString())
                    ps.setString(2, lmLoja)
                    ps.setString(3, ukRegionJson)
                    ps.executeUpdate()
                }
            }

            val ukUsers = listOf(
                Triple("admin@londonmet.co.uk", "Admin London Met", "admin"),
                Triple("manager@londonmet.co.uk", "Manager London Met", "gerente"),
                Triple("kitchen@londonmet.co.uk", "Kitchen London Met", "cheff"),
                Triple("waiter@londonmet.co.uk", "Waiter London Met", "garcom"),
                Triple("cashier@londonmet.co.uk", "Cashier London Met", "caixa"),
                Triple("table@londonmet.co.uk", "Table Tablet", "cliente_mesa"),
                Triple("courier@londonmet.co.uk", "Courier London Met", "entregador")
            )
            var lmCourierUserId: String? = null
            for ((email, nome, perfil) in ukUsers) {
                var existingUserId: String? = null
                conn.prepareStatement(
                    "SELECT id FROM usuarios WHERE loja_id = ?::uuid AND LOWER(email) = LOWER(?) LIMIT 1"
                ).use { ps ->
                    ps.setString(1, lmLoja)
                    ps.setString(2, email)
                    ps.executeQuery().use { rs ->
                        if (rs.next()) existingUserId = rs.getString("id")
                    }
                }
                if (existingUserId == null) {
                    val uid = java.util.UUID.randomUUID().toString()
                    conn.prepareStatement(
                        """
                        INSERT INTO usuarios (id, loja_id, email, nome, perfil, senha_hash, ativo)
                        VALUES (?::uuid, ?::uuid, ?, ?, ?::perfil_usuario, ?, true)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, uid)
                        ps.setString(2, lmLoja)
                        ps.setString(3, email)
                        ps.setString(4, nome)
                        ps.setString(5, perfil)
                        ps.setString(6, demoPasswordHash)
                        ps.executeUpdate()
                    }
                    existingUserId = uid
                }
                if (perfil == "entregador") {
                    lmCourierUserId = existingUserId
                }
            }

            if (lmCourierUserId != null) {
                var hasLmCourier = false
                conn.prepareStatement(
                    "SELECT id FROM entregadores WHERE loja_id = ?::uuid AND usuario_id = ?::uuid LIMIT 1"
                ).use { ps ->
                    ps.setString(1, lmLoja)
                    ps.setString(2, lmCourierUserId)
                    ps.executeQuery().use { rs ->
                        hasLmCourier = rs.next()
                    }
                }
                if (!hasLmCourier) {
                    conn.prepareStatement(
                        """
                        INSERT INTO entregadores (id, loja_id, usuario_id, nome, telefone, email, tipo_veiculo, ativo, disponivel, disponivel_desde, max_pedidos_simultaneos)
                        VALUES (?::uuid, ?::uuid, ?::uuid, 'Courier London Met', '+44 7700 900001', 'courier@londonmet.co.uk', 'Bike', true, true, CURRENT_TIMESTAMP, 3)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, java.util.UUID.randomUUID().toString())
                        ps.setString(2, lmLoja)
                        ps.setString(3, lmCourierUserId)
                        ps.executeUpdate()
                    }
                }
            }

            var lmTableCount = 0
            conn.prepareStatement(
                "SELECT COUNT(*) FROM mesas WHERE loja_id = ?::uuid"
            ).use { ps ->
                ps.setString(1, lmLoja)
                ps.executeQuery().use { rs ->
                    if (rs.next()) lmTableCount = rs.getInt(1)
                }
            }
            if (lmTableCount == 0) {
                for (num in 1..8) {
                    conn.prepareStatement(
                        """
                        INSERT INTO mesas (id, loja_id, numero, status, capacidade, localizacao, qr_code_identificador, ativa)
                        VALUES (?::uuid, ?::uuid, ?, 'livre'::status_mesa, 4, 'Main Floor', ?, true)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, java.util.UUID.randomUUID().toString())
                        ps.setString(2, lmLoja)
                        ps.setInt(3, num)
                        ps.setString(4, "LM-TABLE-$num")
                        ps.executeUpdate()
                    }
                }
            }
            conn.commit()

            // Step 5: Privacy-first Loyalty schema upgrade (anonymous card code + optional phone)
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE pontos_cliente ADD COLUMN IF NOT EXISTS codigo_cartao VARCHAR(20)")
                stmt.execute("ALTER TABLE pontos_cliente ALTER COLUMN telefone DROP NOT NULL")
                stmt.execute(
                    """
                    UPDATE pontos_cliente
                    SET codigo_cartao = 'FID-' || UPPER(SUBSTRING(REPLACE(id::text, '-', ''), 1, 4))
                    WHERE codigo_cartao IS NULL
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS uq_pontos_cliente_loja_codigo
                    ON pontos_cliente(loja_id, codigo_cartao)
                    WHERE codigo_cartao IS NOT NULL
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_pontos_cliente_loja_email
                    ON pontos_cliente(loja_id, LOWER(email))
                    WHERE email IS NOT NULL
                    """.trimIndent()
                )
            }
            conn.commit()

            // Step 6: Refresh sessions table & Supabase Row Level Security (default-deny for public PostgREST roles)
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS sessoes_refresh (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        usuario_id UUID NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        token_hash VARCHAR(64) NOT NULL UNIQUE,
                        revogado BOOLEAN NOT NULL DEFAULT false,
                        expira_em TIMESTAMP NOT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_sessoes_refresh_usuario
                    ON sessoes_refresh(usuario_id, revogado)
                    """.trimIndent()
                )
            }
            conn.commit()

            // Step 7: Multi-tenant Organizations / Networks + super_admin profile
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TYPE perfil_usuario ADD VALUE IF NOT EXISTS 'super_admin'")
            }
            conn.commit()

            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS organizacoes (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        nome VARCHAR(255) NOT NULL,
                        documento VARCHAR(40),
                        email VARCHAR(255),
                        telefone VARCHAR(30),
                        ativa BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_organizacoes_ativa
                    ON organizacoes(ativa)
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    ALTER TABLE lojas
                    ADD COLUMN IF NOT EXISTS organizacao_id UUID REFERENCES organizacoes(id) ON DELETE SET NULL
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_lojas_organizacao
                    ON lojas(organizacao_id)
                    """.trimIndent()
                )
            }
            conn.commit()

            // Step 7B: Organization country lock column ('BR' or 'UK'), backfilled from earliest linked store
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE organizacoes ADD COLUMN IF NOT EXISTS pais VARCHAR(8)")
                stmt.execute(
                    """
                    UPDATE organizacoes o
                    SET pais = COALESCE(
                        (
                            SELECT CASE
                                WHEN UPPER(COALESCE(c.integracoes_json -> 'regiao' ->> 'pais', 'BR')) = 'UK' THEN 'UK'
                                ELSE 'BR'
                            END
                            FROM lojas l
                            LEFT JOIN configuracoes_sistema c ON c.loja_id = l.id
                            WHERE l.organizacao_id = o.id
                            ORDER BY l.created_at ASC
                            LIMIT 1
                        ),
                        'BR'
                    )
                    WHERE o.pais IS NULL
                    """.trimIndent()
                )
                stmt.execute("ALTER TABLE organizacoes ALTER COLUMN pais SET DEFAULT 'BR'")
                stmt.execute("ALTER TABLE organizacoes ALTER COLUMN pais SET NOT NULL")
            }
            conn.commit()

            // Seed idempotent super_admin account (anchored to first store for FK usuarios.loja_id NOT NULL)
            val superAdminEmail = (System.getenv("SUPER_ADMIN_EMAIL") ?: env["SUPER_ADMIN_EMAIL"])
                ?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                ?: "superadmin@mesadigital.pro"
            val superAdminEnvPassword = (System.getenv("SUPER_ADMIN_PASSWORD") ?: env["SUPER_ADMIN_PASSWORD"])
                ?.takeIf { it.isNotBlank() }
            val superAdminHash = if (superAdminEnvPassword != null) {
                org.mindrot.jbcrypt.BCrypt.hashpw(superAdminEnvPassword, org.mindrot.jbcrypt.BCrypt.gensalt())
            } else {
                demoPasswordHash
            }

            var hasSuperAdmin = false
            conn.createStatement().use { stmt ->
                stmt.executeQuery(
                    "SELECT id FROM usuarios WHERE perfil = 'super_admin'::perfil_usuario LIMIT 1"
                ).use { rs ->
                    hasSuperAdmin = rs.next()
                }
            }
            if (!hasSuperAdmin && lojaIdStr != null) {
                var emailTaken = false
                conn.prepareStatement(
                    "SELECT id FROM usuarios WHERE LOWER(email) = LOWER(?) LIMIT 1"
                ).use { ps ->
                    ps.setString(1, superAdminEmail)
                    ps.executeQuery().use { rs ->
                        emailTaken = rs.next()
                    }
                }
                if (!emailTaken) {
                    conn.prepareStatement(
                        """
                        INSERT INTO usuarios (id, loja_id, email, nome, perfil, senha_hash, ativo)
                        VALUES (?::uuid, ?::uuid, ?, 'Super Admin SaaS', 'super_admin'::perfil_usuario, ?, true)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, java.util.UUID.randomUUID().toString())
                        ps.setString(2, lojaIdStr)
                        ps.setString(3, superAdminEmail)
                        ps.setString(4, superAdminHash)
                        ps.executeUpdate()
                    }
                }
            }
            conn.commit()

            // Step 8: Multi-branch Network Owner ('admin_rede') profile + usuarios.organizacao_id + sessoes_refresh.perfil_sessao
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TYPE perfil_usuario ADD VALUE IF NOT EXISTS 'admin_rede'")
            }
            conn.commit()

            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    ALTER TABLE usuarios
                    ADD COLUMN IF NOT EXISTS organizacao_id UUID REFERENCES organizacoes(id) ON DELETE SET NULL
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_usuarios_organizacao
                    ON usuarios(organizacao_id)
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    ALTER TABLE sessoes_refresh
                    ADD COLUMN IF NOT EXISTS perfil_sessao VARCHAR(30)
                    """.trimIndent()
                )
            }
            conn.commit()

            // Step 9: Quick Till shortcuts, optional barcode, KDS routing per product/order item
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS codigo_barras VARCHAR(64)")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS atalho_caixa BOOLEAN NOT NULL DEFAULT false")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS cor_botao_caixa VARCHAR(16)")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS ordem_caixa INTEGER NOT NULL DEFAULT 0")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS enviar_cozinha BOOLEAN NOT NULL DEFAULT true")
                stmt.execute(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS uq_produtos_loja_codigo_barras
                    ON produtos(loja_id, codigo_barras)
                    WHERE codigo_barras IS NOT NULL AND ativo = true
                    """.trimIndent()
                )
                stmt.execute("ALTER TABLE itens_pedido ADD COLUMN IF NOT EXISTS enviar_cozinha BOOLEAN NOT NULL DEFAULT true")
            }
            conn.commit()

            // Step 10: Kiosk product detail, removable ingredients, UK 14 FSA allergens, dietary tags, calories
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS ingredientes TEXT")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS ingredientes_removiveis TEXT NOT NULL DEFAULT '[]'")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS alergenos TEXT NOT NULL DEFAULT '[]'")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS tags_dieta TEXT NOT NULL DEFAULT '[]'")
                stmt.execute("ALTER TABLE produtos ADD COLUMN IF NOT EXISTS calorias INTEGER")
            }
            conn.commit()

            // Step 11: Multi-tenant Stock, AI Vision Stocktake, Goods Receiving + Expiry Tracking & Purchase Orders
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS acesso_estoque BOOLEAN NOT NULL DEFAULT false")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_zonas (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        nome VARCHAR(120) NOT NULL,
                        descricao TEXT,
                        ordem INTEGER NOT NULL DEFAULT 0,
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_zonas_loja ON estoque_zonas(loja_id, ordem)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_fornecedores (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        nome VARCHAR(180) NOT NULL,
                        email VARCHAR(255),
                        telefone VARCHAR(40),
                        prazo_dias INTEGER NOT NULL DEFAULT 1,
                        observacoes TEXT,
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_fornecedores_loja ON estoque_fornecedores(loja_id)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_produtos (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        zona_id UUID NOT NULL REFERENCES estoque_zonas(id) ON DELETE RESTRICT,
                        fornecedor_id UUID REFERENCES estoque_fornecedores(id) ON DELETE SET NULL,
                        codigo_tag VARCHAR(12) NOT NULL,
                        etiqueta_manuscrita BOOLEAN NOT NULL DEFAULT false,
                        nome VARCHAR(255) NOT NULL,
                        marca VARCHAR(120),
                        categoria VARCHAR(60) NOT NULL DEFAULT 'other',
                        dicas_visuais TEXT,
                        unidade_contagem VARCHAR(40) NOT NULL DEFAULT 'unit',
                        unidade_pedido VARCHAR(40) NOT NULL DEFAULT 'case',
                        fator_conversao DECIMAL(12,3) NOT NULL DEFAULT 1,
                        profundidade_prateleira INTEGER NOT NULL DEFAULT 1,
                        permite_fracao_aberta BOOLEAN NOT NULL DEFAULT true,
                        estoque_minimo DECIMAL(12,3) NOT NULL DEFAULT 0,
                        estoque_alvo DECIMAL(12,3) NOT NULL DEFAULT 0,
                        margem_seguranca DECIMAL(12,3) NOT NULL DEFAULT 0,
                        arredondar_pedido BOOLEAN NOT NULL DEFAULT true,
                        custo_unitario DECIMAL(10,2) NOT NULL DEFAULT 0,
                        estoque_atual DECIMAL(12,3) NOT NULL DEFAULT 0,
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS uq_estoque_produtos_loja_tag
                    ON estoque_produtos(loja_id, UPPER(codigo_tag))
                    WHERE ativo = true
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_produtos_zona ON estoque_produtos(loja_id, zona_id)")
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_produtos_fornecedor ON estoque_produtos(fornecedor_id)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_sessoes (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        zona_id UUID NOT NULL REFERENCES estoque_zonas(id) ON DELETE CASCADE,
                        contado_por UUID NOT NULL REFERENCES usuarios(id) ON DELETE RESTRICT,
                        contado_por_nome VARCHAR(255),
                        status VARCHAR(20) NOT NULL DEFAULT 'draft',
                        ai_meta_json TEXT NOT NULL DEFAULT '{}',
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        completed_at TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_sessoes_zona ON estoque_sessoes(loja_id, zona_id, created_at DESC)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_itens_sessao (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        sessao_id UUID NOT NULL REFERENCES estoque_sessoes(id) ON DELETE CASCADE,
                        produto_id UUID NOT NULL REFERENCES estoque_produtos(id) ON DELETE CASCADE,
                        ai_fechadas DECIMAL(12,3),
                        ai_fracao_aberta DECIMAL(5,3),
                        ai_ocultas_estimadas DECIMAL(12,3),
                        ai_confianca DECIMAL(4,3),
                        ai_alerta_oclusao BOOLEAN NOT NULL DEFAULT false,
                        ai_caixa_aberta BOOLEAN NOT NULL DEFAULT false,
                        ai_evidencia TEXT,
                        ai_motivos_revisao TEXT NOT NULL DEFAULT '[]',
                        final_fechadas DECIMAL(12,3) NOT NULL DEFAULT 0,
                        final_fracao_aberta DECIMAL(5,3) NOT NULL DEFAULT 0,
                        ocultas_fundo DECIMAL(12,3) NOT NULL DEFAULT 0,
                        total_contado DECIMAL(12,3) NOT NULL DEFAULT 0,
                        revisado BOOLEAN NOT NULL DEFAULT false,
                        qtd_pedido_sugerida DECIMAL(12,3) NOT NULL DEFAULT 0,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT uq_estoque_itens_sessao UNIQUE (sessao_id, produto_id)
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_itens_sessao_prod ON estoque_itens_sessao(produto_id)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_pedidos_compra (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        fornecedor_id UUID NOT NULL REFERENCES estoque_fornecedores(id) ON DELETE RESTRICT,
                        status VARCHAR(30) NOT NULL DEFAULT 'draft',
                        criado_por UUID NOT NULL REFERENCES usuarios(id) ON DELETE RESTRICT,
                        criado_por_nome VARCHAR(255),
                        aprovado_por UUID REFERENCES usuarios(id) ON DELETE SET NULL,
                        aprovado_em TIMESTAMP,
                        enviado_em TIMESTAMP,
                        recebido_em TIMESTAMP,
                        sessoes_origem_json TEXT NOT NULL DEFAULT '[]',
                        total_estimado DECIMAL(12,2) NOT NULL DEFAULT 0,
                        observacoes TEXT,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_po_loja_status ON estoque_pedidos_compra(loja_id, status, created_at DESC)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_pedidos_compra_itens (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        pedido_compra_id UUID NOT NULL REFERENCES estoque_pedidos_compra(id) ON DELETE CASCADE,
                        produto_id UUID NOT NULL REFERENCES estoque_produtos(id) ON DELETE RESTRICT,
                        qtd_pedida DECIMAL(12,3) NOT NULL,
                        qtd_recebida DECIMAL(12,3) NOT NULL DEFAULT 0,
                        unidade_pedido VARCHAR(40) NOT NULL,
                        custo_unitario DECIMAL(10,2) NOT NULL DEFAULT 0,
                        total_linha DECIMAL(12,2) NOT NULL DEFAULT 0,
                        CONSTRAINT uq_estoque_po_itens UNIQUE (pedido_compra_id, produto_id)
                    )
                    """.trimIndent()
                )

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_recebimentos (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        fornecedor_id UUID NOT NULL REFERENCES estoque_fornecedores(id) ON DELETE RESTRICT,
                        pedido_compra_id UUID REFERENCES estoque_pedidos_compra(id) ON DELETE SET NULL,
                        recebido_por UUID NOT NULL REFERENCES usuarios(id) ON DELETE RESTRICT,
                        recebido_por_nome VARCHAR(255),
                        nota_entrega VARCHAR(120),
                        temperatura_c DECIMAL(5,2),
                        observacoes TEXT,
                        recebido_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_estoque_rec_loja_data ON estoque_recebimentos(loja_id, recebido_em DESC)")

                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS estoque_recebimentos_itens (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        recebimento_id UUID NOT NULL REFERENCES estoque_recebimentos(id) ON DELETE CASCADE,
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        produto_id UUID NOT NULL REFERENCES estoque_produtos(id) ON DELETE RESTRICT,
                        qtd_recebida_pedido DECIMAL(12,3) NOT NULL DEFAULT 0,
                        qtd_recebida_contagem DECIMAL(12,3) NOT NULL DEFAULT 0,
                        unidade_usada VARCHAR(40) NOT NULL DEFAULT 'order',
                        data_validade DATE,
                        lote VARCHAR(80),
                        condicao VARCHAR(20) NOT NULL DEFAULT 'ok',
                        status_lote VARCHAR(20) NOT NULL DEFAULT 'active',
                        observacoes TEXT,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_estoque_rec_itens_validade
                    ON estoque_recebimentos_itens(loja_id, status_lote, data_validade)
                    WHERE data_validade IS NOT NULL
                    """.trimIndent()
                )
            }
            conn.commit()

            // Step 12: Per-user operational module flags & Stock per-zone whitelist
            conn.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS modulos_permitidos TEXT")
                stmt.execute("ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS estoque_zonas_permitidas TEXT")
            }
            conn.commit()

            // Step 13: Configurable Roles (Cargos) table + user link
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS cargos (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        nome VARCHAR(100) NOT NULL,
                        descricao VARCHAR(255),
                        slug VARCHAR(60) NOT NULL,
                        perfil_base VARCHAR(30) NOT NULL,
                        modulos_permitidos TEXT NOT NULL,
                        estoque_zonas_permitidas TEXT,
                        recebe_gorjeta_padrao BOOLEAN NOT NULL DEFAULT false,
                        sistema BOOLEAN NOT NULL DEFAULT false,
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_cargos_loja ON cargos(loja_id, ativo)")
                stmt.execute("ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS cargo_id UUID REFERENCES cargos(id) ON DELETE SET NULL")
                stmt.execute("ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS cargo_nome VARCHAR(100)")

                // Step 14: Corporate Hospitality & Catering B2B tables
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS hospitality_configuracoes (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL UNIQUE REFERENCES lojas(id) ON DELETE CASCADE,
                        slug VARCHAR(100) NOT NULL UNIQUE,
                        antecedencia_minima_horas INTEGER NOT NULL DEFAULT 24,
                        titulo_portal VARCHAR(180),
                        descricao_portal TEXT,
                        itens_devolucao_padrao_json TEXT NOT NULL DEFAULT '[]',
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS hospitality_clientes (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        organizacao_nome VARCHAR(255) NOT NULL,
                        contato_nome VARCHAR(255) NOT NULL,
                        contato_email VARCHAR(255) NOT NULL,
                        contato_telefone VARCHAR(40),
                        cost_centre_padrao VARCHAR(120),
                        notas TEXT,
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_hosp_clientes_loja ON hospitality_clientes(loja_id, ativo)")
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS hospitality_pacotes (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        tipo VARCHAR(20) NOT NULL DEFAULT 'package',
                        nome VARCHAR(180) NOT NULL,
                        descricao TEXT,
                        categoria VARCHAR(100) NOT NULL DEFAULT 'Catering',
                        preco DECIMAL(10,2) NOT NULL DEFAULT 0,
                        minimo_pessoas INTEGER NOT NULL DEFAULT 5,
                        duracao_padrao_min INTEGER NOT NULL DEFAULT 120,
                        itens_inclusos_json TEXT NOT NULL DEFAULT '[]',
                        equipamentos_retorno_json TEXT NOT NULL DEFAULT '[]',
                        alergenos_json TEXT NOT NULL DEFAULT '[]',
                        tags_dieta_json TEXT NOT NULL DEFAULT '[]',
                        envolve_cozinha BOOLEAN NOT NULL DEFAULT false,
                        ativo BOOLEAN NOT NULL DEFAULT true,
                        ordem INTEGER NOT NULL DEFAULT 0,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_hosp_pacotes_loja ON hospitality_pacotes(loja_id, ativo, tipo, ordem)")
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS hospitality_eventos (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
                        codigo VARCHAR(24) NOT NULL,
                        token_acompanhamento VARCHAR(64) NOT NULL UNIQUE,
                        cliente_b2b_id UUID REFERENCES hospitality_clientes(id) ON DELETE SET NULL,
                        organizacao_nome VARCHAR(255) NOT NULL,
                        contato_nome VARCHAR(255) NOT NULL,
                        contato_email VARCHAR(255) NOT NULL,
                        contato_telefone VARCHAR(40),
                        cost_centre_po VARCHAR(120),
                        titulo_evento VARCHAR(255) NOT NULL,
                        data_evento DATE NOT NULL,
                        hora_inicio VARCHAR(5) NOT NULL,
                        hora_fim VARCHAR(5),
                        hora_recolhimento VARCHAR(5),
                        local_sala VARCHAR(255) NOT NULL,
                        quantidade_pessoas INTEGER NOT NULL DEFAULT 10,
                        pacote_id UUID REFERENCES hospitality_pacotes(id) ON DELETE SET NULL,
                        pacote_nome VARCHAR(255),
                        sob_medida BOOLEAN NOT NULL DEFAULT false,
                        status VARCHAR(32) NOT NULL DEFAULT 'quote_requested',
                        subtotal DECIMAL(12,2) NOT NULL DEFAULT 0,
                        ajuste_valor DECIMAL(12,2) NOT NULL DEFAULT 0,
                        taxa_entrega_montagem DECIMAL(10,2) NOT NULL DEFAULT 0,
                        total_final DECIMAL(12,2) NOT NULL DEFAULT 0,
                        pagamento_status VARCHAR(24) NOT NULL DEFAULT 'unbilled',
                        pagamento_metodo VARCHAR(32) NOT NULL DEFAULT 'b2b_invoice',
                        fatura_referencia VARCHAR(100),
                        envolve_cozinha BOOLEAN NOT NULL DEFAULT false,
                        alergenos_evento_json TEXT NOT NULL DEFAULT '[]',
                        restricoes_dieteticas_json TEXT NOT NULL DEFAULT '[]',
                        observacoes_cliente TEXT,
                        resposta_gerente TEXT,
                        notas_cozinha_chef TEXT,
                        equipamentos_retorno_json TEXT NOT NULL DEFAULT '[]',
                        equipamentos_recolhidos BOOLEAN NOT NULL DEFAULT false,
                        criado_por_cliente BOOLEAN NOT NULL DEFAULT true,
                        responsavel_id UUID REFERENCES usuarios(id) ON DELETE SET NULL,
                        responsavel_nome VARCHAR(255),
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_hosp_eventos_loja_data ON hospitality_eventos(loja_id, data_evento, hora_inicio)")
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_hosp_eventos_status ON hospitality_eventos(loja_id, status)")
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS hospitality_evento_itens (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        evento_id UUID NOT NULL REFERENCES hospitality_eventos(id) ON DELETE CASCADE,
                        pacote_id UUID REFERENCES hospitality_pacotes(id) ON DELETE SET NULL,
                        tipo VARCHAR(20) NOT NULL DEFAULT 'package',
                        nome VARCHAR(255) NOT NULL,
                        quantidade INTEGER NOT NULL DEFAULT 1,
                        preco_unitario DECIMAL(10,2) NOT NULL DEFAULT 0,
                        subtotal DECIMAL(12,2) NOT NULL DEFAULT 0,
                        observacao TEXT
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_hosp_itens_evento ON hospitality_evento_itens(evento_id)")
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS hospitality_mensagens (
                        id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                        evento_id UUID NOT NULL REFERENCES hospitality_eventos(id) ON DELETE CASCADE,
                        canal VARCHAR(24) NOT NULL DEFAULT 'client_quote',
                        autor_tipo VARCHAR(24) NOT NULL,
                        autor_nome VARCHAR(255) NOT NULL,
                        mensagem TEXT NOT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_hosp_msgs_evento ON hospitality_mensagens(evento_id, created_at)")
            }
            conn.commit()

            val rlsTables = listOf(
                "organizacoes", "lojas", "usuarios", "cargos", "mesas", "clientes_mesa", "categorias", "produtos",
                "variacoes", "opcoes_variacao", "pedidos", "itens_pedido", "fila_cozinha",
                "pagamentos", "reservas", "gorjetas", "entregadores", "rotas_entrega",
                "config_fidelidade", "pontos_cliente", "resgates_fidelidade",
                "feedback_pedido", "alertas_seguranca", "auditoria",
                "configuracoes_sistema", "expedientes", "clientes_delivery", "sessoes_refresh",
                "estoque_zonas", "estoque_fornecedores", "estoque_produtos",
                "estoque_sessoes", "estoque_itens_sessao",
                "estoque_pedidos_compra", "estoque_pedidos_compra_itens",
                "estoque_recebimentos", "estoque_recebimentos_itens",
                "hospitality_configuracoes", "hospitality_clientes",
                "hospitality_pacotes", "hospitality_eventos",
                "hospitality_evento_itens", "hospitality_mensagens"
            )
            conn.createStatement().use { stmt ->
                for (tableName in rlsTables) {
                    stmt.execute("ALTER TABLE IF EXISTS public.$tableName ENABLE ROW LEVEL SECURITY")
                }
            }
            conn.commit()
        }

        println("✅ Connected to PostgreSQL (pool tuned, RLS enabled)")
    }

    suspend fun <T> dbQuery(block: suspend () -> T): T =
        newSuspendedTransaction(Dispatchers.IO) { block() }
}
