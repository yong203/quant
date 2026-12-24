package io.github.yong203.quant

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.yong203.quant.monitor.Route
import io.github.yong203.quant.monitor.Screen
import io.github.yong203.quant.ui.GuideScreen
import io.github.yong203.quant.ui.MainScreen
import io.github.yong203.quant.ui.QuantTheme
import io.github.yong203.quant.ui.ScreenLock
import io.github.yong203.quant.ui.SettingsScreen
import io.github.yong203.quant.ui.SettingsViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val settingsViewModel: SettingsViewModel by viewModels()

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val app = application as QuantApp
        val settings = app.settings
        // 화면에서 벗어나면 웹소켓과 주기 조회가 모두 취소되고, 돌아오면 다시 시작한다.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { app.monitor.run() }
        }
        setContent {
            val screen by settings.screen.collectAsState()
            val cardView by settings.cardView.collectAsState()
            val cardOrder by settings.cardOrder.collectAsState()
            val cardStocks by settings.cardStocks.collectAsState()
            val listOpen by settings.listOpen.collectAsState()
            val selectedStock by settings.selectedStock.collectAsState()
            val keepScreenOn by settings.keepScreenOn.collectAsState()
            val view = LocalView.current
            SideEffect { view.keepScreenOn = keepScreenOn }

            var showSettings by rememberSaveable { mutableStateOf(false) }
            var showGuide by rememberSaveable { mutableStateOf(false) }
            var from by rememberSaveable { mutableStateOf<Screen?>(null) }
            val lock = rememberSaveable(saver = ScreenLock.Saver) { ScreenLock() }
            val route = Route(screen, from)
            val go = { next: Route ->
                from = next.from
                settings.setScreen(next.screen)
            }
            BackHandler(enabled = route.from != null) { route.back()?.let(go) }
            BackHandler(enabled = showSettings) { showSettings = false }
            BackHandler(enabled = showGuide) { showGuide = false }

            QuantTheme {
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
                    } else if (showGuide) {
                        GuideScreen(onBack = { showGuide = false }, modifier = modifier)
                    } else {
                        MainScreen(
                            monitor = app.monitor,
                            watchlist = app.watchlist,
                            catalog = app.catalog,
                            screen = screen,
                            onScreenChange = { go(Route(it)) },
                            onOpenStock = { symbol ->
                                settings.setSelectedStock(symbol)
                                go(route.openStock())
                            },
                            cardView = cardView,
                            onCardViewChange = settings::setCardView,
                            cardOrder = cardOrder,
                            onCardOrderChange = settings::setCardOrder,
                            cardStocks = cardStocks,
                            onCardStocksChange = settings::setCardStocks,
                            listOpen = listOpen,
                            onListOpenChange = settings::setListOpen,
                            selected = selectedStock,
                            onSelect = settings::setSelectedStock,
                            onOpenGuide = { showGuide = true },
                            onOpenSettings = { showSettings = true },
                            lock = lock,
                            // 잠글 때 시스템 막대를 숨겨도 화면이 움직이지 않도록 그 자리를 비워 둔다.
                            // 키보드가 떠도 카드 배치가 바뀌지 않도록, 키보드는 입력칸이 있는 곳에서만 피한다.
                            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)),
                        )
                    }
                }
            }
        }
    }
}
