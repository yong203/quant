package io.github.yong203.quant.monitor

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** 태블릿에만 저장하는 관심 종목. 보이는 순서는 [CardOrder]가 정한다. */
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

    private fun save(stocks: List<Stock>) {
        prefs.edit { putString(STOCKS, Json.encodeToString(stocks)) }
        _stocks.value = stocks
    }

    private companion object {
        const val STOCKS = "stocks"
    }
}
