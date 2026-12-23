package io.github.yong203.quant.toss

import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

typealias Decimal = @Serializable(DecimalSerializer::class) BigDecimal
typealias Time = @Serializable(TimeSerializer::class) OffsetDateTime
typealias Date = @Serializable(DateSerializer::class) LocalDate

enum class Country(val zone: ZoneId) {
    KR(ZoneId.of("Asia/Seoul")),
    US(ZoneId.of("America/New_York")),
}

@Serializable
class Account(val accountSeq: Long)

@Serializable
class Price(val symbol: String, val timestamp: Time?, val lastPrice: Decimal)

@Serializable
class IndexPrice(val symbol: String, val timestamp: Time?, val lastPrice: Decimal)

@Serializable
class Candle(
    val timestamp: Time,
    val openPrice: Decimal,
    val highPrice: Decimal,
    val lowPrice: Decimal,
    val closePrice: Decimal,
    val volume: Decimal,
)

/** 최신순 봉. [nextBefore]는 더 오래된 봉을 받을 때 그대로 넘기는 값이고 마지막 페이지면 null이다. */
@Serializable
class CandlePage(val candles: List<Candle>, val nextBefore: String?)

/** 최신순 일별 기록. [nextUntil]은 더 오래된 기록을 받을 때 그대로 넘기는 값이고 마지막 페이지면 null이다. */
@Serializable
class TrendPage<Record>(val records: List<Record>, val nextUntil: String?)

@Serializable
class NetVolume(val buyVolume: Decimal, val netBuyVolume: Decimal)

/** 하루치 투자자별 거래량. 장중 잠정치에는 [foreigner]와 [institution]의 합계만 있다. */
@Serializable
class InvestorRecord(
    val date: Date,
    val individual: NetVolume?,
    val foreigner: NetVolume,
    val institution: Institution,
    val otherCorporation: NetVolume?,
    val foreignerHolding: Holding?,
) {
    @Serializable
    class Institution(val buyVolume: Decimal, val netBuyVolume: Decimal, val breakdown: Breakdown?)

    @Serializable
    class Breakdown(val pensionFund: NetVolume)

    @Serializable
    class Holding(val holdingRate: Decimal)
}

/** 하루치 프로그램매매. KRX 거래만 들어 있다. */
@Serializable
class ProgramRecord(val date: Date, val arbitrage: NetVolume, val nonArbitrage: NetVolume)

/** 하루치 공매도. 그날 거래량을 알 수 없으면 비중이 null이다. */
@Serializable
class ShortSellingRecord(val date: Date, val shortSellingVolumeRate: Decimal?)

/** 하루치 신용거래. 신용융자 자료가 없는 날은 [marginLoan]이 null이다. */
@Serializable
class CreditRecord(val date: Date, val marginLoan: MarginLoan?) {
    @Serializable
    class MarginLoan(val balanceRate: Decimal)
}

@Serializable
class ExchangeRate(val midRate: Decimal)

@Serializable
class ListedStock(val symbol: String, val name: String)

/** 통화별 합계. 해외 종목이 없으면 [usd]가 null이다. */
@Serializable
class Amounts(val krw: Decimal, val usd: Decimal?)

@Serializable
class Holdings(
    val marketValue: MarketValue,
    val profitLoss: ProfitLoss,
    val dailyProfitLoss: DailyProfitLoss,
    val items: List<Item>,
) {
    @Serializable
    class MarketValue(val amount: Amounts)

    @Serializable
    class ProfitLoss(val amountAfterCost: Amounts, val rateAfterCost: Decimal)

    @Serializable
    class DailyProfitLoss(val amount: Amounts, val rate: Decimal)

    @Serializable
    class Item(
        val symbol: String,
        val name: String,
        val marketCountry: String,
        val currency: String,
        val quantity: Decimal,
        val lastPrice: Decimal,
        val averagePurchasePrice: Decimal,
        val profitLoss: ItemProfitLoss,
    ) {
        /** 스펙에 없는 새 시장이면 null. */
        val country: Country? get() = Country.entries.find { it.name == marketCountry }
    }

    @Serializable
    class ItemProfitLoss(val amountAfterCost: Decimal, val rateAfterCost: Decimal)
}

@Serializable
class SessionTime(val startTime: Time, val endTime: Time)

@Serializable
class CalendarPage<Day>(val today: Day, val previousBusinessDay: Day, val nextBusinessDay: Day) {
    val days: List<Day> get() = listOf(previousBusinessDay, today, nextBusinessDay)
}

@Serializable
class KrDay(val date: Date, val integrated: Sessions?) {
    @Serializable
    class Sessions(val preMarket: SessionTime?, val regularMarket: SessionTime?, val afterMarket: SessionTime?)
}

@Serializable
class UsDay(
    val date: Date,
    val dayMarket: SessionTime?,
    val preMarket: SessionTime?,
    val regularMarket: SessionTime?,
    val afterMarket: SessionTime?,
)

/** 해석하지 못한 값도 다른 응답 오류와 같이 [SerializationException]으로 알린다. */
abstract class TextSerializer<T>(name: String, private val parse: (String) -> T) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor("quant.$name", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): T = try {
        parse(decoder.decodeString())
    } catch (e: NumberFormatException) {
        throw SerializationException("invalid value", e)
    } catch (e: DateTimeException) {
        throw SerializationException("invalid value", e)
    }
}

object DecimalSerializer : TextSerializer<BigDecimal>("Decimal", ::BigDecimal)

object TimeSerializer : TextSerializer<OffsetDateTime>("Time", OffsetDateTime::parse)

object DateSerializer : TextSerializer<LocalDate>("Date", LocalDate::parse)
