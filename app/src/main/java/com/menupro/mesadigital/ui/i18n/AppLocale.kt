package com.menupro.mesadigital.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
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
    val modulosAtivos: Map<String, Boolean> = DEFAULT_STORE_MODULES
) {
    val isEnglish: Boolean get() = idioma.startsWith("en", ignoreCase = true)
    val isTotemMode: Boolean get() = modoOperacao.equals("totem_pre_pago", ignoreCase = true)
    val javaLocale: Locale get() = if (isEnglish) Locale.UK else Locale("pt", "BR")
    fun isModuleEnabled(module: String): Boolean = modulosAtivos[module] != false
}

object AppLocaleManager {
    private val _state = MutableStateFlow(StoreLocaleState())
    val state: StateFlow<StoreLocaleState> = _state.asStateFlow()

    val current: StoreLocaleState get() = _state.value

    fun update(newState: StoreLocaleState) {
        _state.value = newState
    }

    fun setLanguageQuick(english: Boolean) {
        val cur = _state.value
        _state.value = if (english) {
            cur.copy(
                pais = "UK",
                idioma = "en-GB",
                moeda = "GBP",
                simboloMoeda = "£",
                fusoHorario = "Europe/London",
                metodosPagamento = listOf("credito", "debito", "dinheiro", "voucher")
            )
        } else {
            cur.copy(
                pais = "BR",
                idioma = "pt-BR",
                moeda = "BRL",
                simboloMoeda = "R$",
                fusoHorario = "America/Sao_Paulo",
                metodosPagamento = listOf("pix", "dinheiro", "credito", "debito", "voucher")
            )
        }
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
            "dinheiro" -> if (isEnglish) "Cash" else "Dinheiro"
            "credito" -> if (isEnglish) "Credit Card" else "Cartão de Crédito"
            "debito" -> if (isEnglish) "Debit Card" else "Cartão de Débito"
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

