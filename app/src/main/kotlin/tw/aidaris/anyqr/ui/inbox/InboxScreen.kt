package tw.aidaris.anyqr.ui.inbox

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.aidaris.anyqr.data.db.ScanEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    viewModel: InboxViewModel = hiltViewModel(),
    onShowAsQr: (java.util.UUID) -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var openScan by remember { mutableStateOf<ScanEntity?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportAllTo(uri) { ok, err ->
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
                title = { Text("收件匣") },
                actions = {
                    IconButton(onClick = { saveLauncher.launch("anyqr-export.csv") }) {
                        Icon(Icons.Filled.IosShare, contentDescription = "匯出 CSV")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "設定")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
        ) {
            state.sections.forEach { section ->
                item(key = "h-${section.label}") {
                    Text(
                        section.label,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                items(section.rows, key = { it.scan.id }) { row ->
                    ListItem(
                        headlineContent = { Text(row.scan.note ?: row.scan.rawText.take(60)) },
                        supportingContent = { Text(row.scan.parsedType) },
                        modifier = Modifier.clickable { openScan = row.scan },
                    )
                }
            }
        }
    }

    openScan?.let { s ->
        ScanDetailSheet(
            scan = s,
            onDismiss = { openScan = null },
            onSaveNote = viewModel::updateNote,
            onDelete = viewModel::delete,
            onShowAsQr = onShowAsQr,
            onTogglePin = viewModel::setPinned,
        )
    }
}
