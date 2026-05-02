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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import tw.aidaris.anyqr.data.decode.EInvoiceParser

private val invoiceParser = EInvoiceParser()

private fun friendlySummary(raw: String?): String {
    if (raw == null) return ""
    val left = invoiceParser.parseLeft(raw)
    if (left != null) return "電子發票 ${left.invoiceNumber}（NT\$ ${left.totalAmountNtd}）"
    if (raw.startsWith("**")) {
        val items = invoiceParser.parseRightItems(raw)
        if (items.isNotEmpty()) return "發票明細：${items.joinToString("、") { it.name }.take(28)}"
    }
    return raw.take(40)
}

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

    val controller = remember { ScannerController(onBarcodes = viewModel::onBarcodes) }
    DisposableEffect(Unit) { onDispose { controller.close() } }

    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(state.lastDuplicate) {
        if (state.lastDuplicate) { delay(500); viewModel.clearDuplicate() }
    }

    var flashVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.lastFlashAt) {
        if (state.lastFlashAt != 0L) {
            flashVisible = true
            delay(280)
            flashVisible = false
        }
    }

    LaunchedEffect(state.lastFlashAt) {
        if (state.lastBoxValid) {
            delay(1500)
            viewModel.clearBox()
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (hasPermission) {
            AndroidView(
                factory = { c -> PreviewView(c).also { controller.bind(c, owner, it) } },
                modifier = Modifier.fillMaxSize(),
            )

            // Highlight the just-scanned QR with a green box (pixel coords from PreviewView).
            if (state.lastBoxValid) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pad = 16f
                    val left = state.lastBoxLeft - pad
                    val top = state.lastBoxTop - pad
                    val w = (state.lastBoxRight - state.lastBoxLeft) + 2f * pad
                    val h = (state.lastBoxBottom - state.lastBoxTop) + 2f * pad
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

            IconButton(
                onClick = {
                    pickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Icon(Icons.Filled.Image, contentDescription = "從圖片選取", tint = Color.White)
            }

            if (state.pendingScanId != null) {
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f)),
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                ) {
                    Surface(color = Color.Black.copy(alpha = 0.85f)) {
                        Text(
                            text = "已掃到，選擇分類：${friendlySummary(state.lastRawText)}",
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val url = state.pendingUrl
                    TagPickerBar(
                        tags = state.tags,
                        onPick = viewModel::applyTagToPending,
                        onSkip = viewModel::dismissPending,
                        onOpenUrl = if (url != null) {
                            {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                                viewModel.dismissPending()
                            }
                        } else null,
                    )
                }
            }

            AnimatedVisibility(
                visible = flashVisible,
                enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Green.copy(alpha = 0.10f)))
            }

            AnimatedVisibility(
                visible = state.lastDuplicate,
                enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Red.copy(alpha = 0.25f)))
            }
        } else {
            Text("需要相機權限", modifier = Modifier.align(Alignment.Center))
        }
    }
}
