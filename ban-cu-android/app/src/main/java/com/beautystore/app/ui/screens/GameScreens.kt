package com.beautystore.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.beautystore.app.LocalContainer
import com.beautystore.app.i18n.tr
import com.beautystore.app.ui.components.*
import com.beautystore.app.util.*
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.launch

/** Trang mini game trên web BeautyStore (khách chơi trong app khách) */
const val GAME_WEB_URL = "https://mploanphuong.netlify.app/game/"

private data class GameLeader(val name: String, val phone: String, val staff: Boolean, val points: Int, val wins: Int, val games: Int, val last: Long)
private data class GameDay(val day: String, val hands: Int, val players: Int)

/** Mini game cho nhân viên: thống kê, bảng xếp hạng (kèm SĐT để trao quà), mở game chơi cùng khách */
@Composable
fun GameAdminScreen(nav: NavController) {
    val c = LocalContainer.current
    val cloud = c.cloud
    var period by remember { mutableStateOf("week") }
    var leaders by remember { mutableStateOf<List<GameLeader>?>(null) }
    var days by remember { mutableStateOf<List<GameDay>>(emptyList()) }
    var stats by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // Giải đấu (giải mới nhất): bảng điểm + tổng kết & trao quà
    var season by remember { mutableStateOf<JsonObject?>(null) }
    var standings by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var seasonTick by remember { mutableStateOf(0) }
    var confirmAward by remember { mutableStateOf(false) }
    var awarding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(seasonTick) {
        if (cloud == null) return@LaunchedEffect
        try {
            val list = JsonParser.parseString(cloud.api.rpc("game_season_list", JsonObject())).asJsonArray
            season = list.firstOrNull()?.asJsonObject
            season?.let { s ->
                standings = JsonParser.parseString(cloud.api.rpc("game_season_standings", JsonObject().apply { addProperty("p_season", s.get("id").asLong) }))
                    .asJsonArray.map { it.asJsonObject }
            }
        } catch (e: Exception) { /* máy chủ chưa có giải đấu: bỏ qua */ }
    }

    LaunchedEffect(Unit) {
        if (cloud == null) return@LaunchedEffect
        try {
            val o = JsonParser.parseString(cloud.api.rpc("game_admin_stats", JsonObject().apply { addProperty("p_days", 14) })).asJsonObject
            stats = o
            days = o.getAsJsonArray("days").map { val d = it.asJsonObject; GameDay(d.get("day").asString, d.get("hands").asInt, d.get("players").asInt) }
        } catch (e: Exception) { error = e.message }
    }
    LaunchedEffect(period) {
        if (cloud == null) return@LaunchedEffect
        leaders = null
        try {
            val arr = JsonParser.parseString(cloud.api.rpc("game_admin_leaderboard", JsonObject().apply { addProperty("p_period", period) })).asJsonArray
            leaders = arr.map {
                val r = it.asJsonObject
                GameLeader(r.get("name")?.asString ?: "", r.get("phone")?.asString ?: "", r.get("staff")?.asBoolean ?: false,
                    r.get("points")?.asInt ?: 0, r.get("wins")?.asInt ?: 0, r.get("games")?.asInt ?: 0, r.get("last")?.asLong ?: 0L)
            }
        } catch (e: Exception) { error = e.message; leaders = emptyList() }
    }

    if (confirmAward) {
        AlertDialog(
            onDismissRequest = { confirmAward = false },
            title = { Text(tr("Tổng kết & trao quà")) },
            text = { Text(tr("Người đạt giải nhận phiếu quà trong app khách (mục Quà của tôi) và thông báo riêng. Sau khi trao không sửa giải được nữa.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmAward = false; awarding = true
                    scope.launch {
                        try {
                            val r = JsonParser.parseString(cloud!!.api.rpc("game_season_award", JsonObject().apply { addProperty("p_season", season!!.get("id").asLong) })).asJsonArray
                            ctx.toast(tr("Đã trao quà") + ": ${r.count { it.asJsonObject.get("ok").asBoolean }}")
                            seasonTick++
                        } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) } finally { awarding = false }
                    }
                }) { Text(tr("Trao quà")) }
            },
            dismissButton = { TextButton(onClick = { confirmAward = false }) { Text(tr("Hủy")) } }
        )
    }
    AppScaffold(title = tr("Mini game Tiến lên"), onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (cloud == null) {
                item { EmptyState(tr("Mini game cần chế độ máy chủ (Thêm › Kết nối máy chủ).")) }
                return@LazyColumn
            }
            item {
                Button(onClick = { nav.navigate("game_play") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.SportsEsports, null); Spacer(Modifier.width(8.dp)); Text(tr("Mở game (chơi bằng tài khoản nhân viên)"))
                }
            }
            item { Text(tr("Khách chơi trong app khách (ô \"Mini game Tiến lên\" ở trang chủ). Chỉ chơi vui, không cược."), style = MaterialTheme.typography.bodySmall) }
            error?.let { e ->
                item { Text(if (e.contains("game_admin")) tr("Máy chủ chưa có chức năng này: chạy file server/tienlen_quanly.sql trên Supabase.") else e, color = MaterialTheme.colorScheme.error) }
            }
            stats?.let { s ->
                item {
                    val today = days.firstOrNull { it.day == java.time.LocalDate.now().toString() }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GameStat(tr("Ván hôm nay"), "${today?.hands ?: 0}", Modifier.weight(1f))
                        GameStat(tr("Người chơi hôm nay"), "${today?.players ?: 0}", Modifier.weight(1f))
                        GameStat(tr("Đang chơi"), "${s.get("playing_now")?.asInt ?: 0}", Modifier.weight(1f))
                    }
                }
            }
            season?.let { s ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("🏆 " + s.get("name").asString, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            val status = s.get("status").asString
                            Text(s.get("start_at").asLong.dateTime().take(10) + " – " + s.get("end_at").asLong.dateTime().take(10) + " • " +
                                when (status) { "awarded" -> tr("Đã trao giải"); "cancelled" -> tr("Đã hủy"); else -> if (s.get("end_at").asLong < System.currentTimeMillis()) tr("Đã hết hạn, chờ tổng kết") else tr("Đang diễn ra") },
                                style = MaterialTheme.typography.bodySmall)
                            Text(tr("Khởi đầu") + " ${s.get("start_points").asInt} • " + tr("tối đa") + " ${s.get("max_hands").asInt} " + tr("ván") +
                                " • " + tr("Nhất") + " ${s.get("pts_first").asInt}, " + tr("Bét") + " ${s.get("pts_last").asInt}", style = MaterialTheme.typography.bodySmall)
                            s.getAsJsonArray("prizes")?.forEach { pz ->
                                val o = pz.asJsonObject
                                Text("🎁 " + tr("Hạng") + " ${o.get("from").asInt}" + (if (o.get("to").asInt != o.get("from").asInt) "–${o.get("to").asInt}" else "") + ": " + o.get("title").asString,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            standings.take(10).forEach { r ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text("${r.get("rank").asInt}. " + r.get("name").asString + (if (!r.get("eligible").asBoolean) " (" + tr("chưa đủ ván") + ")" else ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Text("${r.get("points").asInt} " + tr("điểm") + (r.get("prize")?.takeIf { !it.isJsonNull }?.let { " • " + it.asString } ?: ""), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (status == "active") {
                                Button(onClick = { confirmAward = true }, enabled = !awarding, modifier = Modifier.fillMaxWidth()) { Text(tr("Tổng kết & trao quà")) }
                            }
                            s.get("awards")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { a ->
                                val o = a.asJsonObject
                                Text((if (o.get("ok").asBoolean) "✅ " else "⚠️ ") + tr("Hạng") + " ${o.get("rank").asInt} • " + o.get("name").asString + " • " + o.get("prize").asString +
                                    (if (o.get("ok").asBoolean) " • " + o.get("code").asString else " • " + o.get("reason").asString), style = MaterialTheme.typography.bodySmall)
                            }
                            Text(tr("Tạo / sửa giải trên web quản lý, mục Mini game."), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Bảng xếp hạng"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    listOf("week" to tr("Tuần"), "month" to tr("Tháng"), "all" to tr("Tất cả")).forEach { (k, l) ->
                        FilterChip(selected = period == k, onClick = { period = k }, label = { Text(l) })
                    }
                }
            }
            val ls = leaders
            if (ls == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (ls.isEmpty()) item { EmptyState(tr("Chưa có ván nào trong kỳ này.")) }
            else items(ls.withIndex().toList()) { (i, r) ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (i < 3) listOf("🥇", "🥈", "🥉")[i] else "${i + 1}", modifier = Modifier.width(36.dp), style = MaterialTheme.typography.titleMedium)
                        Column(Modifier.weight(1f)) {
                            Text(r.name + if (r.staff) " • " + tr("nhân viên") else "", fontWeight = FontWeight.Bold)
                            Text(listOf(r.phone.ifBlank { null }, "${r.games} " + tr("ván"), "${r.wins} " + tr("lần nhất")).filterNotNull().joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text("${r.points} " + tr("điểm"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (days.isNotEmpty()) {
                item { Text(tr("14 ngày gần nhất"), style = MaterialTheme.typography.titleMedium) }
                items(days) { d ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(d.day.split("-").reversed().joinToString("/"), Modifier.weight(1f))
                        Text("${d.hands} " + tr("ván") + " • ${d.players} " + tr("người"))
                    }
                }
            }
        }
    }
}

@Composable
private fun GameStat(label: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Mở game ngay trong app, tự đăng nhập bằng tài khoản nhân viên (mã truy cập ngắn hạn) */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GamePlayScreen(nav: NavController) {
    val c = LocalContainer.current
    var url by remember { mutableStateOf<String?>(null) }
    var web by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(Unit) {
        val tok = try { c.cloud?.api?.gameToken() } catch (e: Exception) { null }
        url = GAME_WEB_URL + (if (!tok.isNullOrBlank()) "#app_token=$tok" else "")
    }
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else nav.popBackStack() }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }
    AppScaffold(title = tr("Mini game Tiến lên"), onBack = { nav.popBackStack() }) { padding ->
        val u = url
        if (u == null) Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    loadUrl(u)
                    web = this
                }
            },
            modifier = Modifier.padding(padding).fillMaxSize()
        )
    }
}
