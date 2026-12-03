package org.local.gamebox;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

/**
 * 基于 mbedTLS 3.6.8（jni/tls_jni.c + assets/cacert.pem）的 TLS 客户端包装。
 *
 * <p>盒子是 Android 4.4.2（API 19），系统自带 OpenSSL 既缺 AES-GCM / TLS 1.3 套件， 系统信任库也缺 Let's Encrypt 的 ISRG
 * Root X1/X2，还会在并发握手时 double-free。 DNS 解析、TCP 建连与超时控制继续交给 Java {@link Socket}，加密记录与证书校验全部走 mbedTLS。
 */
final class TlsSocket implements Closeable {
    static {
        System.loadLibrary("tls");
    }

    private static volatile boolean inited;

    private final Socket sock;
    private final InputStream in;
    private final OutputStream out;
    private long handle;
    private volatile boolean closed;

    // 供 JNI 回调与错误回传使用
    IOException ioErr;
    String nativeErr;

    private static synchronized void ensureInit() throws IOException {
        if (inited) return;
        InputStream is = App.ctx().getAssets().open("cacert.pem");
        byte[] ca;
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(200 * 1024);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            ca = bos.toByteArray();
        } finally {
            is.close();
        }
        int r = nativeInit(ca);
        if (r != 0) throw new IOException("mbedTLS init failed: " + r);
        inited = true;
    }

    TlsSocket(Socket sock, String host) throws IOException {
        ensureInit();
        this.sock = sock;
        this.in = sock.getInputStream();
        this.out = sock.getOutputStream();
        this.handle = nativeOpen(host);
        if (this.handle == 0) {
            closeQuietly(sock);
            if (ioErr != null) throw ioErr;
            throw new SSLHandshakeException(nativeErr != null ? nativeErr : "TLS handshake failed");
        }
    }

    synchronized void write(byte[] b, int off, int len) throws IOException {
        if (closed || handle == 0) throw new IOException("TLS connection closed");
        ioErr = null;
        nativeErr = null;
        int n = nativeWrite(handle, b, off, len);
        if (n < 0) {
            if (ioErr != null) throw ioErr;
            throw new SSLException(nativeErr != null ? nativeErr : "TLS write failed");
        }
    }

    synchronized int read(byte[] b, int off, int len) throws IOException {
        if (closed || handle == 0) return -1;
        ioErr = null;
        nativeErr = null;
        int n = nativeRead(handle, b, off, len);
        if (n == -1) return -1;
        if (n < 0) {
            if (ioErr != null) throw ioErr;
            throw new SSLException(nativeErr != null ? nativeErr : "TLS read failed");
        }
        return n;
    }

    @Override
    public void close() {
        closed = true;
        closeQuietly(sock);
        synchronized (this) {
            if (handle != 0) {
                nativeClose(handle);
                handle = 0;
            }
        }
    }

    // ---- JNI callbacks (invoked synchronously during nativeOpen/Write/Read) ----

    int bioSend(byte[] buf, int len) {
        try {
            out.write(buf, 0, len);
            out.flush();
            return len;
        } catch (IOException e) {
            ioErr = e;
            return -2;
        }
    }

    int bioRecv(byte[] buf, int len) {
        try {
            int n = in.read(buf, 0, len);
            return n < 0 ? 0 : n;
        } catch (SocketTimeoutException e) {
            ioErr = e;
            return -1;
        } catch (IOException e) {
            ioErr = e;
            return -2;
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (Exception ignored) {
        }
    }

    private static native int nativeInit(byte[] caPem);

    private native long nativeOpen(String host);

    private native int nativeWrite(long handle, byte[] data, int off, int len);

    private native int nativeRead(long handle, byte[] out, int off, int len);

    private native void nativeClose(long handle);
}
