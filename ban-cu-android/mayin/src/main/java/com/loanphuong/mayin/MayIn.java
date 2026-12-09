package com.loanphuong.mayin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.Inflater;
import javax.net.SocketFactory;

/** Nói chuyện với máy in nhiệt ESC/POS qua mạng (cổng 9100). Không phụ thuộc Android để chạy thử được trên máy tính. */
final class MayIn {
    static int CONG = 9100;
    private static final int TOI_DA = 8 * 1024 * 1024;

    /** Chỉ cho gửi tới địa chỉ trong mạng nội bộ */
    static boolean ipNoiBo(String ip) {
        if (ip == null || !ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false;
        String[] s = ip.split("\\.");
        int a = Integer.parseInt(s[0]), b = Integer.parseInt(s[1]);
        for (String x : s) if (Integer.parseInt(x) > 255) return false;
        return a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168) || (a == 169 && b == 254);
    }

    static byte[] giaiNen(byte[] nen) throws IOException {
        Inflater z = new Inflater();
        try {
            z.setInput(nen);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            while (!z.finished()) {
                int n = z.inflate(buf);
                if (n == 0 && (z.needsInput() || z.needsDictionary())) throw new IOException("Dữ liệu hóa đơn bị thiếu");
                out.write(buf, 0, n);
                if (out.size() > TOI_DA) throw new IOException("Hóa đơn quá dài");
            }
            return out.toByteArray();
        } catch (java.util.zip.DataFormatException e) {
            throw new IOException("Dữ liệu hóa đơn bị lỗi");
        } finally { z.end(); }
    }

    static void gui(SocketFactory f, String ip, byte[] data) throws IOException {
        try (Socket s = f.createSocket()) {
            s.connect(new InetSocketAddress(ip, CONG), 4000);
            s.setSoTimeout(700);
            s.getOutputStream().write(data);
            s.getOutputStream().flush();
            s.shutdownOutput();
            // chờ máy in nhận hết rồi mới đóng, một số máy bỏ phần cuối nếu đóng ngay
            try { while (s.getInputStream().read() >= 0) { } } catch (IOException ignored) { }
        }
    }

    /** Tìm máy in trong cùng dải mạng với điện thoại, VD 192.168.1.1 - 192.168.1.254 */
    static List<String> quet(SocketFactory f, String ipMay) throws InterruptedException {
        String dai = ipMay.substring(0, ipMay.lastIndexOf('.') + 1);
        TreeSet<Integer> co = new TreeSet<>();
        ExecutorService ex = Executors.newFixedThreadPool(64);
        for (int i = 1; i < 255; i++) {
            final int n = i;
            ex.execute(() -> {
                try (Socket s = f.createSocket()) {
                    s.connect(new InetSocketAddress(dai + n, CONG), 1200);
                    synchronized (co) { co.add(n); }
                } catch (IOException ignored) { }
            });
        }
        ex.shutdown();
        ex.awaitTermination(15, TimeUnit.SECONDS);
        List<String> out = new ArrayList<>();
        synchronized (co) { for (int n : co) out.add(dai + n); }
        return out;
    }
}
