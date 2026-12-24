package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import kotlinx.serialization.Serializable

@Serializable
data class Stock(val symbol: String, val name: String, val country: Country)

/** 보유·관심 종목 모두. 보유 종목 다음에 보유하지 않은 관심 종목이 온다. */
fun allStocks(holdings: Holdings?, watched: List<Stock>): List<Stock> {
    val held = holdings?.items.orEmpty().mapNotNull { item -> item.country?.let { Stock(item.symbol, item.name, it) } }
    return (held + watched).distinctBy { it.symbol }
}

/** 어떤 종목을 보유하는지 아는지. 계좌가 없으면 조회를 마쳐도 값이 없다. */
val Feed<Holdings>.known get() = value != null || fresh

/**
 * 상세 화면에 보일 종목.
 *
 * @property save [stock]을 마지막에 본 종목으로 저장할지.
 */
data class DetailStock(val stock: Stock?, val save: Boolean = false)

/**
 * 마지막에 본 종목([last])이 [stocks]에 없으면 첫 종목을 보인다.
 * 보유 조회가 끝나기 전에는 [last]가 보유 종목일 수 있으므로 기다리고, 조회에 실패하면 저장하지 않고 첫 종목을 보인다.
 *
 * @param shown [last] 대신 이미 보이고 있는 종목. 순서가 바뀌어도 이 종목을 계속 보인다.
 */
fun detailStock(stocks: List<Stock>, last: String?, shown: String?, holdings: Feed<Holdings>): DetailStock {
    stocks.find { it.symbol == last }?.let { return DetailStock(it) }
    val first = stocks.firstOrNull().takeIf { holdings.known || holdings.error != null }
    val stock = stocks.find { it.symbol == shown } ?: first
    return DetailStock(stock, save = stock != null && holdings.known)
}
