package tw.aidaris.anyqr.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("新標籤的預設重複偵測視窗：${secondsToLabel(state.defaultDuplicateWindowSeconds)}")
            FlowRowDuplicateChips(
                current = state.defaultDuplicateWindowSeconds,
                onSelect = viewModel::setDefaultDupWindow,
            )

            androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
            Text("掃完一批後暫停掃描：${cooldownLabel(state.postBatchCooldownSeconds)}")
            FlowRowCooldownChips(
                current = state.postBatchCooldownSeconds,
                onSelect = viewModel::setPostBatchCooldown,
            )

            androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
            Text("資料完整時的回饋", style = MaterialTheme.typography.titleSmall)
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

            OutlinedButton(
                onClick = onOpenSellers,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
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
                }) { Text("確定清除", color = androidx.compose.ui.graphics.Color.Red) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun FlowRowDuplicateChips(current: Int, onSelect: (Int) -> Unit) {
    val options = listOf(0 to "停用", 60 to "1 分", 300 to "5 分", 1800 to "30 分", -1 to "永遠")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.chunked(3).forEach { rowOptions ->
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
    -1 -> "永遠 (任何時間都警告)"
    60 -> "1 分鐘"
    300 -> "5 分鐘"
    1800 -> "30 分鐘"
    else -> "$seconds 秒"
}

private fun cooldownLabel(seconds: Int): String = if (seconds <= 0) "停用" else "$seconds 秒"

@Composable
private fun FlowRowCooldownChips(current: Int, onSelect: (Int) -> Unit) {
    val options = listOf(0, 1, 2, 3, 5, 10)
    androidx.compose.foundation.layout.Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { value ->
            AssistChip(
                onClick = { onSelect(value) },
                label = {
                    Text(
                        if (value == current) "✓ ${cooldownLabel(value)}" else cooldownLabel(value),
                    )
                },
            )
        }
    }
}
