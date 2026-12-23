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

/** 실시간으로 연결된 상태. */
val LIVE = Color(0xFF63B27F)

/** 끊김과 오류. 상승의 빨강과 헷갈리지 않게 노랑으로 한다. */
private val WARNING = Color(0xFFD9A84E)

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

private val CORNER = RoundedCornerShape(4.dp)

@Composable
fun QuantTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = COLORS,
    typography = TYPOGRAPHY,
    shapes = Shapes(CORNER, CORNER, CORNER, CORNER, CORNER),
    content = content,
)
