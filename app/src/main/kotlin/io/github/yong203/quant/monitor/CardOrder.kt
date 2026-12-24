package io.github.yong203.quant.monitor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 종목의 순서. 시세 화면과 카드, 종목 창, 상세 화면의 목록이 함께 따른다.
 *
 * @property symbols 마지막으로 기억한 순서. 카드에서 끈 종목과, 보유 종목을 아직 받지 못해 지금 없는 종목의 자리도 남아 있다.
 * @property custom 사용자가 순서를 바꿨는지. 거짓이면 받은 목록의 순서를 그대로 따른다.
 */
@Serializable
data class CardOrder(val symbols: List<String> = emptyList(), val custom: Boolean = false) {
    /** 처음 보는 종목은 맨 뒤에 놓는다. */
    fun <T> arrange(items: List<T>, symbolOf: (T) -> String): List<T> {
        if (!custom) return items
        val places = symbols.withIndex().associate { (index, symbol) -> symbol to index }
        return items.sortedBy { places[symbolOf(it)] ?: symbols.size }
    }

    fun arrange(stocks: List<Stock>): List<Stock> = arrange(stocks, Stock::symbol)

    /** 보유 종목까지 모두 받은 목록 [stocks]의 자리를 기억한다. 목록에 없는 종목의 자리는 지워 다시 오면 맨 뒤에 놓는다. */
    fun remember(stocks: List<Stock>): CardOrder = copy(symbols = arrange(stocks).map { it.symbol })

    /** 보이는 종목 [shown]에서 [symbol]을 [to]번째로 옮긴다. 보이지 않는 종목은 있던 자리를 지킨다. */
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
