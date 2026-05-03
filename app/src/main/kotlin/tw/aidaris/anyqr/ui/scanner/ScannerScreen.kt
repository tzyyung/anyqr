package tw.aidaris.anyqr.ui.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

@Composable
fun ScannerScreen(viewModel: ScannerViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    LaunchedEffect(Unit) {
        if (!hasPermission) permLauncher.launch(Manifest.permission.CAMERA)
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris -> viewModel.onPickedImages(uris) }

    val controller = remember {
        ScannerController(
            onBarcodes = viewModel::onBarcodes,
            onPaperInvoices = viewModel::onPaperInvoicesFromOcr,
        )
    }
    val hapticOn by viewModel.hapticOnComplete.collectAsStateWithLifecycle()
    val soundOn by viewModel.soundOnComplete.collectAsStateWithLifecycle()
    LaunchedEffect(state.completionPing) {
        if (state.completionPing == 0L) return@LaunchedEffect
        if (hapticOn) {
            // performHapticFeedback is silent on devices that disable Touch Sounds
            // / Tactile Feedback in system settings — go through the Vibrator API
            // directly so the user's app-level setting actually means something.
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val mgr = ctx.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE)
                        as VibratorManager
                    mgr.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as Vibrator
                }
                if (vibrator.hasVibrator()) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(80L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                }
            }
        }
        if (soundOn) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                RingtoneManager.getRingtone(ctx, uri)?.play()
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            controller.close()
            viewModel.onLeaveScreen()
        }
    }
    // Push current OCR mode to the controller whenever it changes.
    LaunchedEffect(state.ocrMode) { controller.setOcrMode(state.ocrMode) }

    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    // E-invoice with unknown seller → ask controller for one OCR frame, hand text back.
    LaunchedEffect(state.pendingSellerLookup?.triggeredAt) {
        val pending = state.pendingSellerLookup ?: return@LaunchedEffect
        controller.requestOneShotOcr { text ->
            viewModel.submitSellerOcrText(pending.taxId, text)
        }
        viewModel.consumeSellerLookup()
    }

    var flashVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.lastFlashAt) {
        if (state.lastFlashAt != 0L) {
            flashVisible = true
            delay(280)
            flashVisible = false
        }
    }

    var duplicateNoticeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.duplicateNoticeAt) {
        if (state.duplicateNoticeAt != 0L) {
            duplicateNoticeVisible = true
            delay(1500)
            duplicateNoticeVisible = false
        }
    }

    var anchorNoticeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.needsInvoiceAnchorAt) {
        if (state.needsInvoiceAnchorAt != 0L) {
            anchorNoticeVisible = true
            delay(2000)
            anchorNoticeVisible = false
        }
    }
    // Mutually exclusive: when "已掃過" fires, hide the anchor notice so the
    // user doesn't see two banners at once. Same physical right QR can decode
    // slightly differently across frames; one frame may hit existsByRawText
    // while another doesn't, so both notices end up firing within 2 seconds.
    val showAnchor = anchorNoticeVisible && !duplicateNoticeVisible


    LaunchedEffect(state.lastFlashAt) {
        if (state.lastBoxes.isNotEmpty()) {
            delay(1500)
            viewModel.clearBox()
        }
    }

    var focusIndicator by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(focusIndicator) {
        if (focusIndicator != null) {
            delay(900)
            focusIndicator = null
        }
    }

    var torchOn by remember { mutableStateOf(false) }
    var currentZoom by remember { mutableStateOf(1f) }
    var zoomRange by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    // Camera reports its zoom range only after it's bound; poll briefly until ready.
    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        repeat(20) {
            controller.zoomRange()?.let { zoomRange = it; return@LaunchedEffect }
            delay(200)
        }
    }
    // OCR mode forces 2x via the controller; reflect that in the chip selection
    // so the user sees a consistent state.
    LaunchedEffect(state.ocrMode) {
        currentZoom = if (state.ocrMode) 2f else 1f
    }

    val chipsVisible = state.pendingCount > 0 && !state.accumulating

    Box(Modifier.fillMaxSize()) {
        if (hasPermission) {
            AndroidView(
                factory = { c -> PreviewView(c).also { controller.bind(c, owner, it) } },
                modifier = Modifier.fillMaxSize(),
            )

            // Tap overlay for focus + visual indicator
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures { offset ->
                        controller.focusAt(offset.x, offset.y)
                        focusIndicator = offset
                    }
                },
            )

            focusIndicator?.let { p ->
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color.White,
                        radius = 60f,
                        center = p,
                        style = Stroke(width = 4f),
                    )
                }
            }

            // Persistent scanning frame — square reticle in the center of the
            // viewfinder. Red/orange when idle (camera processing but nothing
            // decoded), green when a recent scan landed (lastBoxes non-empty).
            // Gives the user a visual confirmation that the camera is alive.
            run {
                val recentScan = state.lastBoxes.isNotEmpty()
                val frameColor = if (recentScan) Color(0xFF00E676) else Color(0xFFFF6F00)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val side = kotlin.math.min(size.width, size.height) * 0.65f
                    val left = (size.width - side) / 2f
                    val top = (size.height - side) / 2f
                    val cornerLen = side * 0.12f
                    val stroke = 6f
                    // Draw 4 L-shaped corners instead of full rectangle so it
                    // doesn't visually compete with the codes inside.
                    fun drawCorner(x: Float, y: Float, dx: Int, dy: Int) {
                        drawLine(
                            frameColor,
                            Offset(x, y),
                            Offset(x + cornerLen * dx, y),
                            stroke,
                        )
                        drawLine(
                            frameColor,
                            Offset(x, y),
                            Offset(x, y + cornerLen * dy),
                            stroke,
                        )
                    }
                    drawCorner(left, top, +1, +1)
                    drawCorner(left + side, top, -1, +1)
                    drawCorner(left, top + side, +1, -1)
                    drawCorner(left + side, top + side, -1, -1)
                }
            }

            // Bounding boxes on every recently-scanned code (so left + right QR
            // detected in the same frame each get their own box).
            if (state.lastBoxes.isNotEmpty()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pad = 16f
                    state.lastBoxes.forEach { box ->
                        val left = box.left - pad
                        val top = box.top - pad
                        val w = (box.right - box.left) + 2f * pad
                        val h = (box.bottom - box.top) + 2f * pad
                        if (w > 0f && h > 0f) {
                            drawRect(
                                color = Color(0xFF00E676).copy(alpha = 0.18f),
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                            )
                            drawRect(
                                color = Color(0xFF00E676),
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                style = Stroke(width = 6f),
                            )
                        }
                    }
                }
                // Type label badge above each box ("電子發票 左 QR", "QR · 連結", ...).
                val density = androidx.compose.ui.platform.LocalDensity.current
                state.lastBoxes.forEach { box ->
                    Surface(
                        color = Color(0xFF00E676),
                        contentColor = Color.Black,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                        modifier = Modifier.offset {
                            with(density) {
                                androidx.compose.ui.unit.IntOffset(
                                    x = box.left.toInt().coerceAtLeast(8.dp.roundToPx()),
                                    y = (box.top - 36.dp.toPx()).toInt().coerceAtLeast(8.dp.roundToPx()),
                                )
                            }
                        },
                    ) {
                        Text(
                            box.label,
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            // Top-left: today counter
            Surface(
                color = Color.Black.copy(alpha = 0.5f),
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            ) {
                Text(
                    "今日 ${state.todayCount}",
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            // Top-right: torch + OCR mode toggle + image picker
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    torchOn = !torchOn
                    controller.setTorch(torchOn)
                }) {
                    Icon(
                        if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = if (torchOn) "關閉手電筒" else "開啟手電筒",
                        tint = if (torchOn) Color(0xFFFFC107) else Color.White,
                    )
                }
                IconButton(onClick = viewModel::toggleOcrMode) {
                    Icon(
                        Icons.Filled.TextFields,
                        contentDescription = if (state.ocrMode) "結束舊發票模式" else "舊發票模式",
                        tint = if (state.ocrMode) Color(0xFFFFC107) else Color.White,
                    )
                }
                IconButton(onClick = {
                    pickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }) {
                    Icon(Icons.Filled.Image, contentDescription = "從圖片選取", tint = Color.White)
                }
            }

            // E-invoice component status panel — top-center, shown only when
            // the in-flight batch has at least one e-invoice piece. Three small
            // chips (左 QR / 右 QR / 條碼) tick green when scanned, gray when
            // missing, so the user can see at a glance what they still need to
            // capture for a full receipt.
            // Hide the 新 panel while in OCR mode — the 舊 panel takes its
            // place, the two are mutually exclusive contexts.
            state.eInvoice?.takeIf { !state.ocrMode }?.let { ei ->
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    contentColor = Color.White,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp),
                ) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "🧾 新",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        )
                        ComponentChip("左QR", ei.hasLeftQr)
                        ComponentChip(
                            if (ei.rightQrIsEmpty) "右QR(空)" else "右QR",
                            ei.hasRightQr,
                        )
                    }
                }
            }

            // Zoom selector — vertical chip column on the right edge so it's
            // always reachable, doesn't conflict with the chip bar at bottom,
            // and stays clear of gesture-nav / system tabs.
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
            ) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Filter to ratios this camera actually supports — otherwise
                    // 0.6x silently clamps to 1.0x and looks broken on phones
                    // without an ultrawide back lens.
                    val (min, max) = zoomRange ?: (0.6f to 99f)
                    listOf(2.0f, 1.5f, 1.0f, 0.6f)  // top → bottom: zoomed in → out
                        .filter { it >= min - 0.05f && it <= max + 0.05f }
                        .forEach { ratio ->
                            ZoomChip(
                                label = if (ratio == 1.0f) "1x" else "${ratio}x",
                                selected = kotlin.math.abs(currentZoom - ratio) < 0.05f,
                                onClick = {
                                    currentZoom = controller.setZoom(ratio)
                                },
                            )
                        }
                }
            }

            // Status banner + alignment guide when OCR mode active
            if (state.ocrMode) {
                val hasNumber = state.ocrBatchNumber != null
                val hasPeriod = state.ocrBatchPeriodCode != null
                // Compact status panel matching the 新式發票 style — just
                // the icon, "舊", and two component chips.
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    contentColor = Color.White,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp),
                ) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "🧾 舊",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        )
                        ComponentChip(
                            if (hasNumber) "號碼 ${state.ocrBatchNumber}" else "號碼",
                            hasNumber,
                        )
                        ComponentChip(
                            if (hasPeriod) formatPeriodLabel(state.ocrBatchPeriodCode!!) else "期別",
                            hasPeriod,
                        )
                    }
                }

                // Horizontal alignment band: "put the text inside this strip"
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val bandHeight = h * 0.10f
                    val bandTop = (h - bandHeight) / 2f
                    val bandLeft = w * 0.05f
                    val bandRight = w * 0.95f

                    // Dim the rest of the screen slightly so the band stands out
                    drawRect(
                        color = Color.Black.copy(alpha = 0.30f),
                        topLeft = Offset(0f, 0f),
                        size = Size(w, bandTop),
                    )
                    drawRect(
                        color = Color.Black.copy(alpha = 0.30f),
                        topLeft = Offset(0f, bandTop + bandHeight),
                        size = Size(w, h - bandTop - bandHeight),
                    )

                    drawRect(
                        color = Color(0xFFFFC107),
                        topLeft = Offset(bandLeft, bandTop),
                        size = Size(bandRight - bandLeft, bandHeight),
                        style = Stroke(width = 4f),
                    )
                }
            }

            // Mid-bottom indicator while accumulating (chips hidden)
            if (state.accumulating && state.pendingCount > 0) {
                val c = state.completeness
                val bg = when (c.status) {
                    CompletenessStatus.COMPLETE -> Color(0xFF2E7D32)
                    CompletenessStatus.PARTIAL -> Color(0xFFFF6F00)
                    else -> Color(0xFF1B5E20)
                }
                val text = when {
                    c.status == CompletenessStatus.COMPLETE && c.label.isNotEmpty() ->
                        "${c.label}（已 ${state.pendingCount} 筆）"
                    c.label.isNotEmpty() -> c.label
                    else -> "累積中：${state.pendingCount} 筆 — 掃下一個"
                }
                Surface(
                    color = bg.copy(alpha = 0.9f),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                ) {
                    Text(
                        text,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // Chip bar (always shown when batch pending and not accumulating)
            if (chipsVisible) {
                // Scrim above the chip bar so chips read clearly over preview
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.30f)),
                )
                TagPickerBar(
                    tags = state.tags,
                    pendingCount = state.pendingCount,
                    onPick = viewModel::applyTagToBatch,
                    onSkip = viewModel::skipBatch,
                    onDiscard = viewModel::discardBatch,
                    onContinueAccumulating = viewModel::continueAccumulating,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    suggestedTagName = state.completeness.suggestedTagName,
                    completenessLabel = state.completeness.label,
                    completenessStatus = state.completeness.status,
                )
            }

            // Transient "already scanned" notice — fires when ingest dropped a
            // scan because it's a duplicate (within batch or recently across).
            if (duplicateNoticeVisible) {
                Surface(
                    color = Color(0xFF6F42C1).copy(alpha = 0.92f),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 96.dp),
                ) {
                    Text(
                        "已掃過此 code",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // Right QR scanned without an invoice-number anchor in the batch —
            // one-shot orange toast prompting user to scan the number side first.
            // Hidden when the duplicate notice is also up (mutually exclusive).
            if (showAnchor) {
                Surface(
                    color = Color(0xFFE65100).copy(alpha = 0.95f),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 96.dp),
                ) {
                    Text(
                        "請先掃發票號碼那一面（左 QR 或下方條碼）",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // Cooldown overlay: shown for the configured pause after a batch
            // finishes, so the same QR doesn't immediately re-ingest.
            if (state.cooldownRemainingMs > 0L) {
                val seconds = (state.cooldownRemainingMs + 999L) / 1000L
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        color = Color(0xFF1B5E20).copy(alpha = 0.95f),
                        contentColor = Color.White,
                    ) {
                        Text(
                            "已存檔 — $seconds 秒後繼續掃描",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            // Brief green confirmation flash on each accepted scan
            AnimatedVisibility(
                visible = flashVisible,
                enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Green.copy(alpha = 0.10f)))
            }
        } else {
            Text("需要相機權限", modifier = Modifier.align(Alignment.Center))
        }
    }

    // URL-open prompt — appears when the just-tagged batch contained a link.
    state.pendingUrlOpen?.let { url ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingUrlOpen,
            title = { Text("開啟連結？") },
            text = { Text(url) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.consumePendingUrlOpen()
                    runCatching {
                        ctx.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("是") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingUrlOpen) { Text("否") }
            },
        )
    }
}

@Composable
private fun ComponentChip(label: String, scanned: Boolean) {
    val bg = if (scanned) Color(0xFF2E7D32) else Color.White.copy(alpha = 0.18f)
    val fg = if (scanned) Color.White else Color.White.copy(alpha = 0.65f)
    val mark = if (scanned) "✓ " else "☐ "
    Surface(
        color = bg,
        contentColor = fg,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    ) {
        Text(
            "$mark$label",
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ZoomChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) Color(0xFFFFC107) else Color.Transparent
    val fg = if (selected) Color.Black else Color.White
    // 48dp = Material's recommended minimum touch target so chips don't get
    // overlapped / fat-fingered with neighboring elements.
    Surface(
        color = bg,
        contentColor = fg,
        shape = CircleShape,
        onClick = onClick,
        modifier = Modifier.size(48.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                label,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            )
        }
    }
}

private fun formatPeriodLabel(code: String): String {
    if (code.length != 5) return code
    val rocYear = code.substring(0, 3).toIntOrNull() ?: return code
    val period = code.substring(3, 5).toIntOrNull() ?: return code
    val startMonth = period * 2 - 1
    return "${rocYear}年${"%02d".format(startMonth)}-${"%02d".format(startMonth + 1)}月"
}
