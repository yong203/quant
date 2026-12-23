package io.github.yong203.quant.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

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
