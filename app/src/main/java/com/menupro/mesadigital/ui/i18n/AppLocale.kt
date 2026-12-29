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
    "impressora"
)

val DEFAULT_STORE_MODULES: Map<String, Boolean> = ALL_STORE_MODULES.associateWith { true }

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
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES,
    val customerEnglishOverride: Boolean = false
) {
    val isBrazil: Boolean get() = pais.equals("BR", ignoreCase = true)
    val isUk: Boolean get() = pais.equals("UK", ignoreCase = true)
    val isEnglish: Boolean get() = if (isBrazil) customerEnglishOverride else idioma.startsWith("en", ignoreCase = true)
    val isTotemMode: Boolean get() = modoOperacao.equals("totem_pre_pago", ignoreCase = true)
    /** Currency formatting always follows store currency/country, never customer UI language override. */
    val javaLocale: Locale get() = if (moeda.equals("GBP", ignoreCase = true) || isUk) Locale.UK else Locale("pt", "BR")
    fun isModuleEnabled(module: String): Boolean = modulosAtivos[module] != false
}

object AppLocaleManager {
    private val _state = MutableStateFlow(StoreLocaleState())
    val state: StateFlow<StoreLocaleState> = _state.asStateFlow()

    val current: StoreLocaleState get() = _state.value

    fun update(newState: StoreLocaleState) {
        _state.value = newState.copy(
            customerEnglishOverride = if (newState.isBrazil) newState.customerEnglishOverride else false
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

    /** Applies the device OS language for logged-out Login screen. */
    fun applyDeviceDefault(deviceLocale: Locale = Locale.getDefault()) {
        val isPt = deviceLocale.language.startsWith("pt", ignoreCase = true)
        applyCountryLock(if (isPt) "BR" else "UK")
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

