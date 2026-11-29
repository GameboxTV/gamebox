package org.local.gamebox;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * HTTP：只做三件事 —— 看一眼通不通、取一段文字、取一个文件。
 *
 * 三个方法的约定一致：返回 null 表示上游明确说「没有这个东西」（404），
 * 抛异常表示「这次不行」，调用方可以留到下次再试。
 *
 * 以前这里只负责借出一个 HttpURLConnection，于是读循环、临时文件、改名、
 * 大小校验被两个 provider 各写了一遍，还写得不一样：一个用 .part 一个用 .tmp，
 * 一个校验字节数一个不校验，404 和网络错误的分辨靠猜。
 *
 * Android 4.4 支持 TLS 1.2 但默认不开，archive.org / jsdelivr 都要，所以在这里补上。
 */
public class Net {
    public interface Progress { void onProgress(long got, long total); }

    private static final int CONNECT_TIMEOUT = 10000;
    private static SSLSocketFactory tls12;

    /** 只问状态码，不下载。 */
    public static int status(String url, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = open(url, readTimeoutMs);
        try {
            return conn.getResponseCode();
        } finally {
            conn.disconnect();
        }
    }

    /** 取一段文字（UTF-8）。null = 404。 */
    public static String getText(String url, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = open(url, readTimeoutMs);
        try {
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IOException("HTTP " + code);
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } finally {
            conn.disconnect();
        }
    }

    /**
     * 下载到 dest。null = 404。
     * expectedSize > 0 时校验字节数，不符就删掉并抛异常（截断、错误页、换成别的文件都能挡住）。
     * 半截文件一律不留在 dest 上：先写 .part，成功才改名。
     */
    public static File getFile(String url, File dest, long expectedSize, int readTimeoutMs,
                               Progress cb) throws IOException {
        File tmp = new File(dest.getPath() + ".part");
        HttpURLConnection conn = open(url, readTimeoutMs);
        try {
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IOException("HTTP " + code);

            long total = conn.getContentLength();
            InputStream in = conn.getInputStream();
            try {
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    byte[] buf = new byte[16384];
                    long got = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (cb != null) cb.onProgress(got, total);
                    }
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }

            long got = tmp.length();
            if (expectedSize > 0 && got != expectedSize) {
                tmp.delete();
                throw new IOException("大小不符（" + got + " ≠ " + expectedSize + " 字节）");
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete();
                throw new IOException("重命名失败");
            }
            return dest;
        } catch (IOException e) {
            tmp.delete();   // 出错不留半截文件
            throw e;
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection open(String url, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT);
        conn.setReadTimeout(readTimeoutMs);
        conn.setRequestProperty("User-Agent", "GameBox/0.3");
        conn.setInstanceFollowRedirects(true);
        if (conn instanceof HttpsURLConnection) {
            HttpsURLConnection https = (HttpsURLConnection) conn;
            https.setSSLSocketFactory(tls12());
        }
        return conn;
    }

    private static synchronized SSLSocketFactory tls12() {
        if (tls12 == null) {
            try {
                SSLContext ctx = SSLContext.getInstance("TLSv1.2");
                ctx.init(null, null, null);
                tls12 = new Tls12Factory(ctx.getSocketFactory());
            } catch (Exception e) {
                android.util.Log.w("gamebox", "TLS1.2 不可用: " + e);
            }
        }
        return tls12;
    }

    private static class Tls12Factory extends SSLSocketFactory {
        private final SSLSocketFactory inner;
        Tls12Factory(SSLSocketFactory inner) { this.inner = inner; }

        private Socket fix(Socket s) {
            if (s instanceof SSLSocket) {
                ((SSLSocket) s).setEnabledProtocols(new String[]{"TLSv1.2", "TLSv1.1", "TLSv1"});
            }
            return s;
        }
        @Override public String[] getDefaultCipherSuites() { return inner.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return inner.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String h, int p, boolean a) throws IOException { return fix(inner.createSocket(s, h, p, a)); }
        @Override public Socket createSocket(String h, int p) throws IOException { return fix(inner.createSocket(h, p)); }
        @Override public Socket createSocket(String h, int p, InetAddress l, int lp) throws IOException { return fix(inner.createSocket(h, p, l, lp)); }
        @Override public Socket createSocket(InetAddress h, int p) throws IOException { return fix(inner.createSocket(h, p)); }
        @Override public Socket createSocket(InetAddress h, int p, InetAddress l, int lp) throws IOException { return fix(inner.createSocket(h, p, l, lp)); }
    }
}
