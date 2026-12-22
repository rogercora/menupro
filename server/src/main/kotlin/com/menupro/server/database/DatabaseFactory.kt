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

        val dbUrl = System.getenv("DATABASE_URL")
            ?: env["DATABASE_URL"]
            ?: "jdbc:postgresql://localhost:5432/mesadigital"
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
        }

        println("✅ Connected to PostgreSQL at $dbUrl")
    }

    suspend fun <T> dbQuery(block: suspend () -> T): T =
        newSuspendedTransaction(Dispatchers.IO) { block() }
}
