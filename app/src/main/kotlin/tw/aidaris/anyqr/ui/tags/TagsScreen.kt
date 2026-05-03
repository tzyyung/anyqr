package tw.aidaris.anyqr.ui.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items

@Composable
fun TagsScreen(
    viewModel: TagsViewModel = hiltViewModel(),
    onOpenTag: (java.util.UUID) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }

    val lazyListState = rememberLazyListState()
    // Track an "in-flight" reorder we're animating but haven't pushed to DB yet.
    // ReorderableLazyList wants stable item IDs — use the tag list directly,
    // mutating positions optimistically while the user drags, then commit to
    // the repo on settle.
    val reorderState = rememberReorderableLazyListState(
        lazyListState = lazyListState,
        onMove = { from, to -> viewModel.reorderByIndex(from.index, to.index) },
    )

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) {
                Icon(Icons.Filled.Add, contentDescription = "新標籤")
            }
        },
    ) { padding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            items(state.tags, key = { it.tag.id }) { row ->
                ReorderableItem(reorderState, key = row.tag.id) { isDragging ->
                    // Lift visually while dragging — Surface bumps elevation when
                    // selected so the row stands out from its neighbors.
                    val tonalElevation = if (isDragging) 8.dp else 0.dp
                    Surface(tonalElevation = tonalElevation) {
                        ListItem(
                            leadingContent = {
                                Box(
                                    Modifier.size(16.dp).background(Color(row.tag.color), CircleShape),
                                )
                            },
                            headlineContent = { Text(row.tag.name) },
                            supportingContent = { Text("${row.scanCount} scans") },
                            trailingContent = {
                                IconButton(
                                    onClick = {},
                                    modifier = Modifier.draggableHandle(),
                                ) {
                                    Icon(
                                        Icons.Filled.DragHandle,
                                        contentDescription = "拖曳排序",
                                    )
                                }
                            },
                            modifier = Modifier.clickable { onOpenTag(row.tag.id) },
                        )
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("新標籤") },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("名稱") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) viewModel.create(name.trim(), 0xFF424242.toInt(), 300, null)
                    showCreate = false
                }) { Text("建立") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("取消") }
            },
        )
    }
}
