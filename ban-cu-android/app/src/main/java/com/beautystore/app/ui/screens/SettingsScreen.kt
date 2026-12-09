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
import com.beautystore.app.i18n.I18n
import com.beautystore.app.i18n.Lang
import com.beautystore.app.i18n.tr
import com.beautystore.app.SettingsStore

@Composable
fun SettingsScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val settings = c.settings
    val isAdmin = LocalUser.current.role == Role.ADMIN
    var billName by remember { mutableStateOf(settings.storeInfo.name) }
    var billAddress by remember { mutableStateOf(settings.storeInfo.address) }
    var billPhone by remember { mutableStateOf(settings.storePhone) }
    var billFooter by remember { mutableStateOf(settings.billFooter) }

    AppScaffold(title = tr("Cài đặt"), onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- Thông tin trên hóa đơn (quản trị) ----------
            if (isAdmin) {
                item {
                    SectionCard(tr("Thông tin trên hóa đơn")) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(billName, { billName = it }, label = { Text(tr("Tên cửa hàng")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(billAddress, { billAddress = it }, label = { Text(tr("Địa chỉ")) }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(
                                billPhone, { billPhone = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '.' }.take(20) },
                                label = { Text(tr("Số điện thoại cửa hàng")) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                billFooter, { billFooter = it.take(200) },
                                label = { Text(tr("Lời cảm ơn cuối hóa đơn")) },
                                placeholder = { Text(tr("VD: Cảm ơn quý khách! Đổi trả trong 7 ngày kèm hóa đơn.")) },
                                minLines = 2, modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = {
                                settings.updateStoreInfo(settings.storeInfo.copy(name = billName.trim(), address = billAddress.trim()))
                                settings.updateBillInfo(billPhone.trim(), billFooter.trim())
                                ctx.toast(tr("Đã lưu"))
                            }) { Text(tr("Lưu thông tin")) }
                            Text(
                                tr("Tên và địa chỉ dùng chung với sổ doanh thu thuế."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // ---------- Cảnh báo hạn sử dụng ----------
            item {
                SectionCard(tr("Cảnh báo hạn sử dụng")) {
                    Text(
                        tr("Sản phẩm còn hạn dưới số ngày này sẽ được cảnh báo ở trang đầu và gắn nhãn \"Cận date\" khi bán."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SettingsStore.EXPIRY_WARNING_OPTIONS.forEach { days ->
                            FilterChip(
                                selected = settings.expiryWarningDays == days,
                                onClick = { settings.updateExpiryWarningDays(days) },
                                label = { Text(tr("%s ngày", days)) }
                            )
                        }
                    }
                }
            }

            // ---------- Ngôn ngữ ----------
            item {
                SectionCard(tr("Ngôn ngữ")) {
                    Lang.entries.forEach { lang ->
                        OptionRow(
                            selected = settings.language == lang,
                            title = lang.nativeName,
                            subtitle = if (lang == Lang.VI) "Vietnamese" else "Tiếng Anh",
                            onClick = { settings.updateLanguage(lang) }
                        )
                    }
                }
            }

            // ---------- Chế độ sáng / tối ----------
            item {
                SectionCard(tr("Giao diện")) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            val icon = when (mode) {
                                ThemeMode.SYSTEM -> Icons.Default.PhoneAndroid
                                ThemeMode.LIGHT -> Icons.Default.LightMode
                                ThemeMode.DARK -> Icons.Default.DarkMode
                            }
                            OutlinedCard(
                                onClick = { settings.updateThemeMode(mode) },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                colors = CardDefaults.outlinedCardColors(
                                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        tr(mode.label),
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---------- Màu chủ đạo ----------
            item {
                SectionCard(tr("Màu chủ đạo")) {
                    val dark = LocalIsDark.current
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AccentColor.entries.forEach { accent ->
                            val selected = settings.accent == accent
                            val color = if (dark) accent.dark else accent.light
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { settings.updateAccent(accent) }.padding(4.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .background(color, CircleShape)
                                        .border(
                                            if (selected) 3.dp else 0.dp,
                                            if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) Icon(Icons.Default.Check, null, tint = if (dark) Color.Black else Color.White)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(tr(accent.label), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            // ---------- Cỡ chữ ----------
            item {
                SectionCard(tr("Cỡ chữ")) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsStore.FONT_SCALES.forEachIndexed { i, scale ->
                            FilterChip(
                                selected = settings.fontScale == scale,
                                onClick = { settings.updateFontScale(scale) },
                                label = { Text(tr(SettingsStore.FONT_SCALE_LABELS[i])) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // ---------- Xem trước ----------
            item {
                SectionCard(tr("Xem trước")) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(tr("Doanh thu hôm nay"), 12_490_000L.vnd(), Icons.Default.AttachMoney, ColorSuccess, Modifier.weight(1f))
                        StatCard(tr("Đơn hôm nay"), "8", Icons.Default.Receipt, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(tr("Đây là đoạn văn bản mẫu để xem cỡ chữ."))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {}) { Text(tr("Thanh toán")) }
                        OutlinedButton(onClick = {}) { Text(tr("Hủy")) }
                        Tag(tr("Còn bảo hành"), ColorSuccess)
                    }
                }
            }

            item {
                Text(
                    tr("Cài đặt được lưu trên thiết bị này và áp dụng ngay."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = {
                    settings.resetAppearance()
                    ctx.toast(tr("Đã khôi phục cài đặt mặc định"))
                }) {
                    Icon(Icons.Default.Restore, null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Khôi phục mặc định"))
                }
            }
        }
    }
}

@Composable
private fun OptionRow(selected: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Nút chuyển nhanh VI / EN, dùng ở màn hình đăng nhập */
@Composable
fun LanguageToggle(modifier: Modifier = Modifier) {
    val settings = LocalContainer.current.settings
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Lang.entries.forEach { lang ->
            FilterChip(
                selected = settings.language == lang,
                onClick = { settings.updateLanguage(lang) },
                label = { Text(lang.code.uppercase()) },
                leadingIcon = if (settings.language == lang) {
                    { Icon(Icons.Default.Language, null, Modifier.size(16.dp)) }
                } else null
            )
        }
    }
}
