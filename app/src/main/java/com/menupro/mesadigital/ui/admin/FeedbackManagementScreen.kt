package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.FeedbackSummaryApi
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FeedbackUiState(
    val isLoading: Boolean = false,
    val summary: FeedbackSummaryApi? = null,
    val error: String? = null
)

@HiltViewModel
class FeedbackManagementViewModel @Inject constructor(
    private val apiClient: ApiClient,
    private val realtimeClient: RealtimeClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(FeedbackUiState())
    val uiState: StateFlow<FeedbackUiState> = _uiState.asStateFlow()

    init {
        loadFeedback()
        viewModelScope.launch {
            realtimeClient.events.collect { event ->
                if (event.type == "feedback_received") {
                    loadFeedback()
                }
            }
        }
    }

    fun loadFeedback() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val resp = apiClient.getFeedbackSummary()
            if (resp.success && resp.data != null) {
                _uiState.value = FeedbackUiState(isLoading = false, summary = resp.data)
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = resp.error ?: AppLocaleManager.t("Erro ao carregar avaliações", "Failed to load reviews")
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: FeedbackManagementViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appLocale = LocalAppLocale.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Avaliações dos Clientes", "Customer Reviews"), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Voltar", "Back"))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadFeedback() }) {
                        Icon(Icons.Default.Refresh, contentDescription = t("Atualizar", "Refresh"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF1A1A1A), Color(0xFF121212))
                    )
                )
                .padding(padding)
        ) {
            val summary = uiState.summary
            when {
                uiState.isLoading && summary == null -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color(0xFFFFB300)
                    )
                }
                uiState.error != null && summary == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(uiState.error.orEmpty(), color = Color.LightGray)
                        Button(onClick = { viewModel.loadFeedback() }) {
                            Text(t("Tentar novamente", "Try again"))
                        }
                    }
                }
                summary == null || summary.totalAvaliacoes == 0 -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFB300).copy(alpha = 0.4f),
                            modifier = Modifier.size(64.dp)
                        )
                        Text(t("Nenhuma avaliação recebida ainda", "No reviews received yet"), color = Color.Gray, fontSize = 16.sp)
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(t("Média Geral", "Overall Average"), color = Color.Gray, fontSize = 12.sp)
                                        Text(
                                            text = "★ %.1f".format(appLocale.javaLocale, summary.mediaNotas),
                                            color = Color(0xFFFFD700),
                                            fontSize = 36.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = t("${summary.totalAvaliacoes} avaliação(ões)", "${summary.totalAvaliacoes} review(s)"),
                                            color = Color.White.copy(alpha = 0.75f),
                                            fontSize = 12.sp
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        (5 downTo 1).forEach { star ->
                                            val count = summary.distribuicao[star] ?: 0
                                            val fraction = if (summary.totalAvaliacoes > 0) {
                                                count.toFloat() / summary.totalAvaliacoes.toFloat()
                                            } else 0f
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    "$star★",
                                                    color = Color(0xFFFFD700),
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.width(24.dp)
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(8.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(Color.White.copy(alpha = 0.1f))
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxHeight()
                                                            .fillMaxWidth(fraction)
                                                            .background(Color(0xFFFFB300))
                                                    )
                                                }
                                                Text(
                                                    count.toString(),
                                                    color = Color.LightGray,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.width(24.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        items(summary.feedbacks, key = { it.id }) { fb ->
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "★".repeat(fb.nota) + "☆".repeat((5 - fb.nota).coerceAtLeast(0)),
                                            color = Color(0xFFFFD700),
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(fb.createdAt, color = Color.Gray, fontSize = 12.sp)
                                    }
                                    val orderWord = t("Pedido", "Order")
                                    val tableWord = t("Mesa", "Table")
                                    Text(
                                        text = buildString {
                                            fb.numeroPedido?.let { append("$orderWord #$it") }
                                            fb.mesaNumero?.let {
                                                if (isNotEmpty()) append(" • ")
                                                append("$tableWord $it")
                                            }
                                            fb.clienteNome?.let {
                                                if (isNotEmpty()) append(" • ")
                                                append(it)
                                            }
                                        },
                                        color = Color.White.copy(alpha = 0.75f),
                                        fontSize = 13.sp
                                    )
                                    if (!fb.comentario.isNullOrBlank()) {
                                        Text(
                                            text = fb.comentario,
                                            color = Color.White,
                                            fontSize = 14.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

