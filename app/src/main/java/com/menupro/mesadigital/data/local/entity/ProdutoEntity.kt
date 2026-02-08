package com.menupro.mesadigital.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents a product in the menu.
 * Synced from the PostgreSQL server.
 */
@Entity(tableName = "produtos")
data class ProdutoEntity(
    @PrimaryKey
    val id: String,
    val lojaId: String,
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val categoria: String,
    val subcategoria: String? = null,
    val imagemUrl: String? = null,
    val disponivel: Boolean = true,
    val tempoPreparoMinutos: Int? = null,
    val ordem: Int = 0,
    val sincronizado: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
