package com.menupro.mesadigital

import android.content.pm.ActivityInfo
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.ui.i18n.DIETARY_TAG_OPTIONS
import com.menupro.mesadigital.ui.i18n.KIOSK_COLOR_PALETTE
import com.menupro.mesadigital.ui.i18n.UK_14_ALLERGENS
import com.menupro.mesadigital.ui.i18n.allergenLabel
import com.menupro.mesadigital.ui.i18n.isLightKioskColor
import com.menupro.mesadigital.ui.i18n.normalizeKioskHexInput
import com.menupro.mesadigital.ui.i18n.parseKioskHexColor
import com.menupro.mesadigital.ui.mesa.KIOSK_FEATURED_TAB_ID
import com.menupro.mesadigital.ui.mesa.buildKioskItemNotes
import com.menupro.mesadigital.ui.mesa.resolveAttractSlides
import com.menupro.mesadigital.ui.mesa.resolveKioskHeadline
import com.menupro.mesadigital.ui.mesa.resolveKioskSidebarTabs
import com.menupro.mesadigital.ui.mesa.resolveKioskSubtitle
import com.menupro.mesadigital.ui.navigation.Routes
import com.menupro.mesadigital.ui.navigation.resolveDesiredOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KioskVisualLogicTest {

    @Test
    fun parseKioskHexColor_acceptsPaletteAndCustomHexWithFallbackOnInvalid() {
        assertEquals("#FFC72C", normalizeKioskHexInput("#ffc72c"))
        assertEquals("#006241", normalizeKioskHexInput("006241"))
        assertNull(normalizeKioskHexInput("#FFF"))
        assertNull(normalizeKioskHexInput("invalid"))

        assertEquals(0xFFEA580CL, parseKioskHexColor("#ea580c"))
        assertEquals(0xFFFFC72CL, parseKioskHexColor("#ffc72c", "#EA580C"))
        assertEquals(0xFF15803DL, parseKioskHexColor("invalid", "#15803D"))

        val forbiddenPurples = setOf("#9C27B0", "#7C3AED", "#673AB7", "#8E24AA", "#BA68C8")
        assertEquals(16, KIOSK_COLOR_PALETTE.size)
        assertTrue(KIOSK_COLOR_PALETTE.none { it.hex.uppercase() in forbiddenPurples })
    }

    @Test
    fun isLightKioskColor_returnsTrueForBrightColorsAndFalseForDark() {
        assertTrue(isLightKioskColor(0xFFFFC72CL)) // Bright yellow
        assertTrue(isLightKioskColor(0xFFEAB308L)) // Golden yellow
        assertFalse(isLightKioskColor(0xFF15803DL)) // Emerald green
        assertFalse(isLightKioskColor(0xFF18181BL)) // Charcoal
    }

    @Test
    fun resolveAttractSlides_prefersConfiguredAndFallsBackToProductPhotos() {
        val configured = listOf("https://cdn.example.com/a.webp", " ", "https://cdn.example.com/a.webp", "https://cdn.example.com/b.webp")
        val products = listOf("https://cdn.example.com/p1.webp", "https://cdn.example.com/p2.webp")

        assertEquals(
            listOf("https://cdn.example.com/a.webp", "https://cdn.example.com/b.webp"),
            resolveAttractSlides(configured, products)
        )

        val manyProducts = (1..7).map { "https://cdn.example.com/p$it.webp" }
        assertEquals(5, resolveAttractSlides(emptyList(), manyProducts).size)
        assertEquals(
            (1..5).map { "https://cdn.example.com/p$it.webp" },
            resolveAttractSlides(emptyList(), manyProducts)
        )
    }

    @Test
    fun resolveKioskHeadlineAndSubtitle_supportCustomAndRegionalDefaults() {
        assertEquals("ORDER & PAY HERE", resolveKioskHeadline("", isEnglish = true))
        assertEquals("PEÇA E PAGUE AQUI", resolveKioskHeadline("  ", isEnglish = false))
        assertEquals("FRESH DAILY", resolveKioskHeadline(" FRESH DAILY ", isEnglish = true))

        assertEquals("Fast, Fresh & Easy", resolveKioskSubtitle("", isEnglish = true))
        assertEquals("Rápido, fácil e sem fila", resolveKioskSubtitle("", isEnglish = false))
        assertEquals("Tap below", resolveKioskSubtitle("Tap below", isEnglish = false))
    }

    @Test
    fun resolveDesiredOrientation_defaultsToLandscapeAndSwitchesOnlyWhenVerticalSelected() {
        // Horizontal / blank default -> landscape
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveDesiredOrientation(Routes.KIOSK_ATTRACT, isTotemMode = true, totemOrientacao = "horizontal")
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveDesiredOrientation(Routes.KIOSK_ATTRACT, isTotemMode = true, totemOrientacao = "")
        )

        // Explicit vertical kiosk customer routes -> portrait
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            resolveDesiredOrientation(Routes.KIOSK_ATTRACT, isTotemMode = true, totemOrientacao = "vertical")
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            resolveDesiredOrientation(Routes.KIOSK_ORDER_TYPE, isTotemMode = true, totemOrientacao = "vertical")
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            resolveDesiredOrientation("${Routes.MENU}?mesa=0&totem=true", isTotemMode = true, totemOrientacao = "vertical")
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            resolveDesiredOrientation(Routes.CART, isTotemMode = true, totemOrientacao = "vertical")
        )

        // Staff screens & Table Service -> always landscape
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveDesiredOrientation(Routes.CASHIER, isTotemMode = true, totemOrientacao = "vertical")
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveDesiredOrientation(Routes.ADMIN_SETTINGS, isTotemMode = true, totemOrientacao = "vertical")
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveDesiredOrientation(Routes.MENU, isTotemMode = false, totemOrientacao = "vertical")
        )
    }

    @Test
    fun ukAllergensDietaryTags_andKioskSidebarTabs_behaveProperly() {
        assertEquals(14, UK_14_ALLERGENS.size)
        assertEquals(4, DIETARY_TAG_OPTIONS.size)
        assertEquals("Gluten", allergenLabel("gluten", isEnglish = true))
        assertEquals("Glúten", allergenLabel("gluten", isEnglish = false))

        val p1 = Product(id = "1", name = "Burger", description = "", price = 8.90, category = "Burgers", featured = true)
        val p2 = Product(id = "2", name = "Latte", description = "", price = 3.40, category = "Coffee", featured = false)
        val categories = listOf("Burgers", "Coffee")

        val withFeatured = resolveKioskSidebarTabs(listOf(p1, p2), categories, showFeaturedTab = true, customFeaturedLabel = "Offers", isEnglish = true)
        assertEquals(KIOSK_FEATURED_TAB_ID, withFeatured.first().id)
        assertEquals("Offers", withFeatured.first().label)
        assertEquals(listOf(KIOSK_FEATURED_TAB_ID, "Burgers", "Coffee"), withFeatured.map { it.id })

        val withoutFeaturedWhenEmpty = resolveKioskSidebarTabs(listOf(p2), categories, showFeaturedTab = true, customFeaturedLabel = "Offers", isEnglish = true)
        assertEquals(listOf("Burgers", "Coffee"), withoutFeaturedWhenEmpty.map { it.id })

        val withoutFeaturedWhenDisabled = resolveKioskSidebarTabs(listOf(p1, p2), categories, showFeaturedTab = false, customFeaturedLabel = "Offers", isEnglish = true)
        assertEquals(listOf("Burgers", "Coffee"), withoutFeaturedWhenDisabled.map { it.id })
    }

    @Test
    fun buildKioskItemNotes_formatsRemovedIngredientsAndOptionalNote() {
        assertNull(buildKioskItemNotes(emptyList(), "  ", isEnglish = true))
        assertEquals("No Onion, No Pickles", buildKioskItemNotes(listOf("Onion", "Pickles"), "", isEnglish = true))
        assertEquals("Sem Cebola • Bem passado", buildKioskItemNotes(listOf("Cebola"), " Bem passado ", isEnglish = false))
    }
}
