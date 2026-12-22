package com.menupro.mesadigital.printer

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

    private fun money(value: Double): String = String.format(Locale.US, "R$ %.2f", value)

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
        w.centerBold("COMANDA COZINHA", doubleHeight = true)
        w.divider('=')
        w.pair("PEDIDO #$orderNumber", destinationLabel, bold = true)
        if (!customerName.isNullOrBlank()) {
            w.line("Cliente: $customerName")
        }
        w.line("Impresso em: ${nowFormatted()}")
        w.divider('-')

        items.forEach { item ->
            w.wrapped("${item.quantity}x ${item.name}", bold = true)
            if (item.variations.isNotEmpty()) {
                w.wrapped(item.variations.joinToString(" | "), indent = "   + ")
            }
            if (!item.notes.isNullOrBlank()) {
                w.wrapped("OBS: ${item.notes}", indent = "   * ")
            }
        }

        w.divider('=')
        w.center("Total itens: ${items.sumOf { it.quantity }}")

        return EscPosDocument(
            title = "Comanda Cozinha - Pedido #$orderNumber",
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
        operatorName: String? = null
    ): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader, doubleHeight = true)
        w.center(if (isReprint) "RECIBO DE PAGAMENTO (2a VIA)" else "RECIBO DE PAGAMENTO")
        w.divider('=')
        w.pair("PEDIDO #$orderNumber", tableLabel, bold = true)
        if (!customerName.isNullOrBlank()) {
            w.line("Cliente: $customerName")
        }
        if (!operatorName.isNullOrBlank()) {
            w.line("Caixa: $operatorName")
        }
        w.line("Pedido: $orderTime")
        w.line("Recibo: ${nowFormatted()}")
        if (isWalkoutPending) {
            w.divider('!')
            w.centerBold("CONTA SEM PAGAMENTO")
            w.divider('!')
        } else {
            w.divider('-')
        }

        w.pair("Subtotal", money(subtotal))
        if (serviceFee > 0.0) w.pair("Taxa servico", money(serviceFee))
        if (discount > 0.0) w.pair("Desconto", "-${money(discount)}")
        w.divider('-')
        w.pair("TOTAL", money(total), bold = true)
        if (tipTotal > 0.0) w.pair("Gorjetas incl.", money(tipTotal))

        if (payments.isNotEmpty()) {
            w.divider('-')
            w.line("PAGAMENTOS:", bold = true)
            payments.forEach { p ->
                val label = buildString {
                    append(p.method.uppercase())
                    if (!p.payer.isNullOrBlank()) append(" (${p.payer})")
                }
                w.pair(label, money(p.amount + p.tip))
            }
        }

        if (remainingAmount > 0.01) {
            w.divider('-')
            w.pair("Ja pago", money(paidAmount))
            w.pair("RESTANTE", money(remainingAmount), bold = true)
        }

        w.divider('=')
        if (config.footerMessage.isNotBlank()) {
            w.center(config.footerMessage)
        }
        w.center("Sem valor fiscal")

        return EscPosDocument(
            title = if (isReprint) "Recibo (2ª Via) - Pedido #$orderNumber" else "Recibo Caixa - Pedido #$orderNumber",
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }

    fun buildTestTicket(config: PrinterConfig): EscPosDocument {
        val cols = if (config.paperWidthCols <= 32) 32 else 48
        val w = Writer(cols)

        w.centerBold(config.storeHeader, doubleHeight = true)
        w.center("TESTE DE IMPRESSORA ESC/POS")
        w.divider('=')
        w.pair("Modo", config.connectionType)
        if (config.connectionType == PrinterConfig.MODE_TCP) {
            w.pair("Endereco", "${config.tcpHost}:${config.tcpPort}")
        } else if (config.connectionType == PrinterConfig.MODE_BLUETOOTH) {
            w.pair("Bluetooth", config.bluetoothName.ifBlank { config.bluetoothAddress })
        }
        w.pair("Largura", "${config.paperLabel} ($cols cols)")
        w.pair("Guilhotina", if (config.autoCut) "Ativa" else "Desativada")
        w.line("Data: ${nowFormatted()}")
        w.divider('-')
        w.line("Acentuacao: cafe acao coracao pao")
        w.line("0123456789 R$ 123,45 OK!")
        w.divider('=')
        w.center(config.footerMessage.ifBlank { "Impressora configurada!" })

        return EscPosDocument(
            title = "Teste ESC/POS",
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
        w.center("RELATORIO DE GORJETAS")
        w.divider('=')
        w.pair("Periodo", periodLabel, bold = true)
        w.line("Emitido: ${nowFormatted()}")
        w.divider('-')
        w.pair("Total Arrecadado", money(totalArrecadado), bold = true)
        w.pair("Distribuido", money(totalDistribuido))
        w.pair("Pendente", money(totalPendente))
        w.divider('-')
        w.line("POR FUNCIONARIO:", bold = true)
        if (byEmployee.isEmpty()) {
            w.line("Sem rateios distribuidos")
        } else {
            byEmployee.forEach { (name, value) ->
                w.pair(name, money(value))
            }
        }
        w.divider('=')
        w.center("Conferencia interna")

        return EscPosDocument(
            title = "Relatório de Gorjetas ($periodLabel)",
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
        w.centerBold("ETIQUETA DE ENTREGA", doubleHeight = true)
        w.divider('=')
        w.pair("PEDIDO #$orderNumber", originLabel.uppercase(), bold = true)
        w.line("Cliente: $customerName", bold = true)
        if (!customerPhone.isNullOrBlank()) w.line("Tel: $customerPhone")
        w.wrapped("End: $address", bold = true)
        if (!courierName.isNullOrBlank()) w.line("Entregador: $courierName")
        w.line("Impresso: ${nowFormatted()}")
        w.divider('-')

        items.forEach { item ->
            w.wrapped("${item.quantity}x ${item.name}", bold = true)
            if (!item.notes.isNullOrBlank()) w.wrapped("OBS: ${item.notes}", indent = "   * ")
        }

        if (!notes.isNullOrBlank()) {
            w.divider('-')
            w.wrapped("OBS GERAL: $notes")
        }

        w.divider('-')
        w.pair("Subtotal", money(subtotal))
        w.pair("Taxa entrega", money(deliveryFee))
        w.pair("TOTAL", money(total), bold = true)
        w.divider('!')
        w.centerBold(paymentInstruction)
        w.divider('!')

        return EscPosDocument(
            title = "Etiqueta Entrega - Pedido #$orderNumber",
            bytes = w.finish(config.autoCut),
            previewText = w.preview.toString(),
            paperWidthCols = cols
        )
    }
}

