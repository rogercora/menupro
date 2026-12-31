package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.network.CreateDeliveryBody
import com.menupro.mesadigital.network.PurchaseOrderApi
import com.menupro.mesadigital.network.ReceiveDeliveryItemBody
import com.menupro.mesadigital.network.StockProductApi
import com.menupro.mesadigital.network.StockSupplierApi
import com.menupro.mesadigital.network.StockZoneApi
import com.menupro.mesadigital.network.UpsertStockProductBody
import com.menupro.mesadigital.network.UpsertStockSupplierBody
import com.menupro.mesadigital.network.UpsertStockZoneBody
import com.menupro.mesadigital.ui.i18n.t

private val STOCK_CATEGORIES = listOf(
    "coffee", "dairy", "syrups", "packaging", "kitchen", "bakery", "drinks", "cleaning", "other"
)

@Composable
fun StockZoneDialog(
    initial: StockZoneApi?,
    onDismiss: () -> Unit,
    onSave: (UpsertStockZoneBody) -> Unit
) {
    var name by remember { mutableStateOf(initial?.nome ?: "") }
    var desc by remember { mutableStateOf(initial?.descricao ?: "") }
    var order by remember { mutableStateOf((initial?.ordem ?: 10).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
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
                    onValueChange = { order = it },
                    label = { Text(t("Ordem", "Sort Order")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            UpsertStockZoneBody(
                                nome = name.trim(),
                                descricao = desc.trim().ifBlank { null },
                                ordem = order.toIntOrNull() ?: 10
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(t("Salvar", "Save"), color = Color.White) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

@Composable
fun StockSupplierDialog(
    initial: StockSupplierApi?,
    onDismiss: () -> Unit,
    onSave: (UpsertStockSupplierBody) -> Unit
) {
    var name by remember { mutableStateOf(initial?.nome ?: "") }
    var email by remember { mutableStateOf(initial?.email ?: "") }
    var phone by remember { mutableStateOf(initial?.telefone ?: "") }
    var leadDays by remember { mutableStateOf((initial?.prazoDias ?: 1).toString()) }
    var notes by remember { mutableStateOf(initial?.observacoes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(t("Nome do Fornecedor *", "Supplier Name *")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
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
                    onValueChange = { leadDays = it },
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
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            UpsertStockSupplierBody(
                                nome = name.trim(),
                                email = email.trim().ifBlank { null },
                                telefone = phone.trim().ifBlank { null },
                                prazoDias = leadDays.toIntOrNull() ?: 1,
                                observacoes = notes.trim().ifBlank { null }
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(t("Salvar", "Save"), color = Color.White) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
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
    onDismiss: () -> Unit,
    onSave: (UpsertStockProductBody) -> Unit
) {
    var codeTag by remember { mutableStateOf(initial?.codigoTag ?: "") }
    var name by remember { mutableStateOf(initial?.nome ?: "") }
    var brand by remember { mutableStateOf(initial?.marca ?: "") }
    var category by remember { mutableStateOf(initial?.categoria ?: "other") }
    var selectedZoneId by remember { mutableStateOf(initial?.zonaId ?: defaultZoneId ?: zones.firstOrNull()?.id.orEmpty()) }
    var selectedSupplierId by remember { mutableStateOf(initial?.fornecedorId.orEmpty()) }
    var countUnit by remember { mutableStateOf(initial?.unidadeContagem ?: "unit") }
    var orderUnit by remember { mutableStateOf(initial?.unidadePedido ?: "case") }
    var convFactor by remember { mutableStateOf((initial?.fatorConversao ?: 1.0).toString()) }
    var unitCost by remember { mutableStateOf((initial?.custoUnitario ?: 0.0).toString()) }
    var minStock by remember { mutableStateOf((initial?.estoqueMinimo ?: 0.0).toString()) }
    var targetStock by remember { mutableStateOf((initial?.estoqueAlvo ?: 0.0).toString()) }
    var safetyMargin by remember { mutableStateOf((initial?.margemSeguranca ?: 0.0).toString()) }
    var currentStock by remember { mutableStateOf((initial?.estoqueAtual ?: 0.0).toString()) }
    var shelfDepth by remember { mutableStateOf((initial?.profundidadePrateleira ?: 1).toString()) }
    var visualHints by remember { mutableStateOf(initial?.dicasVisuais ?: "") }
    var handwritten by remember { mutableStateOf(initial?.etiquetaManuscrita ?: false) }
    var allowOpen by remember { mutableStateOf(initial?.permiteFracaoAberta ?: true) }
    var roundUp by remember { mutableStateOf(initial?.arredondarPedido ?: true) }

    var zoneExp by remember { mutableStateOf(false) }
    var supExp by remember { mutableStateOf(false) }
    var catExp by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = codeTag,
                        onValueChange = { codeTag = it.uppercase().take(12) },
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
            Button(
                onClick = {
                    if (codeTag.isNotBlank() && name.isNotBlank() && selectedZoneId.isNotBlank()) {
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
                                fatorConversao = convFactor.toDoubleOrNull()?.coerceAtLeast(0.001) ?: 1.0,
                                profundidadePrateleira = shelfDepth.toIntOrNull()?.coerceIn(1, 20) ?: 1,
                                permiteFracaoAberta = allowOpen,
                                estoqueMinimo = minStock.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                estoqueAlvo = targetStock.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                margemSeguranca = safetyMargin.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                arredondarPedido = roundUp,
                                custoUnitario = unitCost.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                estoqueAtual = currentStock.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) { Text(t("Salvar", "Save"), color = Color.White) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

private data class DeliveryDraftLine(
    val produtoId: String,
    val quantidade: String = "1",
    val modoUnidade: String = "order",
    val dataValidade: String = "",
    val lote: String = "",
    val condicao: String = "ok"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockDeliveryDialog(
    suppliers: List<StockSupplierApi>,
    products: List<StockProductApi>,
    openPos: List<PurchaseOrderApi>,
    prefillPo: PurchaseOrderApi?,
    onDismiss: () -> Unit,
    onSubmit: (CreateDeliveryBody) -> Unit
) {
    var selectedPoId by remember(prefillPo) { mutableStateOf(prefillPo?.id ?: "") }
    var selectedSupId by remember(prefillPo) {
        mutableStateOf(prefillPo?.fornecedorId ?: suppliers.firstOrNull()?.id.orEmpty())
    }
    var deliveryNote by remember { mutableStateOf("") }
    var tempC by remember { mutableStateOf("") }
    var lines by remember(prefillPo) {
        mutableStateOf(
            if (prefillPo != null) {
                prefillPo.itens.map {
                    val rem = (it.qtdPedida - it.qtdRecebida).let { r -> if (r > 0) r else it.qtdPedida }
                    DeliveryDraftLine(produtoId = it.produtoId, quantidade = rem.toString())
                }
            } else {
                listOfNotNull(products.firstOrNull()?.let { DeliveryDraftLine(produtoId = it.id) })
            }
        )
    }

    var supExp by remember { mutableStateOf(false) }
    var poExp by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1F242D),
        title = {
            Text(
                t("Registrar Entrega de Fornecedor", "Record Supplier Delivery"),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (openPos.isNotEmpty()) {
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

                ExposedDropdownMenuBox(expanded = supExp, onExpandedChange = { supExp = !supExp }) {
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

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = deliveryNote, onValueChange = { deliveryNote = it }, label = { Text(t("Nº Nota", "Delivery Note #")) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = tempC,
                        onValueChange = { tempC = it },
                        label = { Text("Temp °C") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                lines.forEachIndexed { idx, line ->
                    val prod = products.firstOrNull { it.id == line.produtoId }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF181B22))) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("#${idx + 1}", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                if (lines.size > 1) {
                                    TextButton(onClick = { lines = lines.filterIndexed { i, _ -> i != idx } }) {
                                        Text(t("Remover", "Remove"), color = Color(0xFFEF4444), fontSize = 12.sp)
                                    }
                                }
                            }
                            var pExp by remember { mutableStateOf(false) }
                            ExposedDropdownMenuBox(expanded = pExp, onExpandedChange = { pExp = !pExp }) {
                                OutlinedTextField(
                                    value = prod?.let { "[${it.codigoTag}] ${it.nome}" } ?: "",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(t("Produto", "Product")) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(pExp) },
                                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = pExp, onDismissRequest = { pExp = false }) {
                                    products.forEach { p ->
                                        DropdownMenuItem(
                                            text = { Text("[${p.codigoTag}] ${p.nome}") },
                                            onClick = {
                                                lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(produtoId = p.id) else l }
                                                pExp = false
                                            }
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = line.quantidade,
                                    onValueChange = { v -> lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(quantidade = v) else l } },
                                    label = { Text(t("Qtd (${if (line.modoUnidade == "order") prod?.unidadePedido ?: "case" else prod?.unidadeContagem ?: "unit"})", "Qty")) },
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
                                                onClick = {
                                                    lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(condicao = c) else l }
                                                    condExp = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = line.modoUnidade == "order",
                                    onClick = { lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(modoUnidade = "order") else l } },
                                    label = { Text(prod?.unidadePedido ?: "case") }
                                )
                                FilterChip(
                                    selected = line.modoUnidade == "count",
                                    onClick = { lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(modoUnidade = "count") else l } },
                                    label = { Text(prod?.unidadeContagem ?: "unit") }
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = line.dataValidade,
                                    onValueChange = { v -> lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(dataValidade = v) else l } },
                                    label = { Text(t("Validade (YYYY-MM-DD)", "Expiry (YYYY-MM-DD)")) },
                                    placeholder = { Text("2027-01-15") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.3f)
                                )
                                OutlinedTextField(
                                    value = line.lote,
                                    onValueChange = { v -> lines = lines.mapIndexed { i, l -> if (i == idx) l.copy(lote = v) else l } },
                                    label = { Text(t("Lote", "Batch")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.9f)
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        products.firstOrNull()?.let { p ->
                            lines = lines + DeliveryDraftLine(produtoId = p.id)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(t("+ Adicionar produto", "+ Add product"))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedSupId.isNotBlank() && lines.isNotEmpty()) {
                        onSubmit(
                            CreateDeliveryBody(
                                fornecedorId = selectedSupId,
                                pedidoCompraId = selectedPoId.ifBlank { null },
                                notaEntrega = deliveryNote.trim().ifBlank { null },
                                temperaturaC = tempC.toDoubleOrNull(),
                                itens = lines.mapNotNull { l ->
                                    val qty = l.quantidade.toDoubleOrNull() ?: 0.0
                                    if (qty <= 0.0) null
                                    else ReceiveDeliveryItemBody(
                                        produtoId = l.produtoId,
                                        quantidade = qty,
                                        modoUnidade = l.modoUnidade,
                                        dataValidade = l.dataValidade.trim().ifBlank { null },
                                        lote = l.lote.trim().ifBlank { null },
                                        condicao = l.condicao
                                    )
                                }
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) { Text(t("Registrar Entrega", "Save Delivery"), color = Color.White) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancelar", "Cancel"), color = Color.Gray) }
        }
    )
}

