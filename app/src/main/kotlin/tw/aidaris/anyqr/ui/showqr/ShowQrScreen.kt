package tw.aidaris.anyqr.ui.showqr

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID

@Composable
fun ShowQrScreen(
    scanId: UUID,
    onClose: () -> Unit,
    viewModel: ShowQrViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    LaunchedEffect(scanId) { viewModel.load(scanId) }

    DisposableEffect(Unit) {
        val window = (ctx as? Activity)?.window
        val original = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window?.attributes?.apply {
            screenBrightness = 1f
        }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = original }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val bmp = when (state.mode) {
            DisplayMode.REGENERATED -> state.regenerated
            DisplayMode.ORIGINAL -> state.original
        }
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(24.dp),
            )
        } else {
            Text(
                state.errorMessage ?: "載入中...",
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "關閉", tint = Color.White)
        }

        if (state.original != null && state.regenerated != null) {
            Button(
                onClick = { viewModel.toggleMode() },
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
            ) {
                Text(
                    when (state.mode) {
                        DisplayMode.REGENERATED -> "顯示原圖"
                        DisplayMode.ORIGINAL -> "重新產生"
                    }
                )
            }
        }
    }
}
