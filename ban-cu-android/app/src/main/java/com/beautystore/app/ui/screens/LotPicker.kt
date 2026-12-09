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

/**
 * Chọn lô cho một dòng giỏ hàng khi thanh toán: nhân viên đọc HSD in trên hộp khách mua và bấm đúng lô.
 * [free]: số còn chọn được ở mỗi lô cho dòng này. [onPick] (batchId = null: tự động hạn gần nhất, số lượng)
 */
@Composable
fun LotPickerDialog(
    line: CartLine,
    lots: List<Batch>,
    free: Map<Long, Int>,
    onPick: (Long?, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalContainer.current
    val warnDays = c.settings.expiryWarningDays
    val today = remember { Expiry.today() }
    var selected by remember { mutableStateOf(line.batchId) }
    var qty by remember { mutableStateOf(line.quantity) }
    val maxForSelected = selected?.let { minOf(line.quantity, free[it] ?: 0) } ?: line.quantity

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(tr("Chọn lô theo HSD trên hộp"))
                Text(line.product.displayName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Tự động
                LotOption(
                    selected = selected == null,
                    enabled = true,
                    onClick = { selected = null; qty = line.quantity }
                ) {
                    Text(tr("Tự động (hạn gần nhất trước)"), fontWeight = FontWeight.SemiBold)
                    Text(tr("Dùng khi không cần biết hộp thuộc lô nào"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (lots.isEmpty()) {
                    Text(tr("Không còn lô nào bán được"), color = ColorDanger)
                }
                lots.forEach { b ->
                    val left = free[b.id] ?: 0
                    val days = b.expiryDate?.let { Expiry.daysLeft(it, today) }
                    val color = when {
                        days == null -> MaterialTheme.colorScheme.onSurface
                        days <= 30 -> ColorDanger
                        days <= warnDays -> ColorWarning
                        else -> ColorSuccess
                    }
                    LotOption(
                        selected = selected == b.id,
                        enabled = left > 0,
                        onClick = { selected = b.id; qty = minOf(line.quantity, left).coerceAtLeast(1) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                b.expiryDate?.let { tr("HSD %s", it.date()) } ?: tr("Không có HSD"),
                                fontWeight = FontWeight.Bold, color = color, modifier = Modifier.weight(1f)
                            )
                            Text(tr("Còn %s", left), fontWeight = FontWeight.SemiBold, color = if (left > 0) MaterialTheme.colorScheme.onSurface else ColorDanger)
                        }
                        Text(
                            listOfNotNull(
                                b.lotNumber.ifBlank { null }?.let { tr("Lô %s", it) },
                                tr("Nhập %s", b.createdAt.date()),
                                b.supplierName.ifBlank { null },
                                days?.let { tr("còn %s ngày", it) }
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (selected != null && line.quantity > 1) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Số hộp thuộc lô này"))
                            Text(
                                tr("Dòng có %s sản phẩm; phần còn lại giữ chế độ cũ (tách dòng)", line.quantity),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { if (qty > 1) qty-- }) { Icon(Icons.Default.Remove, tr("Giảm")) }
                        Text("$qty", fontWeight = FontWeight.Bold)
                        IconButton(onClick = { if (qty < maxForSelected) qty++ }) { Icon(Icons.Default.Add, tr("Tăng")) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected == null || maxForSelected > 0,
                onClick = { onPick(selected, if (selected == null) line.quantity else qty.coerceIn(1, maxOf(1, maxForSelected))) }
            ) { Text(tr("Chọn")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

@Composable
private fun LotOption(selected: Boolean, enabled: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Row(
        Modifier
            .fillMaxWidth()
            .border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column(Modifier.weight(1f), content = content)
    }
}
