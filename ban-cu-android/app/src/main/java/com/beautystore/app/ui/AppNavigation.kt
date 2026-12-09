package com.beautystore.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.beautystore.app.LocalContainer
import com.beautystore.app.LocalUser
import com.beautystore.app.i18n.tr
import com.beautystore.app.ui.components.navigateTab
import com.beautystore.app.ui.screens.*

private data class BottomItem(val route: String, val label: String, val icon: ImageVector)

private val bottomItems = listOf(
    BottomItem("dashboard", "Tổng quan", Icons.Default.Dashboard),
    BottomItem("pos", "Bán hàng", Icons.Default.PointOfSale),
    BottomItem("products", "Sản phẩm", Icons.Default.Inventory),
    BottomItem("orders", "Đơn hàng", Icons.Default.Receipt),
    BottomItem("more", "Thêm", Icons.Default.MoreHoriz)
)

private val idArg = listOf(navArgument("id") { type = NavType.LongType })

private fun NavBackStackEntry.longArg(): Long = arguments?.getLong("id") ?: 0L

@Composable
fun AppRoot() {
    val c = LocalContainer.current
    val user by c.session.collectAsState()
    val u = user
    if (u == null) {
        LoginScreen()
    } else {
        CompositionLocalProvider(LocalUser provides u) { MainNav() }
    }
}

@Composable
private fun MainNav() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBottom = bottomItems.any { it.route == route }

    Scaffold(
        bottomBar = {
            if (showBottom) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    bottomItems.forEach { item ->
                        NavigationBarItem(
                            selected = route == item.route,
                            onClick = { nav.navigateTab(item.route) },
                            icon = { Icon(item.icon, contentDescription = tr(item.label)) },
                            label = { Text(tr(item.label), maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(navController = nav, startDestination = "dashboard", modifier = Modifier.padding(padding)) {
            composable("dashboard") { DashboardScreen(nav) }
            composable("pos") { PosScreen(nav) }
            composable("products") { ProductsScreen(nav) }
            composable("orders") { OrdersScreen(nav) }
            composable("more") { MoreScreen(nav) }

            composable("checkout") { CheckoutScreen(nav) }
            composable("product_detail/{id}", arguments = idArg) { ProductDetailScreen(nav, it.longArg()) }
            composable(
                "product_edit/{id}?barcode={barcode}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("barcode") { type = NavType.StringType; defaultValue = "" }
                )
            ) { ProductEditScreen(nav, it.longArg(), it.arguments?.getString("barcode") ?: "") }
            composable(
                "order/{id}?paid={paid}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("paid") { type = NavType.BoolType; defaultValue = false }
                )
            ) { OrderDetailScreen(nav, it.longArg(), it.arguments?.getBoolean("paid") ?: false) }
            composable("customers") { CustomersScreen(nav) }
            composable("customer/{id}", arguments = idArg) { CustomerDetailScreen(nav, it.longArg()) }
            composable("receipts") { ReceiptsScreen(nav) }
            composable("receipt_new") { ReceiptNewScreen(nav) }
            composable("receipt/{id}", arguments = idArg) { ReceiptDetailScreen(nav, it.longArg()) }
            composable("suppliers") { SuppliersScreen(nav) }
            composable("supplier/{id}", arguments = idArg) { SupplierDetailScreen(nav, it.longArg()) }
            composable("categories") { CategoriesScreen(nav) }
            composable("staff") { StaffScreen(nav) }
            composable("expiry") { ExpiryScreen(nav) }
            composable("reports") { ReportsScreen(nav) }
            composable("backup") { BackupScreen(nav) }
            composable("settings") { SettingsScreen(nav) }
            composable("performance") { PerformanceScreen(nav) }
            composable("import") { ImportScreen(nav) }
            composable("tax_book") { TaxBookScreen(nav) }
            composable("cloud") { CloudScreen(nav) }
            composable("loyalty") { LoyaltyScreen(nav) }
            composable("app_scan") { CustomerAppScanScreen(nav) }
            composable("deals") { DealsScreen(nav) }
            composable("posts") { PostsScreen(nav) }
            composable("game") { GameAdminScreen(nav) }
            composable("game_play") { GamePlayScreen(nav) }
            composable("reservations") { ReservationsScreen(nav) }
            composable("reservations/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                ReservationsScreen(nav, it.arguments?.getLong("id") ?: 0L)
            }
        }
    }
}
