@file:OptIn(ExperimentalMaterial3Api::class)

package com.beautystore.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.beautystore.app.LocalContainer
import com.beautystore.app.LocalUser
import com.beautystore.app.data.*
import com.beautystore.app.ui.components.*
import com.beautystore.app.ui.theme.*
import com.beautystore.app.util.*
import kotlinx.coroutines.launch
import com.beautystore.app.i18n.tr

@Composable
fun CustomersScreen(nav: NavController) {
    val c = LocalContainer.current
    val all by remember { c.repo.customerDao.observeAll() }.collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Customer?>(null) }
    var birthdayOnly by rememberSaveable { mutableStateOf(false) }
    val shown = remember(all, query, birthdayOnly) {
        all.filter {
            (query.isBlank() || it.phone.contains(query) || it.name.contains(query, true)) &&
                (!birthdayOnly || Birthday.isThisMonth(it.birthday))
        }
    }
    val birthdayCount = remember(all) { all.count { Birthday.isThisMonth(it.birthday) } }

    AppScaffold(
        title = tr("Khách hàng (%s)", all.size),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Customer(name = "", phone = "") }) {
                Icon(Icons.Default.PersonAdd, tr("Thêm khách hàng"))
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(query, { query = it }, tr("Tìm theo SĐT hoặc tên"), Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                FilterChip(
                    selected = birthdayOnly,
                    onClick = { birthdayOnly = !birthdayOnly },
                    label = { Text(tr("🎂 Sinh nhật tháng %s (%s)", java.time.LocalDate.now().monthValue, birthdayCount)) }
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (shown.isEmpty()) item { EmptyState(tr("Chưa có khách hàng")) }
                items(shown, key = { it.id }) { cu ->
                    Card(
                        onClick = { nav.navigate("customer/${cu.id}") },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        ListItem(
                            headlineContent = { Text(cu.name, fontWeight = FontWeight.SemiBold) },
                            supportingContent = {
                                Text(
                                    cu.phone + (Birthday.format(cu.birthday).takeIf { it.isNotEmpty() }?.let { " • 🎂 $it" } ?: "") +
                                        (if (Birthday.isToday(cu.birthday)) " • " + tr("Sinh nhật hôm nay") else "")
                                )
                            },
                            leadingContent = { Avatar(cu.name) },
                            trailingContent = { Tag(tr("%s điểm", cu.points), ColorWarning) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            }
        }
    }

    editing?.let { CustomerEditDialog(initial = it, onSaved = {}, onDismiss = { editing = null }) }
}

@Composable
fun CustomerDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val customer by remember(id) { c.repo.customerDao.observe(id) }.collectAsState(initial = null)
    val orders by remember(id) { c.repo.orderDao.observeByCustomer(id) }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf(false) }
    val cu = customer
    // Tích điểm: hạng thành viên + nhật ký điểm
    val isAdmin = LocalUser.current.role == Role.ADMIN
    val pointTxs by remember(id) { c.repo.loyaltyDao.observeCustomerTx(id, 20) }.collectAsState(initial = emptyList())
    var standing by remember { mutableStateOf<CustomerStanding?>(null) }
    var redeeming by remember { mutableStateOf(false) }
    var adjusting by remember { mutableStateOf(false) }
    LaunchedEffect(id, orders.size) { standing = c.repo.customerStanding(id) }

    AppScaffold(
        title = tr("Hồ sơ khách hàng"),
        onBack = { nav.popBackStack() },
        actions = {
            if (cu != null) {
                IconButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${cu.phone}")))
                }) { Icon(Icons.Default.Phone, tr("Gọi điện")) }
                IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, tr("Sửa")) }
            }
        }
    ) { padding ->
        if (cu == null) {
            LoadingBox(Modifier.padding(padding))
        } else {
            val done = orders.filter { it.status == OrderStatus.COMPLETED }
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(cu.name, 56.dp)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(cu.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(cu.phone)
                                val info = listOfNotNull(
                                    Birthday.describe(cu.birthday).takeIf { it.isNotEmpty() }?.let { tr("Sinh nhật %s", it) },
                                    cu.gender.takeIf { it.isNotEmpty() }?.let { tr(Gender.label(it)) }
                                )
                                if (info.isNotEmpty()) Text(info.joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                                if (Birthday.isToday(cu.birthday)) {
                                    Text(tr("🎂 Hôm nay là sinh nhật khách!"), color = ColorDanger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                }
                                if (cu.address.isNotBlank()) {
                                    Text(cu.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(tr("Tổng chi tiêu"), done.sumOf { it.total }.vnd(), Icons.Default.AttachMoney, ColorSuccess, Modifier.weight(1f))
                        StatCard(tr("Số đơn"), "${done.size}", Icons.Default.Receipt, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(tr("Điểm tích lũy"), "${cu.points}", Icons.Default.Star, ColorWarning, Modifier.weight(1f))
                        StatCard(tr("Khách từ"), cu.createdAt.date(), Icons.Default.CalendarToday, ColorPurple, Modifier.weight(1f))
                    }
                }
                item {
                    SectionCard(tr("Thành viên & tích điểm")) {
                        val st = standing
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TierBadge(st?.tier)
                            Spacer(Modifier.width(8.dp))
                            st?.tier?.let { Text(tr("Nhân điểm x%s", multText(it.multiplier)), style = MaterialTheme.typography.bodySmall, color = ColorSuccess) }
                        }
                        if (st != null) {
                            InfoRow(tr("Chi tiêu xét hạng"), st.spend.vnd())
                            st.next?.let { nx -> InfoRow(tr("Còn để lên %s", nx.name), st.toNext.vnd(), ColorWarning) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { redeeming = true }, enabled = c.settings.loyaltyConfig.enabled) {
                                Icon(Icons.Default.Redeem, null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Đổi quà"))
                            }
                            if (isAdmin) {
                                OutlinedButton(onClick = { adjusting = true }) { Text(tr("Điều chỉnh điểm")) }
                            }
                        }
                        if (pointTxs.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(tr("Lịch sử điểm gần đây"), style = MaterialTheme.typography.labelLarge)
                            pointTxs.forEach { tx ->
                                PointTxRow(tx, showCustomer = false, onClick = tx.orderId?.let { oid -> { nav.navigate("order/$oid") } })
                            }
                        }
                    }
                }
                item { Text(tr("Lịch sử mua hàng"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
                if (orders.isEmpty()) item { EmptyState(tr("Khách chưa có đơn hàng")) }
                items(orders, key = { it.id }) { o ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Box(Modifier.padding(horizontal = 12.dp)) { OrderRow(o) { nav.navigate("order/${o.id}") } }
                    }
                }
            }
        }
    }

    if (editing && cu != null) CustomerEditDialog(initial = cu, onSaved = {}, onDismiss = { editing = false })
    if (redeeming && cu != null) RedeemGiftDialog(cu) { redeeming = false }
    if (adjusting && cu != null) AdjustPointsDialog(cu) { adjusting = false }
}

@Composable
fun CustomerEditDialog(initial: Customer, onSaved: (Customer) -> Unit, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var phone by remember { mutableStateOf(initial.phone) }
    var address by remember { mutableStateOf(initial.address) }
    var birthdayText by remember { mutableStateOf(Birthday.format(initial.birthday)) }
    var gender by remember { mutableStateOf(initial.gender) }
    val birthdayValue = Birthday.parse(birthdayText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Thêm khách hàng") else tr("Sửa khách hàng")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Họ tên *")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = phone,
                    onValueChange = { s -> phone = s.filter { ch -> ch.isDigit() }.take(11) },
                    label = { Text(tr("Số điện thoại *")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(address, { address = it }, label = { Text(tr("Địa chỉ")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = TextFieldValue(birthdayText, TextRange(birthdayText.length)),
                    onValueChange = { v -> birthdayText = Birthday.mask(v.text, birthdayText) },
                    label = { Text(tr("Ngày sinh")) },
                    placeholder = { Text(tr("dd/mm/yyyy hoặc dd/mm")) },
                    supportingText = {
                        Text(
                            if (birthdayValue == null) tr("Ngày sinh không hợp lệ") else tr("Không rõ năm thì chỉ nhập ngày/tháng"),
                            color = if (birthdayValue == null) ColorDanger else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    isError = birthdayValue == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(tr("Giới tính"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Gender.all.forEach { g ->
                        FilterChip(selected = gender == g, onClick = { gender = g }, label = { Text(tr(Gender.label(g))) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        val b = birthdayValue ?: error(tr("Ngày sinh không hợp lệ"))
                        val cu = initial.copy(name = name.trim(), phone = phone.trim(), address = address.trim(), birthday = b, gender = gender)
                        val newId = c.repo.saveCustomer(cu)
                        ctx.toast(tr("Đã lưu khách hàng"))
                        onSaved(cu.copy(id = newId))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

@Composable
fun CustomerPickerDialog(onPick: (Customer) -> Unit, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val all by remember { c.repo.customerDao.observeAll() }.collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }

    if (creating) {
        CustomerEditDialog(
            initial = Customer(name = "", phone = query.filter { it.isDigit() }),
            onSaved = { onPick(it) },
            onDismiss = { creating = false }
        )
        return
    }

    val shown = all.filter { query.isBlank() || it.phone.contains(query) || it.name.contains(query, true) }.take(30)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Chọn khách hàng")) },
        text = {
            Column {
                SearchField(query, { query = it }, tr("SĐT hoặc tên khách"))
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (shown.isEmpty()) Text(tr("Không tìm thấy. Bấm \"Thêm khách mới\"."), Modifier.padding(8.dp))
                    shown.forEach { cu ->
                        ListItem(
                            headlineContent = { Text(cu.name) },
                            supportingContent = { Text(tr("%s • %s điểm", cu.phone, cu.points)) },
                            leadingContent = { Avatar(cu.name, 36.dp) },
                            modifier = Modifier.clickable { onPick(cu) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { creating = true }) { Text(tr("+ Thêm khách mới")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Đóng")) } }
    )
}
