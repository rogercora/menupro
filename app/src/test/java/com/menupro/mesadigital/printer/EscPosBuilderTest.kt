package com.menupro.mesadigital.printer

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
}

