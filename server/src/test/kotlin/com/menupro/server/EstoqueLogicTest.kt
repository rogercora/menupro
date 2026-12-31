package com.menupro.server

import com.menupro.server.plugins.defaultUserModulesForRole
import com.menupro.server.plugins.resolveUserModulesMap
import com.menupro.server.services.AiShelfItemRaw
import com.menupro.server.services.AiShelfResult
import com.menupro.server.services.EstoqueVisionService
import com.menupro.server.services.InvoiceProductCandidate
import com.menupro.server.services.InvoiceSupplierCandidate
import com.menupro.server.services.ReconcileProductInput
import com.menupro.server.services.canAccessStock
import com.menupro.server.services.canManageStock
import com.menupro.server.services.classifyExpiry
import com.menupro.server.services.computeRestock
import com.menupro.server.services.csvEscape
import com.menupro.server.services.filterZonesForUser
import com.menupro.server.services.normalizeCodeTag
import com.menupro.server.services.parseAllowedZoneIds
import com.menupro.server.services.reconcileShelfReading
import com.menupro.server.services.serializeAllowedZoneIds
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EstoqueLogicTest {

    @Test
    fun `computeRestock rounds up order units cleanly and avoids floating point over-rounding`() {
        val exact = computeRestock(
            targetStock = 12.0000000006,
            safetyMargin = 0.0,
            minStock = 4.0,
            conversionFactor = 6.0,
            roundUpOrder = true,
            unitCost = 14.40,
            totalCounted = 0.0
        )
        assertEquals(2.0, exact.orderQty)
        assertEquals(28.80, exact.estimatedCost)
        assertTrue(exact.belowMin)

        val partial = computeRestock(
            targetStock = 18.0,
            safetyMargin = 2.0,
            minStock = 6.0,
            conversionFactor = 6.0,
            roundUpOrder = true,
            unitCost = 14.40,
            totalCounted = 7.0
        )
        assertEquals(13.0, partial.neededCountUnits)
        assertEquals(3.0, partial.orderQty)
        assertEquals(43.20, partial.estimatedCost)
        assertFalse(partial.belowMin)

        val zeroNeed = computeRestock(
            targetStock = 10.0,
            safetyMargin = 2.0,
            minStock = 4.0,
            conversionFactor = 6.0,
            roundUpOrder = true,
            unitCost = 10.0,
            totalCounted = 15.0
        )
        assertEquals(0.0, zeroNeed.neededCountUnits)
        assertEquals(0.0, zeroNeed.orderQty)
        assertEquals(0.0, zeroNeed.estimatedCost)
    }

    @Test
    fun `reconcileShelfReading applies thresholds, flags occlusion, open box, missing code, and duplicates`() {
        val products = listOf(
            ReconcileProductInput("p1", "DA01", hasHandwrittenTag = false, allowOpenFraction = false),
            ReconcileProductInput("p2", "CF01", hasHandwrittenTag = true, allowOpenFraction = true),
            ReconcileProductInput("p3", "SY01", hasHandwrittenTag = false, allowOpenFraction = false)
        )

        val result = AiShelfResult(
            items = listOf(
                // Confirmed: >= 0.90 and no flags
                AiShelfItemRaw("DA01", "printed_label", 4.0, false, 0.0, false, 0.0, 0.95, "4 sealed cartons"),
                // Needs review: handwritten tag not read + open box + moderate confidence
                AiShelfItemRaw("CF01", "shape_and_colour", 1.0, true, 0.5, false, 0.0, 0.87, "Looks like coffee box"),
                // Duplicate reading with occlusion
                AiShelfItemRaw("SY01", "printed_label", 2.0, false, 0.0, false, 0.0, 0.92, "2 bottles"),
                AiShelfItemRaw("SY01", "printed_label", 2.0, false, 0.0, true, 1.0, 0.78, "1 behind"),
                // Unknown code ignored
                AiShelfItemRaw("ZZ99", "printed_label", 5.0, false, 0.0, false, 0.0, 0.99, "Extra")
            ),
            unmatchedTagsSeen = listOf("XX01"),
            imageQualityIssues = emptyList()
        )

        val reconciled = reconcileShelfReading(result, products)
        assertEquals(listOf("ZZ99"), reconciled.unknownCodes)

        val r1 = reconciled.readings["p1"]!!
        assertEquals("confirmed", r1.status)
        assertTrue(r1.reasons.isEmpty())

        val r2 = reconciled.readings["p2"]!!
        assertEquals("needs_review", r2.status)
        assertTrue("no_code_read" in r2.reasons)
        assertTrue("open_box" in r2.reasons)
        assertTrue("moderate_confidence" in r2.reasons)
        assertEquals(0.5, r2.openFraction)

        val r3 = reconciled.readings["p3"]!!
        assertEquals("needs_review", r3.status)
        assertTrue("duplicate_reading" in r3.reasons)
        assertTrue("occlusion" in r3.reasons)
    }

    @Test
    fun `classifyExpiry buckets dates properly relative to store today`() {
        val today = LocalDate.of(2026, 12, 30)
        assertEquals("none", classifyExpiry(null, today))
        assertEquals("expired", classifyExpiry(today.minusDays(1), today))
        assertEquals("expiring_soon", classifyExpiry(today, today))
        assertEquals("expiring_soon", classifyExpiry(today.plusDays(3), today))
        assertEquals("upcoming", classifyExpiry(today.plusDays(4), today))
        assertEquals("upcoming", classifyExpiry(today.plusDays(14), today))
        assertEquals("ok", classifyExpiry(today.plusDays(15), today))
    }

    @Test
    fun `access permissions and code tag normalization behave safely`() {
        assertTrue(canManageStock("admin"))
        assertTrue(canManageStock("gerente"))
        assertFalse(canManageStock("cheff"))

        assertTrue(canAccessStock("admin", false))
        assertTrue(canAccessStock("gerente", false))
        assertTrue(canAccessStock("cheff", true))
        assertFalse(canAccessStock("cheff", false))
        assertFalse(canAccessStock("cliente_mesa", true))
        assertFalse(canAccessStock("super_admin", true))

        assertEquals("CF01", normalizeCodeTag("  cf01 "))
        assertNull(normalizeCodeTag("A"))
        assertNull(normalizeCodeTag("CF-01!"))
    }

    @Test
    fun `gemini fallback chain contains only verified real model names and excludes invalid 3x IDs`() {
        val models = EstoqueVisionService.GEMINI_FALLBACK_MODELS
        assertEquals(
            listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash", "gemini-flash-latest"),
            models
        )
        assertTrue(models.none { it.startsWith("gemini-3") })
    }

    @Test
    fun `csvEscape neutralizes formula injection`() {
        assertEquals("'=SUM(A1:A2)", csvEscape("=SUM(A1:A2)"))
        assertEquals("\"Milk, 1L\"", csvEscape("Milk, 1L"))
    }

    @Test
    fun `parse serialize and filterZonesForUser enforce strict whitelist for non-managers`() {
        val zA = UUID.randomUUID().toString()
        val zB = UUID.randomUUID().toString()
        val zC = UUID.randomUUID().toString()
        val allZones = listOf(zA, zB, zC)

        // Serialization strips invalid tokens and collapses "*" cleanly
        val rawValid = serializeAllowedZoneIds(listOf(zA, "not-a-uuid", zB, zA))
        assertEquals(listOf(zA, zB), parseAllowedZoneIds(rawValid))

        val rawAll = serializeAllowedZoneIds(listOf(zA, "*"))
        assertEquals(listOf("*"), parseAllowedZoneIds(rawAll))
        assertTrue(parseAllowedZoneIds("bad-json").isEmpty())

        // Admin & Gerente always see all zones
        assertEquals(allZones.toSet(), filterZonesForUser(allZones, "admin", false, emptyList()))
        assertEquals(allZones.toSet(), filterZonesForUser(allZones, "gerente", false, emptyList()))

        // Staff without stock access sees 0 zones even if list non-empty
        assertTrue(filterZonesForUser(allZones, "cheff", false, listOf("*")).isEmpty())

        // Staff with stock access but no assigned zones sees 0 zones (strict whitelist)
        assertTrue(filterZonesForUser(allZones, "cheff", true, emptyList()).isEmpty())

        // Staff assigned Zone A and Zone B only sees Zone A and Zone B
        assertEquals(setOf(zA, zB), filterZonesForUser(allZones, "cheff", true, listOf(zA, zB)))

        // Staff assigned "*" sees all zones
        assertEquals(allZones.toSet(), filterZonesForUser(allZones, "garcom", true, listOf("*")))
    }

    @Test
    fun `defaultUserModulesForRole and resolveUserModulesMap honor per-user overrides`() {
        val cheffDefaults = defaultUserModulesForRole("cheff", acessoEstoque = false)
        assertTrue(cheffDefaults["cozinha"] == true)
        assertTrue(cheffDefaults["estoque"] == false)
        assertTrue(cheffDefaults["relatorios"] == false)

        val overridden = resolveUserModulesMap(
            perfil = "cheff",
            acessoEstoque = true,
            rawJson = """{"cozinha":false,"relatorios":true}"""
        )
        assertEquals(false, overridden["cozinha"])
        assertEquals(true, overridden["relatorios"])
        assertEquals(true, overridden["estoque"])

        // Admin always keeps all assignable modules enabled
        val adminMods = resolveUserModulesMap(
            perfil = "admin",
            acessoEstoque = false,
            rawJson = """{"cozinha":false,"estoque":false}"""
        )
        assertTrue(adminMods.values.all { it })

        // Custom role ('colaborador') keeps purchasing ('compras') disabled unless explicitly enabled
        val kpDefaults = defaultUserModulesForRole("colaborador", acessoEstoque = true)
        assertEquals(true, kpDefaults["estoque"])
        assertEquals(false, kpDefaults["compras"])
        assertEquals(false, kpDefaults["cozinha"])
        assertEquals(false, kpDefaults["caixa"])
    }

    @Test
    fun `parseInvoiceResultJson matches supplier and products, separates unmatched items, and scrubs prices when purchase disabled`() {
        val suppliers = listOf(
            InvoiceSupplierCandidate("sup-1", "Bidfood UK"),
            InvoiceSupplierCandidate("sup-2", "Brakes Foodservice")
        )
        val products = listOf(
            InvoiceProductCandidate("prod-1", "CF01", "Coffee Beans 1kg", "Lavazza", "case", "bag"),
            InvoiceProductCandidate("prod-2", "MK02", "Semi-Skimmed Milk 2L", "Cravendale", "crate", "bottle")
        )
        val supByRef = mapOf("SUP1" to suppliers[0], "SUP2" to suppliers[1])
        val prodByTag = products.associateBy { it.codeTag }

        val rawJson = """
            ```json
            {
              "matched_supplier_ref": "SUP1",
              "supplier_name_raw": "BIDFOOD FOODSERVICE",
              "delivery_note_number": "DN-77412",
              "delivery_date": "2026-12-31",
              "temperature_c": 3.2,
              "matched_lines": [
                {
                  "code_tag": "CF01",
                  "raw_description": "LAVAZZA COFFEE BEANS 6X1KG",
                  "quantity": 2,
                  "unit_mode": "order",
                  "expiry_date": "2027-08-15",
                  "batch_lot": "L-902",
                  "condition": "ok",
                  "unit_price": 48.50,
                  "confidence": 0.94
                },
                {
                  "code_tag": "NOPE99",
                  "raw_description": "UNKNOWN SYRUP BOTTLE",
                  "quantity": 3,
                  "unit_mode": "count",
                  "expiry_date": "not-a-date",
                  "batch_lot": "",
                  "condition": "ok",
                  "unit_price": 6.20,
                  "confidence": 0.45
                }
              ],
              "unmatched_lines": [
                {
                  "raw_description": "OAT MILK BARISTA 1L X 12",
                  "quantity": 4,
                  "unit_label": "case",
                  "expiry_date": "2027-03-01",
                  "batch_lot": "OAT-11",
                  "unit_price": 19.80,
                  "confidence": 0.88
                }
              ],
              "warnings": ["Corner slightly shadowed"]
            }
            ```
        """.trimIndent()

        // When purchase permission is enabled -> unit prices are preserved
        val withPrices = EstoqueVisionService.parseInvoiceResultJson(
            rawText = rawJson,
            suppliersByRef = supByRef,
            allSuppliers = suppliers,
            productsByTag = prodByTag,
            includePrices = true
        )
        assertEquals("sup-1", withPrices.matchedSupplierId)
        assertEquals("DN-77412", withPrices.deliveryNoteNumber)
        assertEquals("2026-12-31", withPrices.deliveryDate)
        assertEquals(3.2, withPrices.temperatureC)
        assertEquals(1, withPrices.matchedLines.size)
        assertEquals("prod-1", withPrices.matchedLines.first().produtoId)
        assertEquals(48.50, withPrices.matchedLines.first().unitPrice)
        // Unknown matched code falls back cleanly to unmatchedLines with sanitized null date
        assertEquals(2, withPrices.unmatchedLines.size)
        assertNull(withPrices.unmatchedLines[0].expiryDate)
        assertEquals("OAT MILK BARISTA 1L X 12", withPrices.unmatchedLines[1].rawDescription)
        assertEquals(19.80, withPrices.unmatchedLines[1].unitPrice)

        // When purchase permission is disabled -> all unit prices are strictly scrubbed to null
        val noPrices = EstoqueVisionService.parseInvoiceResultJson(
            rawText = rawJson,
            suppliersByRef = supByRef,
            allSuppliers = suppliers,
            productsByTag = prodByTag,
            includePrices = false
        )
        assertNull(noPrices.matchedLines.first().unitPrice)
        assertTrue(noPrices.unmatchedLines.all { it.unitPrice == null })
    }
}

