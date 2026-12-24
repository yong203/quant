package io.github.yong203.quant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.CardView
import io.github.yong203.quant.monitor.Measure
import io.github.yong203.quant.monitor.PERIODS

private val OPTION_WIDTH = 144.dp

/** 카드에 보일 기간과 항목을 고르는 메뉴. 바깥을 누를 때까지 열려 있고, 열 때 [onOpen]을 부른다. */
@Composable
fun CardViewMenu(view: CardView, onChange: (CardView) -> Unit, onOpen: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        TextAction("표시", {
            onOpen()
            open = true
        })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = colors.surfaceVariant,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, colors.outline),
        ) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                Options("기간", PERIODS, view.periods, { "${it}일" }) { onChange(view.toggle(it)) }
                val (domestic, common) = Measure.entries.partition { it.domestic }
                Options("항목", common, view.measures, { it.title }) { onChange(view.toggle(it)) }
                Options("국내 종목만", domestic, view.measures, { it.title }) { onChange(view.toggle(it)) }
            }
        }
    }
}

@Composable
private fun <T> Options(title: String, all: List<T>, shown: List<T>, name: (T) -> String, onToggle: (T) -> Unit) {
    Column(Modifier.width(OPTION_WIDTH)) {
        Label(title, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        for (item in all) {
            val checked = item in shown
            Row(
                Modifier
                    .width(OPTION_WIDTH)
                    .height(TOUCH)
                    .toggleable(checked, role = Role.Checkbox) { onToggle(item) }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked, onCheckedChange = null)
                Text(name(item), color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
