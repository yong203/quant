package io.github.yong203.quant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 화면을 채우는 크기는 Box가 받고, 안쪽 Column의 폭만 제한한다.
    Box(modifier.verticalScroll(rememberScrollState())) {
        Column(
            modifier = Modifier.padding(24.dp).widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("뒤로") }
                Text("설정", style = MaterialTheme.typography.headlineSmall)
            }

            Text("토스 API 키", style = MaterialTheme.typography.titleMedium)
            if (viewModel.editing) KeyForm(viewModel) else RegisteredKey(viewModel)
            when {
                viewModel.busy -> Text("확인하는 중…")
                else -> viewModel.notice?.let {
                    Text(it.text, color = MaterialTheme.colorScheme.run { if (it.isError) error else primary })
                }
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("화면 켜 두기", style = MaterialTheme.typography.titleMedium)
                    Text("앱이 떠 있는 동안 화면이 꺼지지 않습니다.", style = MaterialTheme.typography.bodyMedium)
                }
                Switch(checked = keepScreenOn, onCheckedChange = onKeepScreenOnChange)
            }
        }
    }
}

@Composable
private fun KeyForm(viewModel: SettingsViewModel) {
    OutlinedTextField(
        value = viewModel.clientId,
        onValueChange = { viewModel.clientId = it },
        label = { Text("client_id") },
        enabled = !viewModel.busy,
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedSecureTextField(
        state = viewModel.clientSecret,
        label = { Text("client_secret") },
        enabled = !viewModel.busy,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { viewModel.register() },
            enabled = !viewModel.busy && viewModel.clientId.isNotBlank() && viewModel.clientSecret.text.isNotBlank(),
        ) { Text("연결 확인 후 저장") }
        if (viewModel.registeredClientId != null) {
            OutlinedButton(onClick = viewModel::cancelEditing, enabled = !viewModel.busy) { Text("취소") }
        }
    }
}

@Composable
private fun RegisteredKey(viewModel: SettingsViewModel) {
    var confirmingDelete by remember { mutableStateOf(false) }

    Text("client_id: ${viewModel.registeredClientId}")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { viewModel.checkConnection() }, enabled = !viewModel.busy) { Text("연결 확인") }
        OutlinedButton(onClick = viewModel::startEditing, enabled = !viewModel.busy) { Text("교체") }
        OutlinedButton(onClick = { confirmingDelete = true }, enabled = !viewModel.busy) { Text("삭제") }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            text = { Text("이 기기에 저장된 토스 API 키를 삭제할까요?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    viewModel.delete()
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("취소") } },
        )
    }
}
