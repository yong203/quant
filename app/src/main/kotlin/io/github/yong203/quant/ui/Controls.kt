package io.github.yong203.quant.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.MarketPhase
import io.github.yong203.quant.monitor.MarketStatus

/** 손가락으로 누르는 것의 최소 크기. */
val TOUCH = 48.dp

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) =
    Button(onClick, enabled = enabled, shape = MaterialTheme.shapes.small) { Text(text) }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) =
    OutlinedButton(onClick, enabled = enabled, shape = MaterialTheme.shapes.small) { Text(text) }

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .defaultMinSize(TOUCH, TOUCH)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (enabled) colors.onSurface else colors.outline)
    }
}

@Composable
fun IconAction(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(TOUCH).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 상단 막대에서 열어 보던 화면 위에 겹치는 창. 바깥을 누르거나 뒤로 가면 [onClose]를 부른다.
 * 상단 막대는 창을 연 채로도 쓸 수 있게 덮지 않는다.
 */
@Composable
fun TopPanel(onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val close by rememberUpdatedState(onClose)
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        // 창 안의 빈 곳을 눌러도 닫히지 않도록 창을 감싸지 않고 뒤에 둔다.
        Box(Modifier.matchParentSize().padding(top = TOUCH).pointerInput(Unit) { detectTapGestures { close() } })
        // 상단 막대 아래에서 키보드 위까지만 쓴다.
        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = TOUCH, end = 8.dp).imePadding().padding(bottom = 8.dp).then(modifier),
            shape = MaterialTheme.shapes.small,
            color = colors.surfaceVariant,
            contentColor = colors.onSurface,
            border = BorderStroke(1.dp, colors.outline),
            content = content,
        )
    }
}

/** 여럿 중 하나를 고르는 글자. 고른 것은 밝게 하고 밑줄을 긋는다. */
@Composable
fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.width(56.dp).height(TOUCH).selectable(selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
        )
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(colors.onSurface),
            )
        }
    }
}

/** 장 상태. null이면 아직 모른다. [quiet]이면 거래 시간에도 글자를 밝게 하지 않는다. */
@Composable
fun MarketLabel(status: MarketStatus?, style: TextStyle, quiet: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val open = status != null && status.phase != MarketPhase.CLOSED
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        MarketDot(status)
        Text(
            status?.name ?: "확인 중",
            style = style,
            color = if (open && !quiet) colors.onSurface else colors.onSurfaceVariant,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
    }
}

/** 정규장, 그 밖의 거래 시간, 닫힌 시간을 점의 모양만으로도 구분되게 한다. 아직 모르면 그리지 않는다. */
@Composable
fun MarketDot(status: MarketStatus?) {
    val dot = Modifier.size(8.dp)
    when (status?.phase) {
        MarketPhase.REGULAR -> Box(dot.background(LIVE, CircleShape))
        MarketPhase.EXTENDED -> Box(dot.border(1.5.dp, LIVE, CircleShape))
        MarketPhase.CLOSED -> Box(dot.background(MaterialTheme.colorScheme.outline, CircleShape))
        null -> {}
    }
}

/** 전체 화면으로 열고 "뒤로"로 닫는 화면의 틀. 내용은 세로로 스크롤한다. */
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 720.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextAction("뒤로", onBack, Modifier.padding(start = 8.dp, end = 8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider()
        // 화면을 채우는 크기는 Box가 받고, 안쪽 Column의 폭만 제한한다.
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.padding(24.dp).widthIn(max = maxWidth),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}
