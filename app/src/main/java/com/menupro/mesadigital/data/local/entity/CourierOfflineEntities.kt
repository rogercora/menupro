package com.menupro.mesadigital.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "courier_dashboard_cache")
data class CourierDashboardCacheEntity(
    @PrimaryKey val cacheKey: String,
    val payloadJson: String,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "courier_outbox")
data class CourierOutboxEntity(
    @PrimaryKey val id: String,
    val rotaId: String,
    val action: String,
    val entregadorId: String?,
    val numeroPedido: Int,
    val occurredAtIso: String,
    val createdAtEpochMs: Long,
    val attempts: Int = 0,
    val lastError: String? = null
)

