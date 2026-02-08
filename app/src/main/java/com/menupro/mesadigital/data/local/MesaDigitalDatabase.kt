package com.menupro.mesadigital.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.menupro.mesadigital.data.local.entity.ProdutoEntity

/**
 * Room database for local caching on tablets.
 * This syncs with the PostgreSQL server over the local WiFi network.
 */
@Database(
    entities = [
        ProdutoEntity::class,
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class MesaDigitalDatabase : RoomDatabase() {
    
    // DAOs will be added here as needed
    // abstract fun produtoDao(): ProdutoDao
}

