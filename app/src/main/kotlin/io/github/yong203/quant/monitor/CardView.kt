package io.github.yong203.quant.monitor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 카드의 계기판 열. 선언한 순서가 화면 순서다. */
enum class Measure(val title: String) {
    PRICE("가격"),
    VOLUME("거래량"),
    FOREIGNER("외국인"),
    INSTITUTION("기관"),
}

/** 처음에 켜 두는 기간. */
val DEFAULT_PERIODS = listOf(20, 40, 60)

/** 카드에 보일 기간과 항목. 각각 하나 이상이고, 고른 순서와 상관없이 늘 같은 순서다. */
@Serializable
data class CardView(val periods: List<Int> = DEFAULT_PERIODS, val measures: List<Measure> = Measure.entries) {
    fun toggle(period: Int) = copy(periods = toggled(PERIODS, periods, period))

    fun toggle(measure: Measure) = copy(measures = toggled(Measure.entries, measures, measure))

    fun encode(): String = Json.encodeToString(this)

    companion object {
        /** 저장한 값이 없으면 [DEFAULT_PERIODS]와 모든 항목을 보인다. */
        fun decode(saved: String?): CardView = saved?.let { Json.decodeFromString(it) } ?: CardView()
    }
}

/** 마지막 하나는 끄지 않는다. */
private fun <T> toggled(all: List<T>, shown: List<T>, item: T): List<T> =
    if (shown == listOf(item)) shown else all.filter { (it in shown) != (it == item) }
