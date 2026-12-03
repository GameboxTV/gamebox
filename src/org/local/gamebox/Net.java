package org.local.gamebox;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * HTTP/HTTPS：只做三件事 —— 看一眼通不通、取一段文字、取一个文件。
 *
 * <p>三个方法的约定一致：返回 null 表示上游明确说「没有这个东西」（404）， 抛异常表示「这次不行」，调用方可以留到下次再试。
 *
 * <p>HTTPS 走内置的 {@link TlsSocket}（mbedTLS 3.6.8 + assets/cacert.pem）， 绕开 Android 4.4.2 系统 OpenSSL 缺
 * AES-GCM / ISRG Root、以及并发握手 double-free 的问题； 并显式处理 301/302/303/307/308 跳转（含 http ↔ https 跨协议重定向）。
 */
public class Net {
    public interface Progress {
        void onProgress(long got, long total);
    }

    private static final int CONNECT_TIMEOUT = 10000;
    private static final int MAX_REDIRECTS = 8;

    /** 只问状态码，不下载。 */
    public static int status(String url, int readTimeoutMs) throws IOException {
        Response r = openHttp("HEAD", url, readTimeoutMs);
        try {
            if (r.code == 405) {
                r.close();
                r = openHttp("GET", url, readTimeoutMs);
            }
            return r.code;
        } finally {
            r.close();
        }
    }

    /** 取一段文字（UTF-8）。null = 404。 */
    public static String getText(String url, int readTimeoutMs) throws IOException {
        Response r = openHttp("GET", url, readTimeoutMs);
        try {
            if (r.code == 404) return null;
            if (r.code != 200) throw new Fail(Fail.Kind.NETWORK, "HTTP " + r.code);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = r.body.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            r.close();
        }
    }

    /**
     * 下载到 dest。null = 404。 expectedSize > 0 时校验字节数；expectedCrc32 非 null 时校验内容（边下边算）。 任一不符就删掉并抛异常 ——
     * 截断、错误页、换了个同名文件都能挡住。 半截文件一律不留在 dest 上：先写 .part，成功才改名。
     */
    public static File getFile(
            String url,
            File dest,
            long expectedSize,
            String expectedCrc32,
            int readTimeoutMs,
            Progress cb)
            throws IOException {
        File tmp = new File(dest.getPath() + ".part");
        Response r = openHttp("GET", url, readTimeoutMs);
        try {
            if (r.code == 404) return null;
            if (r.code != 200)
                throw new Fail(Fail.Kind.NETWORK, "HTTP " + r.code + " " + host(r.finalUrl));

            long total = r.contentLength;
            CRC32 crc = expectedCrc32 == null ? null : new CRC32();
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[16384];
                long got = 0;
                int n;
                while ((n = r.body.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (crc != null) crc.update(buf, 0, n);
                    got += n;
                    if (cb != null) cb.onProgress(got, total);
                }
            } finally {
                out.close();
            }

            long got = tmp.length();
            if (expectedSize > 0 && got != expectedSize) {
                tmp.delete();
                throw new Fail(Fail.Kind.VERIFY, "size " + got + " != " + expectedSize);
            }
            if (crc != null) {
                String have = String.format(Locale.US, "%08x", crc.getValue());
                if (!have.equalsIgnoreCase(expectedCrc32)) {
                    tmp.delete();
                    throw new Fail(Fail.Kind.VERIFY, "crc32 " + have + " != " + expectedCrc32);
                }
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete();
                throw new Fail(Fail.Kind.IO, "rename failed");
            }
            return dest;
        } catch (IOException e) {
            tmp.delete(); // 出错不留半截文件
            throw e;
        } finally {
            r.close();
        }
    }

    /** 报错时带上机器名：archive.org 的下载会跳到某个存储节点，出问题得知道是哪个。 */
    private static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }

    // ---------------------------------------------------------------- HTTP/1.1 + Redirects

    private static Response openHttp(String method, String url, int readTimeoutMs)
            throws IOException {
        String cur = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            Response r = openOnce(method, cur, readTimeoutMs);
            if (r.code == 301 || r.code == 302 || r.code == 303 || r.code == 307 || r.code == 308) {
                String loc = r.location;
                r.close();
                if (loc == null || loc.isEmpty())
                    throw new Fail(Fail.Kind.NETWORK, "HTTP " + r.code + " without Location");
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            return r;
        }
        throw new Fail(Fail.Kind.NETWORK, "too many redirects: " + host(cur));
    }

    private static Response openOnce(String method, String url, int readTimeoutMs)
            throws IOException {
        URL u = new URL(url);
        String scheme = u.getProtocol().toLowerCase(Locale.US);
        boolean isHttps;
        if ("https".equals(scheme)) isHttps = true;
        else if ("http".equals(scheme)) isHttps = false;
        else throw new Fail(Fail.Kind.NETWORK, "unsupported scheme: " + scheme);

        String host = u.getHost();
        int port = u.getPort();
        if (port <= 0) port = u.getDefaultPort();
        String path = u.getFile();
        if (path == null || path.isEmpty()) path = "/";
        String hostHeader =
                (u.getPort() > 0 && u.getPort() != u.getDefaultPort()) ? host + ":" + port : host;

        Socket sock = new Socket();
        Closeable connResource = sock;
        try {
            sock.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT);
            sock.setSoTimeout(readTimeoutMs);

            InputStream rawIn;
            TlsSocket tls = null;
            OutputStream plainOut = null;
            if (isHttps) {
                tls = new TlsSocket(sock, host);
                connResource = tls;
                rawIn = new TlsInputStream(tls);
            } else {
                plainOut = sock.getOutputStream();
                rawIn = sock.getInputStream();
            }

            byte[] req =
                    (method
                                    + " "
                                    + path
                                    + " HTTP/1.1\r\n"
                                    + "Host: "
                                    + hostHeader
                                    + "\r\n"
                                    + "User-Agent: GameBox/0.3\r\n"
                                    + "Accept: */*\r\n"
                                    + "Accept-Encoding: identity\r\n"
                                    + "Connection: close\r\n\r\n")
                            .getBytes("ISO-8859-1");

            if (tls != null) {
                tls.write(req, 0, req.length);
            } else {
                plainOut.write(req);
                plainOut.flush();
            }

            BufferedInputStream bis = new BufferedInputStream(rawIn, 16384);
            String statusLine = readLine(bis);
            if (statusLine == null) throw new EOFException("empty response (" + host + "）");
            int code = parseStatusCode(statusLine);

            String location = null;
            long contentLength = -1;
            boolean chunked = false;
            String line;
            while ((line = readLine(bis)) != null && line.length() > 0) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String v = line.substring(colon + 1).trim();
                if ("location".equals(k)) location = v;
                else if ("content-length".equals(k)) {
                    try {
                        contentLength = Long.parseLong(v);
                    } catch (NumberFormatException ignored) {
                    }
                } else if ("transfer-encoding".equals(k)) {
                    if (v.toLowerCase(Locale.US).contains("chunked")) chunked = true;
                }
            }

            InputStream body;
            if (chunked) body = new ChunkedInputStream(bis);
            else if (contentLength >= 0) body = new FixedInputStream(bis, contentLength);
            else body = bis;

            return new Response(
                    code, url, location, chunked ? -1 : contentLength, body, connResource);
        } catch (IOException e) {
            closeQuietly(connResource);
            throw e;
        } catch (RuntimeException e) {
            closeQuietly(connResource);
            throw e;
        }
    }

    private static int parseStatusCode(String statusLine) throws IOException {
        int sp1 = statusLine.indexOf(' ');
        if (sp1 < 0) throw new Fail(Fail.Kind.NETWORK, "bad status line: " + statusLine);
        int i = sp1 + 1;
        while (i < statusLine.length() && statusLine.charAt(i) == ' ') i++;
        int sp2 = statusLine.indexOf(' ', i);
        String num = sp2 > i ? statusLine.substring(i, sp2) : statusLine.substring(i);
        try {
            return Integer.parseInt(num);
        } catch (NumberFormatException e) {
            throw new Fail(Fail.Kind.NETWORK, "bad status code: " + statusLine);
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        int b;
        boolean any = false;
        while ((b = in.read()) != -1) {
            any = true;
            if (b == '\n') break;
            if (buf.size() >= 16384) throw new Fail(Fail.Kind.NETWORK, "response headers too long");
            buf.write(b);
        }
        if (!any) return null;
        byte[] arr = buf.toByteArray();
        int len = arr.length;
        if (len > 0 && arr[len - 1] == '\r') len--;
        return new String(arr, 0, len, "ISO-8859-1");
    }

    private static void closeQuietly(Closeable c) {
        if (c != null)
            try {
                c.close();
            } catch (Exception ignored) {
            }
    }

    private static final class Response implements Closeable {
        final int code;
        final String finalUrl;
        final String location;
        final long contentLength;
        final InputStream body;
        final Closeable conn;

        Response(
                int code,
                String finalUrl,
                String location,
                long contentLength,
                InputStream body,
                Closeable conn) {
            this.code = code;
            this.finalUrl = finalUrl;
            this.location = location;
            this.contentLength = contentLength;
            this.body = body;
            this.conn = conn;
        }

        @Override
        public void close() {
            closeQuietly(conn);
        }
    }

    private static final class TlsInputStream extends InputStream {
        private final TlsSocket tls;
        private final byte[] single = new byte[1];

        TlsInputStream(TlsSocket tls) {
            this.tls = tls;
        }

        @Override
        public int read() throws IOException {
            int n = read(single, 0, 1);
            return n < 0 ? -1 : (single[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return tls.read(b, off, len);
        }
    }

    private static final class FixedInputStream extends InputStream {
        private final InputStream in;
        private long remaining;
        private final byte[] single = new byte[1];

        FixedInputStream(InputStream in, long length) {
            this.in = in;
            this.remaining = length;
        }

        @Override
        public int read() throws IOException {
            int n = read(single, 0, 1);
            return n < 0 ? -1 : (single[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) return -1;
            int toRead = (int) Math.min(len, remaining);
            int n = in.read(b, off, toRead);
            if (n < 0)
                throw new EOFException("response ended early (missing " + remaining + " bytes)");
            remaining -= n;
            return n;
        }
    }

    private static final class ChunkedInputStream extends InputStream {
        private final InputStream in;
        private long chunkRemaining = 0;
        private boolean firstChunk = true;
        private boolean eof = false;
        private final byte[] single = new byte[1];

        ChunkedInputStream(InputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            int n = read(single, 0, 1);
            return n < 0 ? -1 : (single[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (eof || len <= 0) return -1;
            if (chunkRemaining == 0) {
                if (!firstChunk) {
                    String crlf = readLine(in);
                    if (crlf == null) throw new EOFException("chunked response ended early");
                }
                firstChunk = false;
                String sizeLine = readLine(in);
                if (sizeLine == null) throw new EOFException("chunked response ended early");
                int semi = sizeLine.indexOf(';');
                if (semi >= 0) sizeLine = sizeLine.substring(0, semi);
                try {
                    chunkRemaining = Long.parseLong(sizeLine.trim(), 16);
                } catch (NumberFormatException e) {
                    throw new Fail(Fail.Kind.NETWORK, "bad chunk size: " + sizeLine);
                }
                if (chunkRemaining == 0) {
                    String trailer;
                    while ((trailer = readLine(in)) != null && trailer.length() > 0) {}
                    eof = true;
                    return -1;
                }
            }
            int toRead = (int) Math.min(len, chunkRemaining);
            int n = in.read(b, off, toRead);
            if (n < 0) throw new EOFException("chunked response ended early");
            chunkRemaining -= n;
            return n;
        }
    }
}
