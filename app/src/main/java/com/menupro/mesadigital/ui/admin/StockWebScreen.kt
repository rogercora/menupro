package com.menupro.mesadigital.ui.admin

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.ui.i18n.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject

data class StockWebBootstrapState(
    val ready: Boolean = false,
    val baseUrl: String = "",
    val sessionJson: String = "",
    val error: String? = null
)

@HiltViewModel
class StockWebViewModel @Inject constructor(
    private val authDataStore: AuthDataStore,
    private val apiClient: ApiClient
) : ViewModel() {

    private val _state = MutableStateFlow(StockWebBootstrapState())
    val state: StateFlow<StockWebBootstrapState> = _state.asStateFlow()

    init {
        loadSession()
    }

    fun loadSession() {
        viewModelScope.launch {
            try {
                val baseUrl = apiClient.getEffectiveBaseUrl().trimEnd('/')
                val token = authDataStore.getToken().orEmpty()
                val refreshToken = authDataStore.getRefreshToken().orEmpty()
                val userId = authDataStore.getUserId().orEmpty()
                val userName = authDataStore.getUserName().orEmpty()
                val perfil = authDataStore.getUserProfile().orEmpty()
                val lojaId = authDataStore.getLojaId().orEmpty()
                val isNetOwner = authDataStore.isNetworkOwner()

                val userObj = JSONObject().apply {
                    put("id", userId)
                    put("nome", userName)
                    put("email", "")
                    put("perfil", perfil.ifBlank { "admin" })
                    put("lojaId", lojaId)
                    put("isNetworkOwner", isNetOwner)
                    put("acessoEstoque", true)
                }
                val sessionObj = JSONObject().apply {
                    put("token", token)
                    if (refreshToken.isNotBlank()) put("refreshToken", refreshToken)
                    put("usuario", userObj)
                }

                _state.value = StockWebBootstrapState(
                    ready = token.isNotBlank() && baseUrl.isNotBlank(),
                    baseUrl = baseUrl,
                    sessionJson = sessionObj.toString(),
                    error = if (token.isBlank()) "Sessão expirada" else null
                )
            } catch (e: Exception) {
                _state.value = StockWebBootstrapState(
                    ready = false,
                    error = e.message ?: "Erro ao abrir Estoque"
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockWebScreen(
    onNavigateBack: () -> Unit,
    viewModel: StockWebViewModel = hiltViewModel()
) {
    val bootstrap by viewModel.state.collectAsState()
    var pageLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    LaunchedEffect(Unit) {
        viewModel.loadSession()
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        t("Estoque & Compras", "Stock & Purchasing"),
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = t("Voltar", "Back")
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = t("Atualizar", "Refresh")
                        )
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
                .background(Color(0xFF0F1115))
                .padding(padding)
        ) {
            if (bootstrap.ready) {
                val targetUrl = "${bootstrap.baseUrl}/app/?tab=stock"
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = true
                            settings.mediaPlaybackRequiresUserGesture = false

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean = false

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val sessionLiteral = JSONObject.quote(bootstrap.sessionJson)
                                    val targetLiteral = JSONObject.quote(targetUrl)
                                    val script = """
                                        (function() {
                                          try {
                                            var desired = $sessionLiteral;
                                            var cur = localStorage.getItem('md_session');
                                            var hasStock = !!document.querySelector('[data-tab="stock"], .stk-subtabs');
                                            if (cur !== desired || !hasStock) {
                                              var parsedCur = cur ? JSON.parse(cur) : null;
                                              var parsedNew = JSON.parse(desired);
                                              if (!parsedCur || parsedCur.token !== parsedNew.token) {
                                                localStorage.setItem('md_session', desired);
                                                localStorage.removeItem('md_api_base');
                                                window.location.replace($targetLiteral);
                                                return;
                                              }
                                            }
                                          } catch (e) {}
                                        })();
                                    """.trimIndent()
                                    view?.evaluateJavascript(script, null)
                                    pageLoading = false
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: PermissionRequest?) {
                                    request?.grant(request.resources)
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    filePathCallback: ValueCallback<Array<Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    pendingFileCallback?.onReceiveValue(null)
                                    pendingFileCallback = filePathCallback
                                    filePickerLauncher.launch(arrayOf("image/*"))
                                    return true
                                }
                            }

                            webViewRef = this
                            loadUrl(targetUrl)
                        }
                    }
                )
            } else if (bootstrap.error != null) {
                Text(
                    text = bootstrap.error.orEmpty(),
                    color = Color(0xFFFCA5A5),
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (pageLoading || (!bootstrap.ready && bootstrap.error == null)) {
                CircularProgressIndicator(
                    color = Color(0xFFF97316),
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

