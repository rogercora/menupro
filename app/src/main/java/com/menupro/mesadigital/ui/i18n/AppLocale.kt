package com.menupro.mesadigital.ui.i18n

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.NumberFormat
import java.util.Locale

val ALL_STORE_MODULES = listOf(
    "mesas",
    "cozinha",
    "delivery",
    "reservas",
    "fidelidade",
    "gorjetas",
    "kiosk",
    "relatorios",
    "avaliacoes",
    "impressora",
    "estoque",
    "compras",
    "hospitality"
)

val DEFAULT_STORE_MODULES: Map<String, Boolean> = ALL_STORE_MODULES.associateWith { true }

data class KioskColorOption(
    val hex: String,
    val labelPt: String,
    val labelEn: String
)

val KIOSK_COLOR_PALETTE: List<KioskColorOption> = listOf(
    KioskColorOption("#EA580C", "Laranja Terracota", "Terracotta Orange"),
    KioskColorOption("#F97316", "Laranja Vibrante", "Bright Orange"),
    KioskColorOption("#DC2626", "Vermelho Gourmet", "Gourmet Red"),
    KioskColorOption("#B91C1C", "Carmesim", "Deep Crimson"),
    KioskColorOption("#D97706", "Âmbar Dourado", "Warm Amber"),
    KioskColorOption("#EAB308", "Amarelo Ouro", "Golden Yellow"),
    KioskColorOption("#15803D", "Verde Esmeralda", "Emerald Green"),
    KioskColorOption("#16A34A", "Verde Fresco", "Fresh Green"),
    KioskColorOption("#006241", "Verde Café", "Café Forest"),
    KioskColorOption("#0F766E", "Verde Petróleo", "Deep Teal"),
    KioskColorOption("#0891B2", "Ciano", "Coastal Cyan"),
    KioskColorOption("#0284C7", "Azul Oceano", "Ocean Blue"),
    KioskColorOption("#1D4ED8", "Azul Royal", "Royal Blue"),
    KioskColorOption("#B45309", "Bronze Café", "Espresso Bronze"),
    KioskColorOption("#78350F", "Marrom Expresso", "Dark Espresso"),
    KioskColorOption("#18181B", "Grafite Premium", "Charcoal Graphite")
)

private val KIOSK_HEX_REGEX = Regex("^#[0-9A-F]{6}$")

fun normalizeKioskHexInput(raw: String?): String? {
    val trimmed = raw?.trim()?.uppercase().orEmpty()
    if (trimmed.isEmpty()) return null
    val normalized = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
    return normalized.takeIf { KIOSK_HEX_REGEX.matches(it) }
}

fun parseKioskHexColor(hex: String?, fallbackHex: String = "#EA580C"): Long {
    val safeFallback = normalizeKioskHexInput(fallbackHex) ?: "#EA580C"
    val candidate = normalizeKioskHexInput(hex) ?: safeFallback
    val rgb = candidate.removePrefix("#").toLong(16)
    return 0xFF000000L or rgb
}

fun isLightKioskColor(argb: Long): Boolean {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
    return luminance > 0.62
}

fun kioskColor(hex: String?, fallbackHex: String = "#EA580C"): Color =
    Color(parseKioskHexColor(hex, fallbackHex))

fun kioskOnColor(hex: String?, fallbackHex: String = "#EA580C"): Color =
    if (isLightKioskColor(parseKioskHexColor(hex, fallbackHex))) Color(0xFF18181B) else Color.White

data class ProductTagOption(
    val code: String,
    val labelPt: String,
    val labelEn: String,
    val shortCode: String = ""
)

val UK_14_ALLERGENS: List<ProductTagOption> = listOf(
    ProductTagOption("celery", "Aipo", "Celery"),
    ProductTagOption("gluten", "Glúten", "Gluten"),
    ProductTagOption("crustaceans", "Crustáceos", "Crustaceans"),
    ProductTagOption("eggs", "Ovos", "Eggs"),
    ProductTagOption("fish", "Peixe", "Fish"),
    ProductTagOption("lupin", "Tremoço", "Lupin"),
    ProductTagOption("milk", "Leite", "Milk"),
    ProductTagOption("molluscs", "Moluscos", "Molluscs"),
    ProductTagOption("mustard", "Mostarda", "Mustard"),
    ProductTagOption("nuts", "Castanhas / Nozes", "Tree Nuts"),
    ProductTagOption("peanuts", "Amendoim", "Peanuts"),
    ProductTagOption("sesame", "Gergelim", "Sesame"),
    ProductTagOption("soya", "Soja", "Soya"),
    ProductTagOption("sulphites", "Sulfitos", "Sulphites")
)

val DIETARY_TAG_OPTIONS: List<ProductTagOption> = listOf(
    ProductTagOption("vegetarian", "Vegetariano", "Vegetarian", "V"),
    ProductTagOption("vegan", "Vegano", "Vegan", "VG"),
    ProductTagOption("gluten_free", "Sem Glúten", "Gluten-Free", "GF"),
    ProductTagOption("halal", "Halal", "Halal", "Halal")
)

fun allergenLabel(code: String, isEnglish: Boolean): String {
    val found = UK_14_ALLERGENS.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }
    return if (found != null) {
        if (isEnglish) found.labelEn else found.labelPt
    } else {
        code
    }
}

fun dietaryTagOption(code: String): ProductTagOption? =
    DIETARY_TAG_OPTIONS.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }

data class StoreLocaleState(
    val pais: String = "BR",
    val idioma: String = "pt-BR",
    val moeda: String = "BRL",
    val simboloMoeda: String = "R$",
    val fusoHorario: String = "America/Sao_Paulo",
    val nomeEstabelecimento: String = "MesaDigital Pro",
    val mensagemRodapeTicket: String = "Obrigado pela preferencia!",
    val metodosPagamento: List<String> = listOf("pix", "dinheiro", "credito", "debito", "voucher"),
    val gorjetaPadraoSugerida: Int = 10,
    val permiteDescontoMaximoPercentual: Double = 20.0,
    val modoOperacao: String = "mesa_pos_pago",
    val totemPermitirPagarNoCaixa: Boolean = true,
    val totemUsarMesasEatIn: Boolean = true,
    val totemTerminalProvedor: String = "demo_contactless",
    val totemTerminalId: String = "",
    val totemOrientacao: String = "horizontal",
    val totemLogoUrl: String = "",
    val totemCorDestaque: String = "#EA580C",
    val totemCorBotaoPrincipal: String = "#15803D",
    val totemTituloEspera: String = "",
    val totemSubtituloEspera: String = "",
    val totemImagensEspera: List<String> = emptyList(),
    val totemMostrarBannerTopo: Boolean = false,
    val totemTextoBannerTopo: String = "",
    val totemMostrarTelaTipoPedido: Boolean = true,
    val totemTempoInatividadeSegundos: Int = 60,
    val totemMostrarAbaDestaque: Boolean = true,
    val totemNomeAbaDestaque: String = "",
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES,
    val userPerfil: String = "",
    val userName: String = "",
    val userCargoNome: String = "",
    val userModulosPermitidos: Map<String, Boolean> = emptyMap(),
    val estoqueZonasPermitidas: List<String> = emptyList(),
    val customerEnglishOverride: Boolean = false
) {
    val isBrazil: Boolean get() = pais.equals("BR", ignoreCase = true)
    val isUk: Boolean get() = pais.equals("UK", ignoreCase = true)
    val isEnglish: Boolean get() = if (isBrazil) customerEnglishOverride else idioma.startsWith("en", ignoreCase = true)
    val isTotemMode: Boolean get() = modoOperacao.equals("totem_pre_pago", ignoreCase = true)
    val isKioskVertical: Boolean get() = isTotemMode && totemOrientacao.equals("vertical", ignoreCase = true)
    /** Currency formatting always follows store currency/country, never customer UI language override. */
    val javaLocale: Locale get() = if (moeda.equals("GBP", ignoreCase = true) || isUk) Locale.UK else Locale("pt", "BR")
    fun isModuleEnabled(module: String): Boolean = modulosAtivos[module] != false
    fun isUserModuleEnabled(module: String): Boolean {
        if (!isModuleEnabled(module)) return false
        if (userPerfil.equals("admin", ignoreCase = true)) return true
        return userModulosPermitidos[module] ?: true
    }
}

val USER_ASSIGNABLE_MODULES = listOf(
    "cozinha",
    "mesas",
    "caixa",
    "delivery",
    "reservas",
    "relatorios",
    "estoque",
    "compras",
    "hospitality"
)

fun defaultUserModulesForRole(role: String, legacyAcessoEstoque: Boolean = false): Map<String, Boolean> {
    return when (role.trim().lowercase()) {
        "admin", "gerente" -> USER_ASSIGNABLE_MODULES.associateWith { true }
        "cheff" -> mapOf(
            "cozinha" to true,
            "mesas" to false,
            "caixa" to false,
            "delivery" to false,
            "reservas" to false,
            "relatorios" to false,
            "estoque" to legacyAcessoEstoque,
            "compras" to false,
            "hospitality" to false
        )
        "garcom" -> mapOf(
            "cozinha" to true,
            "mesas" to true,
            "caixa" to false,
            "delivery" to false,
            "reservas" to true,
            "relatorios" to false,
            "estoque" to legacyAcessoEstoque,
            "compras" to false,
            "hospitality" to false
        )
        "caixa" -> mapOf(
            "cozinha" to false,
            "mesas" to true,
            "caixa" to true,
            "delivery" to true,
            "reservas" to true,
            "relatorios" to false,
            "estoque" to legacyAcessoEstoque,
            "compras" to false,
            "hospitality" to false
        )
        "entregador" -> mapOf(
            "cozinha" to false,
            "mesas" to false,
            "caixa" to false,
            "delivery" to true,
            "reservas" to false,
            "relatorios" to false,
            "estoque" to legacyAcessoEstoque,
            "compras" to false,
            "hospitality" to false
        )
        "colaborador" -> mapOf(
            "cozinha" to false,
            "mesas" to false,
            "caixa" to false,
            "delivery" to false,
            "reservas" to false,
            "relatorios" to false,
            "estoque" to legacyAcessoEstoque,
            "compras" to false,
            "hospitality" to false
        )
        else -> USER_ASSIGNABLE_MODULES.associateWith { false }
    }
}

object AppLocaleManager {
    private val _state = MutableStateFlow(StoreLocaleState())
    val state: StateFlow<StoreLocaleState> = _state.asStateFlow()

    val current: StoreLocaleState get() = _state.value

    fun update(newState: StoreLocaleState) {
        val cur = _state.value
        val keepPerfil = newState.userPerfil.ifBlank { cur.userPerfil }
        val keepUserName = newState.userName.ifBlank { cur.userName }
        val keepCargoNome = newState.userCargoNome.ifBlank { cur.userCargoNome }
        val keepUserMods = newState.userModulosPermitidos.ifEmpty { cur.userModulosPermitidos }
        val keepUserZones = newState.estoqueZonasPermitidas.ifEmpty { cur.estoqueZonasPermitidas }
        _state.value = newState.copy(
            userPerfil = keepPerfil,
            userName = keepUserName,
            userCargoNome = keepCargoNome,
            userModulosPermitidos = keepUserMods,
            estoqueZonasPermitidas = keepUserZones,
            customerEnglishOverride = if (newState.isBrazil) newState.customerEnglishOverride else false
        )
    }

    fun applyUserPermissions(
        perfil: String,
        userName: String = "",
        cargoNome: String = "",
        modulosPermitidos: Map<String, Boolean>,
        estoqueZonasPermitidas: List<String>
    ) {
        _state.value = _state.value.copy(
            userPerfil = perfil,
            userName = userName.ifBlank { _state.value.userName },
            userCargoNome = cargoNome,
            userModulosPermitidos = modulosPermitidos,
            estoqueZonasPermitidas = estoqueZonasPermitidas
        )
    }

    /** Locks session locale strictly to BR or UK (clears any customer English override). */
    fun applyCountryLock(pais: String) {
        val cur = _state.value
        val isUk = pais.trim().equals("UK", ignoreCase = true)
        _state.value = if (isUk) {
            cur.copy(
                pais = "UK",
                idioma = "en-GB",
                moeda = "GBP",
                simboloMoeda = "£",
                fusoHorario = "Europe/London",
                metodosPagamento = listOf("credito", "debito", "dinheiro", "voucher"),
                customerEnglishOverride = false
            )
        } else {
            cur.copy(
                pais = "BR",
                idioma = "pt-BR",
                moeda = "BRL",
                simboloMoeda = "R$",
                fusoHorario = "America/Sao_Paulo",
                metodosPagamento = listOf("pix", "dinheiro", "credito", "debito", "voucher"),
                customerEnglishOverride = false
            )
        }
    }

    /** Applies the device OS language for logged-out Login screen and clears user permissions. */
    fun applyDeviceDefault(deviceLocale: Locale = Locale.getDefault()) {
        val isPt = deviceLocale.language.startsWith("pt", ignoreCase = true)
        applyCountryLock(if (isPt) "BR" else "UK")
        _state.value = _state.value.copy(
            userPerfil = "",
            userName = "",
            userCargoNome = "",
            userModulosPermitidos = emptyMap(),
            estoqueZonasPermitidas = emptyList()
        )
    }

    /** Customer-only English preview toggle allowed strictly inside Brazil stores (prices remain in R$). */
    fun setCustomerEnglishOverride(english: Boolean) {
        val cur = _state.value
        if (!cur.isBrazil) return
        _state.value = cur.copy(customerEnglishOverride = english)
    }

    /** Reserved strictly for the Super-Admin dashboard UI language toggle. */
    fun setLanguageQuick(english: Boolean) {
        applyCountryLock(if (english) "UK" else "BR")
    }

    fun formatCurrency(value: Double): String = formatCurrency(value, current)

    fun formatCurrency(value: Double, localeState: StoreLocaleState): String {
        val formatter = NumberFormat.getCurrencyInstance(localeState.javaLocale)
        return formatter.format(value)
    }

    fun t(pt: String, en: String): String = if (current.isEnglish) en else pt

    fun paymentMethodLabel(code: String, isEnglish: Boolean = current.isEnglish): String =
        when (code.trim().lowercase()) {
            "pix" -> "PIX"
            "dinheiro", "cash" -> if (isEnglish) "Cash" else "Dinheiro"
            "card", "chip_pin" -> if (isEnglish) "Card (Chip & Pin)" else "Cartão"
            "credito", "cartao_credito" -> when {
                current.isUk -> "Card"
                isEnglish -> "Credit Card"
                else -> "Cartão de Crédito"
            }
            "debito", "cartao_debito" -> when {
                current.isUk -> "Card"
                isEnglish -> "Debit Card"
                else -> "Cartão de Débito"
            }
            "voucher" -> "Voucher"
            else -> code.replaceFirstChar { it.uppercase() }
        }
}

val LocalAppLocale = staticCompositionLocalOf { StoreLocaleState() }

@Composable
fun t(pt: String, en: String): String = if (LocalAppLocale.current.isEnglish) en else pt

@Composable
fun formatMoney(value: Double): String = AppLocaleManager.formatCurrency(value, LocalAppLocale.current)

@Composable
fun currencySymbol(): String = LocalAppLocale.current.simboloMoeda

/**
 * Discrete customer language pill shown ONLY on BR stores (Mesa/Totem) so tourists
 * can read the menu in English while prices stay strictly in R$.
 * Hidden completely on UK stores.
 */
@Composable
fun CustomerBrLanguageToggle(modifier: Modifier = Modifier) {
    val locale = LocalAppLocale.current
    if (!locale.isBrazil) return
    val isEnglish = locale.isEnglish
    Surface(
        modifier = modifier,
        color = Color(0xFF1F1F1F).copy(alpha = 0.85f),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(modifier = Modifier.padding(3.dp)) {
            TextButton(
                onClick = { AppLocaleManager.setCustomerEnglishOverride(false) },
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (!isEnglish) Color(0xFFFF6B35) else Color.Transparent,
                    contentColor = if (!isEnglish) Color(0xFF1A1A1A) else Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text("🇧🇷 PT", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(
                onClick = { AppLocaleManager.setCustomerEnglishOverride(true) },
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (isEnglish) Color(0xFFFF6B35) else Color.Transparent,
                    contentColor = if (isEnglish) Color(0xFF1A1A1A) else Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text("🇬🇧 EN", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

