package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Gauge
import io.github.yong203.quant.monitor.Measure
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat

/** 달러는 1달러 미만 종목 때문에 소수 넷째 자리까지 보인다. */
fun formatPrice(value: BigDecimal, country: Country): String = when (country) {
    Country.KR -> format("#,##0", value) + "원"
    Country.US -> "$" + format("#,##0.00##", value)
}

fun formatKrw(value: BigDecimal): String = format("#,##0", value) + "원"

fun formatUsd(value: BigDecimal): String = (if (value.signum() < 0) "-$" else "$") + format("#,##0.00", value.abs())

/** 양수에 +를 붙인다. */
fun signed(value: BigDecimal, format: (BigDecimal) -> String): String =
    (if (value.signum() > 0) "+" else "") + format(value)

fun formatRate(rate: BigDecimal): String = signed(rate) { format("0.00", it.movePointRight(2)) + "%" }

/** 부호가 없는 비율. 0.43이면 43%. */
fun formatShare(value: BigDecimal): String = format("#,##0", value.movePointRight(2)) + "%"

fun formatZ(value: Double): String = signedTenths(BigDecimal(value))

/** 계기판 제목 아래의 줄. 비교한 값과, 확정된 오늘 값이 아니면 그 상태나 날짜를 보인다. 비율이 아닌 가격과 거래량은 값을 뺀다. */
fun formatReading(measure: Measure, gauge: Gauge): String {
    val value = if (measure == Measure.PRICE || measure == Measure.VOLUME) null else gauge.value?.let { formatValue(measure, it) } ?: "–"
    val note = gauge.partial?.title ?: gauge.asOf?.let { "${it.monthValue}/${it.dayOfMonth}" }
    return listOfNotNull(value, note).joinToString(" ")
}

/** 계기판에서 비교한 값. 자릿수는 항목마다 늘 같고, 오르내리는 폭이 작은 항목은 소수 둘째 자리까지 보인다. */
fun formatValue(measure: Measure, value: Double): String {
    val percent = BigDecimal(value).movePointRight(2)
    return when (measure) {
        Measure.INDIVIDUAL, Measure.FOREIGNER, Measure.INSTITUTION, Measure.PROGRAM -> signedTenths(percent)
        Measure.CHANGE, Measure.PENSION -> signed(percent.setScale(2, RoundingMode.HALF_UP)) { format("0.00", it) }
        else -> format("0.00", percent)
    } + "%"
}

/** 순매수 수량의 합계. 자리를 적게 차지하도록 만과 억으로 줄인다. */
fun formatSum(value: BigDecimal?): String = "합계 " + (value?.let { signed(it, ::shorten) } ?: "–")

/** 9,999만에서 반올림해 1억이 되는 것처럼 단위가 바뀌는 자리에서도 짧은 쪽으로 쓴다. */
private fun shorten(value: BigDecimal): String {
    val size = value.abs()
    val tenThousands = size.movePointLeft(4)
    val text = when {
        size < BigDecimal(10_000) -> format("#,##0", size)
        tenThousands < BigDecimal("9.95") -> format("0.0", tenThousands) + "만"
        tenThousands < BigDecimal("9999.5") -> format("#,##0", tenThousands) + "만"
        else -> format("#,##0.0", size.movePointLeft(8)) + "억"
    }
    return if (value.signum() < 0) "-$text" else text
}

/** 반올림해서 0이면 부호를 붙이지 않는다. */
private fun signedTenths(value: BigDecimal): String =
    signed(value.setScale(1, RoundingMode.HALF_UP)) { format("0.0", it) }

fun formatPoint(value: BigDecimal): String = format("#,##0.00", value)

fun formatQuantity(value: BigDecimal): String = format("#,##0.######", value) + "주"

fun formatVolume(value: BigDecimal): String = format("#,##0", value)

private fun format(pattern: String, value: BigDecimal): String =
    DecimalFormat(pattern).apply { roundingMode = RoundingMode.HALF_UP }.format(value)
