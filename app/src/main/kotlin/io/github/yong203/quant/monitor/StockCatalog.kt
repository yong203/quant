package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.ListedStock
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 검색용 전체 종목. 시장마다 하루 한 번 받아 [dir]에 두고, 받지 못하면 지난 목록을 쓴다. */
class StockCatalog(
    private val dir: File,
    private val fetch: suspend (market: String) -> List<ListedStock>,
    private val today: () -> LocalDate = { LocalDate.now(Country.KR.zone) },
) {
    @Serializable
    private class Saved(val date: String, val stocks: List<Stock>)

    private val markets = mutableMapOf<String, Saved>()
    private val _stocks = MutableStateFlow<List<Stock>>(emptyList())
    val stocks: StateFlow<List<Stock>> = _stocks.asStateFlow()

    suspend fun refresh() {
        if (markets.isEmpty()) {
            for (market in MARKETS.keys) read(market)?.let { markets[market] = it }
            publish()
        }
        val date = today().toString()
        for ((market, country) in MARKETS) {
            if (markets[market]?.date == date) continue
            val saved = Saved(date, fetch(market).map { Stock(it.symbol, it.name, country) })
            markets[market] = saved
            publish()
            write(market, saved)
        }
    }

    /** 시장을 옮긴 종목은 받은 날짜가 다른 두 목록에 함께 있을 수 있어 새로 받은 쪽만 남긴다. */
    private fun publish() {
        _stocks.value = markets.values.sortedByDescending { it.date }.flatMap { it.stocks }.distinctBy { it.symbol }
    }

    private suspend fun read(market: String): Saved? = withContext(Dispatchers.IO) {
        try {
            Json.decodeFromString<Saved>(file(market).readText())
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    /** 쓰지 못해도 이번 실행에서는 메모리의 목록을 쓰고 다음 실행 때 다시 받는다. */
    private suspend fun write(market: String, saved: Saved) = withContext(Dispatchers.IO) {
        try {
            dir.mkdirs()
            file(market).writeText(Json.encodeToString(saved))
        } catch (_: IOException) {
        }
    }

    private fun file(market: String) = File(dir, "$market.json")

    private companion object {
        val MARKETS = mapOf(
            "KOSPI" to Country.KR,
            "KOSDAQ" to Country.KR,
            "KR_ETC" to Country.KR,
            "NASDAQ" to Country.US,
            "NYSE" to Country.US,
            "AMEX" to Country.US,
            "US_ETC" to Country.US,
        )
    }
}

private const val MAX_RESULTS = 50

/** 종목 코드나 이름으로 찾는다. 코드가 같은 것, 앞부분이 같은 것, 이름에 들어 있는 것 순서다. */
fun searchStocks(stocks: List<Stock>, query: String): List<Stock> {
    val wanted = query.normalized()
    if (wanted.isEmpty()) return emptyList()
    return stocks.mapNotNull { stock ->
        val symbol = stock.symbol.normalized()
        val name = stock.name.normalized()
        val rank = when {
            symbol == wanted || name == wanted -> 0
            symbol.startsWith(wanted) || name.startsWith(wanted) -> 1
            name.contains(wanted) -> 2
            else -> return@mapNotNull null
        }
        rank to stock
    }.sortedBy { it.first }.take(MAX_RESULTS).map { it.second }
}

private fun String.normalized() = filterNot { it.isWhitespace() }.lowercase()
