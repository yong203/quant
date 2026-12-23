package io.github.yong203.quant.toss

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/** 앱이 쓰는 토스 REST API. 토큰이 거부되면 재발급하고 한 번만 다시 보낸다. */
class TossClient(private val api: TossApi, private val tokens: TokenManager) {

    suspend fun accounts(): List<Account> = get(ACCOUNTS)

    suspend fun holdings(accountSeq: Long): Holdings = get(
        ApiRequest("api/v1/holdings", RateGroup.ASSET, Holdings.serializer(), accountSeq = accountSeq),
    )

    /** 한 번에 [MAX_SYMBOLS]개까지. */
    suspend fun prices(symbols: List<String>): List<Price> = get(
        ApiRequest(
            "api/v1/prices",
            RateGroup.MARKET_DATA,
            ListSerializer(Price.serializer()),
            mapOf("symbols" to symbols.joinToString(",")),
        ),
    )

    /** [interval]은 `1m`이나 `1d`. [count]는 [MAX_CANDLES]개까지. [before]는 이전 응답의 `nextBefore`. */
    suspend fun candles(symbol: String, interval: String, count: Int, before: String? = null): CandlePage = get(
        ApiRequest(
            "api/v1/candles",
            RateGroup.MARKET_DATA_CHART,
            CandlePage.serializer(),
            buildMap {
                put("symbol", symbol)
                put("interval", interval)
                put("count", "$count")
                before?.let { put("before", it) }
            },
        ),
    )

    suspend fun investorTrading(symbol: String, count: Int, until: String? = null): TrendPage<InvestorRecord> =
        trend(symbol, "investor-trading", InvestorRecord.serializer(), count, until)

    suspend fun programTrades(symbol: String, count: Int, until: String? = null): TrendPage<ProgramRecord> =
        trend(symbol, "program-trades", ProgramRecord.serializer(), count, until)

    suspend fun shortSelling(symbol: String, count: Int, until: String? = null): TrendPage<ShortSellingRecord> =
        trend(symbol, "short-selling", ShortSellingRecord.serializer(), count, until)

    suspend fun creditTrades(symbol: String, count: Int, until: String? = null): TrendPage<CreditRecord> =
        trend(symbol, "credit-trades", CreditRecord.serializer(), count, until)

    suspend fun indexPrices(symbols: List<String>): List<IndexPrice> = get(
        ApiRequest(
            "api/v1/market-indicators/prices",
            RateGroup.MARKET_INDICATOR,
            ListSerializer(IndexPrice.serializer()),
            mapOf("symbols" to symbols.joinToString(",")),
        ),
    )

    /** 최신순 지수 일봉. */
    suspend fun indexDailyCandles(symbol: String, count: Int): List<Candle> = get(
        ApiRequest(
            "api/v1/market-indicators/$symbol/candles",
            RateGroup.MARKET_INDICATOR_CHART,
            CandlePage.serializer(),
            mapOf("interval" to "1d", "count" to "$count"),
        ),
    ).candles

    suspend fun usdKrw(): ExchangeRate = get(
        ApiRequest(
            "api/v1/exchange-rate",
            RateGroup.MARKET_INFO,
            ExchangeRate.serializer(),
            mapOf("baseCurrency" to "USD", "quoteCurrency" to "KRW"),
        ),
    )

    suspend fun krCalendar(): CalendarPage<KrDay> = calendar(Country.KR, KrDay.serializer())

    suspend fun usCalendar(): CalendarPage<UsDay> = calendar(Country.US, UsDay.serializer())

    suspend fun listedStocks(market: String): List<ListedStock> = get(
        ApiRequest(
            "api/v1/stocks/all",
            RateGroup.STOCK_ALL,
            ListSerializer(ListedStock.serializer()),
            mapOf("market" to market),
        ),
    )

    /** 새 키로 토큰 발급과 조회가 모두 되는지 확인한 뒤 저장한다. */
    suspend fun register(credentials: Credentials) =
        tokens.replaceCredentials(credentials) { token -> api.get(token, ACCOUNTS) }

    private suspend fun <Day> calendar(country: Country, day: KSerializer<Day>) = get(
        ApiRequest("api/v1/market-calendar/$country", RateGroup.MARKET_INFO, CalendarPage.serializer(day)),
    )

    /** 국내 종목만. [count]는 [MAX_TREND_RECORDS]개까지. [until]은 이전 응답의 `nextUntil`. */
    private suspend fun <R> trend(symbol: String, name: String, record: KSerializer<R>, count: Int, until: String?) = get(
        ApiRequest(
            "api/v1/stocks/$symbol/$name",
            RateGroup.STOCK_TRADING_TREND,
            TrendPage.serializer(record),
            buildMap {
                put("count", "$count")
                until?.let { put("until", it) }
            },
        ),
    )

    private suspend fun <T> get(request: ApiRequest<T>): T {
        val token = tokens.token()
        return try {
            api.get(token, request)
        } catch (_: TossException.TokenRejected) {
            api.get(tokens.renew(token), request)
        }
    }

    companion object {
        const val MAX_SYMBOLS = 200
        const val MAX_CANDLES = 200
        const val MAX_TREND_RECORDS = 100
        private val ACCOUNTS =
            ApiRequest("api/v1/accounts", RateGroup.ACCOUNT, ListSerializer(Account.serializer()))
    }
}
