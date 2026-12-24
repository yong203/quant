package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import kotlinx.serialization.Serializable

@Serializable
data class Stock(val symbol: String, val name: String, val country: Country)

/** 화면에 보일 종목. 보유 종목 다음에 보유하지 않은 관심 종목이 온다. */
fun shownStocks(holdings: Holdings?, watched: List<Stock>): List<Stock> {
    val held = holdings?.items.orEmpty().mapNotNull { item -> item.country?.let { Stock(item.symbol, item.name, it) } }
    return (held + watched).distinctBy { it.symbol }
}
