package tw.aidaris.anyqr.ui.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.aidaris.anyqr.data.db.ScanEntity

@Composable
fun InboxScreen(viewModel: InboxViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openScan by remember { mutableStateOf<ScanEntity?>(null) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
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

    openScan?.let { s ->
        ScanDetailSheet(
            scan = s,
            onDismiss = { openScan = null },
            onSaveNote = viewModel::updateNote,
            onDelete = viewModel::delete,
        )
    }
}
