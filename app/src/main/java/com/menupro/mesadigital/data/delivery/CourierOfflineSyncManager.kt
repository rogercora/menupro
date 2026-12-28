package com.menupro.mesadigital.data.delivery

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.local.dao.CourierOfflineDao
import com.menupro.mesadigital.data.local.entity.CourierDashboardCacheEntity
import com.menupro.mesadigital.data.local.entity.CourierOutboxEntity
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CourierDashboardApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

const val COURIER_ACTION_ARRIVED = "cheguei"
const val COURIER_ACTION_DELIVERED = "entregar"
private const val UNIQUE_SYNC_WORK_NAME = "courier_outbox_sync"

data class OutboxFlushResult(
    val syncedCount: Int,
    val remainingCount: Int,
    val droppedConflicts: Int
)

private fun sortOutboxItems(items: List<CourierOutboxEntity>): List<CourierOutboxEntity> {
    val rank: (String) -> Int = { action -> if (action == COURIER_ACTION_ARRIVED) 0 else 1 }
    return items.sortedWith(
        compareBy<CourierOutboxEntity> { it.createdAtEpochMs }
            .thenBy { rank(it.action) }
    )
}

fun applyCourierOptimisticOverlay(
    dashboard: CourierDashboardApi,
    pending: List<CourierOutboxEntity>
): CourierDashboardApi {
    if (pending.isEmpty()) return dashboard

    val active = dashboard.minhasEntregas.toMutableList()
    val pendingSettle = dashboard.aguardandoAcerto.toMutableList()
    var doneToday = dashboard.concluidasHoje

    // Ensure for the same rotaId, 'cheguei' always precedes 'entregar'
    val ordered = pending.sortedWith(
        compareBy<CourierOutboxEntity> { it.rotaId }
            .thenBy { if (it.action == COURIER_ACTION_ARRIVED) 0 else 1 }
            .thenBy { it.createdAtEpochMs }
    )

    for (item in ordered) {
        val idx = active.indexOfFirst { it.id == item.rotaId }
        if (idx == -1) continue
        val route = active[idx]
        when (item.action) {
            COURIER_ACTION_ARRIVED -> {
                active[idx] = route.copy(statusRota = "chegou_no_destino")
            }
            COURIER_ACTION_DELIVERED -> {
                active.removeAt(idx)
                val needsSettlement = route.pagamentoNaEntrega && route.statusPagamento != "pago"
                if (needsSettlement) {
                    if (pendingSettle.none { it.id == route.id }) {
                        pendingSettle.add(0, route.copy(statusRota = "retornando"))
                    }
                } else {
                    doneToday += 1
                }
            }
        }
    }

    return dashboard.copy(
        minhasEntregas = active,
        aguardandoAcerto = pendingSettle,
        concluidasHoje = doneToday
    )
}

@Singleton
class CourierOfflineSyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: CourierOfflineDao,
    private val apiClient: ApiClient,
    private val authDataStore: AuthDataStore
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val flushMutex = Mutex()

    fun observePendingActions(): Flow<List<CourierOutboxEntity>> = dao.observeOutbox()

    private suspend fun buildCacheKey(courierId: String?): String {
        val userId = authDataStore.getUserId()?.takeIf { it.isNotBlank() } ?: "anon"
        val target = courierId?.takeIf { it.isNotBlank() } ?: "self"
        return "$userId:$target"
    }

    suspend fun saveCachedDashboard(courierId: String?, dashboard: CourierDashboardApi) {
        runCatching {
            val payload = json.encodeToString(dashboard)
            dao.saveDashboardCache(
                CourierDashboardCacheEntity(
                    cacheKey = buildCacheKey(courierId),
                    payloadJson = payload,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }.onFailure { e ->
            Timber.w(e, "Failed to cache courier dashboard")
        }
    }

    suspend fun loadCachedDashboard(courierId: String?): Pair<CourierDashboardApi, Long>? {
        return runCatching {
            val key = buildCacheKey(courierId)
            val entity = dao.getDashboardCache(key)
                ?: if (!courierId.isNullOrBlank()) dao.getDashboardCache(buildCacheKey(null)) else null
            entity?.let {
                json.decodeFromString<CourierDashboardApi>(it.payloadJson) to it.updatedAtEpochMs
            }
        }.getOrNull()
    }

    suspend fun enqueueAction(
        rotaId: String,
        action: String,
        entregadorId: String?,
        numeroPedido: Int,
        idempotencyKey: String = UUID.randomUUID().toString(),
        occurredAtIso: String = Instant.now().toString()
    ): Boolean {
        val existing = dao.findExisting(rotaId, action)
        if (existing != null) {
            scheduleBackgroundSync()
            return false
        }
        dao.insertOutbox(
            CourierOutboxEntity(
                id = idempotencyKey,
                rotaId = rotaId,
                action = action,
                entregadorId = entregadorId?.takeIf { it.isNotBlank() },
                numeroPedido = numeroPedido,
                occurredAtIso = occurredAtIso,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        scheduleBackgroundSync()
        return true
    }

    fun scheduleBackgroundSync() {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<CourierOutboxSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SYNC_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }.onFailure { e ->
            Timber.w(e, "Failed to schedule courier outbox WorkManager sync")
        }
    }

    suspend fun flushOutbox(): OutboxFlushResult = flushMutex.withLock {
        val pending = sortOutboxItems(dao.getPendingOutbox())
        if (pending.isEmpty()) {
            return@withLock OutboxFlushResult(syncedCount = 0, remainingCount = 0, droppedConflicts = 0)
        }

        // Hydrate server URL and token when WorkManager wakes up in a cold process
        authDataStore.getCustomServerUrl()?.let { apiClient.setCustomServerUrl(it) }
        if (!apiClient.hasAuthToken()) {
            val restored = authDataStore.getToken()
            if (restored.isNullOrBlank()) {
                return@withLock OutboxFlushResult(syncedCount = 0, remainingCount = pending.size, droppedConflicts = 0)
            }
            apiClient.setAuthToken(restored)
        }

        var synced = 0
        var dropped = 0
        val permanentStatuses = setOf(400, 403, 404, 409)

        // Execute strictly in route-safe order ('cheguei' before 'entregar')
        val orderedForSend = pending.sortedWith(
            compareBy<CourierOutboxEntity> { it.rotaId }
                .thenBy { if (it.action == COURIER_ACTION_ARRIVED) 0 else 1 }
                .thenBy { it.createdAtEpochMs }
        )

        for (item in orderedForSend) {
            val result = if (item.action == COURIER_ACTION_ARRIVED) {
                apiClient.markCourierArrivedDetailed(
                    rotaId = item.rotaId,
                    entregadorId = item.entregadorId,
                    idempotencyKey = item.id,
                    occurredAt = item.occurredAtIso
                )
            } else {
                apiClient.markCourierDeliveredDetailed(
                    rotaId = item.rotaId,
                    entregadorId = item.entregadorId,
                    idempotencyKey = item.id,
                    occurredAt = item.occurredAtIso
                )
            }

            when {
                result.response.success -> {
                    dao.deleteOutbox(item.id)
                    synced += 1
                }
                !result.isTransientNetworkError && result.httpStatus in permanentStatuses -> {
                    dao.deleteOutbox(item.id)
                    dropped += 1
                }
                result.httpStatus == 401 -> {
                    dao.recordFailure(item.id, "Unauthorized")
                    break
                }
                else -> {
                    dao.recordFailure(item.id, result.response.error ?: "Transient error")
                    break
                }
            }
        }

        OutboxFlushResult(
            syncedCount = synced,
            remainingCount = dao.getPendingOutbox().size,
            droppedConflicts = dropped
        )
    }
}

