package com.menupro.server.database.tables

import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

object Cargos : UUIDTable("cargos") {
    val lojaId = uuid("loja_id")
    val nome = varchar("nome", 100)
    val descricao = varchar("descricao", 255).nullable()
    val slug = varchar("slug", 60)
    val perfilBase = varchar("perfil_base", 30)
    val modulosPermitidos = text("modulos_permitidos")
    val estoqueZonasPermitidas = text("estoque_zonas_permitidas").nullable()
    val recebeGorjetaPadrao = bool("recebe_gorjeta_padrao").default(false)
    val sistema = bool("sistema").default(false)
    val ativo = bool("ativo").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

