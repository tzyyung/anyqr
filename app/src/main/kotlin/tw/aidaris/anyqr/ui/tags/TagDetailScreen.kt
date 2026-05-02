package tw.aidaris.anyqr.ui.tags

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.aidaris.anyqr.data.db.ScanEntity
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagDetailScreen(
    onBack: () -> Unit,
    onShowAsQr: (UUID) -> Unit,
    viewModel: TagDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTo(uri) { ok, err ->
                Toast.makeText(
                    ctx,
                    if (ok) "已匯出" else "匯出失敗：$err",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.tag?.name ?: "標籤") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val name = state.tag?.name ?: "tag"
                        saveLauncher.launch("anyqr-$name.csv")
                    }) {
                        Icon(Icons.Filled.IosShare, contentDescription = "匯出 CSV")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {

            item("actions") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(onClick = { viewModel.setActive() }, label = { Text("設為使用中") })
                }
            }

            if (state.pinned.isNotEmpty()) {
                item("pin-header") {
                    Text(
                        "★ 已釘選",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                items(state.pinned, key = { it.id }) { scan ->
                    ScanRow(scan, viewModel::setPinned, onShowAsQr)
                }
            }

            if (state.recent.isNotEmpty()) {
                item("recent-header") {
                    Text(
                        "最近",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                items(state.recent, key = { it.id }) { scan ->
                    ScanRow(scan, viewModel::setPinned, onShowAsQr)
                }
            }
        }
    }
}

@Composable
private fun ScanRow(
    scan: ScanEntity,
    onTogglePin: (UUID, Boolean) -> Unit,
    onShowAsQr: (UUID) -> Unit,
) {
    ListItem(
        leadingContent = {
            IconButton(onClick = { onTogglePin(scan.id, !scan.pinned) }) {
                Icon(
                    if (scan.pinned) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (scan.pinned) "取消釘選" else "釘選",
                )
            }
        },
        headlineContent = { Text(scan.note ?: scan.rawText.take(60)) },
        supportingContent = { Text(scan.parsedType) },
        modifier = Modifier.clickable { onShowAsQr(scan.id) },
    )
}
