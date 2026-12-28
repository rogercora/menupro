package com.menupro.mesadigital.ui.delivery

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.delivery.COURIER_ACTION_ARRIVED
import com.menupro.mesadigital.data.delivery.COURIER_ACTION_DELIVERED
import com.menupro.mesadigital.data.delivery.CourierOfflineSyncManager
import com.menupro.mesadigital.data.delivery.applyCourierOptimisticOverlay
import com.menupro.mesadigital.data.local.entity.CourierOutboxEntity
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CourierDashboardApi
import com.menupro.mesadigital.network.DeliveryRotaApi
import com.menupro.mesadigital.network.EntregadorApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import androidx.compose.material.icons.automirrored.filled.Chat

data class CourierMobileUiState(
    val isLoading: Boolean = false,
    val selectedCourierId: String? = null,
    val dashboard: CourierDashboardApi? = null,
    val isShowingCachedData: Boolean = false,
    val cachedAtEpochMs: Long? = null,
    val pendingOutbox: List<CourierOutboxEntity> = emptyList(),
    val isSyncingOutbox: Boolean = false,
    val readyAlertMessage: String? = null,
    val confirmingDeliveryRota: DeliveryRotaApi? = null,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class CourierMobileViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient,
    private val syncManager: CourierOfflineSyncManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(CourierMobileUiState())
    val uiState: StateFlow<CourierMobileUiState> = _uiState.asStateFlow()

    private var baseDashboard: CourierDashboardApi? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private fun recomputeDashboard() {
        val raw = baseDashboard
        val pending = _uiState.value.pendingOutbox
        _uiState.value = _uiState.value.copy(
            dashboard = raw?.let { applyCourierOptimisticOverlay(it, pending) }
        )
    }

    init {
        viewModelScope.launch {
            syncManager.observePendingActions().collect { items ->
                _uiState.value = _uiState.value.copy(pendingOutbox = items)
                recomputeDashboard()
            }
        }
        registerNetworkCallback()
        load()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                when (event.type) {
                    "delivery_ready_for_pickup" -> {
                        val cur = _uiState.value.dashboard?.entregador
                        val isFree = cur == null || (cur.disponivel && cur.entregasAtivas == 0 && cur.acertosPendentes == 0)
                        if (isFree) {
                            val num = event.payload["numeroPedido"]
                            val cliente = event.payload["clienteNome"]
                            val msg = buildString {
                                append(AppLocaleManager.t("Pedido ", "Order "))
                                if (!num.isNullOrBlank()) append("#$num ")
                                append(AppLocaleManager.t("pronto na Cozinha!", "is ready in the Kitchen!"))
                                if (!cliente.isNullOrBlank()) append(" ($cliente)")
                            }
                            _uiState.value = _uiState.value.copy(readyAlertMessage = msg)
                        }
                        load(_uiState.value.selectedCourierId)
                    }
                    "delivery_assigned" -> {
                        val targetId = event.payload["entregadorId"]
                        val currentId = _uiState.value.dashboard?.entregador?.id
                        if (targetId != null && targetId == currentId) {
                            val pedidos = event.payload["pedidos"] ?: event.payload["numeroPedido"]?.let { "#$it" }.orEmpty()
                            _uiState.value = _uiState.value.copy(
                                readyAlertMessage = AppLocaleManager.t(
                                    "Nova entrega atribuída a você! $pedidos",
                                    "New delivery assigned to you! $pedidos"
                                )
                            )
                        }
                        load(_uiState.value.selectedCourierId)
                    }
                    "delivery_updated", "delivery_settlement_pending", "order_status_updated" -> {
                        load(_uiState.value.selectedCourierId)
                    }
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    syncPendingOutbox(silentIfEmpty = true)
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            connectivityManager = cm
            networkCallback = callback
        }
    }

    override fun onCleared() {
        runCatching {
            networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        }
        networkCallback = null
        connectivityManager = null
        super.onCleared()
    }

    fun syncPendingOutbox(silentIfEmpty: Boolean = false) {
        viewModelScope.launch {
            if (_uiState.value.isSyncingOutbox) return@launch
            if (_uiState.value.pendingOutbox.isEmpty()) {
                if (!silentIfEmpty) {
                    load(_uiState.value.selectedCourierId)
                }
                return@launch
            }
            _uiState.value = _uiState.value.copy(isSyncingOutbox = true)
            val result = syncManager.flushOutbox()
            _uiState.value = _uiState.value.copy(isSyncingOutbox = false)
            if (result.syncedCount > 0) {
                _uiState.value = _uiState.value.copy(
                    successMessage = AppLocaleManager.t(
                        "${result.syncedCount} ação(ões) offline sincronizada(s)!",
                        "${result.syncedCount} offline action(s) synced!"
                    )
                )
            }
            load(_uiState.value.selectedCourierId)
        }
    }

    fun load(courierId: String? = _uiState.value.selectedCourierId) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, selectedCourierId = courierId, error = null)
            if (_uiState.value.pendingOutbox.isNotEmpty() && !_uiState.value.isSyncingOutbox) {
                _uiState.value = _uiState.value.copy(isSyncingOutbox = true)
                val flush = syncManager.flushOutbox()
                _uiState.value = _uiState.value.copy(isSyncingOutbox = false)
                if (flush.syncedCount > 0) {
                    _uiState.value = _uiState.value.copy(
                        successMessage = AppLocaleManager.t(
                            "${flush.syncedCount} ação(ões) offline sincronizada(s)!",
                            "${flush.syncedCount} offline action(s) synced!"
                        )
                    )
                }
            }
            val resp = apiClient.getCourierDashboard(courierId)
            if (resp.success && resp.data != null) {
                val resolvedId = courierId ?: resp.data.entregador?.id
                baseDashboard = resp.data
                syncManager.saveCachedDashboard(resolvedId, resp.data)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    selectedCourierId = resolvedId,
                    isShowingCachedData = false,
                    cachedAtEpochMs = null
                )
                recomputeDashboard()
            } else {
                val cached = syncManager.loadCachedDashboard(courierId)
                if (cached != null) {
                    baseDashboard = cached.first
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isShowingCachedData = true,
                        cachedAtEpochMs = cached.second,
                        error = null
                    )
                    recomputeDashboard()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = resp.error ?: AppLocaleManager.t(
                            "Erro ao carregar painel do entregador.",
                            "Failed to load courier dashboard."
                        )
                    )
                }
            }
        }
    }

    fun selectPreviewCourier(courierId: String) {
        _uiState.value = _uiState.value.copy(readyAlertMessage = null)
        load(courierId)
    }

    fun toggleAvailability(online: Boolean) {
        viewModelScope.launch {
            val targetId = _uiState.value.selectedCourierId
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.toggleMyCourierAvailability(online, targetId)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    successMessage = if (online) {
                        AppLocaleManager.t("Você está ONLINE na fila da vez!", "You are ONLINE in the queue!")
                    } else {
                        AppLocaleManager.t("Status alterado para EM PAUSA.", "Status changed to PAUSED.")
                    }
                )
                load(targetId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Não foi possível alterar status.", "Could not update status.")
                )
            }
        }
    }

    fun pickupOrder(rotaId: String) {
        viewModelScope.launch {
            val targetId = _uiState.value.selectedCourierId
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.pickupDeliveryRoute(rotaId, targetId)
            if (resp.success) {
                _uiState.value = _uiState.value.copy(
                    readyAlertMessage = null,
                    successMessage = resp.message ?: AppLocaleManager.t("Pedido retirado! Boa entrega.", "Order collected! Safe delivery.")
                )
                load(targetId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Não foi possível retirar o pedido.", "Could not collect the order.")
                )
            }
        }
    }

    fun markArrived(rotaId: String) {
        viewModelScope.launch {
            val targetId = _uiState.value.selectedCourierId
            val orderNum = _uiState.value.dashboard?.minhasEntregas?.find { it.id == rotaId }?.numeroPedido ?: 0
            val idempotencyKey = UUID.randomUUID().toString()
            val occurredAtIso = Instant.now().toString()
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val result = apiClient.markCourierArrivedDetailed(
                rotaId = rotaId,
                entregadorId = targetId,
                idempotencyKey = idempotencyKey,
                occurredAt = occurredAtIso
            )
            when {
                result.response.success -> {
                    _uiState.value = _uiState.value.copy(
                        successMessage = result.response.message ?: AppLocaleManager.t("Chegada registrada!", "Arrival recorded!")
                    )
                    load(targetId)
                }
                result.isTransientNetworkError -> {
                    syncManager.enqueueAction(
                        rotaId = rotaId,
                        action = COURIER_ACTION_ARRIVED,
                        entregadorId = targetId,
                        numeroPedido = orderNum,
                        idempotencyKey = idempotencyKey,
                        occurredAtIso = occurredAtIso
                    )
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isShowingCachedData = true,
                        successMessage = AppLocaleManager.t(
                            "Sem sinal — chegada salva offline e será enviada automaticamente.",
                            "No signal — arrival saved offline and will sync automatically."
                        )
                    )
                }
                else -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = result.response.error ?: AppLocaleManager.t("Erro ao registrar chegada.", "Failed to record arrival.")
                    )
                }
            }
        }
    }

    fun openConfirmDelivery(rota: DeliveryRotaApi) {
        _uiState.value = _uiState.value.copy(confirmingDeliveryRota = rota)
    }

    fun dismissConfirmDelivery() {
        _uiState.value = _uiState.value.copy(confirmingDeliveryRota = null)
    }

    fun confirmDelivered(rotaId: String) {
        viewModelScope.launch {
            val targetId = _uiState.value.selectedCourierId
            val orderNum = _uiState.value.confirmingDeliveryRota?.numeroPedido
                ?: _uiState.value.dashboard?.minhasEntregas?.find { it.id == rotaId }?.numeroPedido
                ?: 0
            val idempotencyKey = UUID.randomUUID().toString()
            val occurredAtIso = Instant.now().toString()
            _uiState.value = _uiState.value.copy(isLoading = true, confirmingDeliveryRota = null, error = null)
            val result = apiClient.markCourierDeliveredDetailed(
                rotaId = rotaId,
                entregadorId = targetId,
                idempotencyKey = idempotencyKey,
                occurredAt = occurredAtIso
            )
            when {
                result.response.success -> {
                    _uiState.value = _uiState.value.copy(
                        successMessage = result.response.message ?: AppLocaleManager.t("Entrega confirmada!", "Delivery confirmed!")
                    )
                    load(targetId)
                }
                result.isTransientNetworkError -> {
                    syncManager.enqueueAction(
                        rotaId = rotaId,
                        action = COURIER_ACTION_DELIVERED,
                        entregadorId = targetId,
                        numeroPedido = orderNum,
                        idempotencyKey = idempotencyKey,
                        occurredAtIso = occurredAtIso
                    )
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isShowingCachedData = true,
                        successMessage = AppLocaleManager.t(
                            "Sem sinal — entrega salva offline e será enviada automaticamente.",
                            "No signal — delivery saved offline and will sync automatically."
                        )
                    )
                }
                else -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = result.response.error ?: AppLocaleManager.t("Erro ao confirmar entrega.", "Failed to confirm delivery.")
                    )
                }
            }
        }
    }

    fun dismissReadyAlert() {
        _uiState.value = _uiState.value.copy(readyAlertMessage = null)
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(successMessage = null, error = null)
    }

    fun showInfo(message: String) {
        _uiState.value = _uiState.value.copy(successMessage = message)
    }
}

@Composable
fun CourierMobileScreen(
    isPreviewMode: Boolean = false,
    onNavigateBack: (() -> Unit)? = null,
    onLogout: (() -> Unit)? = null,
    viewModel: CourierMobileViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val snackbarHostState = remember { SnackbarHostState() }
    val currencyFormat = remember(appLocale.idioma) { NumberFormat.getCurrencyInstance(appLocale.javaLocale) }

    LaunchedEffect(uiState.error, uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    val allCouriers = uiState.dashboard?.todosEntregadores.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0E14))
    ) {
        if (isPreviewMode) {
            Surface(color = Color(0xFF2196F3), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = t("Modo Pré-visualização (Entregador)", "Preview Mode (Courier)"),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (allCouriers.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                allCouriers.forEach { c ->
                                    val selected = c.id == uiState.selectedCourierId
                                    val badge = when {
                                        c.posicaoFila != null -> "#${c.posicaoFila}"
                                        c.entregasAtivas > 0 -> t("EM ROTA", "ON ROUTE")
                                        c.acertosPendentes > 0 -> t("ACERTO", "TILL")
                                        else -> t("PAUSA", "PAUSED")
                                    }
                                    Surface(
                                        color = if (selected) Color.White else Color.White.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.clickable { viewModel.selectPreviewCourier(c.id) }
                                    ) {
                                        Text(
                                            text = "${c.nome} ($badge)",
                                            color = if (selected) Color(0xFF1565C0) else Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = { onNavigateBack?.invoke() },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("Voltar ao Admin", "Back to Admin"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .let { if (!isPreviewMode) it.statusBarsPadding().navigationBarsPadding() else it.navigationBarsPadding() },
            contentAlignment = Alignment.Center
        ) {
            val showPhoneFrame = isPreviewMode && maxWidth >= 600.dp

            if (showPhoneFrame) {
                Surface(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .width(412.dp)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(30.dp),
                    color = Color(0xFF14181F),
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.22f)),
                    shadowElevation = 12.dp
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Decorative phone top bezel / speaker notch
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0E1117))
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color.White.copy(alpha = 0.24f))
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            CourierPhoneContent(
                                uiState = uiState,
                                isPreviewMode = true,
                                currencyFormat = currencyFormat,
                                snackbarHostState = snackbarHostState,
                                onRefresh = { viewModel.load() },
                                onSyncOutbox = { viewModel.syncPendingOutbox() },
                                onToggleAvailability = { viewModel.toggleAvailability(it) },
                                onPickup = { viewModel.pickupOrder(it) },
                                onMarkArrived = { viewModel.markArrived(it) },
                                onRequestConfirmDelivery = { viewModel.openConfirmDelivery(it) },
                                onDismissReadyAlert = { viewModel.dismissReadyAlert() },
                                onShowInfo = { viewModel.showInfo(it) },
                                onLogout = null
                            )
                        }
                    }
                }
            } else {
                CourierPhoneContent(
                    uiState = uiState,
                    isPreviewMode = isPreviewMode,
                    currencyFormat = currencyFormat,
                    snackbarHostState = snackbarHostState,
                    onRefresh = { viewModel.load() },
                    onSyncOutbox = { viewModel.syncPendingOutbox() },
                    onToggleAvailability = { viewModel.toggleAvailability(it) },
                    onPickup = { viewModel.pickupOrder(it) },
                    onMarkArrived = { viewModel.markArrived(it) },
                    onRequestConfirmDelivery = { viewModel.openConfirmDelivery(it) },
                    onDismissReadyAlert = { viewModel.dismissReadyAlert() },
                    onShowInfo = { viewModel.showInfo(it) },
                    onLogout = onLogout
                )
            }
        }
    }

    uiState.confirmingDeliveryRota?.let { rota ->
        val needsSettlement = rota.pagamentoNaEntrega && rota.statusPagamento == "pendente"
        val paymentInstruction = courierPaymentInstruction(rota, isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) }
        AlertDialog(
            onDismissRequest = { viewModel.dismissConfirmDelivery() },
            title = {
                Text(t("Confirmar Entrega #${rota.numeroPedido}", "Confirm Delivery #${rota.numeroPedido}"), color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("Cliente: ${rota.clienteNome}", "Customer: ${rota.clienteNome}"), color = Color.White, fontSize = 14.sp)
                    Text(t("Total: ${formatMoney(rota.total)}", "Total: ${formatMoney(rota.total)}"), color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Surface(
                        color = if (needsSettlement) Color(0xFFFF9800).copy(alpha = 0.2f) else Color(0xFF4CAF50).copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (needsSettlement) {
                                t(
                                    "$paymentInstruction\n\nApós confirmar, este pedido ficará como 'Aguardando Acerto no Caixa'. Volte ao balcão para entregar o valor/comprovante e retornar à fila.",
                                    "$paymentInstruction\n\nOnce confirmed, this order will be marked 'Pending Till Settlement'. Return to the counter to hand over the payment/receipt and rejoin the queue."
                                )
                            } else {
                                t(
                                    "Pedido já pago online. Confirmar conclusão da entrega e retornar à fila?",
                                    "Order already paid online. Confirm delivery completion and return to the queue?"
                                )
                            },
                            color = if (needsSettlement) Color(0xFFFFCC80) else Color(0xFFA5D6A7),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmDelivered(rota.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                ) {
                    Text(t("Confirmar Entrega", "Confirm Delivery"), color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissConfirmDelivery() }) {
                    Text(t("Cancelar", "Cancel"), color = Color.Gray)
                }
            }
        )
    }
}

@Composable
private fun CourierPhoneContent(
    uiState: CourierMobileUiState,
    isPreviewMode: Boolean,
    currencyFormat: NumberFormat,
    snackbarHostState: SnackbarHostState,
    onRefresh: () -> Unit,
    onSyncOutbox: () -> Unit,
    onToggleAvailability: (Boolean) -> Unit,
    onPickup: (String) -> Unit,
    onMarkArrived: (String) -> Unit,
    onRequestConfirmDelivery: (DeliveryRotaApi) -> Unit,
    onDismissReadyAlert: () -> Unit,
    onShowInfo: (String) -> Unit,
    onLogout: (() -> Unit)?
) {
    val context = LocalContext.current
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val dash = uiState.dashboard
    val me = dash?.entregador

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        topBar = {
            Surface(color = Color(0xFF1A1F29), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF00BFA5).copy(alpha = 0.2f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.TwoWheeler, contentDescription = null, tint = Color(0xFF00BFA5), modifier = Modifier.size(22.dp))
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = me?.nome ?: if (isPreviewMode) t("Sem entregador", "No courier") else t("Entregador", "Courier"),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(courierVehicleLabel(me?.tipoVeiculo ?: "Moto", isEnglish))
                                    if (!me?.placaVeiculo.isNullOrBlank()) append(" • ${me?.placaVeiculo}")
                                    append(if (isEnglish) " • Today: ${dash?.concluidasHoje ?: 0}" else " • Hoje: ${dash?.concluidasHoje ?: 0}")
                                },
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"), tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        if (onLogout != null) {
                            IconButton(onClick = onLogout) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = t("Sair", "Sign out"), tint = Color(0xFFFF5252), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF161B24), Color(0xFF0E1218))))
                .padding(padding)
        ) {
            if (uiState.isLoading && dash == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Color(0xFF00BFA5))
            } else if (me == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.TwoWheeler, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(56.dp))
                    Text(
                        text = if (isPreviewMode) {
                            t(
                                "Cadastre um entregador na aba Delivery > Entregadores para visualizar o celular.",
                                "Register a courier in Delivery > Couriers to preview the mobile view."
                            )
                        } else {
                            t(
                                "Seu usuário ainda não está vinculado a um entregador ativo.",
                                "Your account is not yet linked to an active courier."
                            )
                        },
                        color = Color.LightGray,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Offline cached route banner
                    if (uiState.isShowingCachedData) {
                        item {
                            val timeText = remember(uiState.cachedAtEpochMs) {
                                uiState.cachedAtEpochMs?.let {
                                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it))
                                } ?: "--:--"
                            }
                            Surface(
                                color = Color(0xFFFF9800).copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, Color(0xFFFF9800).copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.WifiOff, contentDescription = null, tint = Color(0xFFFFCC80), modifier = Modifier.size(18.dp))
                                    Text(
                                        t(
                                            "Modo offline • Última rota salva às $timeText",
                                            "Offline mode • Cached route from $timeText"
                                        ),
                                        color = Color(0xFFFFE0B2),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }

                    // Pending offline outbox sync banner
                    if (uiState.pendingOutbox.isNotEmpty()) {
                        item {
                            Surface(
                                color = Color(0xFFF59E0B).copy(alpha = 0.18f),
                                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.65f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.CloudOff, contentDescription = null, tint = Color(0xFFFCD34D), modifier = Modifier.size(18.dp))
                                        Text(
                                            t(
                                                "${uiState.pendingOutbox.size} ação(ões) aguardando sinal — sincronizará automaticamente",
                                                "${uiState.pendingOutbox.size} offline action(s) queued — will sync automatically"
                                            ),
                                            color = Color(0xFFFDE68A),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    OutlinedButton(
                                        onClick = onSyncOutbox,
                                        enabled = !uiState.isSyncingOutbox,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        border = BorderStroke(1.dp, Color(0xFFFCD34D))
                                    ) {
                                        Text(
                                            if (uiState.isSyncingOutbox) t("Enviando...", "Syncing...") else t("Sincronizar", "Sync now"),
                                            color = Color(0xFFFDE68A),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Ready alert banner from Kitchen WebSocket
                    uiState.readyAlertMessage?.let { alert ->
                        item {
                            Surface(
                                color = Color(0xFF2E7D32),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(alert, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                    IconButton(onClick = onDismissReadyAlert, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = t("Fechar", "Close"), tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Status & FIFO Queue Card
                    item {
                        CourierQueueStatusCard(
                            me = me,
                            fila = dash.filaEntregadores,
                            pendingSettlementTotal = dash.aguardandoAcerto.sumOf { it.total },
                            currencyFormat = currencyFormat,
                            onToggleAvailability = onToggleAvailability
                        )
                    }

                    // Active multi-stop deliveries
                    if (dash.minhasEntregas.isNotEmpty()) {
                        item {
                            Text(
                                text = t(
                                    "Minhas Entregas (${dash.minhasEntregas.size}/${me.maxPedidosSimultaneos} parada${if (dash.minhasEntregas.size == 1) "" else "s"})",
                                    "My Deliveries (${dash.minhasEntregas.size}/${me.maxPedidosSimultaneos} stop${if (dash.minhasEntregas.size == 1) "" else "s"})"
                                ),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        itemsIndexed(dash.minhasEntregas, key = { _, r -> r.id }) { idx, rota ->
                            CourierActiveDeliveryCard(
                                stopNumber = idx + 1,
                                rota = rota,
                                isPendingSync = uiState.pendingOutbox.any { it.rotaId == rota.id },
                                currencyFormat = currencyFormat,
                                onOpenMaps = { openMaps(context, rota.enderecoEntrega, onShowInfo) },
                                onOpenWhatsApp = { openWhatsApp(context, rota.clienteTelefone, rota.clienteNome, rota.numeroPedido, onShowInfo) },
                                onCall = { openDialer(context, rota.clienteTelefone, onShowInfo) },
                                onMarkArrived = { onMarkArrived(rota.id) },
                                onConfirmDelivery = { onRequestConfirmDelivery(rota) }
                            )
                        }
                    }

                    // Only show orders belonging to this courier (no other couriers' orders)
                    val myReadyOrders = if (me.ativo && me.disponivel && me.entregasAtivas == 0 && me.acertosPendentes == 0) {
                        dash.pedidosProntos.filter { it.sugeridoEntregadorId == me.id }
                    } else {
                        emptyList()
                    }

                    if (myReadyOrders.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = t("Pedido Disponível na Sua Vez", "Order Ready for Your Turn"),
                                    color = Color(0xFF81C784),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Surface(
                                    color = Color(0xFF4CAF50).copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        t("SUA VEZ", "YOUR TURN"),
                                        color = Color(0xFF81C784),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        itemsIndexed(myReadyOrders, key = { _, r -> "my_ready_${r.id}" }) { _, rota ->
                            CourierReadyPickupCard(
                                rota = rota,
                                currencyFormat = currencyFormat,
                                canPickup = true,
                                blockReason = null,
                                onPickup = { onPickup(rota.id) }
                            )
                        }
                    }

                    if (dash.minhasEntregas.isEmpty() && myReadyOrders.isEmpty() && dash.aguardandoAcerto.isEmpty()) {
                        item {
                            Surface(
                                color = Color.White.copy(alpha = 0.05f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.TwoWheeler,
                                        contentDescription = null,
                                        tint = Color.Gray,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        if (!me.disponivel) {
                                            t(
                                                "Você está em pausa. Ative Online acima para receber entregas.",
                                                "You are paused. Switch Online above to receive deliveries."
                                            )
                                        } else {
                                            t(
                                                "Nenhuma entrega atribuída a você no momento. Aguarde a próxima entrega.",
                                                "No deliveries assigned to you right now. Please wait for the next order."
                                            )
                                        },
                                        color = Color.LightGray,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    // Pending Till Settlement (Option A)
                    if (dash.aguardandoAcerto.isNotEmpty()) {
                        item {
                            Text(
                                text = t(
                                    "Aguardando Acerto no Caixa (${dash.aguardandoAcerto.size})",
                                    "Pending Till Settlement (${dash.aguardandoAcerto.size})"
                                ),
                                color = Color(0xFFFFCC80),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        itemsIndexed(dash.aguardandoAcerto, key = { _, r -> "settle_${r.id}" }) { _, rota ->
                            Surface(
                                color = Color(0xFFFF9800).copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, Color(0xFFFF9800).copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            t("Pedido #${rota.numeroPedido} • ${rota.clienteNome}", "Order #${rota.numeroPedido} • ${rota.clienteNome}"),
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            courierPaymentInstruction(rota, isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) },
                                            color = Color(0xFFFFCC80),
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            t("Entregue • aguarde o OK do Caixa", "Delivered • awaiting Till confirmation"),
                                            color = Color.LightGray,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Text(formatMoney(rota.total), color = Color(0xFFFFB74D), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun CourierQueueStatusCard(
    me: EntregadorApi,
    fila: List<EntregadorApi>,
    pendingSettlementTotal: Double,
    currencyFormat: NumberFormat,
    onToggleAvailability: (Boolean) -> Unit
) {
    val (accent, title, subtitle) = when {
        me.acertosPendentes > 0 -> Triple(
            Color(0xFFFF9800),
            t("Acerto Pendente no Caixa", "Pending Till Settlement"),
            t(
                "${me.acertosPendentes} pedido(s) • ${formatMoney(pendingSettlementTotal)} — retorne ao balcão",
                "${me.acertosPendentes} order(s) • ${formatMoney(pendingSettlementTotal)} — return to counter"
            )
        )
        me.entregasAtivas > 0 -> Triple(
            Color(0xFF29B6F6),
            t("Em Rota (${me.entregasAtivas}/${me.maxPedidosSimultaneos})", "On Route (${me.entregasAtivas}/${me.maxPedidosSimultaneos})"),
            t("Conclua suas paradas para voltar ao final da fila", "Complete your stops to rejoin the queue")
        )
        me.posicaoFila != null -> Triple(
            Color(0xFF4CAF50),
            if (me.posicaoFila == 1) t("#1 da Fila • Próximo da Vez!", "#1 in Queue • Next Up!") else t("Posição #${me.posicaoFila} na Fila", "Position #${me.posicaoFila} in Queue"),
            t("Aguardando há ${me.minutosNaFila ?: 0} min", "Waiting for ${me.minutosNaFila ?: 0} min")
        )
        else -> Triple(
            Color(0xFF9E9E9E),
            t("Em Pausa", "Paused"),
            t("Ative Online para entrar na fila da vez", "Switch Online to join the queue")
        )
    }

    val switchEnabled = me.acertosPendentes == 0 && me.entregasAtivas == 0
    val switchChecked = me.disponivel && me.acertosPendentes == 0 && me.entregasAtivas == 0

    Surface(
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(subtitle, color = Color.LightGray, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Switch(
                        checked = switchChecked,
                        enabled = switchEnabled,
                        onCheckedChange = onToggleAvailability,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFF4CAF50)
                        )
                    )
                    Text(
                        if (switchChecked) "ONLINE" else if (switchEnabled) t("PAUSA", "PAUSED") else t("EM USO", "BUSY"),
                        color = Color.LightGray,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (fila.isNotEmpty()) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(t("Fila:", "Queue:"), color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    fila.forEach { c ->
                        val isMe = c.id == me.id
                        Surface(
                            color = if (isMe) Color(0xFF00BFA5).copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f),
                            shape = RoundedCornerShape(8.dp),
                            border = if (isMe) BorderStroke(1.dp, Color(0xFF00BFA5)) else null
                        ) {
                            Text(
                                text = "#${c.posicaoFila} ${c.nome}",
                                color = if (isMe) Color.White else Color.LightGray,
                                fontSize = 11.sp,
                                fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourierActiveDeliveryCard(
    stopNumber: Int,
    rota: DeliveryRotaApi,
    isPendingSync: Boolean = false,
    currencyFormat: NumberFormat,
    onOpenMaps: () -> Unit,
    onOpenWhatsApp: () -> Unit,
    onCall: () -> Unit,
    onMarkArrived: () -> Unit,
    onConfirmDelivery: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val arrived = rota.statusRota == "chegou_no_destino"
    val needsPay = rota.pagamentoNaEntrega && rota.statusPagamento == "pendente"
    val payColor = if (needsPay) Color(0xFFFF9800) else Color(0xFF4CAF50)

    Surface(
        color = Color.White.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, if (arrived) Color(0xFF00BCD4) else Color(0xFF29B6F6).copy(alpha = 0.6f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = Color(0xFF2196F3), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            t("PARADA $stopNumber", "STOP $stopNumber"),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text("#${rota.numeroPedido}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    if (arrived) {
                        Surface(color = Color(0xFF00BCD4).copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                            Text(
                                t("NA PORTA", "AT THE DOOR"),
                                color = Color(0xFF4DD0E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (isPendingSync) {
                        Surface(color = Color(0xFFF59E0B).copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                            Text(
                                t("Aguardando sinal", "Pending sync"),
                                color = Color(0xFFFDE68A),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(formatMoney(rota.total), color = Color(0xFFFF6B35), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }

            // Payment instruction banner (high visibility)
            Surface(
                color = payColor.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, payColor),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (needsPay) Icons.Default.Payments else Icons.Default.Verified,
                        contentDescription = null,
                        tint = payColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        courierPaymentInstruction(rota, isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) },
                        color = if (needsPay) Color(0xFFFFE0B2) else Color(0xFFC8E6C9),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(rota.clienteNome, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(rota.enderecoEntrega, color = Color.LightGray, fontSize = 12.sp)
                if (!rota.observacoes.isNullOrBlank()) {
                    Text(t("Obs: ${rota.observacoes}", "Note: ${rota.observacoes}"), color = Color(0xFFFFCC80), fontSize = 11.sp)
                }
                if (rota.itens.isNotEmpty()) {
                    Text(
                        rota.itens.joinToString(" • ") { "${it.quantidade}x ${it.nomeProduto}" },
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
            }

            // 1-tap navigation & contact buttons
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onOpenMaps,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp)
                ) {
                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Maps", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onOpenWhatsApp,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color(0xFF4CAF50))
                    Spacer(Modifier.width(4.dp))
                    Text("WhatsApp", fontSize = 11.sp, color = Color(0xFF81C784))
                }
                OutlinedButton(
                    onClick = onCall,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t("Ligar", "Call"), fontSize = 11.sp)
                }
            }

            // Workflow action buttons
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!arrived) {
                    OutlinedButton(
                        onClick = onMarkArrived,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, Color(0xFF00BCD4))
                    ) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color(0xFF4DD0E1), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("Cheguei", "Arrived"), color = Color(0xFF4DD0E1), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Button(
                    onClick = onConfirmDelivery,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    Text(t("Entregue", "Delivered"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun CourierReadyPickupCard(
    rota: DeliveryRotaApi,
    currencyFormat: NumberFormat,
    canPickup: Boolean,
    blockReason: String?,
    onPickup: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val accent = if (canPickup) Color(0xFF4CAF50) else Color(0xFF90A4AE)
    Surface(
        color = if (canPickup) Color(0xFF4CAF50).copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, accent.copy(alpha = if (canPickup) 0.65f else 0.35f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    t("Pedido #${rota.numeroPedido} • PRONTO", "Order #${rota.numeroPedido} • READY"),
                    color = if (canPickup) Color(0xFF81C784) else Color.LightGray,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(formatMoney(rota.total), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Text(rota.clienteNome, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(rota.enderecoEntrega, color = Color.LightGray, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                courierPaymentInstruction(rota, isEnglish) { AppLocaleManager.formatCurrency(it, appLocale) },
                color = Color(0xFFFFCC80),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )

            if (canPickup) {
                Button(
                    onClick = onPickup,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                ) {
                    Icon(Icons.Default.TwoWheeler, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(t("Retirar e Sair", "Collect & Go"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            } else if (!blockReason.isNullOrBlank()) {
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        blockReason,
                        color = Color.LightGray,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

private fun courierVehicleLabel(vehicle: String, isEnglish: Boolean): String = when (vehicle.trim().lowercase()) {
    "moto" -> if (isEnglish) "Motorbike" else "Moto"
    "bicicleta" -> if (isEnglish) "Bicycle" else "Bicicleta"
    "carro" -> if (isEnglish) "Car" else "Carro"
    else -> vehicle
}

private fun courierPaymentInstruction(
    rota: DeliveryRotaApi,
    isEnglish: Boolean,
    formatCurrency: (Double) -> String
): String {
    if (!isEnglish && rota.instrucaoPagamento.isNotBlank()) return rota.instrucaoPagamento
    val normalizedCode = when (rota.formaPagamento.trim().lowercase()) {
        "cartao_debito", "debito" -> "debito"
        "cartao_credito", "credito" -> "credito"
        "pix" -> "pix"
        "dinheiro" -> "dinheiro"
        "voucher" -> "voucher"
        else -> rota.formaPagamento
    }
    val methodLabel = AppLocaleManager.paymentMethodLabel(normalizedCode, isEnglish)
    return if (!rota.pagamentoNaEntrega || rota.statusPagamento == "pago") {
        if (isEnglish) "PAID ONLINE ($methodLabel)" else "PAGO ONLINE ($methodLabel)"
    } else when (normalizedCode) {
        "debito", "credito" -> if (isEnglish) {
            "COLLECT ON DELIVERY: $methodLabel (bring card machine)"
        } else {
            "COBRAR NA ENTREGA: $methodLabel (levar maquininha)"
        }
        "dinheiro" -> {
            val troco = rota.trocoLevar
            val trocoPara = rota.trocoPara
            if (troco != null && troco > 0.0) {
                if (trocoPara != null && trocoPara > 0.0) {
                    if (isEnglish) "COLLECT CASH — Change for ${formatCurrency(trocoPara)} (bring ${formatCurrency(troco)})"
                    else "COBRAR EM DINHEIRO — Troco para ${formatCurrency(trocoPara)} (levar ${formatCurrency(troco)})"
                } else {
                    if (isEnglish) "COLLECT CASH — Bring change: ${formatCurrency(troco)}"
                    else "COBRAR EM DINHEIRO — Levar troco: ${formatCurrency(troco)}"
                }
            } else {
                if (isEnglish) "COLLECT ON DELIVERY: Cash" else "COBRAR NA ENTREGA: Dinheiro"
            }
        }
        "pix" -> if (isEnglish) "COLLECT ON DELIVERY: PIX" else "COBRAR NA ENTREGA: PIX"
        else -> if (isEnglish) "COLLECT ON DELIVERY: $methodLabel" else "COBRAR NA ENTREGA: $methodLabel"
    }
}

private fun openMaps(context: Context, address: String, onError: (String) -> Unit) {
    if (address.isBlank()) {
        onError(AppLocaleManager.t("Endereço não informado.", "No address provided."))
        return
    }
    val encoded = runCatching { URLEncoder.encode(address, "UTF-8") }.getOrDefault(address)
    val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded"))
    val startedGeo = runCatching { context.startActivity(geoIntent) }.isSuccess
    if (!startedGeo) {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded"))
        if (runCatching { context.startActivity(webIntent) }.isFailure) {
            onError(
                AppLocaleManager.t(
                    "Nenhum aplicativo de mapas encontrado neste dispositivo.",
                    "No maps app found on this device."
                )
            )
        }
    }
}

private fun openWhatsApp(
    context: Context,
    phone: String?,
    customerName: String,
    orderNumber: Int,
    onError: (String) -> Unit
) {
    val digits = phone?.filter { it.isDigit() }.orEmpty()
    if (digits.length < 8) {
        onError(
            AppLocaleManager.t(
                "Telefone do cliente inválido para WhatsApp.",
                "Invalid customer phone number for WhatsApp."
            )
        )
        return
    }
    val isEnglish = AppLocaleManager.current.isEnglish
    val fullPhone = if (digits.length <= 11 && !digits.startsWith("55") && !digits.startsWith("44")) {
        if (isEnglish) "44${digits.trimStart('0')}" else "55$digits"
    } else {
        digits
    }
    val text = if (isEnglish) {
        "Hello $customerName, I'm your courier! I've arrived outside with your order #$orderNumber."
    } else {
        "Olá $customerName, sou o entregador! Cheguei na porta com seu pedido #$orderNumber."
    }
    val encoded = runCatching { URLEncoder.encode(text, "UTF-8") }.getOrDefault(text)
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$fullPhone?text=$encoded"))
    if (runCatching { context.startActivity(intent) }.isFailure) {
        onError(
            AppLocaleManager.t(
                "WhatsApp não disponível neste dispositivo.",
                "WhatsApp is not available on this device."
            )
        )
    }
}

private fun openDialer(context: Context, phone: String?, onError: (String) -> Unit) {
    val digits = phone?.filter { it.isDigit() || it == '+' }.orEmpty()
    if (digits.length < 8) {
        onError(
            AppLocaleManager.t(
                "Telefone do cliente não informado.",
                "Customer phone number not provided."
            )
        )
        return
    }
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))
    if (runCatching { context.startActivity(intent) }.isFailure) {
        onError(
            AppLocaleManager.t(
                "Discador não disponível neste dispositivo.",
                "Dialler is not available on this device."
            )
        )
    }
}

