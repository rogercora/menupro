package com.menupro.server.database.tables

import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.timestamp
import java.time.Instant

// Usuarios table (matching PostgreSQL schema)
object Usuarios : UUIDTable("usuarios") {
    val lojaId = uuid("loja_id")
    val email = varchar("email", 255).nullable()
    val nome = varchar("nome", 255)
    val perfil = varchar("perfil", 20) // cliente_mesa, garcom, cheff, caixa, gerente, admin
    val senhaHash = varchar("senha_hash", 255).nullable()
    val telefone = varchar("telefone", 20).nullable()
    val ativo = bool("ativo").default(true)
    val ultimoAcesso = timestamp("ultimo_acesso").nullable()
    val createdAt = timestamp("created_at").default(Instant.now())
    val updatedAt = timestamp("updated_at").default(Instant.now())
}
