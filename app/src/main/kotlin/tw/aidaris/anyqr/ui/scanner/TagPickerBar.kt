package tw.aidaris.anyqr.ui.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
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
    onPick: (UUID) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenUrl: (() -> Unit)? = null,
) {
    Surface(modifier = modifier.padding(8.dp), tonalElevation = 4.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(8.dp),
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                if (onOpenUrl != null) {
                    item(key = "open-url") {
                        AssistChip(
                            onClick = onOpenUrl,
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.OpenInBrowser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("開啟")
                                }
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = Color(0xFF1B5E20),
                                labelColor = Color.White,
                                leadingIconContentColor = Color.White,
                            ),
                        )
                    }
                }
                items(tags, key = { it.id }) { t ->
                    AssistChip(
                        onClick = { onPick(t.id) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).background(Color(t.color), CircleShape))
                                Spacer(Modifier.width(6.dp))
                                Text(t.name)
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onSkip) { Text("略過") }
        }
    }
}
