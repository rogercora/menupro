package com.menupro.mesadigital

import com.menupro.mesadigital.network.ProdutoApi
import com.menupro.mesadigital.ui.cashier.HardwareBarcodeBuffer
import com.menupro.mesadigital.ui.cashier.QuickTillCartItem
import com.menupro.mesadigital.ui.cashier.QuickTillPartialPayment
import com.menupro.mesadigital.ui.cashier.calculateQuickTillTotals
import com.menupro.mesadigital.ui.cashier.moveQuickBoardItem
import com.menupro.mesadigital.ui.cashier.sortQuickTillShortcuts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTillLogicTest {

    @Test
    fun calculateQuickTillTotals_handlesEmptyCart() {
        val totals = calculateQuickTillTotals(emptyList(), discountAmount = 5.0, appliedPayments = emptyList())
        assertEquals(0.0, totals.subtotal, 0.001)
        assertEquals(0.0, totals.discount, 0.001)
        assertEquals(0.0, totals.total, 0.001)
        assertEquals(0.0, totals.paidSoFar, 0.001)
        assertEquals(0.0, totals.remaining, 0.001)
    }

    @Test
    fun calculateQuickTillTotals_clampsDiscountAndComputesRemainingAfterPartialPayment() {
        val items = listOf(
            QuickTillCartItem(
                lineKey = "p1|",
                produtoId = "p1",
                nome = "Flat White",
                precoUnitario = 3.50,
                quantidade = 2
            ),
            QuickTillCartItem(
                lineKey = "open|1",
                produtoId = null,
                nome = "Open Item",
                precoUnitario = 1.80,
                quantidade = 1,
                itemAvulso = true
            )
        )
        val voucherPayment = listOf(QuickTillPartialPayment(forma = "voucher", valor = 5.00))

        val totals = calculateQuickTillTotals(items, discountAmount = 0.80, appliedPayments = voucherPayment)
        assertEquals(8.80, totals.subtotal, 0.001)
        assertEquals(0.80, totals.discount, 0.001)
        assertEquals(8.00, totals.total, 0.001)
        assertEquals(5.00, totals.paidSoFar, 0.001)
        assertEquals(3.00, totals.remaining, 0.001)

        val clampedTotals = calculateQuickTillTotals(items, discountAmount = 50.0, appliedPayments = emptyList())
        assertEquals(8.80, clampedTotals.discount, 0.001)
        assertEquals(0.0, clampedTotals.total, 0.001)
        assertEquals(0.0, clampedTotals.remaining, 0.001)
    }

    @Test
    fun sortQuickTillShortcuts_filtersPinnedAndAvailableAndSortsByOrderThenName() {
        val products = listOf(
            ProdutoApi(id = "1", nome = "Latte", preco = 3.5, disponivel = true, atalhoCaixa = true, ordemCaixa = 2),
            ProdutoApi(id = "2", nome = "Americano", preco = 3.0, disponivel = true, atalhoCaixa = true, ordemCaixa = 1),
            ProdutoApi(id = "3", nome = "Espresso", preco = 2.5, disponivel = true, atalhoCaixa = true, ordemCaixa = 1),
            ProdutoApi(id = "4", nome = "Hidden", preco = 4.0, disponivel = true, atalhoCaixa = false, ordemCaixa = 0),
            ProdutoApi(id = "5", nome = "Sold Out", preco = 4.0, disponivel = false, atalhoCaixa = true, ordemCaixa = 0)
        )

        val sorted = sortQuickTillShortcuts(products)
        assertEquals(listOf("2", "3", "1"), sorted.map { it.id })
    }

    @Test
    fun hardwareBarcodeBuffer_readsEan13AndIgnoresShortOrStaleInput() {
        val buffer = HardwareBarcodeBuffer(timeoutMs = 1000L, minLength = 3)

        // Rapid scan of EAN-13
        var now = 1000L
        for (ch in "5449000000996") {
            assertTrue(buffer.onChar(ch, now))
            now += 20L
        }
        assertEquals("5449000000996", buffer.onEnter(now))
        // Buffer cleared after Enter
        assertNull(buffer.onEnter(now + 10L))

        // Control chars ignored and short codes rejected
        assertFalse(buffer.onChar('\n', now))
        buffer.onChar('1', now)
        buffer.onChar('2', now + 10L)
        assertNull(buffer.onEnter(now + 20L))

        // Stale prefix cleared after timeout
        buffer.onChar('9', 5000L)
        buffer.onChar('8', 5010L)
        buffer.onChar('7', 7000L)
        buffer.onChar('6', 7010L)
        buffer.onChar('5', 7020L)
        assertEquals("765", buffer.onEnter(7030L))

        // Manual clear discards buffered chars
        buffer.onChar('1', 8000L)
        buffer.onChar('2', 8010L)
        buffer.onChar('3', 8020L)
        buffer.clear()
        assertNull(buffer.onEnter(8030L))
    }

    @Test
    fun moveQuickBoardItem_reordersAndReindexesCleanly() {
        val items = listOf(
            ProdutoApi(id = "a", nome = "Espresso", preco = 2.5, ordemCaixa = 0),
            ProdutoApi(id = "b", nome = "Latte", preco = 3.5, ordemCaixa = 1),
            ProdutoApi(id = "c", nome = "Mocha", preco = 3.9, ordemCaixa = 2),
            ProdutoApi(id = "d", nome = "Croissant", preco = 2.8, ordemCaixa = 3)
        )

        val movedForward = moveQuickBoardItem(items, fromIndex = 0, toIndex = 2)
        assertEquals(listOf("b", "c", "a", "d"), movedForward.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), movedForward.map { it.ordemCaixa })

        val movedBack = moveQuickBoardItem(movedForward, fromIndex = 3, toIndex = 1)
        assertEquals(listOf("b", "d", "c", "a"), movedBack.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), movedBack.map { it.ordemCaixa })

        assertEquals(items, moveQuickBoardItem(items, fromIndex = -1, toIndex = 1))
        assertEquals(items, moveQuickBoardItem(items, fromIndex = 1, toIndex = 99))
        assertEquals(items, moveQuickBoardItem(items, fromIndex = 2, toIndex = 2))
    }
}

