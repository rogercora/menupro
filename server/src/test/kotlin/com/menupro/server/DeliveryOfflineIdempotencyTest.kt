package com.menupro.server

import com.menupro.server.routes.CourierTransitionDecision
import com.menupro.server.routes.evaluateCourierArrivalTransition
import com.menupro.server.routes.evaluateCourierDeliveryTransition
import com.menupro.server.routes.resolveOfflineActionInstant
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class DeliveryOfflineIdempotencyTest {

    @Test
    fun `arrival transition handles apply idempotent and conflict states`() {
        assertEquals(CourierTransitionDecision.APPLY, evaluateCourierArrivalTransition("saiu_para_entrega"))
        assertEquals(CourierTransitionDecision.ALREADY_APPLIED, evaluateCourierArrivalTransition("chegou_no_destino"))
        assertEquals(CourierTransitionDecision.ALREADY_APPLIED, evaluateCourierArrivalTransition("retornando"))
        assertEquals(CourierTransitionDecision.ALREADY_APPLIED, evaluateCourierArrivalTransition("concluida"))
        assertEquals(CourierTransitionDecision.CONFLICT, evaluateCourierArrivalTransition("aguardando"))
        assertEquals(CourierTransitionDecision.CONFLICT, evaluateCourierArrivalTransition("cancelada"))
    }

    @Test
    fun `delivery transition handles apply idempotent and conflict states`() {
        assertEquals(CourierTransitionDecision.APPLY, evaluateCourierDeliveryTransition("saiu_para_entrega"))
        assertEquals(CourierTransitionDecision.APPLY, evaluateCourierDeliveryTransition("chegou_no_destino"))
        assertEquals(CourierTransitionDecision.ALREADY_APPLIED, evaluateCourierDeliveryTransition("retornando"))
        assertEquals(CourierTransitionDecision.ALREADY_APPLIED, evaluateCourierDeliveryTransition("concluida"))
        assertEquals(CourierTransitionDecision.CONFLICT, evaluateCourierDeliveryTransition("aguardando"))
        assertEquals(CourierTransitionDecision.CONFLICT, evaluateCourierDeliveryTransition("cancelada"))
    }

    @Test
    fun `resolveOfflineActionInstant keeps recent valid ISO and clamps invalid bounds`() {
        val now = Instant.parse("2026-12-28T20:00:00Z")

        val validRecent = now.minusSeconds(180)
        assertEquals(validRecent, resolveOfflineActionInstant(validRecent.toString(), now))

        val slightFuture = now.plusSeconds(30)
        assertEquals(slightFuture, resolveOfflineActionInstant(slightFuture.toString(), now))

        val tooFarFuture = now.plusSeconds(120)
        assertEquals(now, resolveOfflineActionInstant(tooFarFuture.toString(), now))

        val tooFarPast = now.minusSeconds(90_000)
        assertEquals(now, resolveOfflineActionInstant(tooFarPast.toString(), now))

        assertEquals(now, resolveOfflineActionInstant(null, now))
        assertEquals(now, resolveOfflineActionInstant("   ", now))
        assertEquals(now, resolveOfflineActionInstant("not-a-timestamp", now))
    }
}

