package tw.aidaris.anyqr.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import android.content.Intent
import android.net.Uri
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
import kotlin.math.min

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
        ScannerController(onBarcode = viewModel::onBarcode)
    }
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

    Box(Modifier.fillMaxSize()) {
        if (hasPermission) {
            AndroidView(
                factory = { c -> PreviewView(c).also { controller.bind(c, owner, it) } },
                modifier = Modifier.fillMaxSize(),
            )

            // Center reticle: tells user "aim here". Pulses green for ~280ms after a scan.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val side = min(size.width, size.height) * 0.55f
                val left = (size.width - side) / 2f
                val top = (size.height - side) / 2f
                val color = if (flashVisible) Color(0xFF00E676) else Color.White.copy(alpha = 0.55f)
                val strokeW = if (flashVisible) 8f else 4f
                // Four L-shaped corner brackets so we don't obscure the QR.
                val arm = side * 0.18f
                drawCornerBracket(Offset(left, top), arm, color, strokeW, true, true)
                drawCornerBracket(Offset(left + side, top), arm, color, strokeW, false, true)
                drawCornerBracket(Offset(left, top + side), arm, color, strokeW, true, false)
                drawCornerBracket(Offset(left + side, top + side), arm, color, strokeW, false, false)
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
                            text = "已掃到，選擇分類：${(state.lastRawText ?: "").take(40)}",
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

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCornerBracket(
    corner: Offset,
    armLen: Float,
    color: Color,
    strokeWidth: Float,
    isLeft: Boolean,
    isTop: Boolean,
) {
    val xSign = if (isLeft) 1f else -1f
    val ySign = if (isTop) 1f else -1f
    drawLine(
        color = color,
        start = corner,
        end = corner.copy(x = corner.x + xSign * armLen),
        strokeWidth = strokeWidth,
    )
    drawLine(
        color = color,
        start = corner,
        end = corner.copy(y = corner.y + ySign * armLen),
        strokeWidth = strokeWidth,
    )
}

@Suppress("unused") // kept for future use if a real bbox transform lands
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDebugRect(
    rect: androidx.compose.ui.geometry.Rect,
    color: Color,
) {
    drawRect(
        color = color,
        topLeft = Offset(rect.left, rect.top),
        size = Size(rect.width, rect.height),
        style = Stroke(width = 4f),
    )
}
