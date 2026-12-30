package com.menupro.server

import com.menupro.server.plugins.ALL_STORE_MODULES
import com.menupro.server.plugins.USER_ASSIGNABLE_MODULES
import com.menupro.server.plugins.defaultUserModulesForRole
import com.menupro.server.routes.HospitalityCalcItem
import com.menupro.server.routes.canTransitionHospitalityStatus
import com.menupro.server.routes.computeHospitalityTotals
import com.menupro.server.routes.isValidHhMm
import com.menupro.server.routes.normalizeHospitalitySlug
import com.menupro.server.routes.normalizeStringList
import com.menupro.server.routes.validateLeadTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HospitalityLogicTest {

    @Test
    fun `hospitality module key is registered for stores and assignable roles`() {
        assertTrue("hospitality" in ALL_STORE_MODULES)
        assertTrue("hospitality" in USER_ASSIGNABLE_MODULES)
        assertEquals(true, defaultUserModulesForRole("admin", false)["hospitality"])
        assertEquals(true, defaultUserModulesForRole("gerente", false)["hospitality"])
        assertEquals(false, defaultUserModulesForRole("cheff", false)["hospitality"])
        assertEquals(false, defaultUserModulesForRole("colaborador", false)["hospitality"])
    }

    @Test
    fun `slug normalization produces clean ASCII URL slugs`() {
        assertEquals("london-met-cafe", normalizeHospitalitySlug("  London Mét Café!! "))
        assertEquals("hospitality", normalizeHospitalitySlug("   "))
    }

    @Test
    fun `lead time check enforces configured minimum notice hours`() {
        val zone = ZoneId.of("Europe/London")
        val now = Instant.parse("2026-06-10T10:00:00Z") // 11:00 BST
        assertTrue(isValidHhMm("11:00"))
        assertFalse(isValidHhMm("25:00"))

        // 24h lead time -> event next day at 12:00 passes, 10:30 fails
        assertTrue(validateLeadTime(LocalDate.of(2026, 6, 11), "12:00", zone, 24, now))
        assertFalse(validateLeadTime(LocalDate.of(2026, 6, 11), "10:30", zone, 24, now))
        // 0h lead time still rejects past events
        assertFalse(validateLeadTime(LocalDate.of(2026, 6, 10), "09:00", zone, 0, now))
    }

    @Test
    fun `hospitality totals combine packages extras adjustments and delivery fee cleanly`() {
        val totals = computeHospitalityTotals(
            items = listOf(
                HospitalityCalcItem(quantidade = 25, precoUnitario = 12.50), // 312.50
                HospitalityCalcItem(quantidade = 2, precoUnitario = 24.00)   // 48.00
            ),
            ajusteValor = -10.50,
            taxaEntregaMontagem = 15.00
        )
        assertEquals(360.50, totals.subtotal, 0.001)
        assertEquals(365.00, totals.totalFinal, 0.001)

        val floorZero = computeHospitalityTotals(
            items = listOf(HospitalityCalcItem(1, 10.0)),
            ajusteValor = -50.0,
            taxaEntregaMontagem = 0.0
        )
        assertEquals(0.0, floorZero.totalFinal, 0.001)
    }

    @Test
    fun `status transition enforces operational staff boundaries vs managers`() {
        // Operational coordinator can progress confirmed -> preparing -> serving -> completed
        assertTrue(canTransitionHospitalityStatus("confirmed", "preparing", isManager = false))
        assertTrue(canTransitionHospitalityStatus("preparing", "serving", isManager = false))
        assertTrue(canTransitionHospitalityStatus("serving", "completed", isManager = false))

        // Operational staff cannot send quotes or cancel events
        assertFalse(canTransitionHospitalityStatus("quote_requested", "quote_sent", isManager = false))
        assertFalse(canTransitionHospitalityStatus("confirmed", "cancelled", isManager = false))

        // Managers can manage quotes and cancel
        assertTrue(canTransitionHospitalityStatus("quote_requested", "quote_sent", isManager = true))
        assertTrue(canTransitionHospitalityStatus("quote_sent", "confirmed", isManager = true))
        assertTrue(canTransitionHospitalityStatus("confirmed", "cancelled", isManager = true))
    }

    @Test
    fun `equipment checklist deduplicates and trims items`() {
        val clean = normalizeStringList(listOf(" Thermal Flask ", "Trays", "thermal flask", "  "))
        assertEquals(listOf("Thermal Flask", "Trays"), clean)
    }
}
