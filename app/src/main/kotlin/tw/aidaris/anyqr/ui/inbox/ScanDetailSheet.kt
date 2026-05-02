package tw.aidaris.anyqr.ui.inbox

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import tw.aidaris.anyqr.data.db.ScanEntity
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanDetailSheet(
    scan: ScanEntity,
    onDismiss: () -> Unit,
    onSaveNote: (UUID, String?) -> Unit,
    onDelete: (UUID) -> Unit,
    onShowAsQr: (UUID) -> Unit = {},
    onTogglePin: (UUID, Boolean) -> Unit = { _, _ -> },
) {
    val ctx = LocalContext.current
    var note by remember(scan.id) { mutableStateOf(scan.note ?: "") }
    val openableUrl = remember(scan.rawText) { guessUrl(scan.rawText) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(16.dp)) {
            Text(scan.rawText, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))

            if (openableUrl != null) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(openableUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("開啟連結") }
                Spacer(Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("備註") },
                minLines = 4, maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDelete(scan.id); onDismiss() }) { Text("刪除") }
                TextButton(onClick = { onTogglePin(scan.id, !scan.pinned) }) {
                    Text(if (scan.pinned) "取消釘選" else "釘選")
                }
                TextButton(onClick = { onShowAsQr(scan.id); onDismiss() }) { Text("顯示成 QR") }
                Spacer(Modifier.weight(1f))
                Button(onClick = {
                    onSaveNote(scan.id, note.ifBlank { null })
                    onDismiss()
                }) { Text("儲存") }
            }
        }
    }
}

private fun guessUrl(text: String): String? {
    val t = text.trim()
    return when {
        t.startsWith("http://", ignoreCase = true) -> t
        t.startsWith("https://", ignoreCase = true) -> t
        t.matches(Regex("""^[\w-]+(\.[\w-]+)+(/.*)?$""")) -> "https://$t"
        else -> null
    }
}
