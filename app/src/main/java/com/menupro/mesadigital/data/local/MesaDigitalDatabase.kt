package com.menupro.mesadigital.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.menupro.mesadigital.data.local.dao.CourierOfflineDao
import com.menupro.mesadigital.data.local.dao.MenuDao
import com.menupro.mesadigital.data.local.entity.CategoriaEntity
import com.menupro.mesadigital.data.local.entity.CourierDashboardCacheEntity
import com.menupro.mesadigital.data.local.entity.CourierOutboxEntity
import com.menupro.mesadigital.data.local.entity.ProdutoEntity

/**
 * Room database for local caching on tablets.
 * Syncs menu data from the Ktor/PostgreSQL server for offline resilience.
 */
@Database(
    entities = [
        ProdutoEntity::class,
        CategoriaEntity::class,
        CourierDashboardCacheEntity::class,
        CourierOutboxEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class MesaDigitalDatabase : RoomDatabase() {
    abstract fun menuDao(): MenuDao
    abstract fun courierOfflineDao(): CourierOfflineDao
}
