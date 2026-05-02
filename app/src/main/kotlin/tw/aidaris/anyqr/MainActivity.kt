package tw.aidaris.anyqr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dagger.hilt.android.AndroidEntryPoint
import tw.aidaris.anyqr.ui.nav.AnyQrNavGraph
import tw.aidaris.anyqr.ui.theme.AnyQrTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AnyQrTheme { AnyQrNavGraph() }
        }
    }
}
