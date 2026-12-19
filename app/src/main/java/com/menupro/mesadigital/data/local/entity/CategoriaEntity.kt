package com.menupro.mesadigital.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "categorias")
data class CategoriaEntity(
    @PrimaryKey
    val id: String,
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null,
    val ativa: Boolean = true
)

