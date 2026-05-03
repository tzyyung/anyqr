package tw.aidaris.anyqr.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSellers: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("設定") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("掃描重複偵測") {
                Text(
                    "新標籤的預設視窗：${secondsToLabel(state.defaultDuplicateWindowSeconds)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                ChipGrid(
                    options = listOf(0 to "停用", 60 to "1 分", 300 to "5 分", 1800 to "30 分", -1 to "永遠"),
                    current = state.defaultDuplicateWindowSeconds,
                    onSelect = viewModel::setDefaultDupWindow,
                )
            }

            Section("掃完一批後暫停掃描") {
                Text(
                    "目前：${cooldownLabel(state.postBatchCooldownSeconds)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                ChipGrid(
                    options = listOf(0, 1, 2, 3, 5, 10).map { it to cooldownLabel(it) },
                    current = state.postBatchCooldownSeconds,
                    onSelect = viewModel::setPostBatchCooldown,
                )
            }

            Section("資料完整時的回饋") {
                ToggleRow(
                    label = "完成時振動",
                    checked = state.hapticOnComplete,
                    onChange = viewModel::setHaptic,
                )
                ToggleRow(
                    label = "完成時播放提示音",
                    checked = state.soundOnComplete,
                    onChange = viewModel::setSound,
                )
            }

            OutlinedButton(
                onClick = onOpenSellers,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("店家管理") }

            OutlinedButton(
                onClick = { showConfirm = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清除所有資料") }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("清除所有資料？") },
            text = { Text("會移除所有掃描、標籤、釘選與設定。儲存的圖片不會立即刪除。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearAllData { showConfirm = false }
                }) { Text("確定清除", color = Color.Red) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(4.dp))
        content()
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ChipGrid(options: List<Pair<Int, String>>, current: Int, onSelect: (Int) -> Unit) {
    // Wrap chips into rows of 3 so they don't overflow on narrow screens.
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(3).forEach { rowOptions ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowOptions.forEach { (value, label) ->
                    AssistChip(
                        onClick = { onSelect(value) },
                        label = {
                            Text(if (value == current) "✓ $label" else label)
                        },
                    )
                }
            }
        }
    }
}

private fun secondsToLabel(seconds: Int): String = when (seconds) {
    0 -> "停用"
    -1 -> "永遠"
    60 -> "1 分鐘"
    300 -> "5 分鐘"
    1800 -> "30 分鐘"
    else -> "$seconds 秒"
}

private fun cooldownLabel(seconds: Int): String = if (seconds <= 0) "停用" else "$seconds 秒"
