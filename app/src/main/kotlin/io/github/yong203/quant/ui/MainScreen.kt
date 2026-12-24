package io.github.yong203.quant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.CardStocks
import io.github.yong203.quant.monitor.CardView
import io.github.yong203.quant.monitor.ChartInterval
import io.github.yong203.quant.monitor.ChartTarget
import io.github.yong203.quant.monitor.Connection
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.MarketStatus
import io.github.yong203.quant.monitor.Monitor
import io.github.yong203.quant.monitor.Screen
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist
import io.github.yong203.quant.monitor.allStocks
import io.github.yong203.quant.monitor.detailStock
import io.github.yong203.quant.monitor.known
import io.github.yong203.quant.monitor.show
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import io.github.yong203.quant.toss.TossException
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** 상단에서 여는 창. 한 번에 하나만 연다. */
private enum class Panel { CARD_VIEW, STOCKS }

@Composable
fun MainScreen(
    monitor: Monitor,
    watchlist: Watchlist,
    catalog: StockCatalog,
    screen: Screen,
    onScreenChange: (Screen) -> Unit,
    onOpenStock: (String) -> Unit,
    cardView: CardView,
    onCardViewChange: (CardView) -> Unit,
    cardOrder: CardOrder,
    onCardOrderChange: (CardOrder) -> Unit,
    cardStocks: CardStocks,
    onCardStocksChange: (CardStocks) -> Unit,
    listOpen: Boolean,
    onListOpenChange: (Boolean) -> Unit,
    selected: String?,
    onSelect: (String) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSettings: () -> Unit,
    lock: ScreenLock,
    modifier: Modifier = Modifier,
) {
    val connection by monitor.connection.collectAsState()
    val holdings by monitor.holdings.collectAsState()
    val blocked = (connection as? Connection.Blocked)?.error

    // 달력을 새로 받지 않아도 시각이 지나면 장 상태가 바뀐다.
    val markets by produceState(monitor.marketStatuses()) {
        while (true) {
            delay(1.seconds)
            value = monitor.marketStatuses()
        }
    }

    // 화면을 바꾸면 닫힌다.
    var panel by rememberSaveable(screen) { mutableStateOf<Panel?>(null) }
    val closePanel = { panel = null }
    val toggle = { choice: Panel -> panel = choice.takeIf { it != panel } }
    // 키를 고치거나 다시 시도해야 하는 화면에서 갇히지 않게 한다.
    LaunchedEffect(blocked) { if (blocked != null) lock.unlock() }
    Box(modifier) {
        Column {
            TopBar(monitor, connection, markets, screen, onScreenChange, onTapEmpty = closePanel) {
                if (blocked == null) {
                    if (screen == Screen.CARDS) TextAction("표시", { toggle(Panel.CARD_VIEW) })
                    TextAction("종목", { toggle(Panel.STOCKS) })
                }
                TextAction("안내", onOpenGuide)
                TextAction("설정", onOpenSettings)
                if (blocked == null) {
                    LockButton(lock) {
                        closePanel()
                        lock.lock()
                    }
                }
            }
            HorizontalDivider()
            when (blocked) {
                null -> Panels(
                    monitor = monitor,
                    watchlist = watchlist,
                    holdings = holdings,
                    live = connection == Connection.Live,
                    markets = markets,
                    screen = screen,
                    onOpenStock = onOpenStock,
                    onOpenStocks = { panel = Panel.STOCKS },
                    cardView = cardView,
                    cardOrder = cardOrder,
                    onCardOrderChange = onCardOrderChange,
                    cardStocks = cardStocks,
                    onCardStocksChange = onCardStocksChange,
                    listOpen = listOpen,
                    onListOpenChange = onListOpenChange,
                    selected = selected,
                    onSelect = onSelect,
                )
                is TossException.NoCredentials -> Guide("토스 API 키를 등록하면 시세와 보유 주식을 볼 수 있습니다.") {
                    PrimaryButton("설정에서 키 등록", onOpenSettings)
                }
                else -> Guide(errorMessage(blocked)) {
                    PrimaryButton("다시 시도", monitor::restart)
                    SecondaryButton("설정", onOpenSettings)
                }
            }
        }
        if (blocked == null) {
            when (panel) {
                Panel.CARD_VIEW -> CardViewWindow(cardView, onCardViewChange, onClose = closePanel)
                Panel.STOCKS -> StocksWindow(
                    watchlist = watchlist,
                    catalog = catalog,
                    holdings = holdings,
                    order = cardOrder,
                    onOrderChange = onCardOrderChange,
                    cardStocks = cardStocks,
                    onCardStocksChange = onCardStocksChange,
                    onClose = closePanel,
                )
                null -> {}
            }
            if (lock.locked) LockedScreen(lock)
        }
    }
}

@Composable
private fun Guide(text: String, actions: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, Modifier.widthIn(max = 560.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun TopBar(
    monitor: Monitor,
    connection: Connection,
    markets: Map<Country, Feed<MarketStatus>>,
    screen: Screen,
    onScreenChange: (Screen) -> Unit,
    onTapEmpty: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val indices by monitor.indices.collectAsState()
    val usdKrw by monitor.usdKrw.collectAsState()
    val tapEmpty by rememberUpdatedState(onTapEmpty)
    Row(
        modifier = Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { tapEmpty() } }.padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row {
            for (choice in Screen.entries) Choice(choice.title, choice == screen) { onScreenChange(choice) }
        }
        indices.value.orEmpty().forEach { index ->
            BarItem(index.name, formatPoint(index.price), indices.fresh) {
                index.changeRate?.let { Text(formatRate(it), color = signColor(it)) }
            }
        }
        usdKrw.value?.let { BarItem("원/달러", formatPoint(it), usdKrw.fresh) }
        for ((country, name) in listOf(Country.KR to "국내", Country.US to "미국")) {
            val market = markets.getValue(country)
            // 멈춘 동안에는 달력도 조회하지 않으므로 확인 중이라고 하지 않는다.
            if (market.value == null && connection is Connection.Blocked) continue
            Row(Modifier.dimmedUnless(market.fresh), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MarketLabel(market.value, MaterialTheme.typography.bodyMedium)
            }
        }
        ConnectionLabel(connection, Modifier.weight(1f))
        Row { actions() }
    }
}

@Composable
private fun BarItem(label: String, value: String, fresh: Boolean, extra: @Composable () -> Unit = {}) {
    Row(Modifier.dimmedUnless(fresh), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
        extra()
    }
}

@Composable
private fun ConnectionLabel(connection: Connection, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val (text, color) = when (connection) {
        Connection.Live -> "실시간" to LIVE
        Connection.Connecting -> "연결 중" to colors.onSurfaceVariant
        Connection.Disconnected -> "끊김, 다시 연결 중" to colors.error
        Connection.Idle -> "종목 없음" to colors.onSurfaceVariant
        is Connection.Refused -> "실시간 구독 실패 (${connection.code})" to colors.error
        is Connection.Blocked -> "멈춤" to colors.error
    }
    Row(modifier, Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(text, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun Monitor.marketStatuses(): Map<Country, Feed<MarketStatus>> {
    val now = Instant.now()
    return calendars.value.mapValues { (_, calendar) -> Feed(calendar.value?.status(now), calendar.fresh) }
}

private fun Monitor.tradingDays() = Country.entries.associateWith { today(it)?.date }

@Composable
private fun Panels(
    monitor: Monitor,
    watchlist: Watchlist,
    holdings: Feed<Holdings>,
    live: Boolean,
    markets: Map<Country, Feed<MarketStatus>>,
    screen: Screen,
    onOpenStock: (String) -> Unit,
    onOpenStocks: () -> Unit,
    cardView: CardView,
    cardOrder: CardOrder,
    onCardOrderChange: (CardOrder) -> Unit,
    cardStocks: CardStocks,
    onCardStocksChange: (CardStocks) -> Unit,
    listOpen: Boolean,
    onListOpenChange: (Boolean) -> Unit,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    val quotes by monitor.quotes.collectAsState(emptyMap())
    val watched by watchlist.stocks.collectAsState()
    var interval by rememberSaveable { mutableStateOf(ChartInterval.DAY) }

    val stocks = cardOrder.arrange(allStocks(holdings.value, watched))
    val cards = cardStocks.shown(stocks)
    // 보유 종목을 받기 전의 목록으로 기억하면 보유 종목이 자리와 카드 선택을 잃는다.
    LaunchedEffect(stocks, holdings.known, cardOrder, cardStocks) {
        if (!holdings.known) return@LaunchedEffect
        val seen = cardOrder.remember(stocks)
        if (seen != cardOrder) onCardOrderChange(seen)
        val chosen = cardStocks.remember(stocks)
        if (chosen != cardStocks) onCardStocksChange(chosen)
    }
    // 상세 화면에서 마지막에 본 종목 대신 보이고 있는 종목.
    var standIn by rememberSaveable(screen) { mutableStateOf<String?>(null) }
    val detail = detailStock(stocks, selected, standIn, holdings)
    val stock = detail.stock
    LaunchedEffect(screen, selected, detail) {
        if (screen != Screen.DETAIL) return@LaunchedEffect
        standIn = stock?.symbol?.takeIf { it != selected }
        if (stock != null && detail.save) onSelect(stock.symbol)
    }
    LaunchedEffect(screen, cardView, cards, stock?.symbol, stock?.country, interval) {
        monitor.show(screen, cardView, cards, stock?.let { ChartTarget(it.symbol, it.country, interval) })
    }
    DisposableEffect(Unit) {
        onDispose {
            monitor.histories.show(emptyMap(), emptyList())
            monitor.dayCharts.show(false)
        }
    }

    if (screen == Screen.QUOTES) {
        val charts by monitor.dayCharts.state.collectAsState()
        QuotesPanel(stocks, holdings, quotes, charts, markets, live, onOpenStock, onOpenStocks)
        return
    }
    if (screen == Screen.CARDS) {
        val histories by monitor.histories.state.collectAsState()
        // 기록을 새로 받지 못해도 거래일이 바뀐 것을 알아야 한다.
        val today by produceState(monitor.tradingDays()) {
            while (true) {
                delay(1.seconds)
                value = monitor.tradingDays()
            }
        }
        CardsPanel(
            stocks = cards,
            order = cardOrder,
            onOrderChange = onCardOrderChange,
            holdings = holdings,
            quotes = quotes,
            histories = histories,
            markets = markets,
            today = today,
            live = live,
            view = cardView,
            onOpen = onOpenStock,
            empty = {
                when {
                    // 고른 종목이 아직 받지 못한 보유 종목일 수 있다. 조회에 실패하면 카드 화면이 까닭을 알린다.
                    cardStocks.symbols.isNotEmpty() && !holdings.known ->
                        if (holdings.error == null) Message("보유 주식을 불러오는 중…")
                    stocks.isEmpty() -> EmptyGrid(onOpenStocks)
                    else -> NoCards(onOpenStocks)
                }
            },
        )
        return
    }

    val watchedSymbols = watched.map { it.symbol }.toSet()
    Row(Modifier.fillMaxSize()) {
        SidePanel(
            open = listOpen,
            onOpenChange = onListOpenChange,
            stocks = stocks,
            holdings = holdings,
            watched = stocks.filter { it.symbol in watchedSymbols },
            order = cardOrder,
            quotes = quotes,
            live = live,
            selected = stock?.symbol,
            onSelect = onSelect,
        )
        VerticalDivider()
        if (stock == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (stocks.isEmpty()) NoStocks() else Message("보유 주식을 불러오는 중…")
            }
        } else {
            ChartPanel(monitor.chart, stock, quotes[stock.symbol], live, interval, onIntervalChange = { interval = it })
        }
    }
}
