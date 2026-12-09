package com.loanphuong.mayin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.widget.Toast;
import java.net.Inet4Address;
import java.util.List;
import javax.net.SocketFactory;

/** Màn hình trong suốt: web mở lên, in (hoặc tìm máy in) xong thì tự đóng để quay lại web. */
public class MainActivity extends Activity {
    private AlertDialog hop;
    private Network mang;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Uri u = getIntent().getData();
        if (saved != null) { finish(); return; }   // mở lại sau khi bị hệ thống tắt: không in lần hai
        if (u == null) {
            hoi("LP Máy in", "App này giúp web quản lý in hóa đơn ra máy in nhiệt trong mạng Wi-Fi của shop.\n\nBạn không cần mở app này. Vào web quản lý → Máy in hóa đơn để cài đặt.", null);
        } else if ("in".equals(u.getHost())) in(u);
        else if ("quet".equals(u.getHost())) quet();
        else finish();
    }

    @Override protected void onDestroy() {
        if (hop != null) hop.dismiss();
        super.onDestroy();
    }

    private void in(Uri u) {
        String ip = u.getQueryParameter("ip"), d = u.getQueryParameter("d");
        if (!MayIn.ipNoiBo(ip) || d == null) { hoi("Không in được", "Địa chỉ IP của máy in không đúng. Kiểm tra lại trong mục Máy in hóa đơn.", null); return; }
        cho("Đang in…");
        SocketFactory f = wifi();
        new Thread(() -> {
            String loi = null;
            try { MayIn.gui(f, ip, MayIn.giaiNen(Base64.decode(d, Base64.URL_SAFE))); }
            catch (java.net.SocketTimeoutException | java.net.ConnectException | java.net.NoRouteToHostException e) {
                loi = "Không kết nối được máy in " + ip + ".\n\n• Máy in đã bật và có giấy chưa?\n• Điện thoại có đang dùng Wi-Fi của shop không?\n• Địa chỉ IP của máy in có đổi không? Bấm Quét IP để tìm lại.";
            } catch (Exception e) { loi = "Lỗi khi in: " + e.getMessage(); }
            String l = loi;
            xong(() -> {
                if (l == null) { Toast.makeText(this, "Đã gửi tới máy in", Toast.LENGTH_SHORT).show(); finish(); }
                else hoi("Không in được", l, () -> in(u));
            });
        }).start();
    }

    private void quet() {
        SocketFactory f = wifi();
        String may = ipMay();
        if (may == null) { hoi("Chưa có Wi-Fi", "Hãy nối điện thoại vào Wi-Fi của shop rồi quét lại.", this::quet); return; }
        cho("Đang tìm máy in trong mạng Wi-Fi…");
        new Thread(() -> {
            List<String> ds;
            try { ds = MayIn.quet(f, may); } catch (InterruptedException e) { return; }
            xong(() -> {
                if (ds.isEmpty()) {
                    hoi("Không tìm thấy máy in", "Đã tìm trong dải " + may.substring(0, may.lastIndexOf('.')) + ".x\n\n• Bật máy in, cắm dây mạng từ máy in vào modem Wi-Fi.\n• Xem IP của máy in: tắt máy in, giữ nút FEED rồi bật lại, máy sẽ in ra một tờ có dòng IP.\n• IP trên tờ giấy khác dải ở trên thì cần đổi IP cho máy in.", this::quet);
                } else if (ds.size() == 1) chon(ds.get(0));
                else {
                    String[] a = ds.toArray(new String[0]);
                    hop = tao().setTitle("Chọn máy in").setItems(a, (x, i) -> chon(a[i])).setOnCancelListener(x -> finish()).show();
                }
            });
        }).start();
    }

    /** Trả IP về cho web qua bộ nhớ tạm (web tự dán vào ô Địa chỉ IP) */
    private void chon(String ip) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("IP máy in", ip));
        Toast.makeText(this, "Tìm thấy máy in " + ip + " (đã sao chép)", Toast.LENGTH_LONG).show();
        finish();
    }

    // ---------- Mạng: luôn đi qua Wi-Fi / dây mạng, kể cả khi Wi-Fi không có internet ----------
    private SocketFactory wifi() {
        mang = null;
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities c = cm.getNetworkCapabilities(n);
            if (c != null && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) mang = n;
        }
        return mang == null ? SocketFactory.getDefault() : mang.getSocketFactory();
    }

    private String ipMay() {
        if (mang == null) return null;
        android.net.LinkProperties lp = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getLinkProperties(mang);
        if (lp != null) for (LinkAddress a : lp.getLinkAddresses()) if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
        return null;
    }

    // ---------- Hộp thoại ----------
    private AlertDialog.Builder tao() { return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert); }
    private void cho(String s) { hop = tao().setMessage(s).setOnCancelListener(x -> finish()).show(); hop.setCanceledOnTouchOutside(false); }
    private void xong(Runnable r) {
        runOnUiThread(() -> { if (isFinishing() || isDestroyed()) return; if (hop != null) hop.dismiss(); r.run(); });
    }
    private void hoi(String tieuDe, String noiDung, Runnable lai) {
        AlertDialog.Builder b = tao().setTitle(tieuDe).setMessage(noiDung).setNegativeButton("Đóng", (x, i) -> finish()).setOnCancelListener(x -> finish());
        if (lai != null) b.setPositiveButton("Thử lại", (x, i) -> lai.run());
        hop = b.show();
    }
}
