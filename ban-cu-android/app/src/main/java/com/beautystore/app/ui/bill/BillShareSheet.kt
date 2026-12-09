@file:OptIn(ExperimentalMaterial3Api::class)

package com.beautystore.app.ui.bill

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.beautystore.app.LocalContainer
import com.beautystore.app.data.OrderItem
import com.beautystore.app.data.PaymentMethod
import com.beautystore.app.data.SaleOrder
import com.beautystore.app.i18n.tr
import com.beautystore.app.ui.components.toast
import com.beautystore.app.ui.theme.LocalBrandGradient
import com.beautystore.app.util.vnd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bảng gửi / in hóa đơn. [justPaid] = true: hiện phần "Thanh toán thành công" (mở ngay sau khi bán xong).
 */
@Composable
fun BillShareSheet(order: SaleOrder, items: List<OrderItem>, justPaid: Boolean, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = c.settings
    val store = BillStore(
        name = settings.storeInfo.name,
        address = settings.storeInfo.address,
        phone = settings.storePhone,
        taxCode = settings.storeInfo.taxCode,
        footer = settings.billFooter
    )
    var bill by remember { mutableStateOf<Bitmap?>(null) }
    var working by remember { mutableStateOf(false) }

    LaunchedEffect(order, items) {
        if (items.isNotEmpty()) bill = withContext(Dispatchers.Default) { BillRenderer.render(order, items, store) }
    }

    /** Chạy một thao tác cần ảnh bill, báo lỗi nếu có */
    fun withBill(action: suspend (Bitmap) -> Unit) {
        val bmp = bill ?: return
        working = true
        scope.launch {
            try {
                action(bmp)
            } catch (e: Exception) {
                ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
            } finally {
                working = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (justPaid) {
                Box(
                    Modifier.size(64.dp).background(Brush.linearGradient(LocalBrandGradient.current), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                Spacer(Modifier.height(10.dp))
                Text(tr("Thanh toán thành công"), style = MaterialTheme.typography.titleLarge)
                Text(order.total.vnd(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                if (order.paymentMethod == PaymentMethod.CASH && order.amountPaid > order.total) {
                    Text(tr("Tiền thừa trả khách: %s", (order.amountPaid - order.total).vnd()), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(14.dp))
            } else {
                Text(tr("Gửi hóa đơn %s", order.code), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
            }

            // ----- Xem trước bill -----
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.medium)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                val bmp = bill
                if (bmp == null) {
                    CircularProgressIndicator(Modifier.padding(40.dp))
                } else {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = tr("Hóa đơn %s", order.code),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth(0.85f)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            // ----- Gửi cho khách -----
            val message = BillSharing.shortMessage(order, store.name)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareTile(tr("Gửi ảnh"), tr("Zalo, Messenger..."), Icons.Default.Image, Modifier.weight(1f), enabled = bill != null && !working) {
                    withBill { bmp ->
                        val uri = withContext(Dispatchers.IO) { BillSharing.saveImage(ctx, bmp, order.code) }
                        BillSharing.share(ctx, uri, "image/png", message)
                    }
                }
                ShareTile(tr("Gửi PDF"), tr("Email, lưu trữ"), Icons.Default.PictureAsPdf, Modifier.weight(1f), enabled = bill != null && !working) {
                    withBill { bmp ->
                        val uri = withContext(Dispatchers.IO) { BillSharing.savePdf(ctx, bmp, order.code) }
                        BillSharing.share(ctx, uri, "application/pdf", message)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val hasPhone = order.customerPhone.isNotBlank()
                ShareTile(
                    tr("Gửi SMS"),
                    if (hasPhone) order.customerPhone else tr("Đơn không có SĐT khách"),
                    Icons.Default.Sms, Modifier.weight(1f), enabled = hasPhone && items.isNotEmpty()
                ) {
                    try {
                        BillSharing.sms(ctx, order.customerPhone, BillSharing.text(order, items, store.name, store.footer))
                    } catch (e: Exception) {
                        ctx.toast(tr("Không tìm thấy ứng dụng tin nhắn"))
                    }
                }
                ShareTile(tr("In hóa đơn"), tr("Máy in Wi-Fi, máy in nhiệt"), Icons.Default.Print, Modifier.weight(1f), enabled = bill != null && !working) {
                    withBill { bmp -> BillSharing.print(ctx, bmp, order.code) }
                }
            }
            TextButton(
                onClick = { BillSharing.shareText(ctx, BillSharing.text(order, items, store.name, store.footer), tr("Hóa đơn %s", order.code)) },
                enabled = items.isNotEmpty()
            ) {
                Icon(Icons.Default.Notes, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Gửi dạng văn bản"))
            }
            if (store.name.isBlank()) {
                Text(
                    tr("Mẹo: nhập tên, địa chỉ, SĐT cửa hàng ở Thêm › Cài đặt để in lên bill."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(if (justPaid) tr("Xong, bán đơn tiếp") else tr("Đóng"))
            }
        }
    }
}

@Composable
private fun ShareTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedCard(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = MaterialTheme.shapes.large
    ) {
        Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).background(
                    if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
