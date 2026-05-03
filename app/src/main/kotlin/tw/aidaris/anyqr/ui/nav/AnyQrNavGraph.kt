package tw.aidaris.anyqr.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContactPage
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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import tw.aidaris.anyqr.ui.inbox.InboxScreen
import tw.aidaris.anyqr.ui.mycard.MyCardScreen
import tw.aidaris.anyqr.ui.scanner.ScannerScreen
import tw.aidaris.anyqr.ui.sellers.SellersScreen
import tw.aidaris.anyqr.ui.settings.SettingsScreen
import tw.aidaris.anyqr.ui.showqr.ShowQrScreen
import tw.aidaris.anyqr.ui.tags.TagDetailScreen
import tw.aidaris.anyqr.ui.tags.TagsScreen
import java.util.UUID

object Routes {
    const val SCANNER = "scanner"
    const val INBOX = "inbox"
    const val TAGS = "tags"
    const val MY_CARD = "mycard"
    const val SETTINGS = "settings"
    const val SELLERS = "sellers"
    const val TAG_DETAIL = "tag/{tagId}"
    const val SHOW_QR = "showqr/{scanId}"
    fun tagDetail(tagId: UUID) = "tag/$tagId"
    fun showQr(scanId: UUID) = "showqr/$scanId"
}

@Composable
fun AnyQrNavGraph() {
    val nav = rememberNavController()
    val backstack by nav.currentBackStackEntryAsState()
    val current = backstack?.destination?.route ?: Routes.SCANNER
    val isFullscreen = current?.startsWith("showqr/") == true

    Scaffold(
        bottomBar = {
            if (!isFullscreen) {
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
                        selected = current == Routes.TAGS || current?.startsWith("tag/") == true,
                        onClick = { nav.navigate(Routes.TAGS) },
                        icon = { Icon(Icons.Filled.LocalOffer, null) },
                        label = { Text("標籤") },
                    )
                    NavigationBarItem(
                        selected = current == Routes.MY_CARD,
                        onClick = { nav.navigate(Routes.MY_CARD) },
                        icon = { Icon(Icons.Filled.ContactPage, null) },
                        label = { Text("我的卡") },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            nav,
            startDestination = Routes.SCANNER,
            modifier = if (isFullscreen) Modifier else Modifier.padding(padding),
        ) {
            composable(Routes.SCANNER) { ScannerScreen() }
            composable(Routes.INBOX) {
                InboxScreen(
                    onShowAsQr = { id -> nav.navigate(Routes.showQr(id)) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenSellers = { nav.navigate(Routes.SELLERS) },
                )
            }
            composable(Routes.SELLERS) {
                SellersScreen(onBack = { nav.popBackStack() })
            }
            composable(Routes.TAGS) {
                TagsScreen(onOpenTag = { id -> nav.navigate(Routes.tagDetail(id)) })
            }
            composable(Routes.MY_CARD) { MyCardScreen() }
            composable(
                Routes.TAG_DETAIL,
                arguments = listOf(navArgument("tagId") { type = NavType.StringType }),
                deepLinks = listOf(navDeepLink { uriPattern = "anyqr://tag/{tagId}" }),
            ) {
                TagDetailScreen(
                    onBack = { nav.popBackStack() },
                    onShowAsQr = { id -> nav.navigate(Routes.showQr(id)) },
                )
            }
            composable(
                Routes.SHOW_QR,
                arguments = listOf(navArgument("scanId") { type = NavType.StringType }),
            ) { entry ->
                val id = UUID.fromString(entry.arguments!!.getString("scanId"))
                ShowQrScreen(scanId = id, onClose = { nav.popBackStack() })
            }
        }
    }
}
