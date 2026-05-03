package tw.aidaris.anyqr.ui.inbox

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.decode.EInvoice
import tw.aidaris.anyqr.data.decode.EInvoiceItem
import tw.aidaris.anyqr.data.decode.EInvoiceParser
import java.text.NumberFormat
import java.util.Locale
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
    extraRightItems: List<tw.aidaris.anyqr.data.decode.EInvoiceItem> = emptyList(),
    extraScansInSession: List<ScanEntity> = emptyList(),
    onSetPaperPeriod: (UUID, String) -> Unit = { _, _ -> },
    currentTags: List<tw.aidaris.anyqr.data.db.TagEntity> = emptyList(),
    allTags: List<tw.aidaris.anyqr.data.db.TagEntity> = emptyList(),
    onSetTag: (UUID, UUID?) -> Unit = { _, _ -> },
    sellerVm: SellerLookupViewModel = hiltViewModel(),
    lotteryVm: LotteryViewModel = hiltViewModel(),
) {
    val ctx = LocalContext.current
    var note by remember(scan.id) { mutableStateOf(scan.note ?: "") }
    val openableUrl = remember(scan.rawText) { guessUrl(scan.rawText) }
    val parser = remember { EInvoiceParser() }
    val invoice = remember(scan.rawText) { parser.parseLeft(scan.rawText) }
    val rightItems = remember(scan.rawText) {
        if (scan.rawText.startsWith("**")) parser.parseRightItems(scan.rawText) else emptyList()
    }
    // Paper-invoice scan (from OCR): rawText is a 10-char number, parsedData has kind=paper.
    val isPaperInvoice = remember(scan.parsedData) { scan.parsedData?.contains("\"kind\":\"paper\"") == true }
    val paperPeriodCode = remember(scan.parsedData) {
        Regex("""\"periodCode\":\"(\d{5})\"""").find(scan.parsedData ?: "")?.groupValues?.get(1)
    }

    var renameDialogTaxId by remember { mutableStateOf<String?>(null) }

    // Trigger seller observation if invoice
    LaunchedEffect(invoice?.sellerTaxId) {
        invoice?.sellerTaxId?.let { sellerVm.observe(it) }
    }
    val sellerName by sellerVm.name.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(16.dp)) {
            if (invoice != null) {
                val combined = invoice.copy(items = invoice.items + extraRightItems)
                EInvoiceCard(
                    invoice = combined,
                    sellerName = sellerName,
                    onSellerClick = { renameDialogTaxId = invoice.sellerTaxId },
                    onLookup = {
                        runCatching {
                            ctx.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://invoice.etax.nat.gov.tw/index.html"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                )
                if (extraScansInSession.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "包含 ${1 + extraScansInSession.size} 個 code（左 QR + ${extraScansInSession.size} 個其他）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    extraScansInSession.forEach { other ->
                        Text(
                            "・${other.format}：${other.rawText.take(60)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Lottery section
                Spacer(Modifier.height(8.dp))
                LotterySection(
                    invoice = invoice,
                    vm = lotteryVm,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(
                    "原始 QR 內容",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    scan.rawText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (isPaperInvoice) {
                PaperInvoiceCard(
                    scanId = scan.id,
                    number = scan.rawText,
                    periodCode = paperPeriodCode,
                    onSetPeriod = onSetPaperPeriod,
                    vm = lotteryVm,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
            } else if (rightItems.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "電子發票明細",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        val ntd = NumberFormat.getIntegerInstance(Locale.TAIWAN)
                        rightItems.forEach { item -> ItemRow(item, ntd) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(
                    "原始 QR 內容",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    scan.rawText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(scan.rawText, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(12.dp))

            // Tag picker — change classification of this scan.
            if (allTags.isNotEmpty()) {
                Text(
                    "分類",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                val currentId = currentTags.firstOrNull()?.id
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item("untagged") {
                        androidx.compose.material3.FilterChip(
                            selected = currentId == null,
                            onClick = { onSetTag(scan.id, null) },
                            label = { Text("未分類") },
                        )
                    }
                    items(allTags, key = { it.id }) { t ->
                        androidx.compose.material3.FilterChip(
                            selected = t.id == currentId,
                            onClick = { onSetTag(scan.id, t.id) },
                            label = { Text(t.name) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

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

    renameDialogTaxId?.let { tid ->
        var draft by remember(tid) { mutableStateOf(sellerName ?: "") }
        AlertDialog(
            onDismissRequest = { renameDialogTaxId = null },
            title = { Text("命名店家") },
            text = {
                Column {
                    Text(
                        "統編：$tid",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it },
                        label = { Text("店名") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (draft.isNotBlank()) sellerVm.rename(tid, draft.trim())
                    renameDialogTaxId = null
                }) { Text("儲存") }
            },
            dismissButton = {
                TextButton(onClick = { renameDialogTaxId = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun EInvoiceCard(
    invoice: EInvoice,
    sellerName: String?,
    onSellerClick: () -> Unit,
    onLookup: () -> Unit,
) {
    val ntd = NumberFormat.getIntegerInstance(Locale.TAIWAN)
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("電子發票", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            kv("發票號碼", invoice.invoiceNumber)
            kv("日期", invoice.isoDate)
            kv("金額", "NT$ ${ntd.format(invoice.totalAmountNtd)}")

            // Seller line is clickable — opens rename dialog.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSellerClick() }
                    .padding(vertical = 1.dp),
            ) {
                Text(
                    "賣方：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sellerName != null) {
                    Text(
                        "$sellerName ",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "(${invoice.sellerTaxId})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        invoice.sellerTaxId,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "點擊命名",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            invoice.buyerTaxId?.let { kv("買方統編", it) }

            if (invoice.items.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "品項",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                invoice.items.forEach { item -> ItemRow(item, ntd) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onLookup, modifier = Modifier.fillMaxWidth()) {
                Text("在財政部網站查發票")
            }
        }
    }
}

@Composable
private fun ItemRow(item: EInvoiceItem, ntd: NumberFormat) {
    val unitPrice = item.unitPrice.toLongOrNull()
    val qty = item.quantity.toLongOrNull()
    val qtyPart = if (qty != null && qty != 1L) "× $qty  " else ""
    val pricePart = if (unitPrice != null) "NT\$ ${ntd.format(unitPrice)}" else item.unitPrice
    val rightText = "$qtyPart$pricePart"

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            item.name,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Text(
            rightText,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun kv(k: String, v: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            "$k：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(v, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PaperInvoiceCard(
    scanId: UUID,
    number: String,
    periodCode: String?,
    onSetPeriod: (UUID, String) -> Unit,
    vm: LotteryViewModel,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val invoiceWithDash = if (number.length == 10) "${number.substring(0, 2)}-${number.substring(2)}" else number
    var showPeriodPicker by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("紙本發票（OCR）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text("發票號碼：", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(invoiceWithDash, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                    .clickable { showPeriodPicker = true },
            ) {
                Text("期別：", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (periodCode != null) formatPeriod(periodCode) else "點此選擇",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (periodCode == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.OutlinedButton(
                onClick = {
                    if (periodCode != null) vm.check(invoiceWithDash, periodCode)
                    else showPeriodPicker = true
                },
                enabled = !state.checking,
                modifier = Modifier.fillMaxWidth(),
            ) {
                when {
                    state.checking -> Text("查詢中⋯")
                    state.ntdWon != null && state.ntdWon!! > 0 -> Text("🎉 中獎 NT$ ${state.ntdWon}")
                    state.ntdWon != null -> Text("未中獎")
                    state.errorMessage != null -> Text(state.errorMessage!!)
                    periodCode == null -> Text("選擇期別 → 對獎")
                    else -> Text("對統一發票中獎號碼")
                }
            }
        }
    }

    if (showPeriodPicker) {
        PeriodPickerDialog(
            current = periodCode,
            onPick = { selectedCode ->
                onSetPeriod(scanId, selectedCode)
                showPeriodPicker = false
                vm.check(invoiceWithDash, selectedCode)
            },
            onDismiss = { showPeriodPicker = false },
        )
    }
}

@Composable
private fun PeriodPickerDialog(
    current: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // List the most recent 12 periods (2 years), newest first.
    val now = java.time.LocalDate.now()
    val nowRoc = now.year - 1911
    val nowMonth = now.monthValue
    val nowPeriod = (nowMonth + 1) / 2
    val periods = remember {
        val list = mutableListOf<String>()
        var year = nowRoc
        var period = nowPeriod
        repeat(12) {
            list += "%03d%02d".format(year, period)
            period -= 1
            if (period < 1) { period = 6; year -= 1 }
        }
        list
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("選擇期別") },
        text = {
            Column {
                periods.forEach { code ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onPick(code) }
                            .padding(vertical = 12.dp),
                    ) {
                        Text(
                            formatPeriod(code),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (code == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

internal fun formatPeriod(code: String): String {
    if (code.length != 5) return code
    val rocYear = code.substring(0, 3).toIntOrNull() ?: return code
    val period = code.substring(3, 5).toIntOrNull() ?: return code
    val startMonth = period * 2 - 1
    return "民國 $rocYear 年 ${"%02d".format(startMonth)}-${"%02d".format(startMonth + 1)} 月"
}

@Composable
private fun LotterySection(
    invoice: tw.aidaris.anyqr.data.decode.EInvoice,
    vm: LotteryViewModel,
) {
    val state by vm.state.collectAsStateWithLifecycle()

    // Compute period code (民國年期別) from the invoice ISO date.
    val periodCode = remember(invoice.isoDate) {
        val parts = invoice.isoDate.split('-')
        if (parts.size != 3) null
        else {
            val gregYear = parts[0].toIntOrNull() ?: return@remember null
            val month = parts[1].toIntOrNull() ?: return@remember null
            val rocYear = gregYear - 1911
            // 1-2月 → 期別 1, 3-4月 → 2, ... 11-12月 → 6
            // BUT 統一發票公告期別 = 該期的 "結束月"，所以對獎時要用「期別=該月+1再/2」
            val period = (month + 1) / 2
            "%03d%02d".format(rocYear, period)
        }
    }

    androidx.compose.material3.OutlinedButton(
        onClick = {
            if (periodCode != null) vm.check(invoice.invoiceNumber, periodCode)
        },
        enabled = !state.checking && periodCode != null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        when {
            state.checking -> Text("查詢中⋯")
            state.ntdWon != null && state.ntdWon!! > 0 ->
                Text("🎉 中獎 NT$ ${state.ntdWon}")
            state.ntdWon != null -> Text("未中獎")
            state.errorMessage != null -> Text(state.errorMessage!!)
            else -> Text("對統一發票中獎號碼")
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
