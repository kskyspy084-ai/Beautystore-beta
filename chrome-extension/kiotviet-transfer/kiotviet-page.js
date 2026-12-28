// Chạy TRONG trang bán hàng KiotViet (world MAIN) để đọc / chỉnh giỏ hàng bằng chính dữ liệu của KiotViet.
// Phần giao diện tiện ích (kiotviet.js) gọi sang đây qua window.postMessage, chỉ trong cùng một trang.
(() => {
  if (window.__bstKvPage) return
  window.__bstKvPage = true

  // ---------- Chặn hộp thoại in của trình duyệt khi tiện ích đang chạy tự động ----------
  // KiotViet in hóa đơn sau thanh toán bằng window.print() (trên trang hoặc trong iframe / cửa sổ in).
  // Hộp in của Chrome làm đứng trang cho tới khi đóng -> khi chạy tự động thì bỏ qua lệnh in (giống bấm "Hủy").
  let blockPrint = false
  let blockedPrints = 0
  function patchPrint(w) {
    try {
      if (!w || w.__bstPrintPatched) return
      const orig = w.print
      w.print = function () { if (blockPrint) { blockedPrints++; return } return orig.apply(this, arguments) }
      w.__bstPrintPatched = true
    } catch { /* cửa sổ khác tên miền: bỏ qua */ }
  }
  patchPrint(window)
  try {
    const desc = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'contentWindow')
    Object.defineProperty(HTMLIFrameElement.prototype, 'contentWindow', {
      configurable: true, enumerable: desc.enumerable,
      get() { const w = desc.get.call(this); patchPrint(w); return w }
    })
    const open = window.open
    window.open = function () { const w = open.apply(this, arguments); patchPrint(w); if (blockPrint && w) setTimeout(() => patchPrint(w), 0); return w }
  } catch { /* trình duyệt không cho sửa: vẫn chạy, chỉ không chặn được in */ }
  // Chờ: trang đang ẩn (cửa sổ máy trạm thu nhỏ) thì Chrome giãn setTimeout liên tiếp tới 1 phút/lần -> treo nhiều phút.
  // Khi ẩn, nhờ phần tiện ích (kiotviet.js -> nền tiện ích) đếm giờ; setTimeout chỉ để dự phòng.
  let sleepSeq = 0
  const sleepWaiters = new Map()
  window.addEventListener('message', (e) => {
    if (e.source !== window || e.data?.type !== 'BST_KV_SLEPT') return
    const fin = sleepWaiters.get(e.data.id)
    if (fin) fin()
  })
  const wait = (ms) => new Promise((resolve) => {
    if (!document.hidden) { setTimeout(resolve, ms); return }
    const id = 'bsz' + (++sleepSeq)
    const fin = () => { if (sleepWaiters.delete(id)) resolve() }
    sleepWaiters.set(id, fin)
    window.postMessage({ type: 'BST_KV_SLEEP', id, ms }, location.origin)
    setTimeout(fin, ms + 3000)
  })
  const rootScope = () => {
    try { return window.angular?.element(document.body).injector()?.get('$rootScope') } catch { return null }
  }
  const cart = () => rootScope()?.activeCart || null

  /**
   * Số tiền "Khách thanh toán" sẽ được lưu: ưu tiên tổng các dòng thanh toán (CurrentPayments – đúng thứ KiotViet lưu),
   * rồi PayingAmount, PayingAmountNoPointVoucher. Giá trị chưa tính xong (NaN / undefined) -> null (chưa biết), KHÔNG coi là 0.
   */
  function payingOf(c) {
    const fin = (v) => (v !== null && v !== '' && Number.isFinite(Number(v)) ? Number(v) : null)
    const list = Array.isArray(c.CurrentPayments) ? c.CurrentPayments.filter((p) => !p?.UsePoint) : []
    if (list.length && list.every((p) => fin(p.Amount) != null)) return list.reduce((s, p) => s + Number(p.Amount), 0)
    return fin(c.PayingAmount) ?? fin(c.PayingAmountNoPointVoucher)
  }

  const chromeVersionTag = '1.15.0'      // đổi cùng số phiên bản trong manifest.json (để biết trang đang chạy đúng bản mới)

  /**
   * Tồn kho của hàng đang hiện trong danh sách gợi ý ô tìm hàng (gõ mã, chưa Enter). Danh sách gợi ý của KiotViet có OnHand
   * (cùng số "Tồn: N" hiển thị), đáng tin hơn dòng trong giỏ. null = chưa thấy hàng này trong gợi ý.
   */
  function suggestStock({ codes }) {
    const wrap = document.querySelector('[kv-autocomplete]')
    const ac = wrap && window.angular.element(wrap).controller('kvAutocomplete')
    const want = (codes || []).map((c) => String(c).trim().toLowerCase()).filter(Boolean)
    const s = (ac?.suggestions || []).find((p) => p && (want.includes(String(p.Code || '').toLowerCase()) || want.includes(String(p.Barcode || '').toLowerCase())))
    if (!s) return null
    const v = s.OnHand
    const num = (x) => (x !== null && x !== undefined && x !== '' && Number.isFinite(Number(x)) ? Number(x) : null)
    return { code: String(s.Code || ''), onHand: num(v),
      price: num(s.BasePrice) ?? num(s.Price),             // giá bán KiotViet hiện trong gợi ý (null = không đọc được)
      batch: !!(s.IsBatchExpireControl || s.IsLotSerialControl) }
  }

  /** Tồn kho KiotViet của dòng hàng trong giỏ (null = không đọc được) */
  function onHandOf(i) {
    for (const v of [i.OnHand, i.Product?.OnHand, i.ProductOnHand]) if (v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v))) return Number(v)
    return null
  }
  /** Sau khi kiểm kho nâng tồn: cập nhật tồn trong giỏ đang mở (máy chủ KiotViet đã có tồn mới, màn hình bán hàng còn số cũ) */
  function setLocalOnHand(lines) {
    const c = cart()
    rootScope().$apply(() => {
      for (const it of (c?.Items || []).filter((x) => !x.isDeleted)) {
        const line = (lines || []).find((l) => String(l.code).toLowerCase() === String(it.ProductCode || '').toLowerCase())
        if (!line) continue
        it.OnHand = line.actual
        if (it.Product && typeof it.Product === 'object') it.Product.OnHand = line.actual
      }
    })
    return summary()
  }

  /**
   * Chọn tài khoản nhận chuyển khoản của hóa đơn KiotViet theo SỐ TÀI KHOẢN (danh sách activeCart.BankAccounts,
   * ô "Tài khoản nhận" = activeCart.singlePaymentAccountId). Trả về { id, account, bank }.
   */
  async function setBankAccount({ number }) {
    const c = cart()
    if (!c) throw new Error('Chưa mở màn hình Bán hàng KiotViet')
    const want = String(number || '').replace(/\D/g, '')
    const acc = (c.BankAccounts || []).find((a) => Number(a.Id) > 0 && String(a.Account || '').replace(/\D/g, '') === want)
    if (!acc) throw new Error(`KiotViet chưa có tài khoản ngân hàng số ${number}. Thêm tài khoản này trong KiotViet (Thiết lập › Tài khoản ngân hàng) rồi thử lại.`)
    // Đổi qua ô chọn của KiotViet (để KiotViet tự cập nhật các phần liên quan), rồi chắc chắn giá trị trong giỏ
    const sel = document.querySelector('select[ng-model="$root.activeCart.singlePaymentAccountId"]')
    const dd = sel && window.jQuery?.(sel).data('kendoDropDownList')
    try { if (dd) { dd.value(acc.Id); dd.trigger('change') } } catch { /* bỏ qua, gán trực tiếp bên dưới */ }
    await wait(150)
    const apply = () => {
      c.singlePaymentAccountId = acc.Id
      for (const p of c.CurrentPayments || []) if (p && p.Method === 'Transfer') p.AccountId = acc.Id
    }
    const rs = rootScope()
    if (rs.$$phase) apply(); else rs.$apply(apply)
    await wait(200)
    return { id: acc.Id, account: acc.Account, bank: acc.BankName || acc.Bank || '' }
  }

  /** Tóm tắt giỏ đang mở: các dòng hàng, tổng tiền hàng, giảm giá, khách cần trả, khách, phương thức */
  function summary() {
    const c = cart()
    if (!c) return null
    return {
      items: (c.Items || []).filter((i) => !i.isDeleted).map((i) => ({
        code: String(i.ProductCode || ''), barcode: String(i.ProductBarcode || ''), name: i.ProductName || '',
        qty: Number(i.Quantity ?? i._quantity ?? 0), price: Number(i.Price || 0),
        onHand: onHandOf(i), batch: !!(i.IsBatchExpireControl || i.Product?.IsBatchExpireControl || i.IsLotSerialControl || i.Product?.IsLotSerialControl)
      })),
      subTotal: Number(c.SubTotal || 0),
      discount: Number(c.Discount || 0),
      surcharge: Number(c.Surcharge || 0),
      total: Number(c.Total || 0),
      paying: payingOf(c),
      // Giá trị thô để chẩn đoán khi kiểm tra "Khách thanh toán" không khớp
      payDebug: `PayingAmount=${c.PayingAmount} • NoPointVoucher=${c.PayingAmountNoPointVoucher} • PaidAmount=${c.PaidAmount} • CustomerPay=${c.IsCustomerPay} • EditedPayment=${c.IsEditedPayment} • Payments=${JSON.stringify((c.CurrentPayments || []).map((p) => [p.Method, p.Amount]))} • type=${c.singlePaymentType} • ext=${chromeVersionTag}`,
      customerId: c.CustomerId || null,
      customerPhone: String(c.Customer?.ContactNumber || ''),
      customerName: c.Customer?.Name || '',
      payType: c.singlePaymentType,
      bankAccountId: c.singlePaymentAccountId ?? null,
      bankAccountNumber: String((c.BankAccounts || []).find((x) => Number(x.Id) === Number(c.singlePaymentAccountId) && Number(x.Id) > 0)?.Account || ''),
      transferAccountIds: (c.CurrentPayments || []).filter((p) => p && p.Method === 'Transfer').map((p) => p.AccountId ?? null),
      note: c.Description || ''
    }
  }

  /** Đặt giảm giá CẢ HÓA ĐƠN (tiền VND) qua ô "Giảm giá" của KiotViet */
  async function setDiscount(amount) {
    const btn = [...document.querySelectorAll('button.form-discount')].find((b) => b.offsetParent)
    if (!btn) throw new Error('Không thấy ô "Giảm giá" của hóa đơn. Hãy chuyển KiotViet sang chế độ "Bán nhanh".')
    btn.click()
    let comp = null
    for (let i = 0; i < 20 && !comp; i++) { await wait(100); comp = document.querySelector('.popover-discount discount-cart-component') }
    if (!comp) throw new Error('Không mở được ô nhập giảm giá của KiotViet')
    const vm = window.angular.element(comp).controller('discountCartComponent')
    if (!vm) throw new Error('Không đọc được ô giảm giá của KiotViet')
    const input = comp.querySelector('#priceInput')
    if (input?.disabled) throw new Error('Tài khoản KiotViet đang dùng không có quyền sửa giảm giá hóa đơn')
    rootScope().$apply(() => {
      if (vm.discountType !== vm.discountTypes?.money && vm.discountTypes?.money) { vm.discountType = vm.discountTypes.money; vm.discountTypeChanged?.() }
      vm.discountValue = Math.max(0, Math.round(amount))
      vm.discountValueChanged()
    })
    await wait(300)
    document.body.click()           // đóng ô giảm giá
    await wait(300)
    return summary()
  }

  /** Đặt số lượng cho dòng hàng có mã (mã hàng hoặc mã vạch) trong giỏ - gõ vào ô số lượng như nhân viên */
  async function setQty({ codes, qty }) {
    const wantCodes = (codes || []).map((c) => String(c).trim().toLowerCase()).filter(Boolean)
    const item = (cart()?.Items || []).find((it) => !it.isDeleted && (wantCodes.includes(String(it.ProductCode || '').toLowerCase()) || wantCodes.includes(String(it.ProductBarcode || '').toLowerCase())))
    if (!item) throw new Error('Không thấy dòng hàng mã ' + (codes || []).join(' / ') + ' trong giỏ')
    const want = [String(item.ProductCode || '').toLowerCase()]
    // Dòng hàng trong giỏ có ô chứa đúng mã hàng KiotViet (hiện ở cột đầu mỗi dòng)
    const rows = [...document.querySelectorAll('[ng-repeat^="item in vm.getItems()"]')]
    const row = rows.find((r) => [...r.querySelectorAll('*')].some((el) => !el.children.length && want.includes(el.textContent.trim().toLowerCase())))
    const input = row?.querySelector('input[ng-model="item.Quantity"]')
    if (!input) throw new Error('Không thấy ô số lượng của mã ' + (codes || []).join(' / '))
    const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set
    input.focus()
    setter.call(input, String(qty))
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
    await wait(300)
    input.dispatchEvent(new Event('blur'))
    input.blur()
    await wait(500)
    return summary()
  }

  /**
   * Đặt ĐƠN GIÁ cho dòng hàng có mã (mã hàng / mã vạch) trong giỏ. Dùng khi giá KiotViet thấp hơn giá bán BeautyStore
   * -> nâng đơn giá dòng cho khớp. Gõ vào ô giá như nhân viên; không có ô (hoặc ô khoá) thì gán thẳng trên model rồi tính lại.
   */
  async function setPrice({ codes, price }) {
    const wantCodes = (codes || []).map((c) => String(c).trim().toLowerCase()).filter(Boolean)
    const item = (cart()?.Items || []).find((it) => !it.isDeleted && (wantCodes.includes(String(it.ProductCode || '').toLowerCase()) || wantCodes.includes(String(it.ProductBarcode || '').toLowerCase())))
    if (!item) throw new Error('Không thấy dòng hàng mã ' + (codes || []).join(' / ') + ' trong giỏ')
    const value = Math.max(0, Math.round(Number(price) || 0))
    // Tổng tiền hàng phải tăng đúng (giá mới - giá cũ) x số lượng; không tăng nghĩa là KiotViet chưa tính lại
    const c0 = cart()
    const wantSub = Number(c0.SubTotal || 0) + (value - Number(item.Price || 0)) * Number(item.Quantity ?? item._quantity ?? 0)
    const want = [String(item.ProductCode || '').toLowerCase()]
    const rows = [...document.querySelectorAll('[ng-repeat^="item in vm.getItems()"]')]
    const row = rows.find((r) => [...r.querySelectorAll('*')].some((el) => !el.children.length && want.includes(el.textContent.trim().toLowerCase())))
    const input = row?.querySelector('input[ng-model="item.Price"]')
    if (input && !input.disabled) {
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set
      input.focus()
      setter.call(input, String(value))
      input.dispatchEvent(new Event('input', { bubbles: true }))
      input.dispatchEvent(new Event('change', { bubbles: true }))
      await wait(300)
      input.dispatchEvent(new Event('blur')); input.blur()
      // Gọi đúng hàm KiotViet gắn vào ô giá (ng-change / ng-blur) để giỏ tính lại tổng
      try {
        const sc = window.angular.element(input).scope()
        for (const a of ['ng-change', 'ng-blur']) { const ex = input.getAttribute(a); if (ex && sc) { try { sc.$apply(ex) } catch { /* biểu thức cần $event */ } } }
      } catch { /* bỏ qua */ }
      await wait(450)
    } else {
      // Dự phòng: gán thẳng trên model Angular (đánh dấu đã sửa giá) rồi để KiotViet tính lại trong digest
      const rs = rootScope()
      const apply = () => { item.Price = value; item.IsEditPrice = true; item.IsPriceEdited = true }
      rs.$$phase ? apply() : rs.$apply(apply)
      await wait(350)
    }
    const recalc = await ensureRecalc(wantSub)
    return { ...summary(), subTotalOk: recalc.ok, recalcUsed: recalc.used || '', recalcTried: recalc.tried || [], wantSubTotal: wantSub }
  }

  /**
   * Xóa mọi dòng hàng trong giỏ đang mở (giỏ chỉ có hàng tiện ích vừa thêm cho hóa đơn này) bằng nút xóa dòng của KiotViet;
   * không có nút thì đánh dấu xóa trên model rồi để KiotViet tính lại. Trả về summary (items rỗng = đã xóa hết).
   */
  async function clearCart({ withCustomer = false } = {}) {
    const live = () => (cart()?.Items || []).filter((i) => !i.isDeleted)
    for (let round = 0; round < 3 && live().length; round++) {
      const rows = [...document.querySelectorAll('[ng-repeat^="item in vm.getItems()"]')]
      let clicked = 0
      for (const r of rows) {
        const btn = [...r.querySelectorAll('[ng-click]')].find((el) => /remove|delete|xoa/i.test(el.getAttribute('ng-click') || ''))
        if (btn) { btn.click(); clicked++; await wait(250) }
      }
      if (!clicked) {
        const rs = rootScope()
        const apply = () => { for (const it of live()) it.isDeleted = true }
        rs.$$phase ? apply() : rs.$apply(apply)
      }
      await wait(400)
    }
    if (withCustomer && cart()?.CustomerId) {
      // Bỏ khách của hóa đơn cũ: nút bỏ khách của KiotViet, không có thì gỡ trên model
      const btn = [...document.querySelectorAll('[ng-click]')].find((el) => el.offsetParent && /(remove|clear|delete)customer/i.test(el.getAttribute('ng-click') || ''))
      if (btn) { btn.click(); await wait(400) }
      if (cart()?.CustomerId) {
        const rs = rootScope()
        const apply = () => { const c = cart(); c.CustomerId = null; c.Customer = null }
        rs.$$phase ? apply() : rs.$apply(apply)
        await wait(300)
      }
    }
    return summary()
  }

  /**
   * Tổng tiền hàng chưa khớp sau khi đổi giá dòng -> thử các hàm tính lại của giỏ KiotViet (tên dạng calculate/recalc…,
   * bỏ qua các hàm thanh toán/điểm/voucher/khuyến mại). Dừng ngay khi tổng đúng. Không được thì trả về danh sách đã thử.
   */
  async function ensureRecalc(wantSub) {
    const c = cart()
    const ok = () => Math.abs(Number(cart()?.SubTotal || 0) - wantSub) < 1
    if (ok()) return { ok: true }
    await wait(150)                                   // KiotViet có thể tự tính lại ở vòng cập nhật kế tiếp
    if (ok()) return { ok: true }
    const names = new Set()
    for (let o = c; o && o !== Object.prototype; o = Object.getPrototypeOf(o)) {
      for (const k of Object.getOwnPropertyNames(o)) { try { if (typeof c[k] === 'function') names.add(k) } catch { /* getter lỗi */ } }
    }
    const prefer = ['calculatetotal', 'calctotal', 'recalculate', 'recalculatecart', 'calculatecart', 'calculate', 'updatetotal', 'updatecart', 'refreshtotal']
    const rank = (k) => { const i = prefer.indexOf(k.toLowerCase()); return i < 0 ? 99 : i }
    const tried = [...names].filter((k) => /(re)?calc|calculate|updatetotal|refreshtotal|computetotal|updatecart|refreshcart/i.test(k) &&
      !/pay|point|voucher|ship|deliver|surcharge|promot|coupon|debt|print|save|submit|delete|remove|clear/i.test(k))
      .sort((a, b) => rank(a) - rank(b)).slice(0, 12)
    const rs = rootScope()
    // Tính lại chạy đồng bộ trong $apply -> kiểm tra ngay, KHÔNG chờ từng lần (trang ẩn bị Chrome làm chậm đồng hồ)
    for (const k of tried) {
      try { const f = () => c[k](); rs.$$phase ? f() : rs.$apply(f) } catch { /* hàm cần tham số */ }
      if (ok()) return { ok: true, used: k, tried }
    }
    return { ok: false, tried }
  }

  const normText = (s) => String(s || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/g, 'd').trim()
  const openForms = () => [...document.querySelectorAll('.product-add-new')].filter((w) => w.offsetParent)
  const formVm = (w) => window.angular.element(w.querySelector('product-form-component')).controller('productFormComponent')
  function closeForms() {
    for (const w of openForms()) { try { const vm = formVm(w); vm.$scope.$apply(() => vm.cancel()) } catch { /* bỏ qua */ } }
  }
  /** Thông báo lỗi KiotViet đang hiện (VD "Mã hàng đã tồn tại") */
  const kvErrorText = () => [...document.querySelectorAll('.toast-error, .toast-message, .kv-notification, .notification-error')]
    .filter((el) => el.offsetParent).map((el) => el.innerText.trim()).filter(Boolean).join(' • ')

  /**
   * Tạo hàng hóa mới bằng form "Thêm mới hàng hóa" của chính KiotViet (giống nhân viên bấm "+ Thêm mới hàng hóa" rồi Lưu).
   * Lưu xong KiotViet tự thêm hàng vào giỏ đang mở (số lượng 1).
   */
  async function createProduct({ code, barcode, name, price, cost, unit, onHand, categoryName }) {
    if (!cart()) throw new Error('Chưa mở màn hình Bán hàng KiotViet')
    if (!name) throw new Error('Thiếu tên hàng để tạo trên KiotViet')
    closeForms()
    const wrap = document.querySelector('[kv-autocomplete]')
    const ac = wrap && window.angular.element(wrap).controller('kvAutocomplete')
    if (!ac?.onAddNew) throw new Error('Không mở được form "Thêm mới hàng hóa" của KiotViet')
    if (!rootScope()?.session?.Privileges?.Product_Create) throw new Error('Tài khoản KiotViet đang dùng không có quyền thêm hàng hóa')
    ac.$scope.$apply(() => ac.onAddNew())
    let form = null
    for (let i = 0; i < 30 && !form; i++) { await wait(150); form = openForms()[0] || null }
    if (!form) throw new Error('Không mở được form "Thêm mới hàng hóa" của KiotViet')
    const vm = formVm(form)
    if (!vm?.$scope) { closeForms(); throw new Error('Không đọc được form "Thêm mới hàng hóa" của KiotViet') }

    // Nhóm hàng bắt buộc: chọn theo tên (mặc định "Mỹ Phẩm")
    const dd = window.jQuery?.(form.querySelector('#category')).data('kendoDropDownList')
    const cats = dd ? dd.dataSource.data().toJSON() : []
    const cat = cats.find((c) => c.Id && normText(c.Name) === normText(categoryName))
    if (!cat) { closeForms(); throw new Error(`KiotViet chưa có nhóm hàng “${categoryName}”. Hãy tạo nhóm này trên KiotViet hoặc đổi tên nhóm trong tiện ích.`) }

    vm.$scope.$apply(() => {
      const p = vm.$scope.product
      if (code) p.Code = code
      if (barcode) p.Barcode = barcode
      p.Name = name
      p.BasePrice = Math.max(0, Math.round(price || 0))
      p.Cost = Math.max(0, Math.round(cost || 0))
      p.OnHand = onHand
      if (unit) p.Unit = unit
      vm.selectedCategory = { Id: cat.Id, Name: cat.Name }
      try { dd.value(cat.Id) } catch { /* chỉ để hiển thị */ }
    })
    await wait(200)
    const before = (cart()?.Items || []).filter((i) => !i.isDeleted).length
    vm.$scope.$apply(() => vm.onSave())
    for (let i = 0; i < 60; i++) {       // tối đa ~15 giây
      await wait(250)
      const items = (cart()?.Items || []).filter((it) => !it.isDeleted)
      if (!openForms().length && items.length > before) return summary()
      const err = kvErrorText()
      if (err && openForms().length && !vm.$scope.saving) { closeForms(); throw new Error('KiotViet không lưu được hàng mới: ' + err) }
    }
    const err = kvErrorText()
    closeForms()
    throw new Error('KiotViet chưa lưu xong hàng mới “' + name + '”' + (err ? ': ' + err : '') + '. Kiểm tra danh sách hàng hóa KiotViet trước khi thử lại để tránh tạo trùng.')
  }

  // ---------- Tạo khách hàng mới (form "Thêm khách hàng" của KiotViet, nút + cạnh ô tìm khách) ----------
  const customerForms = () => [...document.querySelectorAll('.customer-window')].filter((w) => w.offsetParent)
  const customerVm = (w) => window.angular.element(w.querySelector('customer-form-info-component')).controller('customerFormInfoComponent')
  function closeCustomerForms() {
    for (const w of customerForms()) { try { const vm = customerVm(w); vm.$scope.$apply(() => vm.cancel()) } catch { /* bỏ qua */ } }
  }
  /** Lưu khách mới (tên + SĐT). KiotViet lưu xong tự chọn khách này cho giỏ đang mở. */
  async function createCustomer({ name, phone }) {
    const c = cart()
    if (!c) throw new Error('Chưa mở màn hình Bán hàng KiotViet')
    if (c.CustomerId) throw new Error('Giỏ KiotViet đã có khách, không tạo khách mới')
    if (!rootScope()?.session?.Privileges?.Customer_Create) throw new Error('Tài khoản KiotViet đang dùng không có quyền thêm khách hàng')
    closeCustomerForms()
    const btn = document.querySelector('#addCustomer')
    if (!btn) throw new Error('Không thấy nút "Thêm khách hàng" (+) cạnh ô tìm khách của KiotViet')
    btn.click()
    let form = null
    for (let i = 0; i < 30 && !form; i++) { await wait(150); form = customerForms()[0] || null }
    if (!form) throw new Error('Không mở được form "Thêm khách hàng" của KiotViet')
    const vm = customerVm(form)
    if (!vm?.customer) { closeCustomerForms(); throw new Error('Không đọc được form "Thêm khách hàng" của KiotViet') }
    vm.$scope.$apply(() => {
      vm.customer.Name = String(name || phone).replace(/[{}©]/g, '').slice(0, 255)
      vm.customer.ContactNumber = phone
    })
    await wait(200)
    vm.$scope.$apply(() => vm.saveCustomer())
    const want = String(phone).replace(/\D/g, '')
    for (let i = 0; i < 60; i++) {       // tối đa ~15 giây
      await wait(250)
      if (!customerForms().length) {
        // Form đã đóng = KiotViet đã lưu khách. Chờ KiotViet tự chọn khách cho giỏ; không thấy thì bên ngoài tìm & chọn lại theo SĐT.
        for (let j = 0; j < 8; j++) {
          const now = cart()
          if (now?.CustomerId && String(now.Customer?.ContactNumber || '').replace(/\D/g, '') === want) break
          await wait(250)
        }
        return summary()
      }
      const err = kvErrorText()
      if (err && customerForms().length && !vm.locked) { closeCustomerForms(); throw new Error('KiotViet không lưu được khách mới: ' + err) }
    }
    const err = kvErrorText()
    closeCustomerForms()
    throw new Error(`KiotViet chưa lưu xong / chưa chọn khách mới SĐT ${phone}` + (err ? ': ' + err : '') + '. Kiểm tra danh sách khách hàng KiotViet trước khi thử lại để tránh tạo trùng.')
  }

  /**
   * Tự kiểm tra: những phần bên trong trang KiotViet mà tiện ích dựa vào có còn đúng như cũ không.
   * KiotViet đổi giao diện / đổi tên dữ liệu -> mục tương ứng báo hỏng. critical = thiếu thì chắc chắn chạy tự động không được.
   */
  function health() {
    const checks = []
    const add = (label, ok, critical = true) => checks.push({ label, ok: !!ok, critical })
    const ng = window.angular
    add('Khung AngularJS của trang bán hàng (window.angular)', ng && typeof ng.element === 'function')
    const rs = rootScope()
    add('Dữ liệu chung của trang ($rootScope)', rs)
    const c = cart()
    add('Giỏ hàng đang mở ($rootScope.activeCart)', c)
    if (c) {
      add('Danh sách hàng trong giỏ (activeCart.Items)', Array.isArray(c.Items))
      add('Dòng thanh toán (activeCart.CurrentPayments / PayingAmount)', Array.isArray(c.CurrentPayments) || 'PayingAmount' in c, false)
      add('Danh sách tài khoản ngân hàng (activeCart.BankAccounts)', Array.isArray(c.BankAccounts), false)
      add('Phương thức thanh toán (activeCart.singlePaymentType)', 'singlePaymentType' in c, false)
    }
    add('Quyền của tài khoản KiotViet (session.Privileges)', rs?.session?.Privileges, false)
    const wrap = document.querySelector('[kv-autocomplete]')
    let ac = null
    try { ac = wrap && ng.element(wrap).controller('kvAutocomplete') } catch { /* không đọc được */ }
    add('Gợi ý của ô tìm hàng (kv-autocomplete)', ac && 'suggestions' in ac)
    add('Lệnh "Thêm mới hàng hóa" (kvAutocomplete.onAddNew)', typeof ac?.onAddNew === 'function', false)
    add('Thư viện Kendo (jQuery + kendo)', window.jQuery && window.kendo, false)
    return checks
  }

  window.addEventListener('message', async (e) => {
    if (e.source !== window || e.data?.type !== 'BST_KV_PAGE') return
    const { id, action, arg } = e.data
    let res
    try {
      if (action === 'summary') res = { ok: true, data: summary() }
      else if (action === 'setDiscount') res = { ok: true, data: await setDiscount(arg) }
      else if (action === 'setQty') res = { ok: true, data: await setQty(arg) }
      else if (action === 'setPrice') res = { ok: true, data: await setPrice(arg) }
      else if (action === 'clearCart') res = { ok: true, data: await clearCart(arg || {}) }
      else if (action === 'createProduct') res = { ok: true, data: await createProduct(arg) }
      else if (action === 'createCustomer') res = { ok: true, data: await createCustomer(arg) }
      else if (action === 'setLocalOnHand') res = { ok: true, data: setLocalOnHand(arg) }
      else if (action === 'suggestStock') res = { ok: true, data: suggestStock(arg) }
      else if (action === 'setBankAccount') res = { ok: true, data: await setBankAccount(arg) }
      else if (action === 'health') res = { ok: true, data: health() }
      else if (action === 'blockPrint') { blockPrint = !!arg; res = { ok: true, data: { blockPrint, blockedPrints } } }
      else res = { ok: false, error: 'Lệnh không hợp lệ' }
    } catch (err) { res = { ok: false, error: err.message || String(err) } }
    window.postMessage({ type: 'BST_KV_PAGE_RESULT', id, ...res }, location.origin)
  })
})()
