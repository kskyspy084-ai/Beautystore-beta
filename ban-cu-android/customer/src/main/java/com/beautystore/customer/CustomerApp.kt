package com.beautystore.customer

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.beautystore.customer.data.Account
import com.beautystore.customer.data.Api
import com.beautystore.customer.data.HoldItem
import com.beautystore.customer.data.Repo
import com.beautystore.customer.data.StoreInfo

/** Trạng thái dùng chung của app: đăng nhập, hồ sơ khách, thông tin shop */
class AppState(val repo: Repo) {
    var loggedIn by mutableStateOf(repo.api.hasSession)
    var account by mutableStateOf<Account?>(null)
    var store by mutableStateOf(StoreInfo())
    /** Nhóm danh mục cần mở sẵn khi chuyển sang thẻ Sản phẩm (bấm từ trang chủ) */
    var catalogGroup by mutableStateOf<Long?>(null)

    /** Giỏ giữ hàng (chưa gửi) */
    val holdCart = mutableStateListOf<HoldItem>()
    val holdCount: Int get() = holdCart.sumOf { it.quantity }

    /** Thêm vào giỏ giữ hàng (cùng sản phẩm + cùng ưu đãi thì cộng dồn, không vượt [HoldItem.max]) */
    fun addToHold(item: HoldItem): Boolean {
        val i = holdCart.indexOfFirst { it.productId == item.productId && it.dealId == item.dealId }
        if (i >= 0) {
            val cur = holdCart[i]
            if (cur.quantity >= cur.max) return false
            holdCart[i] = cur.copy(quantity = cur.quantity + item.quantity.coerceAtMost(cur.max - cur.quantity))
        } else {
            if (item.max <= 0) return false
            holdCart.add(item.copy(quantity = item.quantity.coerceIn(1, item.max)))
        }
        return true
    }

    suspend fun refreshAccount(): Account {
        val a = repo.account()
        account = a
        return a
    }

    suspend fun logout() {
        repo.api.signOut()
        account = null
        holdCart.clear()
        loggedIn = false
    }
}

class CustomerApp : Application() {
    lateinit var state: AppState
        private set

    override fun onCreate() {
        super.onCreate()
        state = AppState(Repo(Api(this)))
    }
}
