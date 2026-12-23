package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Score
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

/** 0.032면 +3.2%. */
fun formatNetShare(value: Double): String = signedTenths(BigDecimal(value).movePointRight(2)) + "%"

/** 반올림해서 0이면 부호를 붙이지 않는다. */
private fun signedTenths(value: BigDecimal): String =
    signed(value.setScale(1, RoundingMode.HALF_UP)) { format("0.0", it) }

/** 반올림해 0%가 되면 "1% 미만"으로 쓴다. */
fun formatRank(score: Score): String {
    val share = if (score.tail < 0.005) "1% 미만" else formatShare(BigDecimal(score.tail))
    return (if (score.high) "상위 " else "하위 ") + share
}

fun formatPoint(value: BigDecimal): String = format("#,##0.00", value)

fun formatQuantity(value: BigDecimal): String = format("#,##0.######", value) + "주"

fun formatVolume(value: BigDecimal): String = format("#,##0", value)

private fun format(pattern: String, value: BigDecimal): String =
    DecimalFormat(pattern).apply { roundingMode = RoundingMode.HALF_UP }.format(value)
