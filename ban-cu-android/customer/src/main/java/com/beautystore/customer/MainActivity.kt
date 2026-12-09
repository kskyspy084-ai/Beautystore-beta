@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.beautystore.customer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.beautystore.customer.ui.screens.*
import com.beautystore.customer.ui.theme.*

/** Trạng thái dùng chung (đăng nhập, hồ sơ khách, thông tin shop) */
@Composable
fun appState(): AppState = (LocalContext.current.applicationContext as CustomerApp).state

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CustomerTheme {
                val st = appState()
                if (!st.loggedIn) LoginScreen(onDone = { st.loggedIn = true }) else MainNav()
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val iconOn: ImageVector)

private val TABS = listOf(
    Tab("home", "Trang chủ", Icons.Outlined.Home, Icons.Filled.Home),
    Tab("catalog", "Sản phẩm", Icons.Outlined.GridView, Icons.Filled.GridView),
    Tab("offers", "Ưu đãi", Icons.Outlined.LocalOffer, Icons.Filled.LocalOffer),
    // Thẻ Chat cũ đã gộp thành nút "Hỏi shop" (trang chủ, sản phẩm); vị trí này nay là Giỏ giữ hàng
    Tab("hold", "Giỏ hàng", Icons.Outlined.ShoppingBag, Icons.Filled.ShoppingBag),
    Tab("member", "Thành viên", Icons.Outlined.Person, Icons.Filled.Person)
)

/** Chuyển sang một tab (không chồng nhiều bản của cùng tab) */
fun NavHostController.openTab(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun MainNav() {
    val st = appState()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    // Tải hồ sơ khách + thông tin shop khi vào app; tài khoản không phải khách hàng -> đăng xuất
    LaunchedEffect(Unit) {
        try { st.store = st.repo.storeInfo() } catch (e: Exception) { /* hiển thị mặc định */ }
        try {
            st.refreshAccount()
        } catch (e: Exception) {
            if (e.message?.contains("khách hàng") == true || e.message?.contains("hết hạn") == true) st.logout()
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            if (TABS.any { it.route == route }) {
                NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                    TABS.forEach { t ->
                        val on = route == t.route
                        NavigationBarItem(
                            selected = on,
                            onClick = { nav.openTab(t.route) },
                            icon = {
                                BadgedBox(badge = { if (t.route == "hold" && st.holdCount > 0) Badge { Text("${st.holdCount}") } }) {
                                    Icon(if (on) t.iconOn else t.icon, contentDescription = null)
                                }
                            },
                            label = { Text(t.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Accent, selectedTextColor = Accent,
                                indicatorColor = AccentSoft, unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(padding)) {
            composable("home") { HomeScreen(nav) }
            composable("catalog") { CatalogScreen(nav) }
            composable("offers") { OffersScreen(nav) }
            composable("chat") { ChatScreen(onBack = { nav.popBackStack() }) }
            composable("game") { GameScreen(onBack = { nav.popBackStack() }) }
            composable("member") { MemberScreen(nav) }
            composable("product/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                ProductScreen(nav, it.arguments?.getLong("id") ?: 0L)
            }
            composable("gifts") { GiftsScreen(nav) }
            composable("vouchers") { VouchersScreen(nav) }
            composable("voucher/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                VoucherScreen(nav, it.arguments?.getLong("id") ?: 0L)
            }
            composable("orders") { OrdersScreen(nav) }
            composable("verify") { VerifyScreen(nav) }
            composable("hold") { HoldCartScreen(nav) }
            composable("reservations") { MyReservationsScreen(nav) }
            composable("reservation/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                ReservationDetailScreen(nav, it.arguments?.getLong("id") ?: 0L)
            }
        }
    }
}
