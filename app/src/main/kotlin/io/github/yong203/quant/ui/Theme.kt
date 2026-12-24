package io.github.yong203.quant.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal

private val BACKGROUND = Color(0xFF131415)
private val RAISED = Color(0xFF242628)
private val LINE = Color(0xFF2C2E31)
private val OUTLINE = Color(0xFF5C6066)
private val TEXT = Color(0xFFE8E9EA)
private val TEXT_DIM = Color(0xFFABAFB4)

private val RISE = Color(0xFFEB6A66)
private val FALL = Color(0xFF6A9FE8)

/** 실시간으로 연결된 상태와 거래되는 시간. */
val LIVE = Color(0xFF63B27F)

/** 끊김과 오류. 상승의 빨강과 헷갈리지 않게 노랑으로 한다. */
private val WARNING = Color(0xFFD9A84E)

/** 계기판의 0~100 가운데 [from]부터 [to]까지의 구간. */
class GaugeZone(val from: Int, val to: Int, val color: Color)

/** 평소와 비슷하면 무채색, 높으면 빨강, 낮으면 파랑이고 바깥일수록 진하다. */
val GAUGE_ZONES = listOf(
    GaugeZone(0, 5, Color(0xFF3D8BFF)),
    GaugeZone(5, 20, Color(0xFF4F7FC0)),
    GaugeZone(20, 80, Color(0xFF4C4F54)),
    GaugeZone(80, 95, Color(0xFFBF5E5A)),
    GaugeZone(95, 100, Color(0xFFFF4B44)),
)

/** 바늘이 가리키지 않는 구간의 진하기. */
const val UNLIT_ZONE_ALPHA = 0.3f

/** 화면에 보이는 숫자 [level]이 속한 구간. 경계의 값은 가운데에 가까운 구간에 속한다. */
fun gaugeZone(level: Int): GaugeZone =
    if (level <= 50) GAUGE_ZONES.first { level < it.to } else GAUGE_ZONES.last { level > it.from }

private const val STALE_ALPHA = 0.6f

/** 국내 관례대로 오르면 빨강, 내리면 파랑. */
fun signColor(value: BigDecimal?): Color = when (value?.signum()) {
    1 -> RISE
    -1 -> FALL
    else -> TEXT_DIM
}

/** 갱신이 멈춘 값은 흐리게 보인다. */
fun Modifier.dimmedUnless(fresh: Boolean) = if (fresh) this else alpha(STALE_ALPHA)

private val COLORS = darkColorScheme(
    primary = TEXT,
    onPrimary = BACKGROUND,
    secondary = TEXT,
    onSecondary = BACKGROUND,
    background = BACKGROUND,
    onBackground = TEXT,
    surface = BACKGROUND,
    onSurface = TEXT,
    surfaceVariant = RAISED,
    onSurfaceVariant = TEXT_DIM,
    surfaceTint = BACKGROUND,
    surfaceContainerHigh = RAISED,
    surfaceContainerHighest = RAISED,
    outline = OUTLINE,
    outlineVariant = LINE,
    error = WARNING,
    onError = BACKGROUND,
)

/** 숫자가 바뀌어도 폭이 그대로인 글자. */
private fun style(size: Int, lineHeight: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = lineHeight.sp, fontWeight = weight, fontFeatureSettings = "tnum")

private val PRICE = style(32, 38, FontWeight.SemiBold)
private val PRICE_SUB = style(20, 28, FontWeight.Medium)
private val TITLE = style(16, 22, FontWeight.Medium)
private val BODY = style(14, 20)
private val LABEL = style(12, 16)

/** 계기판 아래의 숫자. */
val GAUGE_LEVEL = style(16, 20, FontWeight.Medium)

/** 시세 화면 한 칸의 글자. 가격과 등락률을 가장 크게 한다. */
class QuoteStyle(val name: TextStyle, val detail: TextStyle, val price: TextStyle, val rate: TextStyle)

val QUOTE_LARGE = QuoteStyle(style(22, 30), style(14, 20), style(46, 52, FontWeight.SemiBold), style(34, 52, FontWeight.Medium))
val QUOTE_MEDIUM = QuoteStyle(style(17, 22), style(12, 16), style(32, 38, FontWeight.SemiBold), style(24, 38, FontWeight.Medium))
val QUOTE_SMALL = QuoteStyle(style(14, 18), style(11, 14), style(23, 32, FontWeight.SemiBold), style(18, 32, FontWeight.Medium))

/** 화면은 headlineLarge, headlineSmall, titleMedium, bodyMedium, labelMedium만 쓰고, 나머지는 Material 부품이 쓴다. */
private val TYPOGRAPHY = Typography(
    headlineLarge = PRICE,
    headlineSmall = PRICE_SUB,
    titleMedium = TITLE,
    bodyLarge = BODY,
    bodyMedium = BODY,
    bodySmall = LABEL,
    labelLarge = BODY,
    labelMedium = LABEL,
)

val CORNER = RoundedCornerShape(4.dp)

@Composable
fun QuantTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = COLORS,
    typography = TYPOGRAPHY,
    shapes = Shapes(CORNER, CORNER, CORNER, CORNER, CORNER),
    content = content,
)
