package com.example.ui.store

import android.app.Activity
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.store.components.ErrorOverlay
import com.example.ui.store.components.SplashOverlay
import com.example.ui.theme.HiralyMagenta
import com.example.ui.theme.HiralyMagentaBright
import com.example.ui.theme.HiralyObsidian
import com.example.ui.theme.HiralyObsidianCard
import com.example.ui.theme.HiralyViolet
import kotlin.math.roundToInt

@Composable
fun StoreScreen(
    viewModel: StoreViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var webViewRef by remember { mutableStateOf<StoreWebView?>(null) }
    var pullProgress by remember { mutableFloatStateOf(0f) }
    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    // Zero-permission system photo/document picker for payment proof uploads
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        if (callback != null) {
            callback.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
        }
    }

    LaunchedEffect(viewModel, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        viewModel.commands.collect { command ->
            when (command) {
                is StoreCommand.Load -> wv.loadUrl(command.target)
                is StoreCommand.Reload -> wv.reload()
            }
        }
    }

    // Native back navigation: returns inside app history, double-back to exit from home
    BackHandler {
        if (webViewRef?.canGoBack() == true) {
            webViewRef?.goBack()
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackPressTime < 2000L) {
                (context as? Activity)?.finish()
            } else {
                lastBackPressTime = now
                Toast.makeText(
                    context,
                    context.getString(R.string.press_back_again_exit),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = webViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> wv.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    wv.onPause()
                    CookieManager.getInstance().flush()
                }
                Lifecycle.Event.ON_STOP -> CookieManager.getInstance().flush()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    // 100% pure full-screen native app canvas — zero browser chrome, zero URLs, seamless obsidian bars
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HiralyObsidian),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.ime),
        ) {
            AndroidView(
                factory = { ctx ->
                    StoreWebView(
                        context = ctx,
                        onPullDistanceChanged = { progress -> pullProgress = progress },
                        onPullTriggered = { viewModel.onPullToRefresh() },
                    ).also { wv ->
                        configureStoreWebView(
                            webView = wv,
                            context = ctx,
                            onPageStarted = viewModel::onPageStarted,
                            onProgressChanged = viewModel::onProgressChanged,
                            onPageFinished = viewModel::onPageFinished,
                            onMainFrameError = viewModel::onMainFrameError,
                            onSecurityError = viewModel::onSecurityError,
                            onFileChooserRequested = { callback, mimeTypes ->
                                pendingFileCallback?.onReceiveValue(null)
                                pendingFileCallback = callback
                                runCatching {
                                    fileChooserLauncher.launch(mimeTypes)
                                }.onFailure {
                                    pendingFileCallback?.onReceiveValue(null)
                                    pendingFileCallback = null
                                    Toast.makeText(
                                        ctx,
                                        ctx.getString(R.string.file_upload_failed),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                        webViewRef = wv
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("hiraly_app_view"),
            )

            // Ultra-thin 2dp neon magenta shimmer loader while switching pages
            AnimatedVisibility(
                visible = uiState.isLoading && uiState.error == null && !uiState.isSplashVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                val fraction = (uiState.loadProgress.coerceIn(6, 100)) / 100f
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(2.dp)
                        .background(
                            brush = Brush.horizontalGradient(
                                colors = listOf(HiralyViolet, HiralyMagenta, HiralyMagentaBright)
                            )
                        )
                        .testTag("page_loading_line")
                )
            }

            // Sleek dark obsidian pull-to-refresh spinner
            val showPullIndicator = pullProgress > 0.14f || uiState.isPullRefreshing
            if (showPullIndicator) {
                val offsetY =
                    if (uiState.isPullRefreshing) 18 else (pullProgress * 44f).roundToInt() - 28
                Surface(
                    shape = CircleShape,
                    color = HiralyObsidianCard,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset { IntOffset(x = 0, y = offsetY.dp.roundToPx()) }
                        .size(40.dp)
                        .testTag("pull_refresh_indicator"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (uiState.isPullRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = HiralyMagenta,
                                trackColor = Color.White.copy(alpha = 0.12f),
                            )
                        } else {
                            CircularProgressIndicator(
                                progress = { pullProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = HiralyMagenta,
                                trackColor = Color.White.copy(alpha = 0.12f),
                            )
                        }
                    }
                }
            }

            // Clean offline/error recovery screen — zero URLs or browser buttons
            val currentError = uiState.error
            if (currentError != null) {
                ErrorOverlay(
                    error = currentError,
                    onRetry = viewModel::retry,
                )
            }
        }

        // Branded Hiraly launch splash fading out seamlessly into the live app
        SplashOverlay(
            visible = uiState.isSplashVisible,
            progress = uiState.loadProgress,
        )
    }
}
