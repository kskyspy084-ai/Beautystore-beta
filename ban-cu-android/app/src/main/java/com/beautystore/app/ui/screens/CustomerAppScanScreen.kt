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

/** Kết quả gần nhất sau khi quét mã từ app khách */
private sealed class AppScanResult {
    class Linked(val name: String, val phone: String, val points: Int, val created: Boolean) : AppScanResult()
    class GiftGiven(val gift: String, val quantity: Int, val customer: String, val phone: String, val code: String) : AppScanResult()
    class Member(val customer: Customer) : AppScanResult()
    class Failed(val message: String) : AppScanResult()
    class OpenedReservation(val code: String) : AppScanResult()
}

/**
 * Quét mã hiển thị trên app khách hàng (chế độ máy chủ):
 * BSK:xxxxxx = xác minh tài khoản; QT-xxxx-xx = giao quà; BSC:<SĐT> = thẻ thành viên.
 */
@Composable
fun CustomerAppScanScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloud = c.cloud
    var manual by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AppScanResult?>(null) }

    fun handle(raw: String) {
        val code = raw.trim()
        if (code.isEmpty()) return
        val cs = cloud ?: return
        busy = true
        scope.launch {
            result = try {
                when {
                    code.startsWith("BSK:", true) || Regex("^[A-Z2-9]{6}$").matches(code.uppercase()) -> {
                        val o = cs.linkCustomerAccount(code)
                        AppScanResult.Linked(
                            o.get("name")?.asString ?: "", o.get("phone")?.asString ?: "",
                            o.get("points")?.asInt ?: 0, o.get("created")?.asBoolean ?: false
                        )
                    }
                    code.startsWith("QT-", true) -> {
                        val o = cs.confirmRedemption(code)
                        AppScanResult.GiftGiven(
                            o.get("gift_name")?.asString ?: "", o.get("quantity")?.asInt ?: 1,
                            o.get("customer_name")?.asString ?: "", o.get("customer_phone")?.asString ?: "", o.get("code")?.asString ?: code
                        )
                    }
                    code.startsWith("GH-", true) -> {
                        val r = c.repo.reservationDao.findByCode(code.uppercase())
                        if (r != null) {
                            nav.navigate("reservations/${r.id}")
                            AppScanResult.OpenedReservation(r.code)
                        } else AppScanResult.Failed(tr("Không tìm thấy đơn giữ hàng %s (thử Đồng bộ ngay)", code))
                    }
                    code.startsWith("BSC:", true) -> {
                        val phone = code.substring(4).filter { it.isDigit() }
                        val found = c.repo.customerDao.findByPhone(phone)
                        if (found != null) AppScanResult.Member(found) else AppScanResult.Failed(tr("Không tìm thấy khách có số %s", phone))
                    }
                    else -> AppScanResult.Failed(tr("Mã không phải của app khách hàng: %s", code))
                }
            } catch (e: Exception) {
                AppScanResult.Failed(e.message ?: tr("Có lỗi xảy ra"))
            }
            if (result !is AppScanResult.Failed) beep()
            manual = ""
            busy = false
        }
    }

    AppScaffold(title = tr("Quét mã app khách"), onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (cloud == null) {
                item {
                    SectionCard(tr("Cần chế độ máy chủ")) {
                        Text(tr("App khách hàng chỉ hoạt động khi ứng dụng quản lý dùng máy chủ (Thêm › Kết nối máy chủ)."), color = ColorWarning)
                    }
                }
                return@LazyColumn
            }
            item {
                Button(
                    onClick = { BarcodeScanner.scan(ctx) { handle(it) } },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(64.dp)
                ) {
                    Icon(Icons.Default.QrCodeScanner, null, Modifier.size(28.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (busy) tr("Đang xử lý...") else tr("Quét mã trên app khách"), style = MaterialTheme.typography.titleMedium)
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        manual, { manual = it.uppercase().take(20) },
                        label = { Text(tr("Hoặc nhập mã (VD: QT-4821-07)")) },
                        singleLine = true, modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = { handle(manual) }, enabled = !busy && manual.isNotBlank()) { Text(tr("Xử lý")) }
                }
            }
            result?.let { r ->
                item {
                    when (r) {
                        is AppScanResult.Linked -> SectionCard(tr("Xác minh tài khoản thành công")) {
                            Icon(Icons.Default.VerifiedUser, null, tint = ColorSuccess, modifier = Modifier.size(40.dp))
                            InfoRow(tr("Khách hàng"), r.name, bold = true)
                            InfoRow(tr("Số điện thoại"), r.phone)
                            InfoRow(tr("Điểm hiện có"), "${r.points}")
                            if (r.created) Text(tr("Khách mới: đã tạo hồ sơ khách theo số điện thoại."), color = ColorSuccess, style = MaterialTheme.typography.bodySmall)
                            Text(tr("Khách đã xem được điểm và đổi quà trên app."), style = MaterialTheme.typography.bodySmall)
                        }
                        is AppScanResult.GiftGiven -> SectionCard(tr("Giao quà")) {
                            Icon(Icons.Default.CardGiftcard, null, tint = ColorSuccess, modifier = Modifier.size(40.dp))
                            Text("${r.quantity} × ${r.gift}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            InfoRow(tr("Khách hàng"), "${r.customer} • ${r.phone}")
                            InfoRow(tr("Mã phiếu"), r.code)
                            Text(tr("Đã ghi nhận khách nhận quà. Hãy đưa quà cho khách."), color = ColorSuccess, style = MaterialTheme.typography.bodyMedium)
                        }
                        is AppScanResult.Member -> SectionCard(tr("Thẻ thành viên")) {
                            InfoRow(tr("Khách hàng"), r.customer.name, bold = true)
                            InfoRow(tr("Số điện thoại"), r.customer.phone)
                            InfoRow(tr("Điểm hiện có"), "${r.customer.points}")
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { c.cart.customer = r.customer; nav.navigateTab("pos") }) { Text(tr("Bán hàng cho khách này")) }
                                OutlinedButton(onClick = { nav.navigate("customer/${r.customer.id}") }) { Text(tr("Hồ sơ")) }
                            }
                        }
                        is AppScanResult.OpenedReservation -> SectionCard(tr("Đơn giữ hàng")) {
                            Text(tr("Đã mở đơn %s", r.code))
                        }
                        is AppScanResult.Failed -> SectionCard(tr("Không xử lý được mã")) {
                            Text(r.message, color = ColorDanger)
                        }
                    }
                }
            }
            item {
                SectionCard(tr("Các loại mã trên app khách")) {
                    Text(tr("• Mã xác minh (khách mới đăng ký): gắn tài khoản app với hồ sơ khách theo số điện thoại. Mã hiệu lực 15 phút."), style = MaterialTheme.typography.bodySmall)
                    Text(tr("• Mã phiếu quà QT-…: khách đổi quà trên app, nhân viên quét để giao quà."), style = MaterialTheme.typography.bodySmall)
                    Text(tr("• Thẻ thành viên: chọn nhanh khách khi bán hàng (quét ngay ở màn Bán hàng cũng được)."), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
