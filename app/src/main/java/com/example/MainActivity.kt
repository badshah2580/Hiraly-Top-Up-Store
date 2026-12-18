package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.graphics.toArgb
import com.example.ui.store.StoreScreen
import com.example.ui.store.StoreViewModel
import com.example.ui.theme.HiralyObsidian
import com.example.ui.theme.HiralyTheme

class MainActivity : ComponentActivity() {

    private val storeViewModel: StoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val obsidian = HiralyObsidian.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(obsidian),
            navigationBarStyle = SystemBarStyle.dark(obsidian),
        )

        setContent {
            HiralyTheme {
                StoreScreen(viewModel = storeViewModel)
            }
        }
    }
}
