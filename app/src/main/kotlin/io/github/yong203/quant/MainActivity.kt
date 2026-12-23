package io.github.yong203.quant

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBars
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
import io.github.yong203.quant.ui.GuideScreen
import io.github.yong203.quant.ui.MainScreen
import io.github.yong203.quant.ui.QuantTheme
import io.github.yong203.quant.ui.SettingsScreen
import io.github.yong203.quant.ui.SettingsViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val settingsViewModel: SettingsViewModel by viewModels()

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
            val cardsOpen by settings.cardsOpen.collectAsState()
            val cardView by settings.cardView.collectAsState()
            val cardOrder by settings.cardOrder.collectAsState()
            val listOpen by settings.listOpen.collectAsState()
            val selectedStock by settings.selectedStock.collectAsState()
            val keepScreenOn by settings.keepScreenOn.collectAsState()
            val view = LocalView.current
            SideEffect { view.keepScreenOn = keepScreenOn }

            var showSettings by rememberSaveable { mutableStateOf(false) }
            var showGuide by rememberSaveable { mutableStateOf(false) }
            // 카드를 눌러 들어온 상세 화면에서만 뒤로 가기가 카드 화면으로 돌아간다.
            var openedFromCard by rememberSaveable { mutableStateOf(false) }
            val changeCardsOpen = { open: Boolean ->
                openedFromCard = false
                settings.setCardsOpen(open)
            }
            BackHandler(enabled = openedFromCard && !cardsOpen) { changeCardsOpen(true) }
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
                            cardsOpen = cardsOpen,
                            onCardsOpenChange = changeCardsOpen,
                            onOpenCard = { symbol ->
                                settings.setSelectedStock(symbol)
                                settings.setCardsOpen(false)
                                openedFromCard = true
                            },
                            cardView = cardView,
                            onCardViewChange = settings::setCardView,
                            cardOrder = cardOrder,
                            onCardOrderChange = settings::setCardOrder,
                            listOpen = listOpen,
                            onListOpenChange = settings::setListOpen,
                            selected = selectedStock,
                            onSelect = settings::setSelectedStock,
                            onOpenGuide = { showGuide = true },
                            onOpenSettings = { showSettings = true },
                            // 키보드가 떠도 카드 배치가 바뀌지 않도록, 키보드는 입력칸이 있는 곳에서만 피한다.
                            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
                        )
                    }
                }
            }
        }
    }
}
