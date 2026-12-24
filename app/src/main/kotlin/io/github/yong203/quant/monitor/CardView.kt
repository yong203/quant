package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 카드의 계기판 열. 선언한 순서가 화면 순서이고, 저장한 선택은 이름으로 되살린다.
 *
 * @property sources 값을 구하는 데 쓰는 기록. 꺼진 항목에만 쓰는 기록은 받지 않는다.
 */
enum class Measure(val title: String, vararg sources: Source) {
    PRICE("가격", Source.BARS),
    CHANGE("등락률", Source.BARS),
    RANGE("변동폭", Source.BARS),
    VOLUME("거래량", Source.BARS),
    INDIVIDUAL("개인", Source.INVESTORS),

    // 잠정치에는 전체 거래량이 없어 일봉의 거래량으로 나눈다.
    FOREIGNER("외국인", Source.BARS, Source.INVESTORS),
    INSTITUTION("기관", Source.BARS, Source.INVESTORS),
    PENSION("연기금", Source.INVESTORS),
    FOREIGN_HOLDING("외국인 보유율", Source.INVESTORS),
    PROGRAM("프로그램", Source.BARS, Source.INVESTORS, Source.PROGRAM),
    SHORT_SELLING("공매도", Source.SHORT_SELLING),
    CREDIT("신용잔고", Source.CREDIT);

    val sources = sources.toList()

    /** 국내 종목에만 있는 항목인지. */
    val domestic get() = !covers(Country.US)

    fun covers(country: Country) = sources.all { it.covers(country) }

    /** 순매수라서 기간 합계를 낼 수 있는지. */
    val summable get() = this in SUMMABLE
}

private val SUMMABLE = setOf(Measure.INDIVIDUAL, Measure.FOREIGNER, Measure.INSTITUTION, Measure.PENSION, Measure.PROGRAM)

/** 처음에 켜 두는 항목. */
val DEFAULT_MEASURES = listOf(Measure.PRICE, Measure.VOLUME, Measure.FOREIGNER, Measure.INSTITUTION)

/** 처음에 켜 두는 기간. */
val DEFAULT_PERIODS = listOf(20, 40, 60)

/**
 * 카드에 보일 기간과 항목. 고른 순서와 상관없이 늘 같은 순서다.
 *
 * @property sums 순매수 항목에 기간마다 합계를 덧붙일지.
 */
@Serializable
data class CardView(
    val periods: List<Int> = DEFAULT_PERIODS,
    val measures: List<Measure> = DEFAULT_MEASURES,
    val sums: Boolean = false,
) {
    /** 기간과 항목 중 하나라도 비면 계기판이 없다. */
    val hasGauges get() = periods.isNotEmpty() && measures.isNotEmpty()

    /** 계기판을 줄이지 않고 제목이 모두 들어가도록 항목이 많으면 한 줄에 놓는 카드를 줄인다. */
    val cardsPerRow get() = when {
        measures.size <= 4 || !hasGauges -> 3
        measures.size <= 6 -> 2
        else -> 1
    }

    /** 모든 카드에 맞춘 열. 미국 종목만 있으면 국내 종목에만 있는 항목의 자리를 두지 않는다. */
    fun columns(countries: Set<Country>) = measures.filter { countries.any(it::covers) }

    /** [measure]를 보이는 데 쓰는 기록. 합계는 일봉으로 빠진 날과 액면분할을 가려낸다. */
    fun sources(measure: Measure): Set<Source> =
        if (sums && measure.summable) measure.sources.toSet() + Source.BARS else measure.sources.toSet()

    fun toggle(period: Int) = copy(periods = toggled(PERIODS, periods, period))

    fun toggle(measure: Measure) = copy(measures = toggled(Measure.entries, measures, measure))

    fun encode(): String = Json.encodeToString(this)

    companion object {
        /** 저장한 값이 없으면 [DEFAULT_PERIODS]와 [DEFAULT_MEASURES]를 보인다. */
        fun decode(saved: String?): CardView = saved?.let { Json.decodeFromString(it) } ?: CardView()
    }
}

private fun <T> toggled(all: List<T>, shown: List<T>, item: T): List<T> =
    all.filter { (it in shown) != (it == item) }
