package com.example.ui.store

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StoreConfig
import com.example.util.NetworkMonitor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class StoreViewModel(application: Application) : AndroidViewModel(application) {

    private val networkMonitor = NetworkMonitor(application)

    private val _uiState = MutableStateFlow(StoreUiState())
    val uiState: StateFlow<StoreUiState> = _uiState.asStateFlow()

    private val _commands = Channel<StoreCommand>(Channel.BUFFERED)
    val commands: Flow<StoreCommand> = _commands.receiveAsFlow()

    private var lastLoadedEndpoint: String = StoreConfig.BACKEND_ENDPOINT
    private var initialLoadDispatched = false

    init {
        val online = networkMonitor.isCurrentlyOnline()
        _uiState.update {
            it.copy(
                isOnline = online,
                error = if (!online) StoreError.Offline else null,
                isSplashVisible = online,
                isLoading = online,
            )
        }
        initialLoadDispatched = true
        if (online) {
            viewModelScope.launch {
                _commands.send(StoreCommand.Load(StoreConfig.BACKEND_ENDPOINT))
            }
        }

        // Auto-recover seamlessly when connection comes back
        viewModelScope.launch {
            networkMonitor.isOnlineFlow.collect { isNowOnline ->
                val wasOffline = !_uiState.value.isOnline
                val showingOffline = _uiState.value.error is StoreError.Offline
                _uiState.update { it.copy(isOnline = isNowOnline) }
                if (isNowOnline && (wasOffline || showingOffline) && initialLoadDispatched) {
                    _uiState.update { it.copy(error = null, isLoading = true, loadProgress = 12) }
                    _commands.send(StoreCommand.Load(lastLoadedEndpoint))
                }
            }
        }

        // Never hang on the splash screen on very slow mobile connections
        viewModelScope.launch {
            delay(3200L)
            _uiState.update { it.copy(isSplashVisible = false) }
        }
    }

    fun onPageStarted(url: String) {
        if (url.startsWith("https://")) {
            lastLoadedEndpoint = url
        }
        _uiState.update {
            it.copy(isLoading = true, error = null)
        }
    }

    fun onProgressChanged(progress: Int) {
        val clamped = progress.coerceIn(0, 100)
        _uiState.update { state ->
            state.copy(
                loadProgress = clamped,
                isLoading = clamped < 100,
                isPullRefreshing = if (clamped >= 100) false else state.isPullRefreshing,
                isSplashVisible = if (clamped >= 85) false else state.isSplashVisible,
            )
        }
    }

    fun onPageFinished(url: String) {
        if (url.startsWith("https://")) {
            lastLoadedEndpoint = url
        }
        _uiState.update {
            it.copy(
                isLoading = false,
                loadProgress = 100,
                isPullRefreshing = false,
                isSplashVisible = false,
            )
        }
    }

    fun onMainFrameError() {
        val online = networkMonitor.isCurrentlyOnline()
        _uiState.update {
            it.copy(
                isLoading = false,
                isPullRefreshing = false,
                isSplashVisible = false,
                error = if (online) StoreError.ServerError else StoreError.Offline,
            )
        }
    }

    fun onSecurityError() {
        _uiState.update {
            it.copy(
                isLoading = false,
                isPullRefreshing = false,
                isSplashVisible = false,
                error = StoreError.SecurityError,
            )
        }
    }

    fun retry() {
        if (!networkMonitor.isCurrentlyOnline()) {
            _uiState.update { it.copy(isOnline = false, error = StoreError.Offline) }
            return
        }
        _uiState.update { it.copy(error = null, isLoading = true, loadProgress = 12) }
        viewModelScope.launch {
            _commands.send(StoreCommand.Load(lastLoadedEndpoint))
        }
    }

    fun onPullToRefresh() {
        if (!networkMonitor.isCurrentlyOnline()) {
            _uiState.update {
                it.copy(isPullRefreshing = false, isOnline = false, error = StoreError.Offline)
            }
            return
        }
        _uiState.update { it.copy(isPullRefreshing = true, error = null) }
        viewModelScope.launch {
            _commands.send(StoreCommand.Reload)
        }
    }
}
