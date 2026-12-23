package io.github.yong203.quant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun MainScreen(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        Text(
            text = "Quant",
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.align(Alignment.Center),
        )
        TextButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Text("설정")
        }
    }
}
