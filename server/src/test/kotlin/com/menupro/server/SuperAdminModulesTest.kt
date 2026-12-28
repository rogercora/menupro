package com.menupro.server

import com.menupro.server.plugins.ALL_STORE_MODULES
import com.menupro.server.plugins.STORE_MANAGED_PERFIS
import com.menupro.server.plugins.StorePresets
import com.menupro.server.plugins.VALID_PERFIS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SuperAdminModulesTest {

    @Test
    fun `store managed profiles exclude super_admin while valid profiles include it`() {
        assertFalse("super_admin" in STORE_MANAGED_PERFIS)
        assertTrue("admin" in STORE_MANAGED_PERFIS)
        assertTrue("super_admin" in VALID_PERFIS)
    }

    @Test
    fun `normalizeModules defaults missing keys to true and ignores unknown keys`() {
        val normalized = StorePresets.normalizeModules(
            mapOf(
                "delivery" to false,
                "reservas" to false,
                "unknown_module" to false
            )
        )
        assertEquals(ALL_STORE_MODULES.size, normalized.size)
        assertFalse(normalized["delivery"]!!)
        assertFalse(normalized["reservas"]!!)
        assertTrue(normalized["cozinha"]!!)
        assertTrue(normalized["mesas"]!!)
        assertTrue(normalized["avaliacoes"]!!)
        assertTrue(normalized["impressora"]!!)
        assertFalse("unknown_module" in normalized)
    }

    @Test
    fun `presets configure expected modes and modules`() {
        val full = StorePresets.byCode("restaurante_completo")
        assertNotNull(full)
        assertEquals("mesa_pos_pago", full.modoOperacao)
        assertTrue(full.modulosAtivos.values.all { it })

        val cafe = StorePresets.byCode("cafeteria_totem")
        assertNotNull(cafe)
        assertEquals("totem_pre_pago", cafe.modoOperacao)
        assertEquals(0, cafe.quantidadeMesasSugerida)
        assertFalse(cafe.modulosAtivos["delivery"]!!)
        assertFalse(cafe.modulosAtivos["reservas"]!!)
        assertTrue(cafe.modulosAtivos["cozinha"]!!)
        assertTrue(cafe.modulosAtivos["fidelidade"]!!)
        assertTrue(cafe.modulosAtivos["impressora"]!!)

        val delivery = StorePresets.byCode("delivery_express")
        assertNotNull(delivery)
        assertEquals("mesa_pos_pago", delivery.modoOperacao)
        assertTrue(delivery.modulosAtivos["delivery"]!!)
        assertFalse(delivery.modulosAtivos["mesas"]!!)
        assertFalse(delivery.modulosAtivos["kiosk"]!!)
    }

    @Test
    fun `parseModulesFromIntegracoes handles missing or malformed JSON safely`() {
        val empty = StorePresets.parseModulesFromIntegracoes(null)
        assertTrue(empty.values.all { it })

        val malformed = StorePresets.parseModulesFromIntegracoes("{not-json")
        assertTrue(malformed.values.all { it })

        val parsed = StorePresets.parseModulesFromIntegracoes(
            """{"regiao":{"pais":"UK"},"modulos_ativos":{"delivery":false,"gorjetas":false,"fidelidade":true}}"""
        )
        assertFalse(parsed["delivery"]!!)
        assertFalse(parsed["gorjetas"]!!)
        assertTrue(parsed["fidelidade"]!!)
        assertTrue(parsed["cozinha"]!!)
    }
}

