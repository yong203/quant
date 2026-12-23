package io.github.yong203.quant

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import io.github.yong203.quant.ui.MainScreen
import io.github.yong203.quant.ui.SettingsScreen
import io.github.yong203.quant.ui.SettingsViewModel

class MainActivity : ComponentActivity() {
    private val settingsViewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val settings = (application as QuantApp).settings
        setContent {
            val keepScreenOn by settings.keepScreenOn.collectAsState()
            val view = LocalView.current
            SideEffect { view.keepScreenOn = keepScreenOn }

            var showSettings by rememberSaveable { mutableStateOf(false) }
            BackHandler(enabled = showSettings) { showSettings = false }

            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val modifier = Modifier.fillMaxSize().safeDrawingPadding()
                    if (showSettings) {
                        SettingsScreen(
                            viewModel = settingsViewModel,
                            keepScreenOn = keepScreenOn,
                            onKeepScreenOnChange = settings::setKeepScreenOn,
                            onBack = { showSettings = false },
                            modifier = modifier,
                        )
                    } else {
                        MainScreen(onOpenSettings = { showSettings = true }, modifier = modifier)
                    }
                }
            }
        }
    }
}
