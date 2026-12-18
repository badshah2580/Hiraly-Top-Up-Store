package com.example.ui.store

sealed interface StoreError {
    data object Offline : StoreError
    data object ServerError : StoreError
    data object SecurityError : StoreError
}

sealed interface StoreCommand {
    data class Load(val target: String) : StoreCommand
    data object Reload : StoreCommand
}

data class StoreUiState(
    val isSplashVisible: Boolean = true,
    val isLoading: Boolean = true,
    val loadProgress: Int = 10,
    val isPullRefreshing: Boolean = false,
    val isOnline: Boolean = true,
    val error: StoreError? = null,
)
