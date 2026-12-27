package com.menupro.mesadigital.printer

import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EscPosDocument(
    val title: String,
    val bytes: ByteArray,
    val previewText: String,
    val paperWidthCols: Int
)

data class TicketItemLine(
    val quantity: Int,
    val name: String,
    val variations: List<String> = emptyList(),
    val notes: String? = null
)

data class ReceiptPaymentLine(
    val method: String,
    val payer: String? = null,
    val amount: Double,
    val tip: Double = 0.0
)

data class ReportBreakdownLine(
    val label: String,
    val count: Int,
    val amount: Double
)

/**
 * Pure Kotlin ESC/POS command builder compatible with Epson, Elgin, Bematech,
 * Daruma, Tanca and Sweda thermal printers (58mm / 80mm).
 */
object EscPosBuilder {
    private val ESC_INIT = byteArrayOf(0x1B, 0x40)              // ESC @
    private val ALIGN_LEFT = byteArrayOf(0x1B, 0x61, 0x00)      // ESC a 0
    private val ALIGN_CENTER = byteArrayOf(0x1B, 0x61, 0x01)    // ESC a 1
    private val BOLD_ON = byteArrayOf(0x1B, 0x45, 0x01)         // ESC E 1
    private val BOLD_OFF = byteArrayOf(0x1B, 0x45, 0x00)        // ESC E 0
    private val SIZE_NORMAL = byteArrayOf(0x1D, 0x21, 0x00)     // GS ! 0
    private val SIZE_DOUBLE_H = byteArrayOf(0x1D, 0x21, 0x01)   // GS ! 1
    private val FEED_AND_CUT = byteArrayOf(0x1D, 0x56, 0x41, 0x03) // GS V 65 3

    private fun asciiSafe(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
        val noDiacritics = normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return noDiacritics
            .replace("•", "-")
            .replace("—", "-")
            .replace("–", "-")
            .filter { it.code in 0x20..0x7E || it == '\n' }
    }

    private fun nowFormatted(): String {
        return SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date())
    }

    private fun isEnglish(): Boolean = AppLocaleManager.current.isEnglish

    private fun money(value: Double): String {
        val prefix = if (AppLocaleManager.current.moeda.equals("GBP", ignoreCase = true)) "GBP" else "R$"
        return String.format(Locale.US, "$prefix %.2f", value)
    }

    private fun tr(pt: String, en: String): String = if (isEnglish()) en else pt

    private fun pairLine(left: String, right: String, cols: Int): String {
        val l = asciiSafe(left)
        val r = asciiSafe(right)
        val spaces = (cols - l.length - r.length).coerceAtLeast(1)
        return if (l.length + r.length + 1 > cols) {
            l.take((cols - r.length - 1).coerceAtLeast(1)) + " " + r
        } else {
            l + " ".repeat(spaces) + r
        }
    }

    private fun centerLine(text: String, cols: Int): String {
        val clean = asciiSafe(text)
        if (clean.length >= cols) return clean.take(cols)
        val pad = (cols - clean.length) / 2
        return " ".repeat(pad) + clean
    }

    private fun wrapText(text: String, cols: Int, indent: String = ""): List<String> {
        val clean = asciiSafe(text)
        val maxLen = (cols - indent.length).coerceAtLeast(8)
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        words.forEach { w ->
            if (current.isEmpty()) {
                current.append(w)
            } else if (current.length + 1 + w.length <= maxLen) {
                current.append(' ').append(w)
            } else {
                lines += indent + current.toString()
                current = StringBuilder(w)
            }
        }
        if (current.isNotEmpty()) lines += indent + current.toString()
        return lines
    }

    private class Writer(private val cols: Int) {
        val bytes = ByteArrayOutputStream()
        val preview = StringBuilder()

        init {
            bytes.write(ESC_INIT)
        }

        fun centerBold(text: String, doubleHeight: Boolean = false) {
            bytes.write(ALIGN_CENTER)
            bytes.write(BOLD_ON)
            if (doubleHeight) bytes.write(SIZE_DOUBLE_H)
            val clean = asciiSafe(text)
            bytes.write((clean + "\n").toByteArray(StandardCharsets.US_ASCII))
            if (doubleHeight) bytes.write(SIZE_NORMAL)
            bytes.write(BOLD_OFF)
            bytes.write(ALIGN_LEFT)
            preview.append(centerLine(clean, cols)).append('\n')
        }

        fun center(text: String) {
            bytes.write(ALIGN_CENTER)
            val clean = asciiSafe(text)
            bytes.write((clean + "\n").toByteArray(StandardCharsets.US_ASCII))
            bytes.write(ALIGN_LEFT)
            preview.append(centerLine(clean, cols)).append('\n')
        }

        fun line(text: String, bold: Boolean = false) {
            if (bold) bytes.write(BOLD_ON)
            val clean = asciiSafe(text)
            bytes.write((clean + "\n").toByteArray(StandardCharsets.US_ASCII))
            if (bold) bytes.write(BOLD_OFF)
            preview.append(clean).append('\n')
        }

        fun wrapped(text: String, indent: String = "", bold: Boolean = false) {
            wrapText(text, cols, indent).forEach { line(it, bold = bold) }
        }

        fun pair(left: String, right: String, bold: Boolean = false) {
            line(pairLine(left, right, cols), bold = bold)
        }

        fun divider(char: Char = '-') {
            line(char.toString().repeat(cols))
        }

        fun feed(lines: Int = 2) {
            repeat(lines) { line("") }
        }

        fun finish(autoCut: Boolean): ByteArray {
            feed(2)
            if (autoCut) {
                bytes.write(FEED_AND_CUT)
            }
            return bytes.toByteArray()
        }
    }

    fun buildKitchenTicket(
        config: PrinterConfig,
        orderNumber: Int,
        destinationLabel: String,
        customerName: String?,
        items: List<TicketItemLine>
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader)
        w.centerBold(tr("COMANDA COZINHA", "KITCHEN TICKET"), doubleHeight = true)
        w.divider('=')
        w.pair(tr("PEDIDO #$orderNumber", "ORDER #$orderNumber"), destinationLabel, bold = true)
        if (!customerName.isNullOrBlank()) {
            w.line(tr("Cliente: $customerName", "Customer: $customerName"))
        }
        w.line(tr("Impresso em: ${nowFormatted()}", "Printed: ${nowFormatted()}"))
        w.divider('-')

        items.forEach { item ->
            w.wrapped("${item.quantity}x ${item.name}", bold = true)
            if (item.variations.isNotEmpty()) {
                w.wrapped(item.variations.joinToString(" | "), indent = "   + ")
            }
            if (!item.notes.isNullOrBlank()) {
                w.wrapped(tr("OBS: ${item.notes}", "NOTE: ${item.notes}"), indent = "   * ")
            }
        }

        w.divider('=')
        w.center(tr("Total itens: ${items.sumOf { it.quantity }}", "Total items: ${items.sumOf { it.quantity }}"))

        return EscPosDocument(
            title = tr("Comanda Cozinha - Pedido #$orderNumber", "Kitchen Ticket - Order #$orderNumber"),
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildCashierReceipt(
        config: PrinterConfig,
        orderNumber: Int,
        tableLabel: String,
        customerName: String?,
        orderTime: String,
        subtotal: Double,
        serviceFee: Double,
        discount: Double,
        total: Double,
        paidAmount: Double,
        remainingAmount: Double,
        tipTotal: Double,
        payments: List<ReceiptPaymentLine>,
        isWalkoutPending: Boolean = false,
        isReprint: Boolean = false,
        operatorName: String? = null,
        loyaltyCardCode: String? = null,
        loyaltyPointsEarned: Int? = null,
        loyaltyBalance: Int? = null
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader, doubleHeight = true)
        w.center(
            if (isReprint) tr("RECIBO DE PAGAMENTO (2a VIA)", "PAYMENT RECEIPT (REPRINT)")
            else tr("RECIBO DE PAGAMENTO", "PAYMENT RECEIPT")
        )
        w.divider('=')
        w.pair(tr("PEDIDO #$orderNumber", "ORDER #$orderNumber"), tableLabel, bold = true)
        if (!customerName.isNullOrBlank()) {
            w.line(tr("Cliente: $customerName", "Customer: $customerName"))
        }
        if (!operatorName.isNullOrBlank()) {
            w.line(tr("Caixa: $operatorName", "Till: $operatorName"))
        }
        w.line(tr("Pedido: $orderTime", "Order: $orderTime"))
        w.line(tr("Recibo: ${nowFormatted()}", "Receipt: ${nowFormatted()}"))
        if (isWalkoutPending) {
            w.divider('!')
            w.centerBold(tr("CONTA SEM PAGAMENTO", "UNPAID BILL"))
            w.divider('!')
        } else {
            w.divider('-')
        }

        w.pair("Subtotal", money(subtotal))
        if (serviceFee > 0.0) w.pair(tr("Taxa servico", "Service charge"), money(serviceFee))
        if (discount > 0.0) w.pair(tr("Desconto", "Discount"), "-${money(discount)}")
        w.divider('-')
        w.pair("TOTAL", money(total), bold = true)
        if (tipTotal > 0.0) w.pair(tr("Gorjetas incl.", "Tip incl."), money(tipTotal))

        if (payments.isNotEmpty()) {
            w.divider('-')
            w.line(tr("PAGAMENTOS:", "PAYMENTS:"), bold = true)
            payments.forEach { p ->
                val normalizedMethod = when (p.method.trim().lowercase()) {
                    "cartao_credito" -> "credito"
                    "cartao_debito" -> "debito"
                    "pix_online" -> "pix"
                    else -> p.method.trim().lowercase()
                }
                val label = buildString {
                    append(AppLocaleManager.paymentMethodLabel(normalizedMethod, isEnglish()).uppercase())
                    if (!p.payer.isNullOrBlank()) append(" (${p.payer})")
                }
                w.pair(label, money(p.amount + p.tip))
            }
        }

        if (remainingAmount > 0.01) {
            w.divider('-')
            w.pair(tr("Ja pago", "Paid"), money(paidAmount))
            w.pair(tr("RESTANTE", "BALANCE DUE"), money(remainingAmount), bold = true)
        }

        if (!loyaltyCardCode.isNullOrBlank()) {
            w.divider('-')
            w.pair(tr("FIDELIDADE", "LOYALTY"), loyaltyCardCode, bold = true)
            if (loyaltyPointsEarned != null && loyaltyPointsEarned > 0) {
                w.pair(tr("Pontos ganhos", "Points earned"), "+$loyaltyPointsEarned")
            }
            if (loyaltyBalance != null) {
                w.pair(tr("Saldo atual", "Current balance"), "$loyaltyBalance pts")
            }
        }

        w.divider('=')
        if (config.footerMessage.isNotBlank()) {
            w.center(config.footerMessage)
        }
        w.center(tr("Sem valor fiscal", "Non-fiscal receipt"))

        return EscPosDocument(
            title = if (isReprint) {
                tr("Recibo (2ª Via) - Pedido #$orderNumber", "Receipt (Reprint) - Order #$orderNumber")
            } else {
                tr("Recibo Caixa - Pedido #$orderNumber", "Till Receipt - Order #$orderNumber")
            },
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildTestTicket(config: PrinterConfig): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader, doubleHeight = true)
        w.center(tr("TESTE DE IMPRESSORA ESC/POS", "ESC/POS PRINTER TEST"))
        w.divider('=')
        w.pair(tr("Modo", "Mode"), config.connectionType)
        if (config.connectionType == PrinterConfig.MODE_TCP) {
            w.pair(tr("Endereco", "Address"), "${config.tcpHost}:${config.tcpPort}")
        } else if (config.connectionType == PrinterConfig.MODE_BLUETOOTH) {
            w.pair("Bluetooth", config.bluetoothName.ifBlank { config.bluetoothAddress })
        }
        w.pair(tr("Largura", "Width"), "${config.paperLabel} ($cols cols)")
        w.pair(tr("Guilhotina", "Auto-cut"), if (config.autoCut) tr("Ativa", "Enabled") else tr("Desativada", "Disabled"))
        w.line(tr("Data: ${nowFormatted()}", "Date: ${nowFormatted()}"))
        w.divider('-')
        w.line(tr("Acentuacao: cafe acao coracao pao", "Sample: flat white croissant latte"))
        w.line("0123456789 ${money(123.45)} OK!")
        w.divider('=')
        w.center(config.footerMessage.ifBlank { tr("Impressora configurada!", "Printer ready!") })

        return EscPosDocument(
            title = tr("Teste ESC/POS", "ESC/POS Test"),
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildTipsDistributionReport(
        config: PrinterConfig,
        periodLabel: String,
        totalArrecadado: Double,
        totalDistribuido: Double,
        totalPendente: Double,
        byEmployee: List<Pair<String, Double>>
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader, doubleHeight = true)
        w.center(tr("RELATORIO DE GORJETAS", "TIPS REPORT"))
        w.divider('=')
        w.pair(tr("Periodo", "Period"), periodLabel, bold = true)
        w.line(tr("Emitido: ${nowFormatted()}", "Issued: ${nowFormatted()}"))
        w.divider('-')
        w.pair(tr("Total Arrecadado", "Total Collected"), money(totalArrecadado), bold = true)
        w.pair(tr("Distribuido", "Distributed"), money(totalDistribuido))
        w.pair(tr("Pendente", "Pending"), money(totalPendente))
        w.divider('-')
        w.line(tr("POR FUNCIONARIO:", "BY STAFF:"), bold = true)
        if (byEmployee.isEmpty()) {
            w.line(tr("Sem rateios distribuidos", "No distributed tips"))
        } else {
            byEmployee.forEach { (name, value) ->
                w.pair(name, money(value))
            }
        }
        w.divider('=')
        w.center(tr("Conferencia interna", "Internal report"))

        return EscPosDocument(
            title = tr("Relatório de Gorjetas ($periodLabel)", "Tips Report ($periodLabel)"),
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildDeliveryCourierTicket(
        config: PrinterConfig,
        orderNumber: Int,
        originLabel: String,
        customerName: String,
        customerPhone: String?,
        address: String,
        courierName: String?,
        items: List<TicketItemLine>,
        subtotal: Double,
        deliveryFee: Double,
        total: Double,
        paymentInstruction: String,
        notes: String? = null
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader)
        w.centerBold(tr("ETIQUETA DE ENTREGA", "DELIVERY LABEL"), doubleHeight = true)
        w.divider('=')
        w.pair(tr("PEDIDO #$orderNumber", "ORDER #$orderNumber"), originLabel.uppercase(), bold = true)
        w.line(tr("Cliente: $customerName", "Customer: $customerName"), bold = true)
        if (!customerPhone.isNullOrBlank()) w.line(tr("Tel: $customerPhone", "Phone: $customerPhone"))
        w.wrapped(tr("End: $address", "Address: $address"), bold = true)
        if (!courierName.isNullOrBlank()) w.line(tr("Entregador: $courierName", "Courier: $courierName"))
        w.line(tr("Impresso: ${nowFormatted()}", "Printed: ${nowFormatted()}"))
        w.divider('-')

        items.forEach { item ->
            w.wrapped("${item.quantity}x ${item.name}", bold = true)
            if (!item.notes.isNullOrBlank()) w.wrapped(tr("OBS: ${item.notes}", "NOTE: ${item.notes}"), indent = "   * ")
        }

        if (!notes.isNullOrBlank()) {
            w.divider('-')
            w.wrapped(tr("OBS GERAL: $notes", "NOTES: $notes"))
        }

        w.divider('-')
        w.pair("Subtotal", money(subtotal))
        w.pair(tr("Taxa entrega", "Delivery fee"), money(deliveryFee))
        w.pair("TOTAL", money(total), bold = true)
        w.divider('!')
        w.centerBold(paymentInstruction)
        w.divider('!')

        return EscPosDocument(
            title = tr("Etiqueta Entrega - Pedido #$orderNumber", "Delivery Label - Order #$orderNumber"),
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildPeriodSummaryReport(
        config: PrinterConfig,
        periodLabel: String,
        dateRangeLabel: String,
        grossSales: Double,
        discounts: Double,
        netSales: Double,
        serviceCharge: Double,
        deliveryFees: Double,
        tipsTotal: Double,
        paidOrders: Int,
        averageTicket: Double,
        cancelledOrders: Int,
        walkoutLossesCount: Int,
        walkoutLossesAmount: Double,
        paymentLines: List<ReportBreakdownLine>,
        channelLines: List<ReportBreakdownLine>,
        topProducts: List<ReportBreakdownLine>
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader, doubleHeight = true)
        w.centerBold(tr("RELATORIO GERENCIAL (X/Z)", "PERIOD SUMMARY REPORT (X/Z)"))
        w.divider('=')
        w.pair(tr("Periodo", "Period"), periodLabel, bold = true)
        w.line(tr("Faixa: $dateRangeLabel", "Range: $dateRangeLabel"))
        w.line(tr("Emitido: ${nowFormatted()}", "Issued: ${nowFormatted()}"))
        w.divider('-')

        w.line(tr("RESUMO FINANCEIRO:", "FINANCIAL SUMMARY:"), bold = true)
        w.pair(tr("Vendas brutas", "Gross sales"), money(grossSales))
        if (discounts > 0.0) w.pair(tr("Descontos", "Discounts"), "-${money(discounts)}")
        w.pair(tr("Faturamento liq.", "Net revenue"), money(netSales), bold = true)
        if (serviceCharge > 0.0) w.pair(tr("Taxa servico", "Service charge"), money(serviceCharge))
        if (deliveryFees > 0.0) w.pair(tr("Taxas entrega", "Delivery fees"), money(deliveryFees))
        w.pair(tr("Gorjetas", "Tips"), money(tipsTotal))
        w.pair(tr("Pedidos pagos", "Paid orders"), paidOrders.toString())
        w.pair(tr("Ticket medio", "Avg ticket"), money(averageTicket))
        if (cancelledOrders > 0) {
            w.pair(tr("Cancelados", "Cancelled"), cancelledOrders.toString())
        }
        if (walkoutLossesCount > 0) {
            w.pair(
                tr("Evasao/Perdas ($walkoutLossesCount)", "Walkout/Loss ($walkoutLossesCount)"),
                money(walkoutLossesAmount)
            )
        }

        if (paymentLines.isNotEmpty()) {
            w.divider('-')
            w.line(tr("POR FORMA DE PAGAMENTO:", "BY PAYMENT METHOD:"), bold = true)
            paymentLines.forEach { line ->
                w.pair("${line.label} (${line.count})", money(line.amount))
            }
        }

        if (channelLines.isNotEmpty()) {
            w.divider('-')
            w.line(tr("POR CANAL:", "BY CHANNEL:"), bold = true)
            channelLines.forEach { line ->
                w.pair("${line.label} (${line.count})", money(line.amount))
            }
        }

        if (topProducts.isNotEmpty()) {
            w.divider('-')
            w.line(tr("TOP PRODUTOS:", "TOP PRODUCTS:"), bold = true)
            topProducts.take(10).forEach { line ->
                w.pair("${line.count}x ${line.label}", money(line.amount))
            }
        }

        w.divider('=')
        w.center(tr("Conferencia gerencial interna", "Internal management report"))

        return EscPosDocument(
            title = tr("Relatório X/Z - $periodLabel", "X/Z Report - $periodLabel"),
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildTotemCustomerTicket(
        config: PrinterConfig,
        orderNumber: Int,
        eatInTableNumber: Int?,
        customerName: String?,
        items: List<TicketItemLine>,
        total: Double,
        isPaid: Boolean,
        loyaltyCode: String? = null,
        loyaltyEarned: Int? = null,
        loyaltyBalance: Int? = null
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader)
        w.centerBold(tr("SENHA #$orderNumber", "ORDER #$orderNumber"), doubleHeight = true)
        val serviceLabel = if (eatInTableNumber != null) {
            tr("COMER AQUI - MESA $eatInTableNumber", "EAT IN - TABLE $eatInTableNumber")
        } else {
            tr("PARA LEVAR", "TAKEAWAY")
        }
        w.centerBold(serviceLabel)
        w.divider('=')
        if (!customerName.isNullOrBlank()) {
            w.line(tr("Cliente: $customerName", "Customer: $customerName"))
        }
        w.line(tr("Emitido: ${nowFormatted()}", "Issued: ${nowFormatted()}"))
        w.divider('-')

        items.forEach { item ->
            w.wrapped("${item.quantity}x ${item.name}", bold = true)
            if (item.variations.isNotEmpty()) {
                w.wrapped(item.variations.joinToString(" | "), indent = "   + ")
            }
        }

        w.divider('-')
        w.pair("TOTAL", money(total), bold = true)
        w.divider('!')
        w.centerBold(
            if (isPaid) tr("PAGO NO TOTEM - EM PREPARO", "PAID AT KIOSK - PREPARING")
            else tr("PAGAR NO CAIXA P/ LIBERAR", "PAY AT THE TILL TO PREPARE")
        )
        w.divider('!')

        if (!loyaltyCode.isNullOrBlank()) {
            w.pair(tr("FIDELIDADE", "LOYALTY"), loyaltyCode, bold = true)
            if (loyaltyEarned != null && loyaltyEarned > 0) {
                w.pair(tr("Pontos ganhos", "Points earned"), "+$loyaltyEarned")
            }
            if (loyaltyBalance != null) {
                w.pair(tr("Saldo atual", "Current balance"), "$loyaltyBalance pts")
            }
            w.divider('-')
        }

        if (config.footerMessage.isNotBlank()) {
            w.center(config.footerMessage)
        }

        return EscPosDocument(
            title = tr("Senha Totem #$orderNumber", "Kiosk Ticket #$orderNumber"),
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }
}

