package com.menupro.mesadigital.ui.admin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.AnalyzeInvoiceBody
import com.menupro.mesadigital.network.AnalyzeInvoiceResponseApi
import com.menupro.mesadigital.network.AnalyzeShelfBody
import com.menupro.mesadigital.network.AnalyzeShelfPhotoBody
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.CreateDeliveryBody
import com.menupro.mesadigital.network.DeliveryApi
import com.menupro.mesadigital.network.ExpiryBatchApi
import com.menupro.mesadigital.network.PatchSessionItemBody
import com.menupro.mesadigital.network.PatchStockSessionBody
import com.menupro.mesadigital.network.PurchaseOrderApi
import com.menupro.mesadigital.network.StockAuditEntryApi
import com.menupro.mesadigital.network.StockDashboardApi
import com.menupro.mesadigital.network.StockProductApi
import com.menupro.mesadigital.network.StockSessionDetailApi
import com.menupro.mesadigital.network.StockSupplierApi
import com.menupro.mesadigital.network.StockTeamMemberApi
import com.menupro.mesadigital.network.StockZoneApi
import com.menupro.mesadigital.network.UpsertStockProductBody
import com.menupro.mesadigital.network.UpsertStockSupplierBody
import com.menupro.mesadigital.network.UpsertStockZoneBody
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

data class StockItemEditDraft(
    val closed: Double = 0.0,
    val open: Double = 0.0,
    val hidden: Double = 0.0,
    val confirmed: Boolean = false
)

data class StockSelectedPhoto(
    val id: String = UUID.randomUUID().toString(),
    val base64: String,
    val mimeType: String = "image/jpeg"
)

data class StockManagementUiState(
    val isLoading: Boolean = false,
    val isBusy: Boolean = false,
    val selectedTab: Int = 0, // 0=Overview, 1=Zones, 2=Expiry, 3=Deliveries, 4=POs, 5=Setup
    val setupSubTab: Int = 0, // 0=Zones, 1=Suppliers, 2=Products, 3=Team
    val dashboard: StockDashboardApi? = null,
    val zones: List<StockZoneApi> = emptyList(),
    val suppliers: List<StockSupplierApi> = emptyList(),
    val products: List<StockProductApi> = emptyList(),
    val team: List<StockTeamMemberApi> = emptyList(),
    val purchaseOrders: List<PurchaseOrderApi> = emptyList(),
    val deliveries: List<DeliveryApi> = emptyList(),
    val expiryBatches: List<ExpiryBatchApi> = emptyList(),
    val auditEntries: List<StockAuditEntryApi> = emptyList(),
    // Zone counting flow
    val activeZone: StockZoneApi? = null,
    val sessionDetail: StockSessionDetailApi? = null,
    val edits: Map<String, StockItemEditDraft> = emptyMap(),
    val selectedPhotos: List<StockSelectedPhoto> = emptyList(),
    // Pre-selected PO & Invoice AI for delivery receiving
    val prefillDeliveryPo: PurchaseOrderApi? = null,
    val invoicePhotos: List<StockSelectedPhoto> = emptyList(),
    val isAnalyzingInvoice: Boolean = false,
    val invoiceAnalysis: AnalyzeInvoiceResponseApi? = null,
    val successMessage: String? = null,
    val error: String? = null,
    val dialogError: String? = null
)

@HiltViewModel
class StockManagementViewModel @Inject constructor(
    private val apiClient: ApiClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(StockManagementUiState())
    val uiState: StateFlow<StockManagementUiState> = _uiState.asStateFlow()

    init {
        loadAll()
    }

    fun selectTab(index: Int) {
        _uiState.value = _uiState.value.copy(selectedTab = index, activeZone = if (index != 1) null else _uiState.value.activeZone)
    }

    fun selectSetupSubTab(index: Int) {
        _uiState.value = _uiState.value.copy(setupSubTab = index)
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(error = null, successMessage = null)
    }

    fun openDeliveryWithPo(po: PurchaseOrderApi?) {
        _uiState.value = _uiState.value.copy(prefillDeliveryPo = po, selectedTab = 3)
    }

    fun clearPrefillDeliveryPo() {
        _uiState.value = _uiState.value.copy(prefillDeliveryPo = null)
    }

    fun loadAll() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                coroutineScope {
                    val locale = AppLocaleManager.current
                    val isMgr = locale.userPerfil in listOf("admin", "gerente")
                    val allowPurchase = locale.isUserModuleEnabled("compras")
                    val allowStock = isMgr || locale.isUserModuleEnabled("estoque")

                    val dashDef = async { apiClient.getStockDashboard() }
                    val zonesDef = async { if (allowStock) apiClient.getStockZones() else null }
                    val supDef = async { apiClient.getStockSuppliers() }
                    val prodDef = async { apiClient.getStockProducts() }
                    val teamDef = async { if (isMgr) apiClient.getStockTeam() else null }
                    val poDef = async { if (allowPurchase) apiClient.getPurchaseOrders() else null }
                    val delivDef = async { if (allowStock) apiClient.getStockDeliveries() else null }
                    val expDef = async { if (allowStock) apiClient.getStockExpiryBatches() else null }
                    val auditDef = async { apiClient.getStockAudit() }

                    val dash = dashDef.await()
                    val zones = zonesDef.await()
                    val sups = supDef.await()
                    val prods = prodDef.await()
                    val team = teamDef.await()
                    val pos = poDef.await()
                    val delivs = delivDef.await()
                    val exps = expDef.await()
                    val audit = auditDef.await()

                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        dashboard = dash.data ?: _uiState.value.dashboard,
                        zones = zones?.data ?: if (allowStock) _uiState.value.zones else emptyList(),
                        suppliers = sups.data ?: _uiState.value.suppliers,
                        products = prods.data ?: _uiState.value.products,
                        team = team?.data ?: if (isMgr) _uiState.value.team else emptyList(),
                        purchaseOrders = pos?.data ?: if (allowPurchase) _uiState.value.purchaseOrders else emptyList(),
                        deliveries = delivs?.data ?: if (allowStock) _uiState.value.deliveries else emptyList(),
                        expiryBatches = exps?.data ?: if (allowStock) _uiState.value.expiryBatches else emptyList(),
                        auditEntries = audit.data ?: _uiState.value.auditEntries,
                        error = if (!dash.success) dash.error ?: dash.message else null
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: AppLocaleManager.t("Erro ao carregar estoque", "Failed to load stock")
                )
            }
        }
    }

    fun seedStarterZones() {
        runAction {
            val resp = apiClient.seedStarterStockZones()
            if (resp.success) {
                loadAll()
                _uiState.value = _uiState.value.copy(
                    successMessage = AppLocaleManager.t("Zonas padrão criadas!", "Starter zones created!")
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    // ==================== ZONE COUNTING & AI VISION ====================

    fun openZone(zone: StockZoneApi) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                selectedTab = 1,
                activeZone = zone,
                selectedPhotos = emptyList(),
                isBusy = true,
                error = null
            )
            val resp = apiClient.getStockCurrentSession(zone.id)
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    sessionDetail = resp.data,
                    edits = buildEditsMap(resp.data)
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    sessionDetail = null,
                    error = resp.error ?: resp.message
                )
            }
        }
    }

    fun closeZone() {
        _uiState.value = _uiState.value.copy(
            activeZone = null,
            sessionDetail = null,
            edits = emptyMap(),
            selectedPhotos = emptyList()
        )
        loadAll()
    }

    fun startManualSession() {
        val zone = _uiState.value.activeZone ?: return
        runAction {
            val resp = apiClient.startManualStockSession(zone.id)
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    sessionDetail = resp.data,
                    edits = buildEditsMap(resp.data)
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    fun addPhotoUris(context: Context, uris: List<Uri>) {
        appendCompressedPhotos(
            context = context,
            uris = uris,
            current = { _uiState.value.selectedPhotos },
            onUpdate = { _uiState.value = _uiState.value.copy(selectedPhotos = it) }
        )
    }

    fun removePhoto(id: String) {
        _uiState.value = _uiState.value.copy(
            selectedPhotos = _uiState.value.selectedPhotos.filterNot { it.id == id }
        )
    }

    fun addInvoicePhotoUris(context: Context, uris: List<Uri>) {
        appendCompressedPhotos(
            context = context,
            uris = uris,
            current = { _uiState.value.invoicePhotos },
            onUpdate = { _uiState.value = _uiState.value.copy(invoicePhotos = it, dialogError = null) }
        )
    }

    fun removeInvoicePhoto(id: String) {
        _uiState.value = _uiState.value.copy(
            invoicePhotos = _uiState.value.invoicePhotos.filterNot { it.id == id }
        )
    }

    fun clearInvoiceStaging() {
        _uiState.value = _uiState.value.copy(
            invoicePhotos = emptyList(),
            invoiceAnalysis = null,
            isAnalyzingInvoice = false,
            dialogError = null
        )
    }

    fun setDialogErrorMessage(msg: String) {
        _uiState.value = _uiState.value.copy(dialogError = msg)
    }

    fun analyzeInvoiceWithAi() {
        val photos = _uiState.value.invoicePhotos
        if (photos.isEmpty() || _uiState.value.isAnalyzingInvoice) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isAnalyzingInvoice = true, dialogError = null)
            try {
                val resp = apiClient.analyzeInvoicePhotos(
                    AnalyzeInvoiceBody(photos = photos.map { AnalyzeShelfPhotoBody(it.mimeType, it.base64) })
                )
                if (resp.success && resp.data != null) {
                    _uiState.value = _uiState.value.copy(
                        invoiceAnalysis = resp.data,
                        dialogError = null
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        dialogError = resp.error ?: resp.message ?: AppLocaleManager.t(
                            "Falha ao ler nota fiscal com IA",
                            "Failed to analyze invoice with AI"
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    dialogError = e.message ?: AppLocaleManager.t("Erro ao analisar nota", "Invoice AI error")
                )
            } finally {
                _uiState.value = _uiState.value.copy(isAnalyzingInvoice = false)
            }
        }
    }

    fun quickCreateProductForInvoice(body: UpsertStockProductBody, onCreated: (StockProductApi) -> Unit) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, dialogError = null)
            try {
                val createResp = apiClient.createStockProduct(body)
                if (!createResp.success) {
                    _uiState.value = _uiState.value.copy(
                        dialogError = createResp.error ?: createResp.message ?: AppLocaleManager.t("Erro ao cadastrar produto", "Failed to create product")
                    )
                    return@launch
                }
                val newId = createResp.data?.get("id")
                val prodResp = apiClient.getStockProducts()
                val updatedProducts = prodResp.data ?: _uiState.value.products
                _uiState.value = _uiState.value.copy(products = updatedProducts, dialogError = null)
                val created = updatedProducts.firstOrNull { p ->
                    (newId != null && p.id == newId) || p.codigoTag.equals(body.codigoTag, ignoreCase = true)
                }
                if (created != null) {
                    onCreated(created)
                } else {
                    _uiState.value = _uiState.value.copy(
                        dialogError = AppLocaleManager.t("Produto criado, mas não foi possível recarregar a lista.", "Product created, but could not refresh list.")
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(dialogError = e.message ?: "Error")
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false)
            }
        }
    }

    private fun appendCompressedPhotos(
        context: Context,
        uris: List<Uri>,
        current: () -> List<StockSelectedPhoto>,
        onUpdate: (List<StockSelectedPhoto>) -> Unit
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val list = current().toMutableList()
            val remainingSlots = (4 - list.size).coerceAtLeast(0)
            if (remainingSlots == 0) return@launch

            val encoded = withContext(Dispatchers.IO) {
                uris.take(remainingSlots).mapNotNull { uri ->
                    compressUriToBase64(context, uri)
                }
            }
            list.addAll(encoded)
            onUpdate(list)
        }
    }

    fun analyzePhotosWithAi() {
        val zone = _uiState.value.activeZone ?: return
        val photos = _uiState.value.selectedPhotos
        if (photos.isEmpty()) return
        runAction {
            val resp = apiClient.analyzeShelfPhotos(
                AnalyzeShelfBody(
                    zoneId = zone.id,
                    sessionId = _uiState.value.sessionDetail?.sessionId,
                    photos = photos.map { AnalyzeShelfPhotoBody(it.mimeType, it.base64) }
                )
            )
            if (resp.success && resp.data != null) {
                _uiState.value = _uiState.value.copy(
                    sessionDetail = resp.data,
                    edits = buildEditsMap(resp.data),
                    selectedPhotos = emptyList(),
                    successMessage = AppLocaleManager.t("Análise de IA concluída!", "AI shelf analysis complete!")
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    fun updateItemEdit(itemId: String, updater: (StockItemEditDraft) -> StockItemEditDraft) {
        val cur = _uiState.value.edits.toMutableMap()
        val prev = cur[itemId] ?: StockItemEditDraft()
        cur[itemId] = updater(prev)
        _uiState.value = _uiState.value.copy(edits = cur)
    }

    fun saveSession(complete: Boolean) {
        val sessionId = _uiState.value.sessionDetail?.sessionId ?: return
        runAction {
            val patchItems = _uiState.value.edits.entries.map { (id, e) ->
                PatchSessionItemBody(
                    itemId = id,
                    finalFechadas = e.closed.coerceAtLeast(0.0),
                    finalFracaoAberta = e.open.coerceIn(0.0, 1.0),
                    ocultasFundo = e.hidden.coerceAtLeast(0.0),
                    revisado = complete || e.confirmed
                )
            }
            val resp = apiClient.patchStockSession(
                sessionId,
                PatchStockSessionBody(complete = complete, items = patchItems)
            )
            if (resp.success) {
                val msg = if (complete) {
                    AppLocaleManager.t("Contagem finalizada e estoque atualizado!", "Stocktake completed & stock updated!")
                } else {
                    AppLocaleManager.t("Rascunho salvo!", "Draft saved!")
                }
                if (complete) {
                    _uiState.value = _uiState.value.copy(
                        activeZone = null,
                        sessionDetail = null,
                        edits = emptyMap(),
                        successMessage = msg
                    )
                    loadAll()
                } else {
                    _uiState.value = _uiState.value.copy(successMessage = msg)
                }
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    // ==================== PURCHASE ORDERS ====================

    fun generatePos(source: String = "today_sessions") {
        runAction {
            val resp = apiClient.generatePurchaseOrders(source)
            if (resp.success && resp.data != null) {
                val created = resp.data.createdIds.size
                val msg = resp.data.message ?: AppLocaleManager.t(
                    "$created pedido(s) de compra gerado(s)!",
                    "$created draft Purchase Order(s) created!"
                )
                loadAll()
                _uiState.value = _uiState.value.copy(
                    selectedTab = if (created > 0) 4 else _uiState.value.selectedTab,
                    successMessage = msg
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    fun updatePoStatus(poId: String, status: String) {
        runAction {
            val resp = apiClient.updatePurchaseOrderStatus(poId, status)
            if (resp.success) {
                loadAll()
                _uiState.value = _uiState.value.copy(
                    successMessage = AppLocaleManager.t("Status do pedido atualizado!", "PO status updated!")
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    fun deletePo(poId: String) {
        runAction {
            val resp = apiClient.deletePurchaseOrder(poId)
            if (resp.success) {
                loadAll()
                _uiState.value = _uiState.value.copy(
                    successMessage = AppLocaleManager.t("Rascunho excluído!", "Draft PO deleted!")
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    // ==================== DELIVERIES & EXPIRY ====================

    fun submitDelivery(body: CreateDeliveryBody, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, dialogError = null)
            try {
                val resp = apiClient.createStockDelivery(body)
                if (resp.success) {
                    loadAll()
                    _uiState.value = _uiState.value.copy(
                        prefillDeliveryPo = null,
                        dialogError = null,
                        successMessage = AppLocaleManager.t(
                            "Entrega registrada e estoque atualizado!",
                            "Delivery recorded & stock updated!"
                        )
                    )
                    onSuccess()
                } else {
                    _uiState.value = _uiState.value.copy(
                        dialogError = resp.error ?: resp.message ?: AppLocaleManager.t("Erro ao registrar entrega", "Failed to save delivery")
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(dialogError = e.message ?: "Error")
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false)
            }
        }
    }

    fun markExpiryBatch(itemId: String, status: String) {
        runAction {
            val resp = apiClient.updateStockBatchStatus(itemId, status)
            if (resp.success) {
                loadAll()
                _uiState.value = _uiState.value.copy(
                    successMessage = AppLocaleManager.t("Lote atualizado!", "Batch updated!")
                )
            } else {
                _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
            }
        }
    }

    // ==================== SETUP CRUD & TEAM ====================

    fun saveZone(editId: String?, body: UpsertStockZoneBody, onSuccess: () -> Unit = {}) {
        runDialogMutation(
            okMsg = AppLocaleManager.t("Zona salva!", "Zone saved!"),
            onSuccess = onSuccess
        ) {
            if (editId == null) apiClient.createStockZone(body) else apiClient.updateStockZone(editId, body)
        }
    }

    fun deleteZone(id: String) {
        runAction {
            val resp = apiClient.deleteStockZone(id)
            if (resp.success) loadAll()
            else _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
        }
    }

    fun saveSupplier(editId: String?, body: UpsertStockSupplierBody, onSuccess: () -> Unit = {}) {
        runDialogMutation(
            okMsg = AppLocaleManager.t("Fornecedor salvo!", "Supplier saved!"),
            onSuccess = onSuccess
        ) {
            if (editId == null) apiClient.createStockSupplier(body) else apiClient.updateStockSupplier(editId, body)
        }
    }

    fun deleteSupplier(id: String) {
        runAction {
            val resp = apiClient.deleteStockSupplier(id)
            if (resp.success) loadAll()
            else _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
        }
    }

    fun saveProduct(editId: String?, body: UpsertStockProductBody, onSuccess: () -> Unit = {}) {
        runDialogMutation(
            okMsg = AppLocaleManager.t("Produto salvo!", "Product saved!"),
            onSuccess = onSuccess
        ) {
            if (editId == null) apiClient.createStockProduct(body) else apiClient.updateStockProduct(editId, body)
        }
    }

    fun clearDialogError() {
        _uiState.value = _uiState.value.copy(dialogError = null)
    }

    private fun runDialogMutation(
        okMsg: String,
        onSuccess: () -> Unit,
        call: suspend () -> com.menupro.mesadigital.network.ApiResponse<*>
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, dialogError = null)
            try {
                val resp = call()
                if (resp.success) {
                    loadAll()
                    _uiState.value = _uiState.value.copy(dialogError = null, successMessage = okMsg)
                    onSuccess()
                } else {
                    _uiState.value = _uiState.value.copy(
                        dialogError = resp.error ?: resp.message ?: AppLocaleManager.t("Erro ao salvar", "Failed to save")
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(dialogError = e.message ?: "Error")
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false)
            }
        }
    }

    fun deleteProduct(id: String) {
        runAction {
            val resp = apiClient.deleteStockProduct(id)
            if (resp.success) loadAll()
            else _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
        }
    }

    fun toggleTeamAccess(userId: String, enabled: Boolean, zonas: List<String>? = null) {
        runAction {
            val resp = apiClient.toggleStockTeamAccess(userId, enabled, zonas)
            if (resp.success) loadAll()
            else _uiState.value = _uiState.value.copy(error = resp.error ?: resp.message)
        }
    }

    // ==================== HELPERS ====================

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, error = null)
            try {
                block()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message ?: "Error")
            } finally {
                _uiState.value = _uiState.value.copy(isBusy = false)
            }
        }
    }

    private fun buildEditsMap(detail: StockSessionDetailApi): Map<String, StockItemEditDraft> =
        detail.items.associate { it ->
            it.itemId to StockItemEditDraft(
                closed = it.finalFechadas,
                open = it.finalFracaoAberta,
                hidden = it.ocultasFundo,
                confirmed = it.revisado || it.status == "confirmed"
            )
        }

    private fun compressUriToBase64(context: Context, uri: Uri): StockSelectedPhoto? {
        return try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
            val maxDim = 1280
            val scale = minOf(1.0, maxDim.toDouble() / max(bitmap.width, bitmap.height))
            val target = if (scale < 1.0) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    max(1, (bitmap.width * scale).roundToInt()),
                    max(1, (bitmap.height * scale).roundToInt()),
                    true
                )
            } else bitmap

            val out = ByteArrayOutputStream()
            target.compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (target !== bitmap) bitmap.recycle()
            target.recycle()
            StockSelectedPhoto(base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        } catch (_: Exception) {
            null
        }
    }
}

