package com.menupro.mesadigital.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.menupro.mesadigital.data.local.entity.CategoriaEntity
import com.menupro.mesadigital.data.local.entity.ProdutoEntity

@Dao
interface MenuDao {

    @Query("SELECT * FROM produtos WHERE disponivel = 1 ORDER BY ordem ASC, nome ASC")
    suspend fun getAllProdutos(): List<ProdutoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProdutos(produtos: List<ProdutoEntity>)

    @Query("DELETE FROM produtos")
    suspend fun clearProdutos()

    @Transaction
    suspend fun replaceProdutos(produtos: List<ProdutoEntity>) {
        clearProdutos()
        insertProdutos(produtos)
    }

    @Query("SELECT * FROM categorias WHERE ativa = 1 ORDER BY ordemExibicao ASC")
    suspend fun getAllCategorias(): List<CategoriaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategorias(categorias: List<CategoriaEntity>)

    @Query("DELETE FROM categorias")
    suspend fun clearCategorias()

    @Transaction
    suspend fun replaceCategorias(categorias: List<CategoriaEntity>) {
        clearCategorias()
        insertCategorias(categorias)
    }
}

