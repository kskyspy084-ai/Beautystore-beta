package com.beautystore.app.data

import androidx.room.withTransaction
import com.beautystore.app.util.DateUtils
import com.beautystore.app.util.date
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.time.LocalDate
import java.time.ZoneId
import com.beautystore.app.i18n.tr

/**
 * Lớp nghiệp vụ trung tâm. Mọi thao tác thay đổi nhiều bảng đều chạy trong transaction
 * để đảm bảo tồn kho, IMEI, điểm tích lũy luôn nhất quán.
 */
class StoreRepository(private val db: AppDatabase) {
    /** Chế độ máy chủ: các thao tác ghi được chuyển lên máy chủ (null = chỉ trong máy) */
    var remote: RemoteGateway? = null

    /** Cấu hình tích điểm hiện tại (AppContainer gắn vào cài đặt) */
    var loyaltyConfig: () -> LoyaltyConfig = { LoyaltyConfig() }
    val loyaltyDao = db.loyaltyDao()
    val dealDao = db.dealDao()
    val reservationDao = db.reservationDao()

    private fun cloudOnlyOnWeb(): Nothing = error(tr("Ở chế độ máy chủ, hãy quản lý tài khoản trên bản web (Nhân viên)"))
    val userDao = db.userDao()
    val categoryDao = db.categoryDao()
    val productDao = db.productDao()
    val batchDao = db.batchDao()
    val supplierDao = db.supplierDao()
    val customerDao = db.customerDao()
    val purchaseDao = db.purchaseDao()
    val orderDao = db.orderDao()

    companion object {
        /** 1 điểm = 1.000đ khi đổi điểm */
        const val POINT_VALUE = 1_000L

        /** Mỗi 100.000đ thanh toán được cộng 1 điểm */
        const val POINT_EARN_STEP = 100_000L

        fun hash(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
                .joinToString("") { "%02x".format(it) }
    }

    // ===================== TÀI KHOẢN =====================

    suspend fun login(username: String, password: String): User? {
        val u = userDao.findByUsername(username) ?: return null
        return if (u.active && u.passwordHash == hash(password)) u else null
    }

    suspend fun changePassword(user: User, oldPassword: String, newPassword: String) {
        remote?.let {
            require(newPassword.length >= 6) { tr("Mật khẩu mới cần tối thiểu 6 ký tự") }
            it.changePassword(newPassword)
            return
        }
        val fresh = userDao.findByUsername(user.username) ?: error(tr("Không tìm thấy tài khoản"))
        check(fresh.passwordHash == hash(oldPassword)) { tr("Mật khẩu hiện tại không đúng") }
        require(newPassword.length >= 6) { tr("Mật khẩu mới cần tối thiểu 6 ký tự") }
        userDao.update(fresh.copy(passwordHash = hash(newPassword)))
    }

    suspend fun createUser(username: String, fullName: String, password: String, role: String) {
        if (remote != null) cloudOnlyOnWeb()
        require(username.length >= 3) { tr("Tên đăng nhập cần tối thiểu 3 ký tự") }
        require(fullName.isNotBlank()) { tr("Vui lòng nhập họ tên") }
        require(password.length >= 6) { tr("Mật khẩu cần tối thiểu 6 ký tự") }
        check(userDao.findByUsername(username) == null) { tr("Tên đăng nhập đã tồn tại") }
        userDao.insert(User(username = username, passwordHash = hash(password), fullName = fullName, role = role))
    }

    suspend fun resetPassword(user: User, newPassword: String) {
        if (remote != null) cloudOnlyOnWeb()
        require(newPassword.length >= 6) { tr("Mật khẩu cần tối thiểu 6 ký tự") }
        userDao.update(user.copy(passwordHash = hash(newPassword)))
    }

    // ===================== MÃ CHỨNG TỪ =====================

    /** Sinh mã dạng HD241007-001 (hóa đơn), PN241007-001 (phiếu nhập) */
    suspend fun nextCode(prefix: String, time: Long = System.currentTimeMillis()): String {
        val from = DateUtils.startOfDay(time)
        val to = DateUtils.endOfDay(time)
        val count = when (prefix) {
            "HD" -> orderDao.countBetween(from, to)
            else -> purchaseDao.countBetween(from, to)
        }
        val d = SimpleDateFormat("yyMMdd", Locale.US).format(Date(time))
        var seq = count + 1
        var code = "%s%s-%03d".format(prefix, d, seq)
        // Mã có thể đã bị dùng bởi hóa đơn nhập từ Excel -> tăng tiếp cho tới khi không trùng
        if (prefix == "HD") {
            while (orderDao.countByCode(code) > 0) {
                seq++
                code = "%s%s-%03d".format(prefix, d, seq)
            }
        }
        return code
    }

    // ===================== SẢN PHẨM =====================

    suspend fun saveProduct(p: Product): Long {
        require(p.name.isNotBlank()) { tr("Vui lòng nhập tên sản phẩm") }
        require(p.sku.isNotBlank()) { tr("Vui lòng nhập mã SKU") }
        require(p.salePrice > 0) { tr("Giá bán phải lớn hơn 0") }
        check(productDao.countSku(p.sku, p.id) == 0) { tr("Mã SKU đã tồn tại") }
        if (p.barcode.isNotBlank()) {
            check(productDao.countBarcode(p.barcode, p.id) == 0) { tr("Mã vạch đã được gán cho sản phẩm khác") }
        }
        remote?.let { r ->
            val id = r.saveProduct(p)
            // Tồn kho ban đầu của sản phẩm mới không có HSD -> điều chỉnh tồn trên máy chủ (tạo lô tồn đầu kỳ)
            if (p.id == 0L && !p.trackExpiry && p.stock > 0) r.adjustStock(id, p.stock)
            return id
        }
        return db.withTransaction {
            if (p.id == 0L) {
                val id = productDao.insert(p)
                // Tồn kho ban đầu (sản phẩm không có HSD) -> lô "tồn đầu kỳ"
                if (!p.trackExpiry && p.stock > 0) {
                    batchDao.insert(
                        Batch(productId = id, quantity = p.stock, initialQuantity = p.stock, costPrice = p.costPrice)
                    )
                }
                id
            } else {
                // Tồn kho chỉ thay đổi qua nhập / bán / kiểm kê
                val fresh = productDao.get(p.id)
                productDao.update(p.copy(stock = fresh?.stock ?: p.stock))
                p.id
            }
        }
    }

    suspend fun updateProductImage(productId: Long, path: String) {
        val p = productDao.get(productId) ?: return
        productDao.update(p.copy(imagePath = path))
    }

    /**
     * Kiểm kê sản phẩm không có HSD: đặt lại tồn thực tế.
     * Thiếu hàng: trừ dần từ lô nhập sớm nhất. Thừa hàng: tạo lô điều chỉnh theo giá vốn hiện tại.
     */
    suspend fun adjustStock(productId: Long, actual: Int) {
        require(actual >= 0) { tr("Số lượng không hợp lệ") }
        remote?.let { it.adjustStock(productId, actual); return }
        db.withTransaction {
            val p = productDao.get(productId) ?: error(tr("Sản phẩm không tồn tại"))
            require(!p.trackExpiry) { tr("Sản phẩm quản lý theo lô, hãy điều chỉnh từng lô") }
            val batches = batchDao.inStock(productId)
            val current = batches.sumOf { it.quantity }
            val delta = actual - current
            if (delta > 0) {
                batchDao.insert(
                    Batch(productId = p.id, lotNumber = "KK", quantity = delta, initialQuantity = delta, costPrice = p.costPrice)
                )
            } else if (delta < 0) {
                var toRemove = -delta
                for (b in batches) {
                    if (toRemove <= 0) break
                    val take = minOf(toRemove, b.quantity)
                    batchDao.update(b.copy(quantity = b.quantity - take))
                    toRemove -= take
                }
            }
            productDao.update(p.copy(stock = actual))
        }
    }

    /** Điều chỉnh số lượng còn lại của một lô (kiểm kê, xuất hủy hàng hết hạn / hư hỏng, trả NCC) */
    suspend fun adjustBatch(batchId: Long, actual: Int) {
        require(actual >= 0) { tr("Số lượng không hợp lệ") }
        remote?.let { it.adjustBatch(batchId, actual); return }
        db.withTransaction {
            val b = batchDao.get(batchId) ?: error(tr("Không tìm thấy lô hàng"))
            val delta = actual - b.quantity
            // Kiểm kê thừa so với số đã nhập: nâng số đã nhập để dữ liệu lô luôn hợp lệ
            batchDao.update(b.copy(quantity = actual, initialQuantity = maxOf(b.initialQuantity, actual)))
            productDao.adjustStock(b.productId, delta)
        }
    }

    /**
     * Bảo đảm mọi sản phẩm không có HSD đều có lô tương ứng với tồn kho
     * (dữ liệu từ phiên bản cũ hoặc bản sao lưu cũ): phần chênh lệch thành lô "tồn đầu kỳ".
     */
    suspend fun reconcileOpeningBatches() {
        if (remote != null) return   // máy chủ là nơi giữ tồn kho gốc
        val gaps = productDao.findStockGaps()
        if (gaps.isEmpty()) return   // trường hợp thường gặp: không phải làm gì
        db.withTransaction {
            for (g in gaps) {
                batchDao.insert(
                    Batch(productId = g.productId, quantity = g.diff, initialQuantity = g.diff, costPrice = g.costPrice, createdAt = g.createdAt)
                )
            }
        }
    }

    // ===================== SỔ DOANH THU THUẾ (S2a-HKD) =====================

    /**
     * Mỗi ngày trong kỳ một dòng: tổng tiền các hóa đơn hoàn thành trong ngày,
     * chỉ tính các hình thức thanh toán [methods]. Ngày không bán được có số tiền 0.
     * @param untilToday true: chỉ liệt kê đến hôm nay (khi kỳ chưa kết thúc)
     */
    suspend fun taxBookDays(period: TaxPeriod, methods: Collection<String>, untilToday: Boolean): List<TaxBookDay> {
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now()
        val endDate = if (untilToday && now.isBefore(period.end)) now else period.end
        if (endDate.isBefore(period.start)) return emptyList()
        val from = period.start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = endDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        val byDay = if (methods.isEmpty()) emptyMap()
        else orderDao.dailyRevenueByMethods(from, to, methods.toList()).associate { it.day to it.revenue }
        val out = ArrayList<TaxBookDay>()
        var d = period.start
        while (!d.isAfter(endDate)) {
            out += TaxBookDay(d, byDay[d.toString()] ?: 0L)
            d = d.plusDays(1)
        }
        return out
    }

    /** Doanh thu (cùng cách lọc của sổ) từ 01/01 của năm kỳ đến hết ngày trước kỳ - để xét ngưỡng TNCN cả năm */
    suspend fun taxRevenueBeforePeriod(period: TaxPeriod, methods: Collection<String>): Long {
        val yearStart = LocalDate.of(period.year, 1, 1)
        if (!period.start.isAfter(yearStart) || methods.isEmpty()) return 0L
        val zone = ZoneId.systemDefault()
        val from = yearStart.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = period.start.atStartOfDay(zone).toInstant().toEpochMilli() - 1
        return orderDao.dailyRevenueByMethods(from, to, methods.toList()).sumOf { it.revenue }
    }

    // ===================== QUÉT MÃ =====================

    /** Tra cứu mã quét được (camera hoặc máy quét cầm tay): mã vạch trước, sau đó SKU */
    suspend fun findByCode(raw: String): ScanResult {
        val code = raw.trim()
        if (code.isEmpty()) return ScanResult.NotFound(code)
        productDao.findByBarcode(code)?.let { return ScanResult.Found(it) }
        productDao.findBySku(code)?.let { return ScanResult.Found(it) }
        return ScanResult.NotFound(code)
    }

    // ===================== KHÁCH HÀNG =====================

    suspend fun saveCustomer(c: Customer): Long {
        require(c.name.isNotBlank()) { tr("Vui lòng nhập tên khách hàng") }
        require(c.phone.length in 9..11) { tr("Số điện thoại không hợp lệ") }
        val existing = customerDao.findByPhone(c.phone)
        check(existing == null || existing.id == c.id) { tr("SĐT đã thuộc về khách %s", existing?.name) }
        remote?.let { return it.saveCustomer(c) }
        return if (c.id == 0L) {
            customerDao.insert(c)
        } else {
            val fresh = customerDao.get(c.id)
            customerDao.update(c.copy(points = fresh?.points ?: c.points))
            c.id
        }
    }

    // ===================== BÁN HÀNG =====================

    /**
     * Chia phần giảm trừ của đơn (giảm giá + đổi điểm) cho từng dòng theo tỷ lệ tiền hàng.
     * Phần lẻ do làm tròn dồn vào dòng có giá trị lớn nhất để tổng khớp tuyệt đối.
     */
    private fun allocateReduction(items: List<OrderItem>, subtotal: Long, reduction: Long): List<OrderItem> {
        if (reduction <= 0L || subtotal <= 0L || items.isEmpty()) return items
        var used = 0L
        val result = items.map { oi ->
            val share = oi.lineAmount * reduction / subtotal
            used += share
            oi.copy(discountShare = share)
        }.toMutableList()
        val largest = result.indices.maxByOrNull { result[it].lineAmount } ?: 0
        result[largest] = result[largest].copy(discountShare = result[largest].discountShare + (reduction - used))
        return result
    }

    /**
     * Thanh toán đơn hàng tại quầy:
     * - Xuất kho theo lô: có HSD -> lô hết hạn sớm nhất trước (FEFO), không bán lô đã hết hạn;
     *   không có HSD -> lô nhập trước xuất trước (FIFO)
     * - Mỗi lô xuất thành một dòng hóa đơn với giá vốn + nhà cung cấp của lô đó
     * - Giảm giá / đổi điểm được phân bổ vào từng dòng để tính lãi chính xác từng sản phẩm
     */
    suspend fun checkout(
        lines: List<CartLine>,
        customer: Customer?,
        discount: Long,
        pointsUsed: Int,
        paymentMethod: String,
        amountPaid: Long,
        note: String,
        user: User,
        createdAt: Long = System.currentTimeMillis()
    ): Long = createOrder(
        // Bán đúng giá trong giỏ; dòng giá ưu đãi kèm mã ưu đãi để kiểm tra / trừ số suất
        // dòng đã chọn lô xử lý trước để dòng tự động không lấy mất lô khách đang cầm
        lines = LotPlanner.processingOrder(lines).map { i ->
            val l = lines[i]
            OrderLineInput(l.product, l.quantity, l.product.salePrice, l.dealId, l.batchId)
        },
        customer = customer, discount = discount, pointsUsed = pointsUsed, paymentMethod = paymentMethod,
        amountPaid = amountPaid, note = note, user = user, createdAt = createdAt,
        code = null, deductStock = true, awardPoints = true
    )

    /**
     * Ghi một hóa đơn nhập từ Excel (dùng chung lõi với thanh toán tại quầy).
     * @param deductStock true: trừ kho theo lô + cộng điểm như bán thật; false: chỉ lưu lịch sử
     */
    suspend fun importOrder(
        code: String,
        createdAt: Long,
        lines: List<OrderLineInput>,
        customer: Customer?,
        discount: Long,
        paymentMethod: String,
        note: String,
        user: User,
        deductStock: Boolean
    ): Long = createOrder(
        lines = lines, customer = customer, discount = discount, pointsUsed = 0, paymentMethod = paymentMethod,
        amountPaid = 0, note = note, user = user, createdAt = createdAt,
        code = code, deductStock = deductStock, awardPoints = deductStock
    )

    /** Lõi tạo hóa đơn - dùng cho cả bán tại quầy, bán thử tự động và nhập Excel */
    private suspend fun createOrder(
        lines: List<OrderLineInput>,
        customer: Customer?,
        discount: Long,
        pointsUsed: Int,
        paymentMethod: String,
        amountPaid: Long,
        note: String,
        user: User,
        createdAt: Long,
        code: String?,
        deductStock: Boolean,
        awardPoints: Boolean
    ): Long {
        remote?.let { r ->
            require(lines.isNotEmpty()) { tr("Giỏ hàng đang trống") }
            // Bán tại quầy: máy chủ lấy giờ máy chủ; nhập Excel (có mã sẵn): giữ ngày trên file
            return r.checkout(
                lines, customer?.id, discount, pointsUsed, paymentMethod, amountPaid, note,
                code, if (code != null) createdAt else null, deductStock, awardPoints
            )
        }
        return createOrderLocal(lines, customer, discount, pointsUsed, paymentMethod, amountPaid, note, user, createdAt, code, deductStock, awardPoints)
    }

    private suspend fun createOrderLocal(
        lines: List<OrderLineInput>,
        customer: Customer?,
        discount: Long,
        pointsUsed: Int,
        paymentMethod: String,
        amountPaid: Long,
        note: String,
        user: User,
        createdAt: Long,
        code: String?,
        deductStock: Boolean,
        awardPoints: Boolean
    ): Long = db.withTransaction {
        require(lines.isNotEmpty()) { tr("Giỏ hàng đang trống") }
        require(discount >= 0) { tr("Giảm giá không hợp lệ") }
        if (code != null) check(orderDao.countByCode(code) == 0) { tr("Mã hóa đơn %s đã tồn tại", code) }
        val today = DateUtils.startOfDay(createdAt)

        val orderItems = mutableListOf<OrderItem>()
        var subtotal = 0L
        var totalCost = 0L

        val dealSold = HashMap<Long, Int>()
        val taken = HashMap<Long, Int>()   // số đã lấy từ mỗi lô trong đơn này (nhiều dòng cùng sản phẩm)
        for (line in lines) {
            val p = productDao.get(line.product.id) ?: error(tr("Sản phẩm không tồn tại"))
            require(line.quantity > 0) { tr("Số lượng không hợp lệ") }
            val price = line.unitPrice ?: p.salePrice
            require(price >= 0) { tr("Đơn giá không hợp lệ") }
            // Dòng giá ưu đãi: ưu đãi phải còn chạy và còn đủ suất
            line.dealId?.let { did ->
                val d = dealDao.get(did) ?: error(tr("Ưu đãi của %s không còn tồn tại", p.name))
                check(d.runningAt(createdAt)) { tr("Ưu đãi của %s đã kết thúc, hãy bán theo giá thường", p.name) }
                val rem = d.remaining
                check(rem == null || rem >= line.quantity) { tr("Ưu đãi của %s chỉ còn %s suất", p.name, rem ?: 0) }
                if (deductStock) dealSold[did] = (dealSold[did] ?: 0) + line.quantity
            }
            if (!deductStock) {
                // Chỉ lưu lịch sử: không đụng tới kho, giá vốn lấy theo giá vốn hiện tại của sản phẩm
                orderItems += OrderItem(
                    orderId = 0, productId = p.id, productName = p.displayName, quantity = line.quantity,
                    unitPrice = price, unitCost = p.costPrice
                )
                subtotal += price * line.quantity
                totalCost += p.costPrice * line.quantity
                continue
            }
            // Tồn lô trừ phần các dòng trước trong đơn đã lấy
            val sellable = batchDao.sellable(p.id, today)
                .map { it.copy(quantity = it.quantity - (taken[it.id] ?: 0)) }
                .filter { it.quantity > 0 }
            val chosenId = line.batchId
            val batches = if (chosenId != null) {
                // Lô do nhân viên chọn (theo HSD trên hộp khách mua)
                val chosen = sellable.firstOrNull { it.id == chosenId }
                    ?: error(tr("Lô đã chọn của %s không còn bán được (hết hàng hoặc hết hạn)", p.name))
                check(chosen.quantity >= line.quantity) {
                    tr("Lô HSD %s của %s chỉ còn %s sản phẩm", chosen.expiryDate?.date() ?: "-", p.name, chosen.quantity)
                }
                listOf(chosen)
            } else sellable
            val available = batches.sumOf { it.quantity }
            check(available >= line.quantity) {
                if (p.trackExpiry) tr("%s chỉ còn %s sản phẩm còn hạn", p.name, available)
                else tr("%s chỉ còn %s sản phẩm", p.name, available)
            }
            var remaining = line.quantity
            for (b in batches) {
                if (remaining <= 0) break
                val take = minOf(remaining, b.quantity)
                orderItems += OrderItem(
                    orderId = 0, productId = p.id, productName = p.displayName, quantity = take,
                    unitPrice = price, unitCost = b.costPrice,
                    batchId = b.id, lotNumber = b.lotNumber, expiryDate = b.expiryDate,
                    supplierId = b.supplierId, supplierName = b.supplierName
                )
                subtotal += price * take
                totalCost += b.costPrice * take
                taken[b.id] = (taken[b.id] ?: 0) + take
                remaining -= take
            }
        }

        // ----- Điểm: dùng theo giá trị cấu hình, tích theo hạng + khuyến mại -----
        val cfg = loyaltyConfig()
        val usePoints = if (customer == null || !awardPoints || !cfg.enabled) 0 else pointsUsed
        val pointsBefore = customer?.let { customerDao.get(it.id)?.points } ?: 0
        val pointDiscount = usePoints * cfg.pointValue
        if (customer != null && usePoints > 0) {
            check(pointsBefore >= usePoints) { tr("Khách hàng không đủ điểm") }
            check(usePoints >= cfg.minRedeemPoints) { tr("Cần dùng tối thiểu %s điểm", cfg.minRedeemPoints) }
            val maxPointMoney = (subtotal - discount).coerceAtLeast(0L) * cfg.maxRedeemPercent / 100
            check(pointDiscount <= maxPointMoney) { tr("Chỉ được dùng điểm cho tối đa %s%% giá trị đơn", cfg.maxRedeemPercent) }
        }
        val total = (subtotal - discount - pointDiscount).coerceAtLeast(0L)
        val earn = if (customer != null && awardPoints) estimateEarn(customer.id, total, createdAt) else null
        val earned = earn?.points ?: 0
        val finalItems = allocateReduction(orderItems, subtotal, subtotal - total)

        val order = SaleOrder(
            code = code ?: nextCode("HD", createdAt),
            customerId = customer?.id,
            customerName = customer?.name ?: "Khách lẻ",
            customerPhone = customer?.phone ?: "",
            userId = user.id,
            userName = user.fullName,
            subtotal = subtotal,
            discount = discount,
            pointsUsed = usePoints,
            pointsEarned = earned,
            pointDiscount = pointDiscount,
            total = total,
            totalCost = totalCost,
            paymentMethod = paymentMethod,
            amountPaid = if (amountPaid <= 0L) total else amountPaid,
            note = note,
            createdAt = createdAt,
            stockDeducted = deductStock
        )
        val orderId = orderDao.insertOrder(order)
        orderDao.insertItems(finalItems.map { it.copy(orderId = orderId) })

        // Cộng số suất ưu đãi đã bán; vừa hết suất -> đánh dấu để báo quản trị
        dealSold.forEach { (did, q) ->
            dealDao.get(did)?.let { d ->
                val sold = d.soldQty + q
                val limit = d.quantityLimit
                dealDao.update(d.copy(soldQty = sold, soldOutAt = if (limit != null && sold >= limit && d.soldOutAt == null) createdAt else d.soldOutAt))
            }
        }

        if (deductStock) {
            for (oi in finalItems) {
                productDao.adjustStock(oi.productId, -oi.quantity)
                oi.batchId?.let { batchDao.adjust(it, -oi.quantity) }
            }
        }
        if (customer != null && (earned != 0 || usePoints != 0)) {
            customerDao.addPoints(customer.id, earned - usePoints)
            // Nhật ký điểm (nội dung lưu tiếng Việt)
            var balance = pointsBefore
            if (usePoints > 0) {
                balance -= usePoints
                loyaltyDao.insertTx(
                    PointTransaction(
                        customerId = customer.id, customerName = customer.name, type = PointTxType.REDEEM_ORDER,
                        points = -usePoints, balanceAfter = balance, orderId = orderId,
                        note = "Hóa đơn ${order.code}: trừ ${money(pointDiscount)}", userName = user.fullName, createdAt = createdAt
                    )
                )
            }
            if (earned > 0 && earn != null) {
                balance += earned
                val details = buildList {
                    earn.tier?.let { if (it.multiplier != 1.0) add("hạng ${it.name} x${fmtMult(it.multiplier)}") }
                    if (earn.promoMultiplier > 1.0) add("khuyến mại x${fmtMult(earn.promoMultiplier)}")
                    if (earn.bonus > 0) add("thưởng +${earn.bonus}")
                }
                loyaltyDao.insertTx(
                    PointTransaction(
                        customerId = customer.id, customerName = customer.name, type = PointTxType.EARN,
                        points = earned, balanceAfter = balance, orderId = orderId,
                        note = "Hóa đơn ${order.code} (${money(total)})" + if (details.isEmpty()) "" else ": " + details.joinToString(", "),
                        userName = user.fullName, createdAt = createdAt
                    )
                )
            }
        }
        orderId
    }

    /** Hủy đơn: trả hàng về đúng lô đã xuất, hoàn/trừ điểm tích lũy */
    suspend fun cancelOrder(orderId: Long, reason: String) {
        remote?.let { it.cancelOrder(orderId, reason); return }
        db.withTransaction {
            val o = orderDao.get(orderId) ?: error(tr("Không tìm thấy đơn hàng"))
            check(o.status == OrderStatus.COMPLETED) { tr("Đơn hàng đã được hủy trước đó") }
            for (oi in orderDao.getItems(orderId)) {
                if (!o.stockDeducted) continue   // hóa đơn lịch sử nhập từ Excel: chưa từng trừ kho
                productDao.adjustStock(oi.productId, oi.quantity)
                val batchId = oi.batchId
                if (batchId != null && batchDao.get(batchId) != null) {
                    batchDao.adjust(batchId, oi.quantity)
                } else {
                    // Đơn rất cũ chưa ghi lô: trả về thành lô điều chỉnh
                    batchDao.insert(
                        Batch(productId = oi.productId, lotNumber = oi.lotNumber, expiryDate = oi.expiryDate,
                            quantity = oi.quantity, initialQuantity = oi.quantity, costPrice = oi.unitCost,
                            supplierId = oi.supplierId, supplierName = oi.supplierName)
                    )
                }
            }
            o.customerId?.let { cid ->
                val before = customerDao.get(cid)
                if (before != null && (o.pointsUsed != 0 || o.pointsEarned != 0)) {
                    customerDao.addPoints(cid, o.pointsUsed - o.pointsEarned)
                    val after = customerDao.get(cid)?.points ?: 0
                    loyaltyDao.insertTx(
                        PointTransaction(
                            customerId = cid, customerName = before.name, type = PointTxType.REVERSE,
                            points = after - before.points, balanceAfter = after, orderId = orderId,
                            note = "Hủy hóa đơn ${o.code}: hoàn ${o.pointsUsed} điểm đã dùng, trừ ${o.pointsEarned} điểm đã tích"
                        )
                    )
                }
            }
            orderDao.updateOrder(o.copy(status = OrderStatus.CANCELLED, note = tr("%s [Hủy: %s]", o.note, reason).trim()))
        }
    }

    // ===================== NHẬP KHO =====================

    /**
     * Nhập hàng: mỗi dòng nhập tạo một lô ghi rõ nhà cung cấp, mã phiếu, ngày nhập, giá nhập
     * (và số lô + HSD với sản phẩm có hạn sử dụng). Giá vốn bình quân của sản phẩm được cập nhật để tham khảo.
     */
    suspend fun receiveGoods(supplier: Supplier?, lines: List<ReceiptLine>, note: String, user: User): Long {
        remote?.let { r ->
            require(lines.isNotEmpty()) { tr("Phiếu nhập chưa có sản phẩm") }
            return r.receiveGoods(supplier?.id, lines, note)
        }
        return receiveGoodsLocal(supplier, lines, note, user)
    }

    private suspend fun receiveGoodsLocal(supplier: Supplier?, lines: List<ReceiptLine>, note: String, user: User): Long =
        db.withTransaction {
            require(lines.isNotEmpty()) { tr("Phiếu nhập chưa có sản phẩm") }
            val now = System.currentTimeMillis()
            val today = DateUtils.startOfDay(now)
            for (line in lines) {
                require(line.quantity > 0) { tr("Số lượng không hợp lệ") }
                if (line.product.trackExpiry) {
                    val exp = line.expiryDate ?: error(tr("Chưa nhập hạn sử dụng cho %s", line.product.name))
                    check(exp >= today) { tr("Lô %s của %s đã hết hạn, không thể nhập kho", line.lotNumber, line.product.name) }
                }
            }
            val code = nextCode("PN", now)
            val supplierName = supplier?.name ?: "Không xác định"
            val total = lines.sumOf { it.unitCost * it.quantity }
            val receiptId = purchaseDao.insertReceipt(
                PurchaseReceipt(
                    code = code,
                    supplierId = supplier?.id,
                    supplierName = supplierName,
                    userId = user.id,
                    userName = user.fullName,
                    total = total,
                    note = note,
                    createdAt = now
                )
            )
            purchaseDao.insertItems(lines.map {
                PurchaseItem(
                    receiptId = receiptId, productId = it.product.id, productName = it.product.displayName,
                    quantity = it.quantity, unitCost = it.unitCost, lotNumber = it.lotNumber,
                    expiryDate = it.expiryDate, manufactureDate = it.manufactureDate
                )
            })
            for (line in lines) {
                val p = productDao.get(line.product.id) ?: continue
                val oldStock = p.stock.coerceAtLeast(0)
                val newStock = oldStock + line.quantity
                val newCost = if (newStock > 0) {
                    (oldStock * p.costPrice + line.quantity * line.unitCost) / newStock
                } else line.unitCost
                productDao.update(p.copy(stock = newStock, costPrice = newCost))
                batchDao.insert(
                    Batch(
                        productId = p.id,
                        lotNumber = line.lotNumber,
                        expiryDate = if (p.trackExpiry) line.expiryDate else null,
                        manufactureDate = line.manufactureDate,
                        quantity = line.quantity,
                        initialQuantity = line.quantity,
                        costPrice = line.unitCost,
                        receiptId = receiptId,
                        receiptCode = code,
                        supplierId = supplier?.id,
                        supplierName = supplierName,
                        createdAt = now
                    )
                )
            }
            receiptId
        }

    // ===================== DỮ LIỆU MẪU =====================

    /** Một lần nhập mẫu: (số ngày đến HSD, số lượng, chỉ số NCC, hệ số giá nhập so với giá gốc) */
    private data class SeedLot(val daysToExpiry: Int, val qty: Int, val supplier: Int, val costFactor: Double)

    private data class SeedProduct(
        val sku: String, val name: String, val brand: String, val category: String, val variant: String,
        val unit: String, val origin: String, val cost: Long, val price: Long,
        val lots: List<SeedLot>, val trackExpiry: Boolean = true, val barcode: String = ""
    )

    // ===================== TÍCH ĐIỂM, HẠNG, QUÀ TẶNG, KHUYẾN MẠI =====================

    private fun money(v: Long) = "%,d".format(v).replace(',', '.') + "đ"
    private fun fmtMult(m: Double) = java.math.BigDecimal.valueOf(m).stripTrailingZeros().toPlainString()

    /** Tạo 4 hạng mặc định nếu chưa có hạng nào */
    suspend fun ensureLoyaltyDefaults() {
        if (remote != null) return   // chế độ máy chủ: hạng lấy từ máy chủ
        if (loyaltyDao.countTiers() == 0) loyaltyDao.insertTiers(LoyaltyTier.defaults())
    }

    /** Mốc bắt đầu tính chi tiêu xét hạng (0 = toàn thời gian) */
    fun tierSince(at: Long = System.currentTimeMillis()): Long {
        val months = loyaltyConfig().tierMonths
        if (months <= 0) return 0L
        return java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
            .minusMonths(months.toLong()).toInstant().toEpochMilli()
    }

    /** Hạng hiện tại của khách (tính theo chi tiêu trước thời điểm [at]) */
    suspend fun customerStanding(customerId: Long, at: Long = System.currentTimeMillis()): CustomerStanding =
        LoyaltyRules.standing(loyaltyDao.customerSpend(customerId, tierSince(at), at), loyaltyDao.getTiers())

    /** Số điểm khách sẽ được cộng cho hóa đơn [total] tại thời điểm [at] */
    suspend fun estimateEarn(customerId: Long, total: Long, at: Long = System.currentTimeMillis()): EarnResult {
        val cfg = loyaltyConfig()
        if (!cfg.enabled) return EarnResult(0, null, 1.0, 0, emptyList())
        return LoyaltyRules.earn(total, cfg, customerStanding(customerId, at), loyaltyDao.runningAt(at))
    }


    /** Đổi quà: kiểm tra đủ điểm, còn quà; trừ điểm, trừ tồn quà, ghi phiếu + nhật ký trong một transaction */
    suspend fun redeemGift(customerId: Long, giftId: Long, quantity: Int, note: String, user: User): Long {
        require(quantity > 0) { tr("Số lượng không hợp lệ") }
        remote?.let { return it.redeemGift(customerId, giftId, quantity, note.trim()) }
        return db.withTransaction {
            check(loyaltyConfig().enabled) { tr("Chức năng tích điểm đang tắt") }
            val g = loyaltyDao.getGift(giftId) ?: error(tr("Không tìm thấy quà tặng"))
            check(g.active) { tr("Quà tặng này đã ngừng đổi") }
            check(g.unlimited || g.stock >= quantity) { tr("%s chỉ còn %s", g.name, g.stock) }
            val cu = customerDao.get(customerId) ?: error(tr("Không tìm thấy khách hàng"))
            val cost = g.pointsCost * quantity
            check(cu.points >= cost) { tr("Khách có %s điểm, cần %s điểm", cu.points, cost) }
            val rid = loyaltyDao.insertRedemption(
                GiftRedemption(
                    giftId = g.id, giftName = g.name, customerId = cu.id, customerName = cu.name, customerPhone = cu.phone,
                    quantity = quantity, points = cost, userName = user.fullName, note = note.trim()
                )
            )
            if (!g.unlimited) loyaltyDao.updateGift(g.copy(stock = g.stock - quantity))
            customerDao.addPoints(cu.id, -cost)
            loyaltyDao.insertTx(
                PointTransaction(
                    customerId = cu.id, customerName = cu.name, type = PointTxType.REDEEM_GIFT, points = -cost,
                    balanceAfter = cu.points - cost, redemptionId = rid, note = "Đổi $quantity × ${g.name}", userName = user.fullName
                )
            )
            rid
        }
    }

    /** Hủy phiếu đổi quà: hoàn điểm, hoàn tồn quà */
    suspend fun cancelRedemption(redemptionId: Long, user: User) {
        remote?.let { it.cancelRedemption(redemptionId); return }
        db.withTransaction {
            val r = loyaltyDao.getRedemption(redemptionId) ?: error(tr("Không tìm thấy phiếu đổi quà"))
            check(r.status == RedemptionStatus.DONE) { tr("Phiếu đổi quà đã được hủy trước đó") }
            loyaltyDao.updateRedemption(r.copy(status = RedemptionStatus.CANCELLED))
            loyaltyDao.getGift(r.giftId)?.let { g -> if (!g.unlimited) loyaltyDao.updateGift(g.copy(stock = g.stock + r.quantity)) }
            val name = customerDao.get(r.customerId)?.name ?: r.customerName
            customerDao.addPoints(r.customerId, r.points)
            val after = customerDao.get(r.customerId)?.points ?: 0
            loyaltyDao.insertTx(
                PointTransaction(
                    customerId = r.customerId, customerName = name, type = PointTxType.GIFT_REFUND, points = r.points,
                    balanceAfter = after, redemptionId = r.id, note = "Hủy đổi ${r.quantity} × ${r.giftName}", userName = user.fullName
                )
            )
        }
    }

    /** Điều chỉnh điểm thủ công (quản trị), bắt buộc ghi lý do */
    suspend fun adjustPoints(customerId: Long, delta: Int, reason: String, user: User) {
        require(delta != 0) { tr("Số điểm điều chỉnh phải khác 0") }
        require(reason.isNotBlank()) { tr("Vui lòng nhập lý do điều chỉnh") }
        remote?.let { it.adjustPoints(customerId, delta, reason.trim()); return }
        db.withTransaction {
            val before = customerDao.get(customerId) ?: error(tr("Không tìm thấy khách hàng"))
            check(before.points + delta >= 0) { tr("Khách chỉ có %s điểm", before.points) }
            customerDao.addPoints(customerId, delta)
            loyaltyDao.insertTx(
                PointTransaction(
                    customerId = customerId, customerName = before.name, type = PointTxType.ADJUST, points = delta,
                    balanceAfter = before.points + delta, note = reason.trim(), userName = user.fullName
                )
            )
        }
    }

    suspend fun saveTier(t: LoyaltyTier) {
        require(t.name.isNotBlank()) { tr("Vui lòng nhập tên hạng") }
        require(t.minSpend >= 0) { tr("Mức chi tiêu không hợp lệ") }
        require(t.multiplier in 0.1..10.0) { tr("Hệ số nhân điểm phải từ 0,1 đến 10") }
        remote?.let { it.saveTier(t.copy(name = t.name.trim())); return }
        if (t.id == 0L) loyaltyDao.insertTier(t.copy(name = t.name.trim())) else loyaltyDao.updateTier(t.copy(name = t.name.trim()))
    }

    suspend fun deleteTier(t: LoyaltyTier) {
        check(loyaltyDao.countTiers() > 1) { tr("Cần giữ ít nhất một hạng") }
        remote?.let { it.deleteTier(t.id); return }
        loyaltyDao.deleteTier(t)
    }

    suspend fun saveGift(g: Gift) {
        require(g.name.isNotBlank()) { tr("Vui lòng nhập tên quà") }
        require(g.pointsCost > 0) { tr("Số điểm đổi phải lớn hơn 0") }
        require(g.stock >= 0) { tr("Số lượng không hợp lệ") }
        remote?.let { it.saveGift(g.copy(name = g.name.trim())); return }
        if (g.id == 0L) loyaltyDao.insertGift(g.copy(name = g.name.trim())) else loyaltyDao.updateGift(g.copy(name = g.name.trim()))
    }

    suspend fun savePromotion(p: Promotion) {
        require(p.name.isNotBlank()) { tr("Vui lòng nhập tên khuyến mại") }
        require(p.multiplier in 1.0..10.0) { tr("Hệ số nhân điểm phải từ 1 đến 10") }
        require(p.bonusPoints >= 0) { tr("Điểm thưởng không hợp lệ") }
        require(p.multiplier > 1.0 || p.bonusPoints > 0) { tr("Khuyến mại cần nhân điểm hoặc thưởng điểm") }
        require(p.endAt >= p.startAt) { tr("Ngày kết thúc phải sau ngày bắt đầu") }
        remote?.let { it.savePromotion(p.copy(name = p.name.trim())); return }
        if (p.id == 0L) loyaltyDao.insertPromotion(p.copy(name = p.name.trim())) else loyaltyDao.updatePromotion(p.copy(name = p.name.trim()))
    }

    suspend fun deletePromotion(p: Promotion) {
        remote?.let { it.deletePromotion(p.id); return }
        loyaltyDao.deletePromotion(p)
    }

    // ===================== HÀNG KHUYẾN MẠI / GIẢM GIÁ / THANH LÝ =====================

    suspend fun saveDeal(d: ProductDeal): Long {
        val p = productDao.get(d.productId) ?: error(tr("Sản phẩm không tồn tại"))
        require(d.dealPrice > 0) { tr("Giá ưu đãi phải lớn hơn 0") }
        require(d.dealPrice < p.salePrice) { tr("Giá ưu đãi phải thấp hơn giá bán (%s)", "%,d".format(p.salePrice).replace(',', '.') + "đ") }
        require(d.endAt >= d.startAt) { tr("Ngày kết thúc phải sau ngày bắt đầu") }
        require(d.quantityLimit == null || d.quantityLimit > 0) { tr("Số suất phải lớn hơn 0 (để trống nếu không giới hạn)") }
        val clean = d.copy(title = d.title.trim(), note = d.note.trim())
        remote?.let { return it.saveDeal(clean) }
        if (clean.id == 0L) return dealDao.insert(clean.copy(soldQty = 0, reservedQty = 0, soldOutAt = null))
        // Giữ nguyên số đã bán / đang giữ; thêm suất (hoặc bỏ giới hạn) -> hết trạng thái "hết suất"
        val cur = dealDao.get(clean.id) ?: return dealDao.insert(clean)
        val limit = clean.quantityLimit
        dealDao.update(
            clean.copy(
                soldQty = cur.soldQty, reservedQty = cur.reservedQty,
                soldOutAt = if (limit == null || limit > cur.soldQty) null else cur.soldOutAt
            )
        )
        return clean.id
    }

    /** Hết suất: tiếp tục với thêm [moreQty] suất */
    suspend fun extendDeal(d: ProductDeal, moreQty: Int) {
        require(moreQty > 0) { tr("Số suất thêm phải lớn hơn 0") }
        val base = maxOf(d.quantityLimit ?: 0, d.soldQty + d.reservedQty)
        saveDeal(d.copy(quantityLimit = base + moreQty))
    }

    /** Hết suất: dừng chương trình */
    suspend fun stopDeal(d: ProductDeal) {
        saveDeal(d.copy(active = false))
    }

    // ===================== ĐƠN GIỮ HÀNG (APP KHÁCH) =====================

    private fun requireCloud(): RemoteGateway = remote ?: error(tr("Đơn giữ hàng cần chế độ máy chủ"))

    suspend fun acceptReservation(id: Long) = requireCloud().acceptReservation(id)

    /** Xác nhận thanh toán -> tạo hóa đơn (trừ kho, tích điểm). Trả về id hóa đơn */
    suspend fun completeReservation(id: Long, paymentMethod: String): Long = requireCloud().completeReservation(id, paymentMethod)

    suspend fun cancelReservation(id: Long, reason: String) = requireCloud().cancelReservation(id, reason)

    suspend fun expireReservations() {
        remote?.expireReservations()
    }

    suspend fun deleteDeal(d: ProductDeal) {
        remote?.let { it.deleteDeal(d.id); return }
        dealDao.delete(d)
    }

    // ===================== DANH MỤC, NHÀ CUNG CẤP =====================

    suspend fun saveSupplier(s: Supplier): Long {
        require(s.name.isNotBlank()) { tr("Vui lòng nhập tên nhà cung cấp") }
        remote?.let { return it.saveSupplier(s) }
        return if (s.id == 0L) supplierDao.insert(s) else { supplierDao.update(s); s.id }
    }

    suspend fun deleteSupplier(s: Supplier) {
        remote?.let { it.deleteSupplier(s.id); return }
        supplierDao.delete(s)
    }

    suspend fun saveCategory(c: Category): Long {
        require(c.name.isNotBlank()) { tr("Vui lòng nhập tên danh mục") }
        remote?.let { return it.saveCategory(c) }
        return if (c.id == 0L) categoryDao.insert(c) else { categoryDao.update(c); c.id }
    }

    suspend fun deleteCategory(c: Category) {
        remote?.let { it.deleteCategory(c.id); return }
        productDao.clearCategory(c.id)
        categoryDao.detachChildren(c.id)
        categoryDao.delete(c)
    }

    suspend fun seedIfEmpty() {
        if (remote != null) return   // dữ liệu lấy từ máy chủ
        if (userDao.count() > 0) return
        db.withTransaction {
            val adminId = userDao.insert(User(username = "admin", passwordHash = hash("admin123"), fullName = "Quản trị viên", role = Role.ADMIN))
            userDao.insert(User(username = "nhanvien", passwordHash = hash("123456"), fullName = "Trần Thu Hương", role = Role.STAFF))

            val catIds = listOf(
                "Chăm sóc da", "Chống nắng", "Trang điểm", "Chăm sóc tóc",
                "Chăm sóc cơ thể", "Nước hoa", "Dụng cụ trang điểm"
            ).associateWith { categoryDao.insert(Category(name = it)) }

            val suppliers = listOf(
                Supplier(name = "Công ty CP Mỹ phẩm Thiên Nhiên", phone = "02838123456", address = "TP. Hồ Chí Minh", note = "Nhà phân phối chính hãng dược mỹ phẩm Pháp"),
                Supplier(name = "Nhà phân phối Hàn Mỹ", phone = "02437654321", address = "Hà Nội", note = "Mỹ phẩm Hàn Quốc, Nhật Bản, Mỹ"),
                Supplier(name = "Kho sỉ Beauty Đồng Xuân", phone = "0912345678", address = "Hoàn Kiếm, Hà Nội", note = "Hàng sỉ giá tốt, dụng cụ trang điểm")
            ).map { it.copy(id = supplierDao.insert(it)) }

            // Mỗi sản phẩm nhập từ 1-2 nhà cung cấp với giá khác nhau
            val seeds = listOf(
                SeedProduct("LRP-EFFA-40", "Kem dưỡng La Roche-Posay Effaclar Duo+", "La Roche-Posay", "Chăm sóc da", "40ml", "Tuýp", "Pháp", 290_000, 435_000,
                    listOf(SeedLot(140, 6, 0, 1.0), SeedLot(520, 10, 1, 0.95)), barcode = "3337872413902"),
                SeedProduct("BIO-SENS-500", "Nước tẩy trang Bioderma Sensibio H2O", "Bioderma", "Chăm sóc da", "500ml", "Chai", "Pháp", 330_000, 469_000,
                    listOf(SeedLot(25, 4, 0, 1.0), SeedLot(400, 12, 2, 0.92)), barcode = "3401345935571"),
                SeedProduct("CER-FOAM-236", "Sữa rửa mặt CeraVe Foaming Cleanser", "CeraVe", "Chăm sóc da", "236ml", "Chai", "Mỹ", 260_000, 375_000,
                    listOf(SeedLot(610, 14, 0, 1.0))),
                SeedProduct("INF-GTEA-80", "Serum trà xanh Innisfree Green Tea Seed", "Innisfree", "Chăm sóc da", "80ml", "Chai", "Hàn Quốc", 480_000, 690_000,
                    listOf(SeedLot(75, 3, 1, 1.0), SeedLot(480, 6, 1, 1.04))),
                SeedProduct("COC-BIDAO-310", "Nước cân bằng bí đao Cocoon", "Cocoon", "Chăm sóc da", "310ml", "Chai", "Việt Nam", 170_000, 255_000,
                    listOf(SeedLot(330, 15, 2, 1.0))),
                SeedProduct("ANS-UV-60", "Kem chống nắng Anessa Perfect UV", "Anessa", "Chống nắng", "60ml", "Chai", "Nhật Bản", 480_000, 685_000,
                    listOf(SeedLot(58, 3, 1, 1.0), SeedLot(700, 8, 0, 1.06))),
                SeedProduct("LRP-ANTH-50", "Kem chống nắng La Roche-Posay Anthelios", "La Roche-Posay", "Chống nắng", "50ml", "Tuýp", "Pháp", 360_000, 515_000,
                    listOf(SeedLot(260, 9, 0, 1.0))),
                SeedProduct("MAY-FITME-30", "Kem nền Maybelline Fit Me", "Maybelline", "Trang điểm", "30ml - Tone 128", "Chai", "Mỹ", 160_000, 245_000,
                    listOf(SeedLot(-6, 2, 2, 0.9), SeedLot(300, 8, 1, 1.0))),
                SeedProduct("MAC-RUBYWOO", "Son thỏi MAC Retro Matte", "MAC", "Trang điểm", "3g - Ruby Woo", "Thỏi", "Mỹ", 450_000, 620_000,
                    listOf(SeedLot(540, 7, 1, 1.0))),
                SeedProduct("ROM-JUICY-06", "Son tint Romand Juicy Lasting", "Romand", "Trang điểm", "5.5g - Màu 06", "Thỏi", "Hàn Quốc", 140_000, 199_000,
                    listOf(SeedLot(150, 6, 1, 1.0), SeedLot(420, 6, 2, 0.9))),
                SeedProduct("MAY-MASC-10", "Mascara Maybelline Lash Sensational", "Maybelline", "Trang điểm", "10ml", "Cây", "Mỹ", 170_000, 259_000,
                    listOf(SeedLot(12, 2, 2, 0.92), SeedLot(380, 6, 1, 1.0))),
                SeedProduct("TSU-MOIST-490", "Dầu gội TSUBAKI Premium Moist", "Tsubaki", "Chăm sóc tóc", "490ml", "Chai", "Nhật Bản", 150_000, 219_000,
                    listOf(SeedLot(85, 6, 2, 0.95), SeedLot(600, 10, 1, 1.0))),
                SeedProduct("LOR-OIL-100", "Dầu dưỡng tóc L'Oréal Extraordinary Oil", "L'Oréal", "Chăm sóc tóc", "100ml", "Chai", "Pháp", 210_000, 299_000,
                    listOf(SeedLot(420, 8, 0, 1.0))),
                SeedProduct("VAS-BRIGHT-350", "Sữa dưỡng thể Vaseline Healthy Bright", "Vaseline", "Chăm sóc cơ thể", "350ml", "Chai", "Thái Lan", 105_000, 159_000,
                    listOf(SeedLot(-20, 1, 2, 0.9), SeedLot(210, 20, 2, 1.0))),
                SeedProduct("CK-ONE-100", "Nước hoa Calvin Klein CK One EDT", "Calvin Klein", "Nước hoa", "100ml", "Chai", "Mỹ", 850_000, 1_250_000,
                    listOf(SeedLot(1100, 2, 1, 1.0), SeedLot(1150, 2, 0, 0.96))),
                SeedProduct("DIOR-SAUV-60", "Nước hoa Dior Sauvage EDT", "Dior", "Nước hoa", "60ml", "Chai", "Pháp", 2_300_000, 2_950_000,
                    listOf(SeedLot(1200, 2, 0, 1.0))),
                SeedProduct("JOMI-BONG-120", "Bông tẩy trang Jomi", "Jomi", "Dụng cụ trang điểm", "120 miếng", "Gói", "Việt Nam", 25_000, 45_000,
                    listOf(SeedLot(0, 20, 2, 1.0), SeedLot(0, 20, 1, 1.08)), trackExpiry = false),
                SeedProduct("VAC-MUT-01", "Mút trang điểm Vacosi giọt nước", "Vacosi", "Dụng cụ trang điểm", "", "Cái", "Việt Nam", 35_000, 69_000,
                    listOf(SeedLot(0, 25, 2, 1.0)), trackExpiry = false),
                SeedProduct("OEM-CO-12", "Bộ cọ trang điểm 12 cây", "OEM", "Dụng cụ trang điểm", "12 cây", "Bộ", "Trung Quốc", 120_000, 250_000,
                    listOf(SeedLot(0, 2, 2, 1.0)), trackExpiry = false)
            )

            val now = System.currentTimeMillis()
            val today = DateUtils.startOfDay(now)

            // Lần nhập thứ nhất cách đây 75 ngày, lần thứ hai cách đây 40 ngày
            data class Plan(val productId: Long, val seed: SeedProduct, val lot: SeedLot, val cost: Long, val receivedAt: Long)
            val plans = mutableListOf<Plan>()
            for (s in seeds) {
                val costs = s.lots.map { (s.cost * it.costFactor / 1000).toLong() * 1000 }
                val totalQty = s.lots.sumOf { it.qty }
                val avgCost = s.lots.indices.sumOf { costs[it] * s.lots[it].qty } / totalQty
                val pid = productDao.insert(
                    Product(
                        sku = s.sku, name = s.name, barcode = s.barcode, brand = s.brand, origin = s.origin,
                        categoryId = catIds[s.category], variant = s.variant, unit = s.unit,
                        costPrice = avgCost, salePrice = s.price, stock = totalQty, trackExpiry = s.trackExpiry,
                        createdAt = now - 80 * DateUtils.DAY
                    )
                )
                s.lots.forEachIndexed { i, lot ->
                    val receivedAt = DateUtils.startOfDay(now - (75 - i * 35) * DateUtils.DAY) + 10 * DateUtils.HOUR
                    plans += Plan(pid, s, lot, costs[i], receivedAt)
                }
            }

            // Gom thành phiếu nhập theo (nhà cung cấp, ngày nhập)
            var lotCounter = 1
            val dateFmt = SimpleDateFormat("yyMMdd", Locale.US)
            val seqByDay = mutableMapOf<String, Int>()
            for ((key, group) in plans.groupBy { it.lot.supplier to it.receivedAt }) {
                val sup = suppliers[key.first]
                val receivedAt = key.second
                val day = dateFmt.format(Date(receivedAt))
                val seq = (seqByDay[day] ?: 0) + 1
                seqByDay[day] = seq
                val code = "PN%s-%03d".format(day, seq)
                val receiptId = purchaseDao.insertReceipt(
                    PurchaseReceipt(
                        code = code, supplierId = sup.id, supplierName = sup.name, userId = adminId,
                        userName = "Quản trị viên", total = group.sumOf { it.cost * it.lot.qty }, createdAt = receivedAt
                    )
                )
                for (pl in group) {
                    val expiry = if (pl.seed.trackExpiry)
                        DateUtils.startOfDay(today + pl.lot.daysToExpiry * DateUtils.DAY + 2 * DateUtils.HOUR) else null
                    val lotNo = if (pl.seed.trackExpiry) "L" + "%04d".format(lotCounter++) else ""
                    purchaseDao.insertItems(
                        listOf(
                            PurchaseItem(
                                receiptId = receiptId, productId = pl.productId, productName = pl.seed.name +
                                    if (pl.seed.variant.isBlank()) "" else " (${pl.seed.variant})",
                                quantity = pl.lot.qty, unitCost = pl.cost, lotNumber = lotNo, expiryDate = expiry,
                                manufactureDate = expiry?.let { it - 3 * 365 * DateUtils.DAY }
                            )
                        )
                    )
                    batchDao.insert(
                        Batch(
                            productId = pl.productId, lotNumber = lotNo, expiryDate = expiry,
                            manufactureDate = expiry?.let { it - 3 * 365 * DateUtils.DAY },
                            quantity = pl.lot.qty, initialQuantity = pl.lot.qty, costPrice = pl.cost,
                            receiptId = receiptId, receiptCode = code, supplierId = sup.id, supplierName = sup.name,
                            createdAt = receivedAt
                        )
                    )
                }
            }

            customerDao.insert(Customer(name = "Nguyễn Thị Lan", phone = "0901234567", address = "Đống Đa, Hà Nội"))
            customerDao.insert(Customer(name = "Phạm Minh Anh", phone = "0987654321", address = "Cầu Giấy, Hà Nội"))
            customerDao.insert(Customer(name = "Lê Hoàng Yến", phone = "0934567890"))
            customerDao.insert(Customer(name = "Vũ Thu Trang", phone = "0978123456", address = "Thanh Xuân, Hà Nội"))

            seedSampleOrders()
        }
    }

    /** Tạo đơn hàng mẫu trong 14 ngày gần nhất (một số đơn có giảm giá) */
    private suspend fun seedSampleOrders() {
        val rnd = kotlin.random.Random(7)
        val staff = userDao.findByUsername("nhanvien") ?: return
        val customers = customerDao.getAll()
        val now = System.currentTimeMillis()
        for (daysAgo in 13 downTo 0) {
            val count = 1 + rnd.nextInt(3)
            for (k in 0 until count) {
                val time = DateUtils.startOfDay(now - daysAgo * DateUtils.DAY) +
                    (9 + k * 3 + rnd.nextInt(2)) * DateUtils.HOUR + rnd.nextInt(50) * DateUtils.MINUTE
                if (time > now) continue
                val day = DateUtils.startOfDay(time)
                val candidates = productDao.getAllActive().filter { p -> batchDao.sellable(p.id, day).sumOf { it.quantity } > 4 }
                val lines = candidates.shuffled(rnd).take(1 + rnd.nextInt(3)).map { CartLine(it, 1 + rnd.nextInt(2)) }
                if (lines.isEmpty()) continue
                val cus = if (rnd.nextBoolean() && customers.isNotEmpty()) customers[rnd.nextInt(customers.size)] else null
                val gross = lines.sumOf { it.product.salePrice * it.quantity }
                val discount = if (rnd.nextInt(4) == 0) (gross / 10 / 1000) * 1000 else 0L
                checkout(
                    lines = lines, customer = cus, discount = discount, pointsUsed = 0,
                    paymentMethod = PaymentMethod.all[rnd.nextInt(PaymentMethod.all.size)], amountPaid = 0,
                    note = "", user = staff, createdAt = time
                )
            }
        }
    }
}
