package tw.aidaris.anyqr.ui.mycard

import android.app.Activity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyCardScreen(viewModel: MyCardViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    val pngLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            viewModel.saveAsPng(uri) { ok, err ->
                Toast.makeText(
                    ctx,
                    if (ok) "已存成 PNG" else "存檔失敗：$err",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的卡") },
                actions = {
                    IconButton(
                        enabled = state.qrBitmap != null,
                        onClick = { pngLauncher.launch("anyqr-mycard.png") },
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = "存成 PNG")
                    }
                    IconButton(
                        enabled = state.qrBitmap != null,
                        onClick = viewModel::toggleFullscreen,
                    ) {
                        Icon(Icons.Filled.Fullscreen, contentDescription = "全螢幕顯示")
                    }
                },
            )
        },
    ) { padding ->
        val card = state.card
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            field("姓名 *", card.name) { v -> viewModel.onChange { it.copy(name = v) } }
            field("公司", card.org ?: "") { v -> viewModel.onChange { it.copy(org = v) } }
            field("職稱", card.title ?: "") { v -> viewModel.onChange { it.copy(title = v) } }
            field("電話", card.phone ?: "") { v -> viewModel.onChange { it.copy(phone = v) } }
            field("Email", card.email ?: "") { v -> viewModel.onChange { it.copy(email = v) } }
            field("網址", card.website ?: "") { v -> viewModel.onChange { it.copy(website = v) } }
            field("地址", card.address ?: "") { v -> viewModel.onChange { it.copy(address = v) } }
            Spacer(Modifier.height(8.dp))
            Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth()) { Text("儲存") }
            state.qrBitmap?.let { bmp ->
                Spacer(Modifier.height(16.dp))
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }

    if (state.showFullscreen && state.qrBitmap != null) {
        FullscreenCard(state.qrBitmap!!, onClose = viewModel::toggleFullscreen)
    }
}

@Composable
private fun field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

@Composable
private fun FullscreenCard(bmp: android.graphics.Bitmap, onClose: () -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        val window = (ctx as? Activity)?.window
        val original = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = original }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(24.dp),
        )
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(48.dp),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "關閉", tint = Color.White)
        }
    }
}
