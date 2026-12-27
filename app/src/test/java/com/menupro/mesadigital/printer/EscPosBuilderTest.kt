package com.menupro.mesadigital.printer

import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class EscPosBuilderTest {

    @Test
    fun buildKitchenTicket_emitsEscInit_cutAndNormalizedText() {
        val cfg = PrinterConfig(
            connectionType = PrinterConfig.MODE_TCP,
            tcpHost = "127.0.0.1",
            tcpPort = 9100,
            paperWidthCols = 48,
            storeHeader = "MesaDigital Café",
            autoCut = true
        )

        val doc = EscPosBuilder.buildKitchenTicket(
            config = cfg,
            orderNumber = 42,
            destinationLabel = "MESA 7",
            customerName = "João",
            items = listOf(
                TicketItemLine(
                    quantity = 2,
                    name = "Hambúrguer Artesanal",
                    variations = listOf("Ao ponto", "Bacon extra"),
                    notes = "Sem cebola"
                )
            )
        )

        // Starts with ESC @ (0x1B, 0x40)
        assertEquals(0x1B.toByte(), doc.bytes[0])
        assertEquals(0x40.toByte(), doc.bytes[1])

        // Ends with GS V 65 3 (cut command)
        val n = doc.bytes.size
        assertArrayEquals(
            byteArrayOf(0x1D, 0x56, 0x41, 0x03),
            doc.bytes.copyOfRange(n - 4, n)
        )

        // Accents stripped safely for universal thermal compatibility
        assertTrue(doc.previewText.contains("COMANDA COZINHA"))
        assertTrue(doc.previewText.contains("PEDIDO #42"))
        assertTrue(doc.previewText.contains("MESA 7"))
        assertTrue(doc.previewText.contains("Joao"))
        assertTrue(doc.previewText.contains("Hamburguer Artesanal"))
        assertTrue(doc.previewText.contains("Ao ponto | Bacon extra"))
        assertTrue(doc.previewText.contains("OBS: Sem cebola"))
    }

    @Test
    fun buildCashierReceipt_deliversRawBytesOverTcpLoopback() {
        val cfg = PrinterConfig(
            connectionType = PrinterConfig.MODE_TCP,
            paperWidthCols = 32,
            storeHeader = "Restaurante Teste",
            footerMessage = "Volte sempre!",
            autoCut = true
        )

        val doc = EscPosBuilder.buildCashierReceipt(
            config = cfg,
            orderNumber = 15,
            tableLabel = "MESA 3",
            customerName = "Maria",
            orderTime = "22/12 19:30",
            subtotal = 50.0,
            serviceFee = 5.0,
            discount = 5.0,
            total = 50.0,
            paidAmount = 50.0,
            remainingAmount = 0.0,
            tipTotal = 5.0,
            payments = listOf(ReceiptPaymentLine("pix", "Maria", 50.0, 5.0))
        )

        ServerSocket(0).use { server ->
            val port = server.localPort
            val executor = Executors.newSingleThreadExecutor()
            val future = executor.submit<ByteArray> {
                server.accept().use { client ->
                    client.getInputStream().readBytes()
                }
            }

            Socket("127.0.0.1", port).use { sender ->
                sender.getOutputStream().write(doc.bytes)
                sender.getOutputStream().flush()
            }

            val received = future.get(5, TimeUnit.SECONDS)
            executor.shutdownNow()
            assertArrayEquals(doc.bytes, received)
            assertTrue(doc.previewText.contains("PIX (Maria)"))
            assertTrue(doc.previewText.contains("Volte sempre!"))
        }
    }

    @Test
    fun ukLocale_generatesEnglishReceiptsWithGbp() {
        val previous = AppLocaleManager.current
        try {
            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "UK",
                    idioma = "en-GB",
                    moeda = "GBP",
                    simboloMoeda = "£",
                    fusoHorario = "Europe/London"
                )
            )
            val cfg = PrinterConfig(
                connectionType = PrinterConfig.MODE_TCP,
                paperWidthCols = 48,
                storeHeader = "London Met",
                footerMessage = "Thank you for visiting!",
                autoCut = true
            )

            val kitchenDoc = EscPosBuilder.buildKitchenTicket(
                config = cfg,
                orderNumber = 7,
                destinationLabel = "TABLE 2",
                customerName = "Roger",
                items = listOf(TicketItemLine(quantity = 1, name = "Flat White", notes = "Oat milk"))
            )
            assertTrue(kitchenDoc.previewText.contains("KITCHEN TICKET"))
            assertTrue(kitchenDoc.previewText.contains("ORDER #7"))
            assertTrue(kitchenDoc.previewText.contains("NOTE: Oat milk"))

            val receiptDoc = EscPosBuilder.buildCashierReceipt(
                config = cfg,
                orderNumber = 7,
                tableLabel = "TABLE 2",
                customerName = "Roger",
                orderTime = "22/12 10:15",
                subtotal = 3.8,
                serviceFee = 0.0,
                discount = 0.0,
                total = 3.8,
                paidAmount = 3.8,
                remainingAmount = 0.0,
                tipTotal = 0.0,
                payments = listOf(ReceiptPaymentLine("credito", "Roger", 3.8))
            )
            assertTrue(receiptDoc.previewText.contains("PAYMENT RECEIPT"))
            assertTrue(receiptDoc.previewText.contains("GBP 3.80"))
            assertTrue(receiptDoc.previewText.contains("Non-fiscal receipt"))
        } finally {
            AppLocaleManager.update(previous)
        }
    }

    @Test
    fun buildPeriodSummaryReport_supportsPtBrAndUkGbp() {
        val previous = AppLocaleManager.current
        try {
            // PT-BR
            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "BR",
                    idioma = "pt-BR",
                    moeda = "BRL",
                    simboloMoeda = "R$",
                    fusoHorario = "America/Sao_Paulo"
                )
            )
            val brCfg = PrinterConfig(
                connectionType = PrinterConfig.MODE_TCP,
                paperWidthCols = 48,
                storeHeader = "Restaurante Brasil",
                autoCut = true
            )
            val brDoc = EscPosBuilder.buildPeriodSummaryReport(
                config = brCfg,
                periodLabel = "Hoje",
                dateRangeLabel = "27/12/2026 - 27/12/2026",
                grossSales = 220.0,
                discounts = 20.0,
                netSales = 200.0,
                serviceCharge = 15.0,
                deliveryFees = 10.0,
                tipsTotal = 18.0,
                paidOrders = 4,
                averageTicket = 50.0,
                cancelledOrders = 1,
                walkoutLossesCount = 1,
                walkoutLossesAmount = 35.0,
                paymentLines = listOf(ReportBreakdownLine("PIX", 3, 150.0)),
                channelLines = listOf(ReportBreakdownLine("Mesa", 3, 150.0)),
                topProducts = listOf(ReportBreakdownLine("Classic Burger", 5, 160.0))
            )
            assertEquals(0x1B.toByte(), brDoc.bytes[0])
            assertEquals(0x40.toByte(), brDoc.bytes[1])
            val n = brDoc.bytes.size
            assertArrayEquals(
                byteArrayOf(0x1D, 0x56, 0x41, 0x03),
                brDoc.bytes.copyOfRange(n - 4, n)
            )
            assertTrue(brDoc.previewText.contains("RELATORIO GERENCIAL (X/Z)"))
            assertTrue(brDoc.previewText.contains("R$ 200.00"))
            assertTrue(brDoc.previewText.contains("Classic Burger"))

            // EN-GB / UK GBP
            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "UK",
                    idioma = "en-GB",
                    moeda = "GBP",
                    simboloMoeda = "£",
                    fusoHorario = "Europe/London"
                )
            )
            val ukCfg = PrinterConfig(
                connectionType = PrinterConfig.MODE_TCP,
                paperWidthCols = 32,
                storeHeader = "London Met",
                autoCut = true
            )
            val ukDoc = EscPosBuilder.buildPeriodSummaryReport(
                config = ukCfg,
                periodLabel = "Today",
                dateRangeLabel = "27/12/2026 - 27/12/2026",
                grossSales = 105.0,
                discounts = 5.0,
                netSales = 100.0,
                serviceCharge = 0.0,
                deliveryFees = 0.0,
                tipsTotal = 8.5,
                paidOrders = 5,
                averageTicket = 20.0,
                cancelledOrders = 0,
                walkoutLossesCount = 0,
                walkoutLossesAmount = 0.0,
                paymentLines = listOf(ReportBreakdownLine("Debit Card", 5, 100.0)),
                channelLines = listOf(ReportBreakdownLine("Takeaway", 5, 100.0)),
                topProducts = listOf(ReportBreakdownLine("Flat White", 12, 45.6))
            )
            assertTrue(ukDoc.previewText.contains("PERIOD SUMMARY REPORT (X/Z)"))
            assertTrue(ukDoc.previewText.contains("GBP 100.00"))
            assertTrue(ukDoc.previewText.contains("Flat White"))
        } finally {
            AppLocaleManager.update(previous)
        }
    }

    @Test
    fun buildCashierReceipt_includesLoyaltyCardAndBalance_PtAndUk() {
        val previous = AppLocaleManager.current
        try {
            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "BR",
                    idioma = "pt-BR",
                    moeda = "BRL",
                    simboloMoeda = "R$",
                    fusoHorario = "America/Sao_Paulo"
                )
            )
            val cfg = PrinterConfig(
                connectionType = PrinterConfig.MODE_TCP,
                paperWidthCols = 48,
                storeHeader = "Restaurante Teste",
                autoCut = true
            )
            val brDoc = EscPosBuilder.buildCashierReceipt(
                config = cfg,
                orderNumber = 21,
                tableLabel = "MESA 4",
                customerName = null,
                orderTime = "27/12 10:30",
                subtotal = 15.0,
                serviceFee = 0.0,
                discount = 0.0,
                total = 15.0,
                paidAmount = 15.0,
                remainingAmount = 0.0,
                tipTotal = 0.0,
                payments = listOf(ReceiptPaymentLine("pix", null, 15.0)),
                loyaltyCardCode = "FID-4829",
                loyaltyPointsEarned = 15,
                loyaltyBalance = 45
            )
            assertTrue(brDoc.previewText.contains("FIDELIDADE"))
            assertTrue(brDoc.previewText.contains("FID-4829"))
            assertTrue(brDoc.previewText.contains("+15"))
            assertTrue(brDoc.previewText.contains("45 pts"))

            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "UK",
                    idioma = "en-GB",
                    moeda = "GBP",
                    simboloMoeda = "£",
                    fusoHorario = "Europe/London"
                )
            )
            val ukDoc = EscPosBuilder.buildCashierReceipt(
                config = cfg.copy(storeHeader = "London Met"),
                orderNumber = 22,
                tableLabel = "TABLE 1",
                customerName = null,
                orderTime = "27/12 10:35",
                subtotal = 15.0,
                serviceFee = 0.0,
                discount = 0.0,
                total = 15.0,
                paidAmount = 15.0,
                remainingAmount = 0.0,
                tipTotal = 0.0,
                payments = listOf(ReceiptPaymentLine("debito", null, 15.0)),
                loyaltyCardCode = "FID-4829",
                loyaltyPointsEarned = 15,
                loyaltyBalance = 45
            )
            assertTrue(ukDoc.previewText.contains("LOYALTY"))
            assertTrue(ukDoc.previewText.contains("Points earned"))
            assertTrue(ukDoc.previewText.contains("Current balance"))
            assertTrue(ukDoc.previewText.contains("FID-4829"))
            assertTrue(ukDoc.previewText.contains("45 pts"))
        } finally {
            AppLocaleManager.update(previous)
        }
    }

    @Test
    fun buildTotemCustomerTicket_supportsEatInAndTakeaway_PtAndUk() {
        val previous = AppLocaleManager.current
        try {
            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "BR",
                    idioma = "pt-BR",
                    moeda = "BRL",
                    simboloMoeda = "R$",
                    fusoHorario = "America/Sao_Paulo"
                )
            )
            val brCfg = PrinterConfig(paperWidthCols = 48, storeHeader = "Cafe Brasil", autoCut = true)
            val brDoc = EscPosBuilder.buildTotemCustomerTicket(
                config = brCfg,
                orderNumber = 42,
                eatInTableNumber = 5,
                customerName = "Roger",
                items = listOf(TicketItemLine(1, "Cappuccino")),
                total = 14.0,
                isPaid = false
            )
            assertTrue(brDoc.previewText.contains("SENHA #42"))
            assertTrue(brDoc.previewText.contains("COMER AQUI - MESA 5"))
            assertTrue(brDoc.previewText.contains("PAGAR NO CAIXA"))

            AppLocaleManager.update(
                StoreLocaleState(
                    pais = "UK",
                    idioma = "en-GB",
                    moeda = "GBP",
                    simboloMoeda = "£",
                    fusoHorario = "Europe/London"
                )
            )
            val ukCfg = PrinterConfig(paperWidthCols = 48, storeHeader = "London Met", autoCut = true)
            val ukDoc = EscPosBuilder.buildTotemCustomerTicket(
                config = ukCfg,
                orderNumber = 18,
                eatInTableNumber = null,
                customerName = "Alex",
                items = listOf(TicketItemLine(2, "Flat White")),
                total = 7.6,
                isPaid = true,
                loyaltyCode = "FID-7788",
                loyaltyEarned = 7,
                loyaltyBalance = 22
            )
            assertTrue(ukDoc.previewText.contains("ORDER #18"))
            assertTrue(ukDoc.previewText.contains("TAKEAWAY"))
            assertTrue(ukDoc.previewText.contains("PAID AT KIOSK"))
            assertTrue(ukDoc.previewText.contains("GBP 7.60"))
            assertTrue(ukDoc.previewText.contains("FID-7788"))
        } finally {
            AppLocaleManager.update(previous)
        }
    }
}

