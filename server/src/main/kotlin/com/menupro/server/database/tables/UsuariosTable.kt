package com.menupro.server.database.tables

import com.menupro.server.database.pgEnum
import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

// Usuarios table (matching PostgreSQL schema)
object Usuarios : UUIDTable("usuarios") {
    val lojaId = uuid("loja_id")
    val organizacaoId = uuid("organizacao_id").nullable()
    val email = varchar("email", 255).nullable()
    val nome = varchar("nome", 255)
    val perfil = pgEnum("perfil", "perfil_usuario") // cliente_mesa, garcom, cheff, caixa, gerente, admin, entregador, super_admin, admin_rede
    val senhaHash = varchar("senha_hash", 255).nullable()
    val telefone = varchar("telefone", 20).nullable()
    val ativo = bool("ativo").default(true)
    val cargoId = uuid("cargo_id").nullable()
    val cargoNome = varchar("cargo_nome", 100).nullable()
    val acessoEstoque = bool("acesso_estoque").default(false)
    val modulosPermitidos = text("modulos_permitidos").nullable()
    val estoqueZonasPermitidas = text("estoque_zonas_permitidas").nullable()
    val ultimoAcesso = timestamp("ultimo_acesso").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}
