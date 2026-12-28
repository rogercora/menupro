package com.menupro.mesadigital.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.menupro.mesadigital.data.local.entity.CourierDashboardCacheEntity
import com.menupro.mesadigital.data.local.entity.CourierOutboxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CourierOfflineDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDashboardCache(entity: CourierDashboardCacheEntity)

    @Query("SELECT * FROM courier_dashboard_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getDashboardCache(cacheKey: String): CourierDashboardCacheEntity?

    @Query("SELECT * FROM courier_outbox ORDER BY createdAtEpochMs ASC")
    fun observeOutbox(): Flow<List<CourierOutboxEntity>>

    @Query("SELECT * FROM courier_outbox ORDER BY createdAtEpochMs ASC")
    suspend fun getPendingOutbox(): List<CourierOutboxEntity>

    @Query("SELECT * FROM courier_outbox WHERE rotaId = :rotaId AND action = :action LIMIT 1")
    suspend fun findExisting(rotaId: String, action: String): CourierOutboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOutbox(entity: CourierOutboxEntity)

    @Query("DELETE FROM courier_outbox WHERE id = :id")
    suspend fun deleteOutbox(id: String)

    @Query("UPDATE courier_outbox SET attempts = attempts + 1, lastError = :error WHERE id = :id")
    suspend fun recordFailure(id: String, error: String?)
}

