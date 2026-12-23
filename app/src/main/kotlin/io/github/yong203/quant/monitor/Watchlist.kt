package io.github.yong203.quant.monitor

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** 태블릿에만 저장하는 관심 종목. 목록 순서가 화면 순서다. */
class Watchlist(context: Context) {
    private val prefs = context.getSharedPreferences("watchlist", Context.MODE_PRIVATE)
    private val _stocks = MutableStateFlow(
        prefs.getString(STOCKS, null)?.let { Json.decodeFromString<List<Stock>>(it) }.orEmpty(),
    )

    val stocks: StateFlow<List<Stock>> = _stocks.asStateFlow()

    fun add(stock: Stock) {
        if (_stocks.value.none { it.symbol == stock.symbol }) save(_stocks.value + stock)
    }

    fun remove(symbol: String) = save(_stocks.value.filter { it.symbol != symbol })

    /** 목록에서 [offset]칸 옮긴다. */
    fun move(symbol: String, offset: Int) = save(_stocks.value.moved(symbol, offset))

    private fun save(stocks: List<Stock>) {
        prefs.edit { putString(STOCKS, Json.encodeToString(stocks)) }
        _stocks.value = stocks
    }

    private companion object {
        const val STOCKS = "stocks"
    }
}

internal fun List<Stock>.moved(symbol: String, offset: Int): List<Stock> {
    val from = indexOfFirst { it.symbol == symbol }
    val to = from + offset
    if (from < 0 || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
