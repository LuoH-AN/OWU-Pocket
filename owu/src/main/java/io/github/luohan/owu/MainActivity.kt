package io.github.luohan.owu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newoether.agora.ui.theme.ColorSchemePreset
import com.newoether.agora.ui.theme.colorSchemeForPreset
import io.github.luohan.owu.ui.OwuScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: OwuViewModel = viewModel()
            val state by vm.state.collectAsStateWithLifecycle()
            val dark = isSystemInDarkTheme()
            val colors = remember(dark) { colorSchemeForPreset(ColorSchemePreset.FOREST, isDark = dark) }
            MaterialTheme(colorScheme = colors) { OwuScreen(state, vm) }
        }
    }
}
