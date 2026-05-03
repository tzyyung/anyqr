package tw.aidaris.anyqr.ui.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import tw.aidaris.anyqr.data.db.TagEntity
import java.util.UUID

@Composable
fun TagPickerBar(
    tags: List<TagEntity>,
    pendingCount: Int,
    onPick: (UUID) -> Unit,
    onSkip: () -> Unit,
    onDiscard: () -> Unit,
    onContinueAccumulating: () -> Unit,
    modifier: Modifier = Modifier,
    suggestedTagName: String? = null,
    completenessLabel: String? = null,
    completenessStatus: CompletenessStatus = CompletenessStatus.EMPTY,
) {
    Surface(
        color = Color.Black.copy(alpha = 0.85f),
        contentColor = Color.White,
        modifier = modifier.fillMaxWidth(),
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            // Header line: prefer the BatchCompleteness label (e.g. "新電子發票
            // — 品項 2/4 (對右 QR 補完)") so the user sees what's missing
            // before committing. Fall back to a generic count when no label.
            val header = if (!completenessLabel.isNullOrBlank()) {
                "$completenessLabel · $pendingCount 筆"
            } else {
                "累積中：$pendingCount 筆 — 點標籤儲存，或繼續累積"
            }
            val headerColor = when (completenessStatus) {
                CompletenessStatus.COMPLETE -> Color(0xFF81C784)
                CompletenessStatus.PARTIAL -> Color(0xFFFFB74D)
                else -> Color.White
            }
            Text(text = header, color = headerColor)
            Spacer(Modifier.size(8.dp))

            // Tag chips row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tags, key = { it.id }) { t ->
                    val isSuggested = t.name == suggestedTagName
                    AssistChip(
                        onClick = { onPick(t.id) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).background(Color(t.color), CircleShape))
                                Spacer(Modifier.width(6.dp))
                                if (isSuggested) {
                                    Text("✓ ${t.name}")
                                } else {
                                    Text(t.name)
                                }
                            }
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (isSuggested) Color(0xFFC8E6C9) else Color.White.copy(alpha = 0.95f),
                            labelColor = Color.Black,
                        ),
                        border = if (isSuggested) {
                            androidx.compose.foundation.BorderStroke(2.dp, Color(0xFF2E7D32))
                        } else null,
                    )
                }
            }

            Spacer(Modifier.size(8.dp))

            // Action row
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSkip) {
                    Text("略過", color = Color.White)
                }
                TextButton(onClick = onDiscard) {
                    Text("放棄", color = Color(0xFFFF8A80))
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = onContinueAccumulating) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("繼續累積")
                }
            }
        }
    }
}
