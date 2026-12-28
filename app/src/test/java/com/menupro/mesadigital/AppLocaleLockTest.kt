package com.menupro.mesadigital

import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AppLocaleLockTest {

    @Test
    fun `brazil store defaults to portuguese and formats in BRL`() {
        AppLocaleManager.applyCountryLock("BR")
        val state = AppLocaleManager.current
        assertTrue(state.isBrazil)
        assertFalse(state.isUk)
        assertFalse(state.isEnglish)
        val formatted = AppLocaleManager.formatCurrency(10.5, state)
        assertTrue("Expected R$ in '$formatted'", formatted.contains("R$"))
        assertFalse("Did not expect £ in '$formatted'", formatted.contains("£"))
    }

    @Test
    fun `brazil customer english toggle changes UI language but keeps currency in BRL`() {
        AppLocaleManager.applyCountryLock("BR")
        AppLocaleManager.setCustomerEnglishOverride(true)
        val state = AppLocaleManager.current
        assertTrue(state.isBrazil)
        assertTrue(state.isEnglish)
        assertEquals("BRL", state.moeda)
        assertEquals("R$", state.simboloMoeda)
        val formatted = AppLocaleManager.formatCurrency(10.5, state)
        assertTrue("Expected R$ in '$formatted'", formatted.contains("R$"))
        assertFalse("Did not expect £ in '$formatted'", formatted.contains("£"))

        AppLocaleManager.setCustomerEnglishOverride(false)
        assertFalse(AppLocaleManager.current.isEnglish)
    }

    @Test
    fun `uk store stays locked to english and GBP ignoring customer override`() {
        AppLocaleManager.applyCountryLock("UK")
        AppLocaleManager.setCustomerEnglishOverride(false)
        val stateAfterFalse = AppLocaleManager.current
        assertTrue(stateAfterFalse.isUk)
        assertTrue(stateAfterFalse.isEnglish)
        assertFalse(stateAfterFalse.customerEnglishOverride)
        val formatted = AppLocaleManager.formatCurrency(10.5, stateAfterFalse)
        assertTrue("Expected £ in '$formatted'", formatted.contains("£"))
        assertFalse("Did not expect R$ in '$formatted'", formatted.contains("R$"))

        AppLocaleManager.setCustomerEnglishOverride(true)
        assertFalse(AppLocaleManager.current.customerEnglishOverride)
        assertTrue(AppLocaleManager.current.isEnglish)
    }

    @Test
    fun `applyCountryLock resets any active customer override`() {
        AppLocaleManager.applyCountryLock("BR")
        AppLocaleManager.setCustomerEnglishOverride(true)
        assertTrue(AppLocaleManager.current.customerEnglishOverride)

        AppLocaleManager.applyCountryLock("BR")
        assertFalse(AppLocaleManager.current.customerEnglishOverride)
        assertFalse(AppLocaleManager.current.isEnglish)
    }

    @Test
    fun `applyDeviceDefault follows OS language`() {
        AppLocaleManager.applyDeviceDefault(Locale.UK)
        assertTrue(AppLocaleManager.current.isUk)
        assertTrue(AppLocaleManager.current.isEnglish)

        AppLocaleManager.applyDeviceDefault(Locale("pt", "BR"))
        assertTrue(AppLocaleManager.current.isBrazil)
        assertFalse(AppLocaleManager.current.isEnglish)
    }
}

