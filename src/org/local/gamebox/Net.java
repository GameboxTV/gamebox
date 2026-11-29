package org.local.gamebox;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * HTTP helper. Android 4.4 supports TLS 1.2 but does not enable it by default;
 * GitHub / archive.org require TLS 1.2, so wrap the SSLSocketFactory.
 */
public class Net {
    private static SSLSocketFactory tls12;

    public static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", "GameBox/0.3");
        if (conn instanceof HttpsURLConnection) {
            HttpsURLConnection https = (HttpsURLConnection) conn;
            if (tls12 == null) {
                try {
                    SSLContext ctx = SSLContext.getInstance("TLSv1.2");
                    ctx.init(null, null, null);
                    tls12 = new Tls12Factory(ctx.getSocketFactory());
                } catch (Exception ignored) {}
            }
            if (tls12 != null) https.setSSLSocketFactory(tls12);
        }
        return conn;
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
