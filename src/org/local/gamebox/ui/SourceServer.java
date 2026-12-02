package org.local.gamebox.ui;

import android.util.Log;

import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.Source;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 手机上的设置页：这台盒子开一个极小的 HTTP 服务，同一个 WiFi 下的手机打开就能填内容源地址。
 *
 * 为什么要网页：盒子只有遥控器，输入一个 URL 是折磨（这台机器上的输入法还会把 ASCII
 * 当拼音吃掉）。TV Box 们的通行做法就是这个 —— 电视上显示一个地址（和二维码），
 * 手机上输入。
 *
 * 只在「内容源」这一屏显示的时候跑，退出就关（不常驻开端口）。
 * 手写 HTTP 够用：只有 GET /、POST /set、GET /reset 三个入口。
 */
public final class SourceServer {
    private static final String TAG = "gamebox";
    private static final int[] PORTS = {8020, 8021, 8022, 8023};

    public interface Status { void onChange(String text); }

    private final Status status;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket socket;
    private Thread thread;
    private int port;

    public SourceServer(Status status) { this.status = status; }

    /** 这几个字一定要有：给电视屏幕显示用。null = 没起来。 */
    public String url() {
        String ip = localIp();
        if (ip == null || port == 0) return null;
        return "http://" + ip + ":" + port;
    }

    public boolean start() {
        if (!running.compareAndSet(false, true)) return true;
        for (int p : PORTS) {
            try {
                socket = new ServerSocket();
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(p), 4);
                port = p;
                break;
            } catch (IOException e) {
                Log.i(TAG, "端口 " + p + " 不可用：" + e.getMessage());
                closeQuietly();
            }
        }
        if (socket == null) {
            running.set(false);
            port = 0;
            return false;
        }
        thread = new Thread(new Runnable() { @Override public void run() { loop(); } }, "source-server");
        thread.setDaemon(true);
        thread.start();
        Log.i(TAG, "设置页已开在 " + url());
        return true;
    }

    public void stop() {
        running.set(false);
        closeQuietly();
        if (thread != null) thread.interrupt();
        thread = null;
        port = 0;
    }

    private void closeQuietly() {
        if (socket != null) try { socket.close(); } catch (IOException ignored) { }
        socket = null;
    }

    private void loop() {
        while (running.get()) {
            Socket client = null;
            try {
                client = socket.accept();
                handle(client);
            } catch (Exception e) {
                if (running.get()) Log.w(TAG, "设置页请求出错：" + e);
            } finally {
                if (client != null) try { client.close(); } catch (IOException ignored) { }
            }
        }
    }

    // ---------------------------------------------------------------- 处理

    private void handle(Socket s) throws IOException {
        s.setSoTimeout(15000);
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"), 4096);

        String request = in.readLine();
        if (request == null) return;
        String[] parts = request.split(" ");
        if (parts.length < 2) return;
        String method = parts[0];
        String path = parts[1];

        int length = 0;
        String line;
        while ((line = in.readLine()) != null && line.length() > 0) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                try { length = Integer.parseInt(line.substring(colon + 1).trim()); } catch (Exception ignored) { }
            }
        }
        String body = "";
        if (length > 0 && length < 8192) {
            char[] buf = new char[length];
            int got = 0;
            while (got < length) {
                int n = in.read(buf, got, length - got);
                if (n < 0) break;
                got += n;
            }
            body = new String(buf, 0, got);
        }

        if (path.equals("/set") && method.equals("POST")) {
            String url = value(body, "url");
            renderSet(s, url);
            return;
        }
        if (path.equals("/reset")) {
            renderReset(s);
            return;
        }
        renderHome(s, null);
    }

    private void renderReset(Socket s) throws IOException {
        try {
            Source.reset(new StreamProgress());
            String ok = "已更新默认官方源（目录 " + Feed.manifest().count + " 条）";
            status.onChange(ok);
            redirect(s, "/?done=" + escape(ok));
        } catch (Exception e) {
            String err = "更新失败：" + e.getMessage();
            Log.w(TAG, err);
            status.onChange(err);
            renderHome(s, err);
        }
    }

    private void renderSet(Socket s, String url) throws IOException {
        try {
            StreamProgress progress = new StreamProgress();
            Source.install(url, progress);
            String ok = "已切换到 " + Source.label()
                    + "（目录 " + Feed.manifest().count + " 条）";
            status.onChange(ok);
            redirect(s, "/?done=" + escape(ok));
        } catch (Exception e) {
            String err = "切换失败：" + e.getMessage();
            Log.w(TAG, err);
            status.onChange(err);
            renderHome(s, err);
        }
    }

    private static String value(String body, String key) {
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            if (pair.substring(0, eq).equals(key)) {
                try {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (Exception e) {
                    return pair.substring(eq + 1);
                }
            }
        }
        return "";
    }

    // ---------------------------------------------------------------- 页面

    private void renderHome(Socket s, String error) throws IOException {
        Feed.Manifest m = Feed.manifest();
        String current = Source.root() + (Source.isDefault() ? "（官方默认）" : "（自定义）");
        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><meta charset=utf-8>")
         .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
         .append("<title>游戏盒 · 内容源</title><style>")
         .append("body{font:16px/1.6 system-ui,sans-serif;margin:0;padding:24px;background:#1b1f23;color:#d3c6aa}")
         .append("h1{font-size:20px;margin:0 0 4px}small{color:#8a8f98}")
         .append("input,button{font-size:16px;padding:10px;border-radius:8px;border:1px solid #3c4048;")
         .append("background:#22282e;color:#d3c6aa;width:100%;box-sizing:border-box}")
         .append("button{margin-top:12px;background:#a7c080;color:#1b1f23;border:0;font-weight:600}")
         .append("button.ghost{background:#2b3138;color:#d3c6aa;border:1px solid #3c4048}")
         .append(".box{margin-top:20px;padding:16px;border-radius:12px;background:#22282e}")
         .append(".err{color:#ff7b72}.ok{color:#a7c080}code{word-break:break-all}")
         .append("</style>")
         .append("<h1>游戏盒 · 内容源</h1>")
         .append("<small>").append(m.count).append(" 个游戏 · ").append(m.gameFiles.size()).append(" 个平台</small>");

        if (error != null) h.append("<p class=err>").append(escape(error)).append("</p>");

        h.append("<div class=box><div><small>当前</small><br><code>")
         .append(escape(current)).append("</code></div>")
         .append("<form method=post action=/set>")
         .append("<p><small>填一份 feed 的地址（要能取到 manifest.json.gz）</small></p>")
         .append("<input name=url placeholder='").append(escape(Source.DEFAULT_URL)).append("' value='")
         .append(Source.isDefault() ? "" : escape(Source.root())).append("'>")
         .append("<button>保存并下载</button></form>");
        h.append("<form method=get action=/reset><button class=ghost>")
         .append(Source.isDefault() ? "重下 / 更新当前目录" : "恢复默认官方源")
         .append("</button></form>");
        h.append("</div>");
        h.append("<div class=box><small>整份重下（11 个文件，约 900 KB）。")
         .append("本机的封面和已下载的游戏不受影响。</small></div>");
        respond(s, 200, h.toString());
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static void redirect(Socket s, String location) throws IOException {
        String head = "HTTP/1.1 303 See Other\r\nLocation: " + location
                + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        write(s, head.getBytes("UTF-8"));
    }

    private static void respond(Socket s, int code, String html) throws IOException {
        byte[] body = html.getBytes("UTF-8");
        String head = "HTTP/1.1 " + code + " OK\r\nContent-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
        OutputStream out = s.getOutputStream();
        out.write(head.getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private static void write(Socket s, byte[] data) throws IOException {
        OutputStream out = s.getOutputStream();
        out.write(data);
        out.flush();
    }

    private final class StreamProgress implements Source.Progress {
        @Override public void onStep(int done, int total, String name) {
            status.onChange("下载中 " + done + "/" + total + "  " + name);
        }
    }

    // ---------------------------------------------------------------- 地址

    /** 本机的局域网 IPv4；找不到返回 null。 */
    static String localIp() {
        try {
            List<NetworkInterface> all = Collections.list(NetworkInterface.getNetworkInterfaces());
            String fallback = null;
            for (NetworkInterface ni : all) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    if (a.isSiteLocalAddress()) return a.getHostAddress();
                    if (fallback == null) fallback = a.getHostAddress();
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }
}
