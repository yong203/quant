package io.github.yong203.quant.monitor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 카드 화면의 종목 순서.
 *
 * @property symbols 마지막으로 보인 순서. 아직 조회되지 않은 보유 종목처럼 지금 없는 종목의 자리도 남겨 둔다.
 * @property custom 사용자가 순서를 바꿨는지. 거짓이면 받은 목록의 순서를 그대로 따른다.
 */
@Serializable
data class CardOrder(val symbols: List<String> = emptyList(), val custom: Boolean = false) {
    /** 처음 보는 종목은 맨 뒤에 놓는다. */
    fun arrange(stocks: List<Stock>): List<Stock> {
        if (!custom) return stocks
        val places = symbols.withIndex().associate { (index, symbol) -> symbol to index }
        return stocks.sortedBy { places[it.symbol] ?: symbols.size }
    }

    /** 보유 종목까지 모두 받은 목록 [stocks]의 자리를 기억한다. */
    fun remember(stocks: List<Stock>): CardOrder {
        val all = stocks.map { it.symbol }
        return copy(symbols = if (custom) symbols + (all - symbols.toSet()) else all)
    }

    /** 보이는 카드 [shown]에서 [symbol]을 [to]번째로 옮긴다. 보이지 않는 종목은 있던 자리를 지킨다. */
    fun move(shown: List<String>, symbol: String, to: Int): CardOrder {
        if (symbol !in shown || to !in shown.indices) return this
        val moved = (shown - symbol).toMutableList().apply { add(to, symbol) }.iterator()
        val visible = shown.toSet()
        val all = symbols + (shown - symbols.toSet())
        return CardOrder(all.map { if (it in visible) moved.next() else it }, custom = true)
    }

    fun encode(): String = Json.encodeToString(this)

    companion object {
        fun decode(saved: String?): CardOrder = saved?.let { Json.decodeFromString(it) } ?: CardOrder()
    }
}
