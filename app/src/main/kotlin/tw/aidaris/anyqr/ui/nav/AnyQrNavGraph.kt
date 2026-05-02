package tw.aidaris.anyqr.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import tw.aidaris.anyqr.ui.inbox.InboxScreen
import tw.aidaris.anyqr.ui.scanner.ScannerScreen
import tw.aidaris.anyqr.ui.tags.TagsScreen

object Routes {
    const val SCANNER = "scanner"
    const val INBOX = "inbox"
    const val TAGS = "tags"
}

@Composable
fun AnyQrNavGraph() {
    val nav = rememberNavController()
    val backstack by nav.currentBackStackEntryAsState()
    val current = backstack?.destination?.route ?: Routes.SCANNER

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = current == Routes.SCANNER,
                    onClick = { nav.navigate(Routes.SCANNER) },
                    icon = { Icon(Icons.Filled.QrCodeScanner, null) },
                    label = { Text("掃描") },
                )
                NavigationBarItem(
                    selected = current == Routes.INBOX,
                    onClick = { nav.navigate(Routes.INBOX) },
                    icon = { Icon(Icons.Filled.Inbox, null) },
                    label = { Text("收件匣") },
                )
                NavigationBarItem(
                    selected = current == Routes.TAGS,
                    onClick = { nav.navigate(Routes.TAGS) },
                    icon = { Icon(Icons.Filled.LocalOffer, null) },
                    label = { Text("標籤") },
                )
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Routes.SCANNER, modifier = Modifier.padding(padding)) {
            composable(Routes.SCANNER) { ScannerScreen() }
            composable(Routes.INBOX) { InboxScreen() }
            composable(Routes.TAGS) { TagsScreen() }
        }
    }
}
