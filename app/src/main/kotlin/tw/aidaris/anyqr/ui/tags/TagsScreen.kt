package tw.aidaris.anyqr.ui.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.LaunchedEffect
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

@Composable
fun TagsScreen(
    viewModel: TagsViewModel = hiltViewModel(),
    onOpenTag: (java.util.UUID) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }

    // Local visible list. During drag, onMove only mutates this; DB write
    // happens once when the dragged item settles. Without this buffer, Room's
    // observeAll Flow re-emits on every onMove, the LazyColumn rebuilds
    // mid-animation, and the user sees the row jitter back to source-of-truth
    // each frame.
    var localTags by remember { mutableStateOf(state.tags) }
    // Sync from VM when the *set* of tag ids changes (insert/delete/rename),
    // not just the order — that way our local order during drag isn't stomped.
    LaunchedEffect(state.tags) {
        val incomingIds = state.tags.map { it.tag.id }.toSet()
        val localIds = localTags.map { it.tag.id }.toSet()
        if (incomingIds != localIds || localTags.isEmpty()) {
            localTags = state.tags
        } else {
            // ids unchanged — keep local order, but refresh the row data so
            // scanCount / name updates show through.
            val byId = state.tags.associateBy { it.tag.id }
            localTags = localTags.mapNotNull { byId[it.tag.id] }
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        localTags = localTags.toMutableList().apply {
            add(to.index, removeAt(from.index))
        }
    }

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
            items(localTags, key = { it.tag.id }) { row ->
                ReorderableItem(reorderState, key = row.tag.id) { isDragging ->
                    // When this item finishes dragging, persist the now-final
                    // local order to DB. Commit only on the rising edge of
                    // !isDragging so we don't write while still dragging.
                    LaunchedEffect(isDragging) {
                        if (!isDragging) {
                            val ids = localTags.map { it.tag.id }
                            val current = state.tags.map { it.tag.id }
                            if (ids != current) viewModel.reorder(ids)
                        }
                    }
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
