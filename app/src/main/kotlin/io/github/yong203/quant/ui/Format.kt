package io.github.yong203.quant.ui

import androidx.compose.ui.graphics.Color
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat

private val RISE = Color(0xFFFF6B6B)
private val FALL = Color(0xFF6BA5FF)
private val FLAT = Color(0xFFBDBDBD)

/** 국내 관례대로 오르면 빨강, 내리면 파랑. */
fun signColor(value: BigDecimal?): Color = when (value?.signum()) {
    1 -> RISE
    -1 -> FALL
    else -> FLAT
}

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

fun formatPoint(value: BigDecimal): String = format("#,##0.00", value)

fun formatQuantity(value: BigDecimal): String = format("#,##0.######", value) + "주"

fun formatVolume(value: BigDecimal): String = format("#,##0", value)

private fun format(pattern: String, value: BigDecimal): String =
    DecimalFormat(pattern).apply { roundingMode = RoundingMode.HALF_UP }.format(value)
