package tw.aidaris.anyqr.ui.inbox

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.decode.EInvoiceParser
import java.text.NumberFormat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InboxScreen(
    viewModel: InboxViewModel = hiltViewModel(),
    onShowAsQr: (java.util.UUID) -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bulkLottery by viewModel.bulkLottery.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var openScan by remember { mutableStateOf<ScanEntity?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val inSelection = state.selectedIds.isNotEmpty()
    BackHandler(enabled = inSelection) { viewModel.clearSelection() }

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
            if (inSelection) {
                val totalRows = state.sections.sumOf { it.rows.size }
                TopAppBar(
                    title = { Text("已選 ${state.selectedIds.size} / $totalRows") },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = "取消選取")
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::selectAll) {
                            Icon(Icons.Filled.DoneAll, contentDescription = "全選")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "刪除選取")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                )
            } else {
                TopAppBar(
                    title = { Text("收件匣") },
                    actions = {
                        IconButton(
                            onClick = viewModel::bulkCheckLottery,
                            enabled = !bulkLottery.checking,
                        ) {
                            Icon(Icons.Filled.EmojiEvents, contentDescription = "一鍵對獎")
                        }
                        IconButton(onClick = { saveLauncher.launch("anyqr-export.csv") }) {
                            Icon(Icons.Filled.IosShare, contentDescription = "匯出 CSV")
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = "設定")
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Filter chips — hidden during selection mode (clutter).
            if (!inSelection && state.totalCount > 0) {
                FilterChipsRow(
                    current = state.filter,
                    allTags = state.allTags,
                    onSelect = viewModel::setFilter,
                )
            }

            if (state.sections.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (state.totalCount == 0) "還沒有任何掃描"
                        else "目前篩選沒有符合的項目",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                state.sections.forEachIndexed { sectionIdx, section ->
                    if (sectionIdx > 0) {
                        item(key = "div-${section.label}") {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }

                    item(key = "h-${section.label}") {
                        SectionHeader(section.label, section.rows.size)
                    }

                        items(section.rows, key = { it.scan.id }) { row ->
                            InboxRowItem(
                                row = row,
                                selected = state.selectedIds.contains(row.scan.id),
                                inSelection = inSelection,
                                onClick = {
                                    if (inSelection) viewModel.toggleSelection(row.scan.id)
                                    else openScan = row.scan
                                },
                                onLongClick = { viewModel.toggleSelection(row.scan.id) },
                                onTogglePin = {
                                    viewModel.setPinned(row.scan.id, !row.scan.pinned)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    openScan?.let { s ->
        val rowForOpen = state.sections
            .flatMap { it.rows }
            .firstOrNull { it.scan.id == s.id }
        ScanDetailSheet(
            scan = s,
            currentTags = rowForOpen?.tags.orEmpty(),
            allTags = state.allTags,
            extraRightItems = rowForOpen?.mergedRightItems.orEmpty(),
            extraScansInSession = (rowForOpen?.mergedRightScans.orEmpty() +
                rowForOpen?.mergedOtherScans.orEmpty()),
            onDismiss = { openScan = null },
            onSaveNote = viewModel::updateNote,
            onDelete = viewModel::delete,
            onShowAsQr = onShowAsQr,
            onTogglePin = viewModel::setPinned,
            onSetPaperPeriod = viewModel::setPaperInvoicePeriod,
            onSetTag = viewModel::setTagForScan,
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("刪除 ${state.selectedIds.size} 筆掃描？") },
            text = { Text("此動作無法復原。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSelected()
                    showDeleteConfirm = false
                }) { Text("刪除", color = Color.Red) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    if (bulkLottery.checking) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("對獎中⋯") },
            text = { Text("正在向財政部抓取中獎號碼") },
            confirmButton = {},
        )
    } else if (bulkLottery.finished) {
        val checkedCount = bulkLottery.periodSummary
            .filter { it.xmlAvailable }
            .sumOf { it.invoiceCount }
        val pendingCount = bulkLottery.totalEligible - checkedCount
        AlertDialog(
            onDismissRequest = viewModel::clearBulkLotteryResult,
            title = {
                Text(
                    when {
                        bulkLottery.errorMessage != null -> "對獎失敗"
                        bulkLottery.totalNtdWon > 0 -> "🎉 共中 NT$ ${bulkLottery.totalNtdWon}"
                        checkedCount == 0 && pendingCount > 0 -> "尚無公開獎號"
                        else -> "都沒中獎"
                    }
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    if (bulkLottery.errorMessage != null) {
                        Text(bulkLottery.errorMessage!!)
                    } else {
                        Text(
                            "共 ${bulkLottery.totalEligible} 張，已對獎 $checkedCount 張，中 ${bulkLottery.wins.size} 張",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (pendingCount > 0) {
                            Text(
                                "另 $pendingCount 張尚未開獎或未在公開資料",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (bulkLottery.periodSummary.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "依期別",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            bulkLottery.periodSummary.forEach { s ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                    Text(
                                        formatPeriod(s.periodCode),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        if (!s.xmlAvailable) "${s.invoiceCount} 張・尚無獎號"
                                        else "${s.invoiceCount} 張・中 ${s.winCount}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (!s.xmlAvailable)
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        else if (s.winCount > 0)
                                            MaterialTheme.colorScheme.primary
                                        else
                                            MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                        if (bulkLottery.wins.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "中獎清單",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            bulkLottery.wins.forEach { w ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                    Text(
                                        "${if (w.isPaper) "紙" else "電"} ${w.invoiceNumberWithDash}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        "NT\$ ${w.ntdWon}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearBulkLotteryResult) { Text("關閉") }
            },
        )
    }
}

@Composable
private fun FilterChipsRow(
    current: InboxFilter,
    allTags: List<TagEntity>,
    onSelect: (InboxFilter) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item("all") {
            androidx.compose.material3.FilterChip(
                selected = current is InboxFilter.All,
                onClick = { onSelect(InboxFilter.All) },
                label = { Text("全部") },
            )
        }
        items(allTags, key = { "tag-${it.id}" }) { t ->
            androidx.compose.material3.FilterChip(
                selected = current is InboxFilter.ByTag && current.tagId == t.id,
                onClick = { onSelect(InboxFilter.ByTag(t.id)) },
                label = { Text(t.name) },
            )
        }
        item("untagged") {
            androidx.compose.material3.FilterChip(
                selected = current is InboxFilter.Untagged,
                onClick = { onSelect(InboxFilter.Untagged) },
                label = { Text("未分類") },
            )
        }
        item("url") {
            androidx.compose.material3.FilterChip(
                selected = current is InboxFilter.UrlOnly,
                onClick = { onSelect(InboxFilter.UrlOnly) },
                label = { Text("連結") },
            )
        }
    }
}

@Composable
private fun SectionHeader(label: String, count: Int) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "$count",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InboxRowItem(
    row: InboxRow,
    selected: Boolean,
    inSelection: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val scan = row.scan
    val rowBg =
        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surface

    Surface(
        color = rowBg,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (inSelection) {
                    SelectionIndicator(selected)
                    Spacer(Modifier.width(8.dp))
                }
                if (row.tags.isEmpty()) {
                    UntaggedChip()
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.tags.forEach { tag -> TagPill(tag) }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    timeFormatter.format(scan.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                // Tap to pin/unpin without opening detail sheet. Filled gold
                // star = pinned (sticks to top of date section); outline gray
                // = not pinned.
                IconButton(
                    onClick = onTogglePin,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        if (scan.pinned) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (scan.pinned) "取消釘選" else "釘選 (排到最上)",
                        tint = if (scan.pinned)
                            Color(0xFFFFC107)
                        else
                            MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            val parser = remember { EInvoiceParser() }
            val display = remember(row, scan) { computeRowDisplay(row, parser) }

            Text(
                display.headline,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (display.subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    display.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            if (display.items != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    display.items,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
    }
}

@Composable
private fun SelectionIndicator(selected: Boolean) {
    val color = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outline
    Surface(
        color = if (selected) color else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = CircleShape,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(2.dp, color),
        modifier = Modifier.size(20.dp),
    ) {
        if (selected) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun TagPill(tag: TagEntity) {
    val tagColor = Color(tag.color)
    Surface(
        color = tagColor.copy(alpha = 0.15f),
        contentColor = tagColor,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(8.dp).background(tagColor, CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                tag.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private data class RowDisplay(
    val headline: String,
    val subtitle: String? = null,
    val items: String? = null,
)

private val ntdFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale.TAIWAN)

private fun computeRowDisplay(row: InboxRow, parser: EInvoiceParser): RowDisplay {
    val scan = row.scan
    if (!scan.note.isNullOrBlank()) {
        return RowDisplay(
            headline = scan.note,
            subtitle = scan.rawText.take(80),
        )
    }
    val invoice = parser.parseLeft(scan.rawText)
    if (invoice != null) {
        val total = "NT$ ${ntdFormatter.format(invoice.totalAmountNtd)}"
        val date = invoice.isoDate.replace('-', '/')
        val items = (invoice.items + row.mergedRightItems).distinctBy { it.name }
        val itemLine = if (items.isNotEmpty()) {
            val joined = items.joinToString("、") { it.name }
            if (items.size > 3) "$joined  共 ${items.size} 項" else joined
        } else null
        return RowDisplay(
            headline = "電子發票 ${invoice.invoiceNumber}",
            subtitle = "$date  ·  $total",
            items = itemLine,
        )
    }
    if (scan.parsedData?.contains("\"kind\":\"paper\"") == true) {
        val numberDashed = if (scan.rawText.length == 10)
            "${scan.rawText.substring(0, 2)}-${scan.rawText.substring(2)}"
        else scan.rawText
        val periodCode = Regex("""\"periodCode\":\"(\d{5})\"""")
            .find(scan.parsedData)?.groupValues?.get(1)
        return RowDisplay(
            headline = "紙本發票 $numberDashed",
            subtitle = periodCode?.let { formatPeriod(it) } ?: "尚未選擇期別",
        )
    }
    val rightItems = if (scan.rawText.startsWith("**")) parser.parseRightItems(scan.rawText) else emptyList()
    if (rightItems.isNotEmpty()) {
        return RowDisplay(
            headline = "電子發票明細",
            subtitle = rightItems.joinToString("、") { it.name },
        )
    }
    // 1D barcode (15-char e-invoice form) — only the invoice number, no
    // amount / items / date. Stub display so the user can at least identify
    // the receipt; scanning the left QR later upgrades this to the full row.
    val barcodeInvoice = parser.parseBarcodeInvoiceNumber(scan.rawText)
    if (barcodeInvoice != null) {
        val periodCode = scan.rawText.take(5)
        return RowDisplay(
            headline = "電子發票 $barcodeInvoice",
            subtitle = "${formatPeriod(periodCode)} · 僅條碼",
        )
    }
    val t = scan.rawText.trim()
    if (t.startsWith("http://", true) || t.startsWith("https://", true)) {
        return RowDisplay(headline = t)
    }
    return RowDisplay(headline = scan.rawText.take(120))
}

@Composable
private fun UntaggedChip() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            "未分類",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}
