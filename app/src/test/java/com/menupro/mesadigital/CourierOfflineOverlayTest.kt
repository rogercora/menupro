package com.menupro.mesadigital

import com.menupro.mesadigital.data.delivery.COURIER_ACTION_ARRIVED
import com.menupro.mesadigital.data.delivery.COURIER_ACTION_DELIVERED
import com.menupro.mesadigital.data.delivery.applyCourierOptimisticOverlay
import com.menupro.mesadigital.data.local.entity.CourierOutboxEntity
import com.menupro.mesadigital.network.CourierDashboardApi
import com.menupro.mesadigital.network.DeliveryRotaApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CourierOfflineOverlayTest {

    private fun sampleRoute(
        id: String,
        pagamentoNaEntrega: Boolean,
        statusPagamento: String
    ) = DeliveryRotaApi(
        id = id,
        pedidoId = "ped-$id",
        numeroPedido = 42,
        clienteNome = "Alice",
        enderecoEntrega = "10 High St",
        statusRota = "saiu_para_entrega",
        pagamentoNaEntrega = pagamentoNaEntrega,
        statusPagamento = statusPagamento,
        total = 18.50
    )

    @Test
    fun pendingArrivedMarksRouteAtDoor() {
        val dash = CourierDashboardApi(
            minhasEntregas = listOf(sampleRoute("r1", pagamentoNaEntrega = false, statusPagamento = "pago")),
            concluidasHoje = 2
        )
        val pending = listOf(
            CourierOutboxEntity(
                id = "k1",
                rotaId = "r1",
                action = COURIER_ACTION_ARRIVED,
                entregadorId = "c1",
                numeroPedido = 42,
                occurredAtIso = "2026-12-28T20:00:00Z",
                createdAtEpochMs = 1000L
            )
        )

        val result = applyCourierOptimisticOverlay(dash, pending)
        assertEquals(1, result.minhasEntregas.size)
        assertEquals("chegou_no_destino", result.minhasEntregas.first().statusRota)
        assertEquals(2, result.concluidasHoje)
    }

    @Test
    fun pendingDeliverPaidOrderMovesToCompletedCount() {
        val dash = CourierDashboardApi(
            minhasEntregas = listOf(sampleRoute("r1", pagamentoNaEntrega = false, statusPagamento = "pago")),
            concluidasHoje = 2
        )
        val pending = listOf(
            CourierOutboxEntity(
                id = "k2",
                rotaId = "r1",
                action = COURIER_ACTION_DELIVERED,
                entregadorId = "c1",
                numeroPedido = 42,
                occurredAtIso = "2026-12-28T20:01:00Z",
                createdAtEpochMs = 2000L
            )
        )

        val result = applyCourierOptimisticOverlay(dash, pending)
        assertTrue(result.minhasEntregas.isEmpty())
        assertTrue(result.aguardandoAcerto.isEmpty())
        assertEquals(3, result.concluidasHoje)
    }

    @Test
    fun pendingDeliverCashOnDeliveryMovesToPendingSettlement() {
        val dash = CourierDashboardApi(
            minhasEntregas = listOf(sampleRoute("r2", pagamentoNaEntrega = true, statusPagamento = "pendente")),
            concluidasHoje = 1
        )
        val pending = listOf(
            CourierOutboxEntity(
                id = "k3",
                rotaId = "r2",
                action = COURIER_ACTION_DELIVERED,
                entregadorId = "c1",
                numeroPedido = 42,
                occurredAtIso = "2026-12-28T20:02:00Z",
                createdAtEpochMs = 3000L
            )
        )

        val result = applyCourierOptimisticOverlay(dash, pending)
        assertTrue(result.minhasEntregas.isEmpty())
        assertEquals(1, result.aguardandoAcerto.size)
        assertEquals("retornando", result.aguardandoAcerto.first().statusRota)
        assertEquals(1, result.concluidasHoje)
    }
}

