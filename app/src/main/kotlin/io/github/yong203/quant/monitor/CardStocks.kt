package io.github.yong203.quant.monitor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 카드에 보일 종목의 선택. 고르지 않은 종목은 보유 종목이어도 카드에 나오지 않는다.
 *
 * @property symbols 고른 종목의 코드. 보유 종목을 아직 받지 못해 지금 없는 종목도 남아 있다.
 */
@Serializable
data class CardStocks(val symbols: Set<String> = emptySet()) {
    operator fun contains(symbol: String) = symbol in symbols

    /** [stocks]에서 고른 종목만 순서 그대로 남긴다. */
    fun shown(stocks: List<Stock>): List<Stock> = stocks.filter { it.symbol in symbols }

    fun toggle(symbol: String) = CardStocks(if (symbol in symbols) symbols - symbol else symbols + symbol)

    /** 보유 종목까지 모두 받은 목록 [stocks]에 없는 종목은 선택에서 지워 다시 오면 꺼진 채로 시작한다. */
    fun remember(stocks: List<Stock>) = CardStocks(symbols intersect stocks.map { it.symbol }.toSet())

    fun encode(): String = Json.encodeToString(this)

    companion object {
        fun decode(saved: String?): CardStocks = saved?.let { Json.decodeFromString(it) } ?: CardStocks()
    }
}
