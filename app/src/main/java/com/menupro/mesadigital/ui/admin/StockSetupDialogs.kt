package com.menupro.mesadigital.ui.admin

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.menupro.mesadigital.network.AnalyzeInvoiceResponseApi
import com.menupro.mesadigital.network.CreateDeliveryBody
import com.menupro.mesadigital.network.PurchaseOrderApi
import com.menupro.mesadigital.network.ReceiveDeliveryItemBody
import com.menupro.mesadigital.network.StockProductApi
import com.menupro.mesadigital.network.StockSupplierApi
import com.menupro.mesadigital.network.StockZoneApi
import com.menupro.mesadigital.network.UpsertStockProductBody
import com.menupro.mesadigital.network.UpsertStockSupplierBody
import com.menupro.mesadigital.network.UpsertStockZoneBody
import com.menupro.mesadigital.ui.components.rememberCameraCaptureLauncher
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import java.util.UUID

private val STOCK_CATEGORIES = listOf(
    "coffee", "dairy", "syrups", "packaging", "kitchen", "bakery", "drinks", "cleaning", "other"
)

private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

private fun parseFlexibleDouble(raw: String): Double? {
    val clean = raw.trim().replace(",", ".")
    if (clean.isEmpty()) return null
    return clean.toDoubleOrNull()
}

@Composable
private fun DialogErrorBanner(error: String?) {
    if (error.isNullOrBlank()) return
    Surface(
        color = Color(0xFFEF4444).copy(alpha = 0.16f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "⚠️ $error",
            color = Color(0xFFFCA5A5),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(10.dp)
        )
    }
}

@Composable
fun StockZoneDialog(
    initial: StockZoneApi?,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (UpsertStockZoneBody) -> Unit
) {
    var name by remember { mutableStateOf(initial?.nome ?: "") }
    var desc by remember { mutableStateOf(initial?.descricao ?: "") }
    var order by remember { mutableStateOf((initial?.ordem ?: 10).toString()) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = Color(0xFF1F242D),
        title = {
            Text(
                if (initial == null) t("Nova Zona", "New Zone") else t("Editar Zona", "Edit Zone"),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DialogErrorBanner(localError ?: serverError)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; localError = null; onClearError() },
                    label = { Text(t("Nome da Zona *", "Zone Name *")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(t("Descrição", "Description")) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = order,
                    onValueChange = { order = it; localError = null },
                    label = { Text(t("Ordem", "Sort Order")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val emptyErr = t("Informe o nome da zona.", "Zone name is required.")
            val ordErr = t("Ordem inválida (use número inteiro).", "Sort order must be a whole number.")
            Button(
                enabled = !isSaving,
                onClick = {
                    if (name.isBlank()) {
                        localError = emptyErr
                        return@Button
                    }
                    val parsedOrd = if (order.isBlank()) 10 else order.trim().toIntOrNull()
                    if (parsedOrd == null) {
                        localError = ordErr
                        return@Button
                    }
                    onSave(
                        UpsertStockZoneBody(
                            nome = name.trim(),
                            descricao = desc.trim().ifBlank { null },
                            ordem = parsedOrd
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Salvar", "Save"), color = Color.White) }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

@Composable
fun StockSupplierDialog(
    initial: StockSupplierApi?,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (UpsertStockSupplierBody) -> Unit
) {
    var name by remember { mutableStateOf(initial?.nome ?: "") }
    var email by remember { mutableStateOf(initial?.email ?: "") }
    var phone by remember { mutableStateOf(initial?.telefone ?: "") }
    var leadDays by remember { mutableStateOf((initial?.prazoDias ?: 1).toString()) }
    var notes by remember { mutableStateOf(initial?.observacoes ?: "") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = Color(0xFF1F242D),
        title = {
            Text(
                if (initial == null) t("Novo Fornecedor", "New Supplier") else t("Editar Fornecedor", "Edit Supplier"),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DialogErrorBanner(localError ?: serverError)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; localError = null; onClearError() },
                    label = { Text(t("Nome do Fornecedor *", "Supplier Name *")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it; localError = null; onClearError() },
                    label = { Text(t("E-mail de pedidos", "Order Email")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(t("Telefone", "Phone")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = leadDays,
                    onValueChange = { leadDays = it; localError = null },
                    label = { Text(t("Prazo de entrega (dias)", "Lead Time (days)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(t("Observações", "Notes")) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val emptyErr = t("Informe o nome do fornecedor.", "Supplier name is required.")
            val leadErr = t("Prazo de entrega inválido.", "Lead time must be a valid number.")
            Button(
                enabled = !isSaving,
                onClick = {
                    if (name.isBlank()) {
                        localError = emptyErr
                        return@Button
                    }
                    val parsedLead = if (leadDays.isBlank()) 1 else leadDays.trim().toIntOrNull()
                    if (parsedLead == null || parsedLead < 0) {
                        localError = leadErr
                        return@Button
                    }
                    onSave(
                        UpsertStockSupplierBody(
                            nome = name.trim(),
                            email = email.trim().ifBlank { null },
                            telefone = phone.trim().ifBlank { null },
                            prazoDias = parsedLead,
                            observacoes = notes.trim().ifBlank { null }
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Salvar", "Save"), color = Color.White) }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockProductDialog(
    initial: StockProductApi?,
    zones: List<StockZoneApi>,
    suppliers: List<StockSupplierApi>,
    defaultZoneId: String? = null,
    prefillTag: String? = null,
    prefillName: String? = null,
    prefillOrderUnit: String? = null,
    prefillUnitCost: Double? = null,
    prefillSupplierId: String? = null,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (UpsertStockProductBody) -> Unit
) {
    var codeTag by remember { mutableStateOf(initial?.codigoTag ?: prefillTag ?: "") }
    var name by remember { mutableStateOf(initial?.nome ?: prefillName ?: "") }
    var brand by remember { mutableStateOf(initial?.marca ?: "") }
    var category by remember { mutableStateOf(initial?.categoria ?: "other") }
    var selectedZoneId by remember { mutableStateOf(initial?.zonaId ?: defaultZoneId ?: zones.firstOrNull()?.id.orEmpty()) }
    var selectedSupplierId by remember { mutableStateOf(initial?.fornecedorId ?: prefillSupplierId ?: "") }
    var countUnit by remember { mutableStateOf(initial?.unidadeContagem ?: "unit") }
    var orderUnit by remember { mutableStateOf(initial?.unidadePedido ?: prefillOrderUnit ?: "case") }
    var convFactor by remember { mutableStateOf((initial?.fatorConversao ?: 1.0).toString()) }
    var unitCost by remember { mutableStateOf((initial?.custoUnitario ?: prefillUnitCost ?: 0.0).toString()) }
    var minStock by remember { mutableStateOf((initial?.estoqueMinimo ?: 0.0).toString()) }
    var targetStock by remember { mutableStateOf((initial?.estoqueAlvo ?: 0.0).toString()) }
    var safetyMargin by remember { mutableStateOf((initial?.margemSeguranca ?: 0.0).toString()) }
    var currentStock by remember { mutableStateOf((initial?.estoqueAtual ?: 0.0).toString()) }
    var shelfDepth by remember { mutableStateOf((initial?.profundidadePrateleira ?: 1).toString()) }
    var visualHints by remember { mutableStateOf(initial?.dicasVisuais ?: "") }
    var handwritten by remember { mutableStateOf(initial?.etiquetaManuscrita ?: false) }
    var allowOpen by remember { mutableStateOf(initial?.permiteFracaoAberta ?: true) }
    var roundUp by remember { mutableStateOf(initial?.arredondarPedido ?: true) }

    var localError by remember { mutableStateOf<String?>(null) }
    var zoneExp by remember { mutableStateOf(false) }
    var supExp by remember { mutableStateOf(false) }
    var catExp by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = Color(0xFF1F242D),
        title = {
            Text(
                if (initial == null) t("Novo Produto de Estoque", "New Stock Product") else t("Editar Produto", "Edit Stock Product"),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DialogErrorBanner(localError ?: serverError)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = codeTag,
                        onValueChange = { codeTag = it.uppercase().take(12); localError = null; onClearError() },
                        label = { Text(t("Código *", "Code *")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    ExposedDropdownMenuBox(expanded = catExp, onExpandedChange = { catExp = !catExp }, modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = category,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(t("Categoria", "Category")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(catExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(expanded = catExp, onDismissRequest = { catExp = false }) {
                            STOCK_CATEGORIES.forEach { c ->
                                DropdownMenuItem(text = { Text(c) }, onClick = { category = c; catExp = false })
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(t("Nome *", "Name *")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(expanded = zoneExp, onExpandedChange = { zoneExp = !zoneExp }, modifier = Modifier.weight(1f)) {
                        val zLabel = zones.firstOrNull { it.id == selectedZoneId }?.nome ?: ""
                        OutlinedTextField(
                            value = zLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(t("Zona *", "Zone *")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(zoneExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(expanded = zoneExp, onDismissRequest = { zoneExp = false }) {
                            zones.forEach { z ->
                                DropdownMenuItem(text = { Text(z.nome) }, onClick = { selectedZoneId = z.id; zoneExp = false })
                            }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = supExp, onExpandedChange = { supExp = !supExp }, modifier = Modifier.weight(1f)) {
                        val sLabel = suppliers.firstOrNull { it.id == selectedSupplierId }?.nome ?: "—"
                        OutlinedTextField(
                            value = sLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(t("Fornecedor", "Supplier")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(supExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(expanded = supExp, onDismissRequest = { supExp = false }) {
                            DropdownMenuItem(text = { Text("—") }, onClick = { selectedSupplierId = ""; supExp = false })
                            suppliers.forEach { s ->
                                DropdownMenuItem(text = { Text(s.nome) }, onClick = { selectedSupplierId = s.id; supExp = false })
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text(t("Marca", "Brand")) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = unitCost,
                        onValueChange = { unitCost = it },
                        label = { Text(t("Custo p/ Unid. Compra", "Cost / Order Unit")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = countUnit, onValueChange = { countUnit = it }, label = { Text(t("Unid. Contagem", "Count Unit")) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = orderUnit, onValueChange = { orderUnit = it }, label = { Text(t("Unid. Compra", "Order Unit")) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = convFactor,
                        onValueChange = { convFactor = it },
                        label = { Text(t("Fator Conversão", "Units / Order")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = shelfDepth,
                        onValueChange = { shelfDepth = it },
                        label = { Text(t("Profundidade", "Shelf Depth")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = minStock, onValueChange = { minStock = it }, label = { Text(t("Estoque Mín.", "Min Stock")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = targetStock, onValueChange = { targetStock = it }, label = { Text(t("Estoque Alvo", "Target Stock")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = safetyMargin, onValueChange = { safetyMargin = it }, label = { Text(t("Margem Seg.", "Safety Margin")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = currentStock, onValueChange = { currentStock = it }, label = { Text(t("Saldo Atual", "Current Stock")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = visualHints,
                    onValueChange = { visualHints = it },
                    label = { Text(t("Dicas visuais para IA", "Visual Hints for AI")) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Código escrito à mão na caixa", "Handwritten code on box"), color = Color.White, fontSize = 13.sp)
                    Switch(checked = handwritten, onCheckedChange = { handwritten = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Permite fração aberta (0.5)", "Allow open fraction"), color = Color.White, fontSize = 13.sp)
                    Switch(checked = allowOpen, onCheckedChange = { allowOpen = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Arredondar pedido para cima", "Round order up"), color = Color.White, fontSize = 13.sp)
                    Switch(checked = roundUp, onCheckedChange = { roundUp = it })
                }
            }
        },
        confirmButton = {
            val codeReqErr = t("Informe o código (Tag) do produto.", "Product code (Tag) is required.")
            val nameReqErr = t("Informe o nome do produto.", "Product name is required.")
            val zoneReqErr = t("Selecione uma zona para o produto.", "Select a zone for this product.")
            val convErr = t("Fator de conversão deve ser maior que zero (ex.: 1 ou 6).", "Conversion factor must be greater than 0.")
            val numErr = t("Confira os campos numéricos (custo, estoque mín/alvo/atual, profundidade).", "Check numeric fields (cost, min/target/current stock, shelf depth).")

            Button(
                enabled = !isSaving,
                onClick = {
                    if (codeTag.isBlank()) {
                        localError = codeReqErr
                        return@Button
                    }
                    if (name.isBlank()) {
                        localError = nameReqErr
                        return@Button
                    }
                    if (selectedZoneId.isBlank()) {
                        localError = zoneReqErr
                        return@Button
                    }
                    val parsedConv = parseFlexibleDouble(convFactor)
                    if (parsedConv == null || parsedConv <= 0.0) {
                        localError = convErr
                        return@Button
                    }
                    val parsedCost = if (unitCost.isBlank()) 0.0 else parseFlexibleDouble(unitCost)
                    val parsedMin = if (minStock.isBlank()) 0.0 else parseFlexibleDouble(minStock)
                    val parsedTarget = if (targetStock.isBlank()) 0.0 else parseFlexibleDouble(targetStock)
                    val parsedMargin = if (safetyMargin.isBlank()) 0.0 else parseFlexibleDouble(safetyMargin)
                    val parsedCurrent = if (currentStock.isBlank()) 0.0 else parseFlexibleDouble(currentStock)
                    val parsedDepth = if (shelfDepth.isBlank()) 1 else shelfDepth.trim().toIntOrNull()
                    if (parsedCost == null || parsedCost < 0.0 ||
                        parsedMin == null || parsedMin < 0.0 ||
                        parsedTarget == null || parsedTarget < 0.0 ||
                        parsedMargin == null || parsedMargin < 0.0 ||
                        parsedCurrent == null || parsedCurrent < 0.0 ||
                        parsedDepth == null || parsedDepth !in 1..20
                    ) {
                        localError = numErr
                        return@Button
                    }
                    localError = null
                    onClearError()
                    onSave(
                        UpsertStockProductBody(
                            zonaId = selectedZoneId,
                            fornecedorId = selectedSupplierId.ifBlank { null },
                            codigoTag = codeTag.trim().uppercase(),
                            etiquetaManuscrita = handwritten,
                            nome = name.trim(),
                            marca = brand.trim().ifBlank { null },
                            categoria = category,
                            dicasVisuais = visualHints.trim().ifBlank { null },
                            unidadeContagem = countUnit.trim().ifBlank { "unit" },
                            unidadePedido = orderUnit.trim().ifBlank { "case" },
                            fatorConversao = parsedConv,
                            profundidadePrateleira = parsedDepth,
                            permiteFracaoAberta = allowOpen,
                            estoqueMinimo = parsedMin,
                            estoqueAlvo = parsedTarget,
                            margemSeguranca = parsedMargin,
                            arredondarPedido = roundUp,
                            custoUnitario = parsedCost,
                            estoqueAtual = parsedCurrent
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Salvar", "Save"), color = Color.White) }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

private data class DeliveryDraftLine(
    val uid: String = UUID.randomUUID().toString(),
    val produtoId: String,
    val quantidade: String = "1",
    val modoUnidade: String = "order",
    val dataValidade: String = "",
    val lote: String = "",
    val condicao: String = "ok",
    val custoAtual: Double? = null,
    val precoNota: String = "",
    val atualizarCusto: Boolean = false
)

private data class UnmatchedInvoiceDraft(
    val uid: String = UUID.randomUUID().toString(),
    val rawDescription: String,
    val quantidade: Double,
    val unitLabel: String,
    val dataValidade: String = "",
    val lote: String = "",
    val precoNota: Double? = null
)

private fun suggestTagFromDescription(description: String): String {
    val letters = description.uppercase().filter { it in 'A'..'Z' }.take(3).padEnd(2, 'X')
    val suffix = (10..99).random()
    return "$letters$suffix"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockDeliveryDialog(
    suppliers: List<StockSupplierApi>,
    products: List<StockProductApi>,
    zones: List<StockZoneApi> = emptyList(),
    openPos: List<PurchaseOrderApi>,
    prefillPo: PurchaseOrderApi?,
    canPurchase: Boolean = false,
    invoicePhotos: List<StockSelectedPhoto> = emptyList(),
    isAnalyzingInvoice: Boolean = false,
    invoiceAnalysis: AnalyzeInvoiceResponseApi? = null,
    isSaving: Boolean = false,
    serverError: String? = null,
    onClearError: () -> Unit = {},
    onReportError: (String) -> Unit = {},
    onAddInvoicePhotos: (Context, List<Uri>) -> Unit = { _, _ -> },
    onRemoveInvoicePhoto: (String) -> Unit = {},
    onAnalyzeInvoice: () -> Unit = {},
    onQuickCreateProduct: (UpsertStockProductBody, (StockProductApi) -> Unit) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
    onSubmit: (CreateDeliveryBody) -> Unit
) {
    val context = LocalContext.current
    var selectedPoId by remember(prefillPo) { mutableStateOf(prefillPo?.id ?: "") }
    var selectedSupId by remember(prefillPo) {
        mutableStateOf(prefillPo?.fornecedorId ?: suppliers.firstOrNull()?.id.orEmpty())
    }
    var deliveryNote by remember { mutableStateOf("") }
    var tempC by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var aiSummaryBanner by remember { mutableStateOf<String?>(null) }
    var unmatchedItems by remember { mutableStateOf<List<UnmatchedInvoiceDraft>>(emptyList()) }
    var linkingItem by remember { mutableStateOf<UnmatchedInvoiceDraft?>(null) }
    var quickCreatingItem by remember { mutableStateOf<UnmatchedInvoiceDraft?>(null) }

    var lines by remember(prefillPo) {
        mutableStateOf<List<DeliveryDraftLine>>(
            if (prefillPo != null) {
                prefillPo.itens.map {
                    val rem = (it.qtdPedida - it.qtdRecebida).let { r -> if (r > 0) r else it.qtdPedida }
                    DeliveryDraftLine(produtoId = it.produtoId, quantidade = rem.toString())
                }
            } else {
                emptyList()
            }
        )
    }

    LaunchedEffect(invoiceAnalysis) {
        val result = invoiceAnalysis ?: return@LaunchedEffect
        if (!result.matchedSupplierId.isNullOrBlank()) {
            selectedSupId = result.matchedSupplierId
        }
        if (!result.deliveryNoteNumber.isNullOrBlank()) {
            deliveryNote = result.deliveryNoteNumber
        }
        if (result.temperatureC != null) {
            tempC = result.temperatureC.toString()
        }
        val mappedLines = result.matchedLines.map { m ->
            val notePrice = if (result.canPurchase && m.precoNota != null && m.precoNota > 0.0) {
                m.precoNota.toString()
            } else ""
            DeliveryDraftLine(
                produtoId = m.produtoId,
                quantidade = m.quantidade.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() },
                modoUnidade = m.modoUnidade,
                dataValidade = m.dataValidade.orEmpty(),
                lote = m.lote.orEmpty(),
                condicao = m.condicao,
                custoAtual = m.custoAtual,
                precoNota = notePrice,
                atualizarCusto = false
            )
        }
        if (mappedLines.isNotEmpty()) {
            lines = mappedLines
        }
        unmatchedItems = result.unmatchedLines.map { u ->
            UnmatchedInvoiceDraft(
                rawDescription = u.rawDescription,
                quantidade = u.quantidade,
                unitLabel = u.unitLabel,
                dataValidade = u.dataValidade.orEmpty(),
                lote = u.lote.orEmpty(),
                precoNota = if (result.canPurchase) u.precoNota else null
            )
        }
        val supNote = if (result.matchedSupplierId == null && !result.supplierNameRaw.isNullOrBlank()) {
            AppLocaleManager.t("Fornecedor na nota: ${result.supplierNameRaw}. ", "Invoice supplier: ${result.supplierNameRaw}. ")
        } else ""
        val warnText = result.warnings.joinToString(" • ")
        aiSummaryBanner = buildString {
            append(
                AppLocaleManager.t(
                    "IA leu ${result.matchedLines.size} reconhecido(s) e ${result.unmatchedLines.size} para revisar.",
                    "AI matched ${result.matchedLines.size} item(s) and found ${result.unmatchedLines.size} to review."
                )
            )
            if (supNote.isNotEmpty() || warnText.isNotEmpty()) {
                append("\n")
                append(supNote)
                append(warnText)
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) onAddInvoicePhotos(context, uris)
    }

    val cameraLauncher = rememberCameraCaptureLauncher(
        onCaptured = { uri -> onAddInvoicePhotos(context, listOf(uri)) },
        onError = { msg -> localError = msg; onReportError(msg) }
    )

    var supExp by remember { mutableStateOf(false) }
    var poExp by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isSaving && !isAnalyzingInvoice) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .widthIn(max = 840.dp),
        containerColor = Color(0xFF1F242D),
        title = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    t("Registrar Entrega de Fornecedor", "Record Supplier Delivery"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    t("${lines.size} produto(s)", "${lines.size} product(s)"),
                    color = Color(0xFF38BDF8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DialogErrorBanner(localError ?: serverError)

                InvoiceAiScannerCard(
                    photos = invoicePhotos,
                    isAnalyzing = isAnalyzingInvoice,
                    aiBanner = aiSummaryBanner,
                    onCameraClick = { localError = null; onClearError(); cameraLauncher() },
                    onGalleryClick = { localError = null; onClearError(); galleryLauncher.launch("image/*") },
                    onRemovePhoto = onRemoveInvoicePhoto,
                    onAnalyzeClick = { localError = null; onClearError(); onAnalyzeInvoice() }
                )

                if (unmatchedItems.isNotEmpty()) {
                    UnmatchedInvoiceReviewSection(
                        items = unmatchedItems,
                        canPurchase = canPurchase,
                        onLink = { item -> linkingItem = item },
                        onQuickCreate = { item -> quickCreatingItem = item },
                        onIgnore = { item ->
                            unmatchedItems = unmatchedItems.filterNot { it.uid == item.uid }
                        }
                    )
                }

                if (canPurchase && openPos.isNotEmpty()) {
                    ExposedDropdownMenuBox(expanded = poExp, onExpandedChange = { poExp = !poExp }) {
                        val poLabel = openPos.firstOrNull { it.id == selectedPoId }?.let { "${it.fornecedorNome} (${it.itens.size} itens)" }
                            ?: t("Entrada avulsa (sem PO)", "Unlinked delivery (no PO)")
                        OutlinedTextField(
                            value = poLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(t("Pedido (PO opcional)", "Purchase Order (optional)")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(poExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = poExp, onDismissRequest = { poExp = false }) {
                            DropdownMenuItem(
                                text = { Text(t("Entrada avulsa", "No PO")) },
                                onClick = { selectedPoId = ""; poExp = false }
                            )
                            openPos.forEach { po ->
                                DropdownMenuItem(
                                    text = { Text("${po.fornecedorNome} (${po.itens.size})") },
                                    onClick = {
                                        selectedPoId = po.id
                                        selectedSupId = po.fornecedorId
                                        lines = po.itens.map {
                                            val rem = (it.qtdPedida - it.qtdRecebida).let { r -> if (r > 0) r else it.qtdPedida }
                                            DeliveryDraftLine(produtoId = it.produtoId, quantidade = rem.toString())
                                        }
                                        poExp = false
                                    }
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(
                        expanded = supExp,
                        onExpandedChange = { supExp = !supExp },
                        modifier = Modifier.weight(1.3f)
                    ) {
                        val sLabel = suppliers.firstOrNull { it.id == selectedSupId }?.nome ?: t("Selecione...", "Select...")
                        OutlinedTextField(
                            value = sLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(t("Fornecedor *", "Supplier *")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(supExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = supExp, onDismissRequest = { supExp = false }) {
                            suppliers.forEach { s ->
                                DropdownMenuItem(text = { Text(s.nome) }, onClick = { selectedSupId = s.id; supExp = false })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = deliveryNote,
                        onValueChange = { deliveryNote = it },
                        label = { Text(t("Nº Nota", "Delivery Note #")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tempC,
                        onValueChange = { tempC = it },
                        label = { Text("Temp °C") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(0.7f)
                    )
                }

                MultiProductPickerSection(
                    products = products,
                    alreadyAddedIds = lines.map { it.produtoId }.toSet(),
                    onAddSelected = { chosen ->
                        val newLines = chosen.map { p -> DeliveryDraftLine(produtoId = p.id) }
                        lines = lines + newLines
                        localError = null
                    }
                )

                if (lines.isEmpty()) {
                    Surface(
                        color = Color(0xFF181B22),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            t(
                                "Nenhum produto selecionado ainda. Marque os produtos acima ou use a leitura por foto da nota.",
                                "No products added yet. Check products above or scan an invoice photo."
                            ),
                            color = Color(0xFF9CA3AF),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    lines.forEachIndexed { idx, line ->
                        val prod = products.firstOrNull { it.id == line.produtoId }
                        DeliveryLineCard(
                            index = idx,
                            line = line,
                            product = prod,
                            canPurchase = canPurchase,
                            onChange = { updated ->
                                lines = lines.map { if (it.uid == line.uid) updated else it }
                            },
                            onRemove = {
                                lines = lines.filterNot { it.uid == line.uid }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            val supErr = t("Selecione um fornecedor.", "Select a supplier.")
            val unmatchedErr = t(
                "Revise os ${unmatchedItems.size} item(ns) não reconhecido(s) da nota (Vincular, Cadastrar ou Ignorar) antes de salvar.",
                "Resolve the ${unmatchedItems.size} unrecognized invoice item(s) (Link, Create, or Ignore) before saving."
            )
            val itemsErr = t("Adicione pelo menos 1 produto com quantidade > 0.", "Add at least 1 product with quantity > 0.")
            val dateErr = t("Data de validade inválida — use YYYY-MM-DD (ex.: 2027-01-15).", "Invalid expiry date — use YYYY-MM-DD (e.g. 2027-01-15).")
            val tempErr = t("Temperatura inválida.", "Invalid temperature number.")
            val costErr = t("Informe um custo válido (> 0) nos itens marcados para atualizar custo.", "Enter a valid positive cost for items marked to update cost.")

            Button(
                enabled = !isSaving && !isAnalyzingInvoice,
                onClick = {
                    if (selectedSupId.isBlank()) {
                        localError = supErr
                        return@Button
                    }
                    if (unmatchedItems.isNotEmpty()) {
                        localError = unmatchedErr
                        return@Button
                    }
                    val parsedTemp = if (tempC.isBlank()) null else parseFlexibleDouble(tempC)
                    if (tempC.isNotBlank() && parsedTemp == null) {
                        localError = tempErr
                        return@Button
                    }
                    val badDate = lines.any { it.dataValidade.isNotBlank() && !ISO_DATE_REGEX.matches(it.dataValidade.trim()) }
                    if (badDate) {
                        localError = dateErr
                        return@Button
                    }
                    if (canPurchase) {
                        val badCost = lines.any { l ->
                            l.atualizarCusto && ((parseFlexibleDouble(l.precoNota) ?: 0.0) <= 0.0)
                        }
                        if (badCost) {
                            localError = costErr
                            return@Button
                        }
                    }
                    val validItems = lines.mapNotNull { l ->
                        val qty = parseFlexibleDouble(l.quantidade) ?: 0.0
                        if (qty <= 0.0) null
                        else {
                            val newCost = if (canPurchase && l.atualizarCusto) parseFlexibleDouble(l.precoNota) else null
                            ReceiveDeliveryItemBody(
                                produtoId = l.produtoId,
                                quantidade = qty,
                                modoUnidade = l.modoUnidade,
                                dataValidade = l.dataValidade.trim().ifBlank { null },
                                lote = l.lote.trim().ifBlank { null },
                                condicao = l.condicao,
                                atualizarCusto = canPurchase && l.atualizarCusto && (newCost ?: 0.0) > 0.0,
                                novoCustoUnitario = newCost
                            )
                        }
                    }
                    if (validItems.isEmpty()) {
                        localError = itemsErr
                        return@Button
                    }
                    localError = null
                    onClearError()
                    onSubmit(
                        CreateDeliveryBody(
                            fornecedorId = selectedSupId,
                            pedidoCompraId = selectedPoId.ifBlank { null },
                            notaEntrega = deliveryNote.trim().ifBlank { null },
                            temperaturaC = parsedTemp,
                            itens = validItems
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) { Text(if (isSaving) t("Salvando...", "Saving...") else t("Registrar Entrega", "Save Delivery"), color = Color.White) }
        },
        dismissButton = {
            TextButton(enabled = !isSaving && !isAnalyzingInvoice, onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )

    linkingItem?.let { item ->
        LinkProductPickerDialog(
            itemDescription = item.rawDescription,
            products = products,
            onDismiss = { linkingItem = null },
            onSelect = { product ->
                val notePrice = if (canPurchase && item.precoNota != null && item.precoNota > 0.0) item.precoNota.toString() else ""
                lines = lines + DeliveryDraftLine(
                    produtoId = product.id,
                    quantidade = item.quantidade.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() },
                    modoUnidade = "order",
                    dataValidade = item.dataValidade,
                    lote = item.lote,
                    custoAtual = if (canPurchase) product.custoUnitario else null,
                    precoNota = notePrice
                )
                unmatchedItems = unmatchedItems.filterNot { it.uid == item.uid }
                linkingItem = null
                localError = null
            }
        )
    }

    quickCreatingItem?.let { item ->
        StockProductDialog(
            initial = null,
            zones = zones,
            suppliers = suppliers,
            defaultZoneId = zones.firstOrNull()?.id,
            prefillTag = suggestTagFromDescription(item.rawDescription),
            prefillName = item.rawDescription.take(120),
            prefillOrderUnit = item.unitLabel.ifBlank { "case" },
            prefillUnitCost = if (canPurchase) item.precoNota else 0.0,
            prefillSupplierId = selectedSupId.ifBlank { null },
            isSaving = isSaving,
            serverError = serverError,
            onClearError = onClearError,
            onDismiss = { quickCreatingItem = null; onClearError() },
            onSave = { body ->
                onQuickCreateProduct(body) { created ->
                    lines = lines + DeliveryDraftLine(
                        produtoId = created.id,
                        quantidade = item.quantidade.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() },
                        modoUnidade = "order",
                        dataValidade = item.dataValidade,
                        lote = item.lote,
                        custoAtual = if (canPurchase) created.custoUnitario else null
                    )
                    unmatchedItems = unmatchedItems.filterNot { it.uid == item.uid }
                    quickCreatingItem = null
                    localError = null
                }
            }
        )
    }
}

@Composable
private fun InvoiceAiScannerCard(
    photos: List<StockSelectedPhoto>,
    isAnalyzing: Boolean,
    aiBanner: String?,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    onAnalyzeClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181B22)),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.35f), RoundedCornerShape(10.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("Leitura de Nota / Invoice com IA (opcional)", "AI Invoice / Delivery Note Scan (optional)"),
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        t("Fotografe até 4 páginas para preencher os itens automaticamente e revisar.", "Capture up to 4 pages to pre-fill items and review before saving."),
                        color = Color(0xFF9CA3AF),
                        fontSize = 11.sp
                    )
                }
                Text("${photos.size}/4", color = Color(0xFF9CA3AF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !isAnalyzing && photos.size < 4,
                    onClick = onCameraClick
                ) {
                    Text(t("📷 Câmera", "📷 Camera"), fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = !isAnalyzing && photos.size < 4,
                    onClick = onGalleryClick
                ) {
                    Text(t("🖼️ Galeria", "🖼️ Gallery"), fontSize = 12.sp)
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = photos.isNotEmpty() && !isAnalyzing,
                    onClick = onAnalyzeClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                ) {
                    if (isAnalyzing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(t("Lendo...", "Reading..."), color = Color.White, fontSize = 12.sp)
                    } else {
                        Text(t("✨ Ler Nota com IA", "✨ Scan with AI"), color = Color.White, fontSize = 12.sp)
                    }
                }
            }

            if (photos.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    photos.forEachIndexed { idx, p ->
                        val bmp = remember(p.id) {
                            runCatching {
                                val bytes = Base64.decode(p.base64, Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                        }
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0F131A))
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "Page ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Surface(
                                color = Color.Black.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .clickable { onRemovePhoto(p.id) }
                            ) {
                                Text(
                                    "✕",
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (!aiBanner.isNullOrBlank()) {
                Surface(
                    color = Color(0xFF10B981).copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        aiBanner,
                        color = Color(0xFF6EE7B7),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun UnmatchedInvoiceReviewSection(
    items: List<UnmatchedInvoiceDraft>,
    canPurchase: Boolean,
    onLink: (UnmatchedInvoiceDraft) -> Unit,
    onQuickCreate: (UnmatchedInvoiceDraft) -> Unit,
    onIgnore: (UnmatchedInvoiceDraft) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2111)),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f), RoundedCornerShape(10.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                t(
                    "⚠️ ${items.size} item(ns) não reconhecido(s) — aprovação obrigatória",
                    "⚠️ ${items.size} unrecognized item(s) — review required"
                ),
                color = Color(0xFFFCD34D),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            items.forEach { item ->
                Surface(
                    color = Color(0xFF181B22),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.rawDescription, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        val priceLabel = if (canPurchase && item.precoNota != null && item.precoNota > 0.0) {
                            " • £/${"%.2f".format(item.precoNota)}"
                        } else ""
                        Text(
                            "${item.quantidade} ${item.unitLabel}$priceLabel" +
                                (if (item.dataValidade.isNotBlank()) " • Val: ${item.dataValidade}" else ""),
                            color = Color(0xFF9CA3AF),
                            fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onLink(item) }) {
                                Text(t("Vincular", "Link Existing"), fontSize = 11.sp, color = Color(0xFF38BDF8))
                            }
                            Button(
                                onClick = { onQuickCreate(item) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                Text(t("+ Cadastrar", "+ Create"), fontSize = 11.sp, color = Color.White)
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { onIgnore(item) }) {
                                Text(t("Ignorar", "Ignore"), fontSize = 11.sp, color = Color(0xFFFCA5A5))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiProductPickerSection(
    products: List<StockProductApi>,
    alreadyAddedIds: Set<String>,
    onAddSelected: (List<StockProductApi>) -> Unit
) {
    var expanded by remember { mutableStateOf(alreadyAddedIds.isEmpty()) }
    var searchQuery by remember { mutableStateOf("") }
    var checkedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val filtered = remember(products, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) products
        else products.filter {
            it.nome.lowercase().contains(q) ||
                it.codigoTag.lowercase().contains(q) ||
                (it.marca?.lowercase()?.contains(q) == true)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181B22)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    t("➕ Selecionar vários produtos de uma vez", "➕ Multi-select products"),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    if (expanded) t("Ocultar ▲", "Hide ▲") else t("Abrir lista ▼", "Show list ▼"),
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp
                )
            }

            if (expanded) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(t("Buscar por nome, marca ou código...", "Search by name, brand, or code..."), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    filtered.take(60).forEach { prod ->
                        val isAlreadyIn = prod.id in alreadyAddedIds
                        val isChecked = prod.id in checkedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = !isAlreadyIn) {
                                    checkedIds = if (isChecked) checkedIds - prod.id else checkedIds + prod.id
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked || isAlreadyIn,
                                enabled = !isAlreadyIn,
                                onCheckedChange = {
                                    checkedIds = if (isChecked) checkedIds - prod.id else checkedIds + prod.id
                                }
                            )
                            Text(
                                "[${prod.codigoTag}] ${prod.nome}",
                                color = if (isAlreadyIn) Color(0xFF6B7280) else Color.White,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (isAlreadyIn) t("na lista", "added") else "${prod.unidadePedido}/${prod.unidadeContagem}",
                                color = Color(0xFF9CA3AF),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = checkedIds.isNotEmpty(),
                        onClick = { checkedIds = emptySet() }
                    ) {
                        Text(t("Limpar seleção", "Clear"), fontSize = 12.sp, color = Color.Gray)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = checkedIds.isNotEmpty(),
                        onClick = {
                            val selectedList = products.filter { it.id in checkedIds && it.id !in alreadyAddedIds }
                            if (selectedList.isNotEmpty()) {
                                onAddSelected(selectedList)
                            }
                            checkedIds = emptySet()
                            expanded = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                    ) {
                        Text(
                            t("+ Adicionar ${checkedIds.size} selecionado(s)", "+ Add ${checkedIds.size} Selected"),
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeliveryLineCard(
    index: Int,
    line: DeliveryDraftLine,
    product: StockProductApi?,
    canPurchase: Boolean,
    onChange: (DeliveryDraftLine) -> Unit,
    onRemove: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF181B22))) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    product?.let { "#${index + 1} [${it.codigoTag}] ${it.nome}" } ?: "#${index + 1}",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRemove) {
                    Text(t("Remover", "Remove"), color = Color(0xFFEF4444), fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = line.quantidade,
                    onValueChange = { v -> onChange(line.copy(quantidade = v)) },
                    label = { Text(t("Qtd (${if (line.modoUnidade == "order") product?.unidadePedido ?: "case" else product?.unidadeContagem ?: "unit"})", "Qty")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                var condExp by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = condExp, onExpandedChange = { condExp = !condExp }, modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = line.condicao.uppercase(),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(t("Condição", "Condition")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(condExp) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(expanded = condExp, onDismissRequest = { condExp = false }) {
                        listOf("ok", "short", "damaged", "rejected").forEach { c ->
                            DropdownMenuItem(
                                text = { Text(c.uppercase()) },
                                onClick = { onChange(line.copy(condicao = c)); condExp = false }
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = line.modoUnidade == "order",
                    onClick = { onChange(line.copy(modoUnidade = "order")) },
                    label = { Text(product?.unidadePedido ?: "case") }
                )
                FilterChip(
                    selected = line.modoUnidade == "count",
                    onClick = { onChange(line.copy(modoUnidade = "count")) },
                    label = { Text(product?.unidadeContagem ?: "unit") }
                )
                OutlinedTextField(
                    value = line.dataValidade,
                    onValueChange = { v -> onChange(line.copy(dataValidade = v)) },
                    label = { Text(t("Validade (YYYY-MM-DD)", "Expiry (YYYY-MM-DD)")) },
                    placeholder = { Text("2027-01-15") },
                    singleLine = true,
                    modifier = Modifier.weight(1.2f)
                )
                OutlinedTextField(
                    value = line.lote,
                    onValueChange = { v -> onChange(line.copy(lote = v)) },
                    label = { Text(t("Lote", "Batch")) },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f)
                )
            }
            if (canPurchase && line.precoNota.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF0F131A))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = line.atualizarCusto,
                        onCheckedChange = { checked -> onChange(line.copy(atualizarCusto = checked)) }
                    )
                    Text(
                        t(
                            "Atualizar custo cadastro (${"%.2f".format(line.custoAtual ?: product?.custoUnitario ?: 0.0)} →):",
                            "Update product cost (${"%.2f".format(line.custoAtual ?: product?.custoUnitario ?: 0.0)} →):"
                        ),
                        color = Color(0xFF9CA3AF),
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = line.precoNota,
                        onValueChange = { v -> onChange(line.copy(precoNota = v)) },
                        enabled = line.atualizarCusto,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(100.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkProductPickerDialog(
    itemDescription: String,
    products: List<StockProductApi>,
    onDismiss: () -> Unit,
    onSelect: (StockProductApi) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(products, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) products
        else products.filter {
            it.nome.lowercase().contains(q) || it.codigoTag.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1F242D),
        title = {
            Column {
                Text(t("Vincular a Produto Cadastrado", "Link to Registered Product"), color = Color.White, fontWeight = FontWeight.Bold)
                Text(itemDescription, color = Color(0xFF9CA3AF), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(t("Buscar produto...", "Search product...")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    filtered.take(50).forEach { p ->
                        Surface(
                            color = Color(0xFF181B22),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(p) }
                        ) {
                            Text(
                                "[${p.codigoTag}] ${p.nome} (${p.unidadePedido}/${p.unidadeContagem})",
                                color = Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

