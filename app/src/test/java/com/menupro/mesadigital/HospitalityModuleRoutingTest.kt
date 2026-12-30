package com.menupro.mesadigital

import com.menupro.mesadigital.data.model.UserProfile
import com.menupro.mesadigital.ui.i18n.ALL_STORE_MODULES
import com.menupro.mesadigital.ui.i18n.StoreLocaleState
import com.menupro.mesadigital.ui.i18n.USER_ASSIGNABLE_MODULES
import com.menupro.mesadigital.ui.i18n.defaultUserModulesForRole
import com.menupro.mesadigital.ui.navigation.Routes
import com.menupro.mesadigital.ui.navigation.resolveStaffStartRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HospitalityModuleRoutingTest {

    @Test
    fun `hospitality module is registered in store and user modules`() {
        assertTrue("hospitality" in ALL_STORE_MODULES)
        assertTrue("hospitality" in USER_ASSIGNABLE_MODULES)
        assertEquals(true, defaultUserModulesForRole("gerente")["hospitality"])
        assertEquals(false, defaultUserModulesForRole("colaborador")["hospitality"])
    }

    @Test
    fun `single hospitality module staff opens hospitality screen directly`() {
        val state = StoreLocaleState(
            userPerfil = "colaborador",
            modulosAtivos = ALL_STORE_MODULES.associateWith { true },
            userModulosPermitidos = defaultUserModulesForRole("colaborador") + mapOf("hospitality" to true)
        )
        assertEquals(Routes.HOSPITALITY, resolveStaffStartRoute(state, UserProfile.COLABORADOR))
    }

    @Test
    fun `multi-module hospitality plus kitchen opens staff hub`() {
        val state = StoreLocaleState(
            userPerfil = "colaborador",
            modulosAtivos = ALL_STORE_MODULES.associateWith { true },
            userModulosPermitidos = defaultUserModulesForRole("colaborador") + mapOf("hospitality" to true, "cozinha" to true)
        )
        assertEquals(Routes.STAFF_HOME, resolveStaffStartRoute(state, UserProfile.COLABORADOR))
        assertFalse(state.isUserModuleEnabled("compras"))
    }
}

