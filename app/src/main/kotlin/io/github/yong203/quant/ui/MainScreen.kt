package io.github.yong203.quant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.Chart
import io.github.yong203.quant.monitor.ChartInterval
import io.github.yong203.quant.monitor.ChartTarget
import io.github.yong203.quant.monitor.Connection
import io.github.yong203.quant.monitor.Monitor
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossException
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

private const val STALE_ALPHA = 0.5f

/** 갱신이 멈춘 값은 흐리게 보인다. */
fun Modifier.dimmedUnless(fresh: Boolean) = if (fresh) this else alpha(STALE_ALPHA)

@Composable
fun MainScreen(
    monitor: Monitor,
    watchlist: Watchlist,
    catalog: StockCatalog,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connection by monitor.connection.collectAsState()
    val blocked = (connection as? Connection.Blocked)?.error

    Column(modifier) {
        TopBar(monitor, connection, onOpenSettings)
        HorizontalDivider()
        when (blocked) {
            null -> Panels(monitor, watchlist, catalog, live = connection == Connection.Live)
            is TossException.NoCredentials -> Guide("토스 API 키를 등록하면 시세와 보유 주식을 볼 수 있습니다.") {
                Button(onClick = onOpenSettings) { Text("설정에서 키 등록") }
            }
            else -> Guide(errorMessage(blocked)) {
                Button(onClick = monitor::restart) { Text("다시 시도") }
                TextButton(onClick = onOpenSettings) { Text("설정") }
            }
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
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun TopBar(monitor: Monitor, connection: Connection, onOpenSettings: () -> Unit) {
    val indices by monitor.indices.collectAsState()
    val usdKrw by monitor.usdKrw.collectAsState()
    val calendars by monitor.calendars.collectAsState()
    val now by produceState(Instant.now()) {
        while (true) {
            delay(1.seconds)
            value = Instant.now()
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        indices.value.orEmpty().forEach { index ->
            Row(Modifier.dimmedUnless(indices.fresh), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(index.name)
                Text(formatPoint(index.price), color = signColor(index.changeRate))
                index.changeRate?.let { Text(formatRate(it), color = signColor(it)) }
            }
        }
        usdKrw.value?.let { Text("원/달러 ${formatPoint(it)}", Modifier.dimmedUnless(usdKrw.fresh)) }
        for ((country, name) in listOf(Country.KR to "국내", Country.US to "미국")) {
            val calendar = calendars.getValue(country)
            // 멈춘 동안에는 달력도 조회하지 않으므로 확인 중이라고 하지 않는다.
            val status = calendar.value?.status(now) ?: if (connection is Connection.Blocked) continue else "확인 중"
            Text("$name $status", Modifier.dimmedUnless(calendar.fresh))
        }
        Spacer(Modifier.weight(1f))
        ConnectionLabel(connection)
        TextButton(onClick = onOpenSettings) { Text("설정") }
    }
}

@Composable
private fun ConnectionLabel(connection: Connection) {
    val waiting = Color(0xFFFFC107)
    val stopped = MaterialTheme.colorScheme.error
    val (text, color) = when (connection) {
        Connection.Live -> "실시간" to Color(0xFF4CAF50)
        Connection.Connecting -> "연결 중" to waiting
        Connection.Disconnected -> "끊김, 다시 연결 중" to stopped
        Connection.Idle -> "종목 없음" to MaterialTheme.colorScheme.outline
        is Connection.Refused -> "실시간 구독 실패 (${connection.code})" to stopped
        is Connection.Blocked -> "멈춤" to stopped
    }
    Text("● $text", color = color)
}

@Composable
private fun Panels(monitor: Monitor, watchlist: Watchlist, catalog: StockCatalog, live: Boolean) {
    val quotes by monitor.quotes.collectAsState(emptyMap())
    val holdings by monitor.holdings.collectAsState()
    val watched by watchlist.stocks.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var interval by rememberSaveable { mutableStateOf(ChartInterval.DAY) }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(440.dp).fillMaxHeight()) {
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("보유", "관심").forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                }
            }
            if (tab == 0) {
                HoldingsPanel(holdings, quotes, live, selected, onSelect = { selected = it })
            } else {
                WatchPanel(watchlist, watched, catalog, quotes, live, selected, onSelect = { selected = it })
            }
        }
        VerticalDivider()
        val held = holdings.value?.items.orEmpty().mapNotNull { item ->
            item.country?.let { Stock(item.symbol, item.name, it) }
        }
        val stock = (watched + held).find { it.symbol == selected }
        LaunchedEffect(stock?.symbol, stock?.country, interval) {
            monitor.chart.select(stock?.let { ChartTarget(it.symbol, it.country, interval) })
        }
        SelectedStock(stock, quotes, live, monitor.chart, interval, onIntervalChange = { interval = it })
    }
}

@Composable
private fun SelectedStock(
    stock: Stock?,
    quotes: Map<String, Quote>,
    live: Boolean,
    chart: Chart,
    interval: ChartInterval,
    onIntervalChange: (ChartInterval) -> Unit,
) {
    if (stock == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("왼쪽에서 종목을 고르세요.") }
        return
    }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${stock.name}  ${stock.symbol}", style = MaterialTheme.typography.titleLarge)
        quotes[stock.symbol]?.let { quote ->
            Row(
                modifier = Modifier.dimmedUnless(live && quote.realtime),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val color = signColor(quote.changeRate)
                Text(formatPrice(quote.price, stock.country), style = MaterialTheme.typography.displaySmall, color = color)
                quote.changeRate?.let {
                    Text(formatRate(it), style = MaterialTheme.typography.titleLarge, color = color)
                }
            }
        }
        ChartPanel(chart, stock, interval, onIntervalChange)
    }
}
