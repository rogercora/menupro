package com.menupro.server

import com.menupro.server.routes.StoreSettingsDTO
import com.menupro.server.routes.UpdateStoreSettingsRequest
import com.menupro.server.routes.orgRegionDefaults
import com.menupro.server.routes.validateNetworkStoreCountryMatch
import com.menupro.server.routes.validateStoreRegionLock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RegionLanguageLockTest {

    private val brStore = StoreSettingsDTO(
        pais = "BR",
        idioma = "pt-BR",
        moeda = "BRL",
        simboloMoeda = "R$",
        fusoHorario = "America/Sao_Paulo"
    )

    private val ukStore = StoreSettingsDTO(
        pais = "UK",
        idioma = "en-GB",
        moeda = "GBP",
        simboloMoeda = "£",
        fusoHorario = "Europe/London"
    )

    @Test
    fun `store admin can save settings when region fields are omitted or identical`() {
        assertNull(validateStoreRegionLock(brStore, UpdateStoreSettingsRequest(nomeEstabelecimento = "Cafe BR")))
        assertNull(
            validateStoreRegionLock(
                ukStore,
                UpdateStoreSettingsRequest(
                    pais = "UK",
                    idioma = "en-GB",
                    moeda = "GBP",
                    simboloMoeda = "£",
                    fusoHorario = "Europe/London"
                )
            )
        )
    }

    @Test
    fun `store admin cannot change pais idioma moeda simbolo or fuso`() {
        assertNotNull(validateStoreRegionLock(brStore, UpdateStoreSettingsRequest(pais = "UK")))
        assertNotNull(validateStoreRegionLock(brStore, UpdateStoreSettingsRequest(idioma = "en-GB")))
        assertNotNull(validateStoreRegionLock(brStore, UpdateStoreSettingsRequest(moeda = "GBP")))
        assertNotNull(validateStoreRegionLock(brStore, UpdateStoreSettingsRequest(simboloMoeda = "£")))
        assertNotNull(validateStoreRegionLock(brStore, UpdateStoreSettingsRequest(fusoHorario = "Europe/London")))

        assertNotNull(validateStoreRegionLock(ukStore, UpdateStoreSettingsRequest(pais = "BR")))
        assertNotNull(validateStoreRegionLock(ukStore, UpdateStoreSettingsRequest(idioma = "pt-BR")))
        assertNotNull(validateStoreRegionLock(ukStore, UpdateStoreSettingsRequest(moeda = "BRL")))
    }

    @Test
    fun `network and store countries must match`() {
        assertNull(validateNetworkStoreCountryMatch("BR", "BR"))
        assertNull(validateNetworkStoreCountryMatch("UK", "uk"))
        assertNotNull(validateNetworkStoreCountryMatch("UK", "BR"))
        assertNotNull(validateNetworkStoreCountryMatch("BR", "UK"))
    }

    @Test
    fun `orgRegionDefaults returns strict currency and language per country`() {
        val uk = orgRegionDefaults("UK")
        assertEquals("UK", uk.pais)
        assertEquals("en-GB", uk.idioma)
        assertEquals("GBP", uk.moeda)
        assertEquals("£", uk.simboloMoeda)

        val br = orgRegionDefaults("BR")
        assertEquals("BR", br.pais)
        assertEquals("pt-BR", br.idioma)
        assertEquals("BRL", br.moeda)
        assertEquals("R$", br.simboloMoeda)
    }
}

