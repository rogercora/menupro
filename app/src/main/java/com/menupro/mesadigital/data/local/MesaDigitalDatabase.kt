package com.menupro.mesadigital.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.menupro.mesadigital.data.local.dao.MenuDao
import com.menupro.mesadigital.data.local.entity.CategoriaEntity
import com.menupro.mesadigital.data.local.entity.ProdutoEntity

/**
 * Room database for local caching on tablets.
 * Syncs menu data from the Ktor/PostgreSQL server for offline resilience.
 */
@Database(
    entities = [
        ProdutoEntity::class,
        CategoriaEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class MesaDigitalDatabase : RoomDatabase() {
    abstract fun menuDao(): MenuDao
}
