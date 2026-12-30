package com.menupro.server.services

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

const val STOCK_CONFIDENT_THRESHOLD = 0.90
const val STOCK_LOW_THRESHOLD = 0.85

private val CODE_TAG_REGEX = Regex("^[A-Z0-9]{2,12}$")

val STOCK_CATEGORIES = setOf(
    "coffee", "dairy", "syrups", "packaging", "kitchen", "bakery", "drinks", "cleaning", "other"
)

val STOCK_DELIVERY_CONDITIONS = setOf("ok", "damaged", "rejected", "short")
val STOCK_BATCH_STATUSES = setOf("active", "consumed", "discarded")

data class RestockCalc(
    val neededCountUnits: Double,
    val orderQty: Double,
    val estimatedCost: Double,
    val belowMin: Boolean
)

data class ReconcileProductInput(
    val id: String,
    val codeTag: String,
    val hasHandwrittenTag: Boolean,
    val allowOpenFraction: Boolean
)

data class AiShelfItemRaw(
    val codeTag: String,
    val identificationBasis: String,
    val visibleClosedUnits: Double,
    val openBoxDetected: Boolean,
    val openFractionEstimate: Double,
    val occlusionSuspected: Boolean,
    val estimatedHiddenUnits: Double,
    val confidence: Double,
    val evidence: String
)

data class AiShelfResult(
    val items: List<AiShelfItemRaw>,
    val unmatchedTagsSeen: List<String>,
    val imageQualityIssues: List<String>
)

data class ReconciledReading(
    val closedUnits: Double,
    val openFraction: Double,
    val hiddenUnitsEstimate: Double,
    val confidence: Double,
    val occlusionWarning: Boolean,
    val openBoxDetected: Boolean,
    val evidence: String,
    val status: String, // "confirmed" | "needs_review"
    val reasons: List<String>
)

data class ReconcileOutput(
    val readings: Map<String, ReconciledReading>,
    val unknownCodes: List<String>
)

fun roundDouble(value: Double, decimals: Int): Double {
    if (!value.isFinite()) return 0.0
    return BigDecimal.valueOf(value)
        .setScale(decimals, RoundingMode.HALF_UP)
        .toDouble()
}

fun clampDouble(value: Double, minVal: Double, maxVal: Double): Double {
    if (!value.isFinite()) return minVal
    return min(maxVal, max(minVal, value))
}

fun normalizeCodeTag(raw: String): String? {
    val clean = raw.trim().uppercase()
    return clean.takeIf { CODE_TAG_REGEX.matches(it) }
}

fun canManageStock(perfil: String): Boolean {
    return perfil == "admin" || perfil == "gerente"
}

fun canAccessStock(perfil: String, acessoEstoque: Boolean): Boolean {
    if (canManageStock(perfil)) return true
    if (perfil == "cliente_mesa" || perfil == "super_admin" || perfil == "admin_rede") return false
    return acessoEstoque
}

private val zoneJson = Json { ignoreUnknownKeys = true }

fun parseAllowedZoneIds(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        zoneJson.parseToJsonElement(raw).jsonArray
            .mapNotNull { it.jsonPrimitive.content.trim().takeIf { s -> s.isNotEmpty() } }
            .filter { it == "*" || runCatching { UUID.fromString(it) }.isSuccess }
            .distinct()
    }.getOrDefault(emptyList())
}

fun serializeAllowedZoneIds(zoneIds: List<String>?): String? {
    if (zoneIds == null) return null
    val cleaned = zoneIds.map { it.trim() }
        .filter { it == "*" || runCatching { UUID.fromString(it) }.isSuccess }
        .distinct()
    return if ("*" in cleaned) {
        zoneJson.encodeToString(listOf("*"))
    } else {
        zoneJson.encodeToString(cleaned)
    }
}

fun filterZonesForUser(
    allZoneIds: List<String>,
    perfil: String,
    acessoEstoque: Boolean,
    allowedZoneIds: List<String>
): Set<String> {
    if (canManageStock(perfil)) return allZoneIds.toSet()
    if (!acessoEstoque) return emptySet()
    if ("*" in allowedZoneIds) return allZoneIds.toSet()
    val allowedSet = allowedZoneIds.toSet()
    return allZoneIds.filter { it in allowedSet }.toSet()
}

/**
 * Deterministic restock math — AI never decides purchase quantities.
 */
fun computeRestock(
    targetStock: Double,
    safetyMargin: Double,
    minStock: Double,
    conversionFactor: Double,
    roundUpOrder: Boolean,
    unitCost: Double,
    totalCounted: Double
): RestockCalc {
    val factor = if (conversionFactor > 0.0) conversionFactor else 1.0
    val counted = max(0.0, totalCounted)
    val needed = max(0.0, roundDouble((targetStock + safetyMargin) - counted, 4))

    var orderQty = 0.0
    if (needed > 0.0) {
        val raw = needed / factor
        orderQty = if (roundUpOrder) {
            // Avoid floating point noise turning 2.0000000001 into 3
            ceil(roundDouble(raw, 6))
        } else {
            ceil(roundDouble(raw * 100.0, 6)) / 100.0
        }
    }

    return RestockCalc(
        neededCountUnits = needed,
        orderQty = orderQty,
        estimatedCost = roundDouble(orderQty * max(0.0, unitCost), 2),
        belowMin = counted < minStock
    )
}

/**
 * Validates raw vision output against the zone's closed catalogue and applies
 * human-in-the-loop review thresholds.
 */
fun reconcileShelfReading(
    result: AiShelfResult,
    products: List<ReconcileProductInput>
): ReconcileOutput {
    val byCode = products.associateBy { it.codeTag.trim().uppercase() }
    val readings = LinkedHashMap<String, ReconciledReading>()
    val dupes = mutableSetOf<String>()
    val unknownCodes = mutableListOf<String>()

    for (raw in result.items) {
        val code = raw.codeTag.trim().uppercase()
        val product = byCode[code]
        if (product == null) {
            unknownCodes.add(raw.codeTag)
            continue
        }

        val openAllowed = product.allowOpenFraction
        val hidden = roundDouble(clampDouble(raw.estimatedHiddenUnits, 0.0, 10_000.0), 3)
        val openDetected = openAllowed && raw.openBoxDetected
        val reasons = mutableListOf<String>()
        if (product.hasHandwrittenTag && raw.identificationBasis == "shape_and_colour") {
            reasons.add("no_code_read")
        }

        val candidate = ReconciledReading(
            closedUnits = roundDouble(clampDouble(raw.visibleClosedUnits, 0.0, 10_000.0), 3),
            openFraction = if (openDetected) roundDouble(clampDouble(raw.openFractionEstimate, 0.0, 1.0), 3) else 0.0,
            hiddenUnitsEstimate = hidden,
            confidence = roundDouble(clampDouble(raw.confidence, 0.0, 1.0), 3),
            occlusionWarning = raw.occlusionSuspected || hidden > 0.0,
            openBoxDetected = openDetected,
            evidence = raw.evidence.take(200),
            status = "needs_review",
            reasons = reasons
        )

        val prev = readings[product.id]
        if (prev != null) {
            dupes.add(product.id)
            val keep = if (candidate.confidence >= prev.confidence) candidate else prev
            val mergedReasons = (prev.reasons + candidate.reasons).distinct()
            readings[product.id] = keep.copy(
                occlusionWarning = prev.occlusionWarning || candidate.occlusionWarning,
                openBoxDetected = prev.openBoxDetected || candidate.openBoxDetected,
                reasons = mergedReasons
            )
        } else {
            readings[product.id] = candidate
        }
    }

    val finalized = LinkedHashMap<String, ReconciledReading>()
    for ((productId, r) in readings) {
        val reasons = r.reasons.toMutableSet()
        if (r.confidence < STOCK_LOW_THRESHOLD) {
            reasons.add("low_confidence")
        } else if (r.confidence < STOCK_CONFIDENT_THRESHOLD) {
            reasons.add("moderate_confidence")
        }
        if (r.occlusionWarning) reasons.add("occlusion")
        if (r.openBoxDetected) reasons.add("open_box")
        if (productId in dupes) reasons.add("duplicate_reading")

        val list = reasons.toList()
        finalized[productId] = r.copy(
            reasons = list,
            status = if (list.isEmpty()) "confirmed" else "needs_review"
        )
    }

    return ReconcileOutput(readings = finalized, unknownCodes = unknownCodes)
}

/**
 * Classifies batch expiry date relative to today (in store timezone).
 */
fun classifyExpiry(expiryDate: LocalDate?, today: LocalDate): String {
    if (expiryDate == null) return "none"
    val days = ChronoUnit.DAYS.between(today, expiryDate)
    return when {
        days < 0L -> "expired"
        days <= 3L -> "expiring_soon"
        days <= 14L -> "upcoming"
        else -> "ok"
    }
}

fun csvEscape(value: Any?): String {
    val s = value?.toString().orEmpty()
    val neutralized = if (s.isNotEmpty() && s[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
        "'$s"
    } else {
        s
    }
    return if (neutralized.contains(',') || neutralized.contains('"') || neutralized.contains('\n') || neutralized.contains('\r')) {
        "\"${neutralized.replace("\"", "\"\"")}\""
    } else {
        neutralized
    }
}

