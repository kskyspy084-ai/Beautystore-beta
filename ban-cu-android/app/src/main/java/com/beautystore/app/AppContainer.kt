package com.beautystore.app

import com.beautystore.app.cloud.CloudSync

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import com.beautystore.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import com.beautystore.app.i18n.tr

class BeautyStoreApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** DI thủ công: giữ database, repository, phiên đăng nhập và giỏ hàng */
class AppContainer(context: Context) {
    val settings = SettingsStore(context.applicationContext)
    /** Phạm vi chạy nền của ứng dụng (không bị hủy khi đổi màn hình) */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Chế độ demo dùng database riêng, dữ liệu thật không bị ảnh hưởng */
    val isDemo: Boolean = settings.demoMode
    /** Chế độ máy chủ: dữ liệu gốc ở Supabase, trong máy giữ bản sao (database riêng) */
    val isCloud: Boolean = !isDemo && settings.cloudEnabled && settings.cloudUrl.isNotBlank() && settings.cloudKey.isNotBlank()
    val dbName: String = when {
        isDemo -> AppDatabase.DEMO_DB
        isCloud -> AppDatabase.CLOUD_DB
        else -> AppDatabase.MAIN_DB
    }
    private val demoCleaned: Boolean =
        if (!isDemo && settings.consumeDeleteDemo()) context.deleteDatabase(AppDatabase.DEMO_DB) else false
    val db: AppDatabase = AppDatabase.create(context, dbName)
    val repo = StoreRepository(db)
    val session = MutableStateFlow<User?>(null)
    val cart = CartState()
    val backup = BackupManager(context.applicationContext, db, dbName, isDemo)
    val cloud: CloudSync? = if (isCloud) CloudSync(context.applicationContext, db, settings) else null
    /** Đơn tạm (đơn bán dở lưu lại để tiếp tục sau) */
    val drafts = PosDrafts(context.applicationContext, cloud)

    /** Khởi tạo dữ liệu mẫu ở lần chạy đầu tiên, sau đó sao lưu tự động hằng ngày */
    /**
     * Việc cần xong trước khi đăng nhập: chỉ gồm tạo dữ liệu mẫu (lần đầu) và kiểm tra lô (1 truy vấn).
     * Sao lưu tự động chạy ngầm SAU đó, không bắt người dùng phải chờ.
     */
    val ready: Deferred<Unit> = appScope.async {
        try {
            repo.seedIfEmpty()
            repo.reconcileOpeningBatches()
            repo.ensureLoyaltyDefaults()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        Unit
    }

    init {
        repo.remote = cloud
        repo.loyaltyConfig = { settings.loyaltyConfig }
        cloud?.let { cs ->
            // Cài đặt dùng chung (thông tin cửa hàng, thuế, hóa đơn...) đổi trên máy này -> đẩy lên máy chủ
            settings.onSharedSettingChanged = { key, value ->
                appScope.launch {
                    try { cs.pushSetting(key, value) } catch (e: Exception) { e.printStackTrace() }
                }
            }
            // Đồng bộ định kỳ 15 giây khi đã đăng nhập
            appScope.launch {
                while (true) {
                    delay(15_000)
                    if (session.value != null) {
                        try { cs.pull() } catch (e: Exception) { e.printStackTrace() }
                    }
                }
            }
        }
        appScope.launch {
            ready.await()
            delay(8_000)   // đợi ứng dụng mở xong, tránh tranh tài nguyên lúc khởi động
            try {
                backup.autoBackupIfNeeded()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun logout() {
        cart.clear()
        session.value = null
        settings.autoLoginUser = ""   // đăng xuất chủ động -> lần sau phải đăng nhập lại
        cloud?.let { cs -> appScope.launch { cs.api.signOut() } }
    }
}

val LocalContainer = staticCompositionLocalOf<AppContainer> { error(tr("AppContainer chưa được cung cấp")) }
val LocalUser = staticCompositionLocalOf<User> { error(tr("Chưa đăng nhập")) }

/** Giỏ hàng POS - giữ nguyên khi chuyển màn hình */
class CartState {
    val lines = mutableStateListOf<CartLine>()
    var customer by mutableStateOf<Customer?>(null)
    /** Đơn tạm đang tiếp tục (null: đơn mới) */
    var draftId by mutableStateOf<Long?>(null)
    var draftCode by mutableStateOf("")
    /** Tên nhân viên tạo đơn tạm (null: đơn của mình) */
    var draftOwner by mutableStateOf<String?>(null)
    /** Giảm giá / điểm / phương thức... của đơn tạm, màn hình thanh toán đọc lại khi mở */
    var extras by mutableStateOf(DraftExtras())

    val subtotal: Long get() = lines.sumOf { it.product.salePrice * it.quantity }
    val totalQuantity: Int get() = lines.sumOf { it.quantity }

    fun quantityOf(productId: Long): Int = lines.filter { it.product.id == productId }.sumOf { it.quantity }

    /** Thêm 1 sản phẩm, không vượt quá [max] (số lượng còn hạn có thể bán) */
    fun add(p: Product, max: Int, dealId: Long? = null) {
        // Cùng sản phẩm nhưng giá ưu đãi / giá thường là 2 dòng riêng
        val i = lines.indexOfFirst { it.product.id == p.id && it.dealId == dealId && it.batchId == null }
        if (quantityOf(p.id) >= max) return
        if (i >= 0) {
            val l = lines[i]
            lines[i] = l.copy(quantity = l.quantity + 1)
        } else if (max > 0) {
            lines.add(CartLine(p, 1, dealId))
        }
    }

    /** Số lượng sản phẩm đang ở dòng giá ưu đãi [dealId] trong giỏ */
    fun dealQuantity(dealId: Long): Int = lines.filter { it.dealId == dealId }.sumOf { it.quantity }

    fun setQuantity(index: Int, quantity: Int, max: Int) {
        if (index !in lines.indices) return
        if (quantity <= 0) {
            lines.removeAt(index)
        } else {
            val l = lines[index]
            lines[index] = l.copy(quantity = quantity.coerceAtMost(max.coerceAtLeast(1)))
        }
    }

    /**
     * Chọn lô cho [qty] sản phẩm của dòng [index] ([batchId] = null: về tự động hạn gần nhất).
     * Chọn ít hơn số lượng dòng: tách dòng, phần còn lại giữ ở dòng cũ.
     */
    fun assignBatch(index: Int, batchId: Long?, qty: Int) {
        val l = lines.getOrNull(index) ?: return
        val q = qty.coerceIn(1, l.quantity)
        if (q >= l.quantity) {
            lines.removeAt(index)
            mergeAdd(l.copy(batchId = batchId))
        } else {
            lines[index] = l.copy(quantity = l.quantity - q)
            mergeAdd(l.copy(quantity = q, batchId = batchId))
        }
    }

    /** Thêm dòng; trùng sản phẩm + giá + lô thì cộng dồn */
    private fun mergeAdd(n: CartLine) {
        val i = lines.indexOfFirst { it.product.id == n.product.id && it.dealId == n.dealId && it.batchId == n.batchId }
        if (i >= 0) lines[i] = lines[i].copy(quantity = lines[i].quantity + n.quantity) else lines.add(n)
    }

    fun remove(index: Int) {
        if (index in lines.indices) lines.removeAt(index)
    }

    fun clear() {
        lines.clear()
        customer = null
        draftId = null
        draftCode = ""
        draftOwner = null
        extras = DraftExtras()
    }
}
