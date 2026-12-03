package org.local.gamebox.ui;

import android.util.Log;

import org.local.gamebox.App;
import org.local.gamebox.Fail;
import org.local.gamebox.R;
import org.local.gamebox.Theme;
import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.Source;

import java.io.BufferedReader;
import java.io.IOException;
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
 * <p>为什么要网页：盒子只有遥控器，输入一个 URL 是折磨（这台机器上的输入法还会把 ASCII 当拼音吃掉）。TV Box 们的通行做法就是这个 —— 电视上显示一个地址（和二维码），
 * 手机上输入。
 *
 * <p>只在「内容源」这一屏显示的时候跑，退出就关（不常驻开端口）。 手写 HTTP 够用：源列表的增删改查加切换，就这几个入口。
 */
public final class SourceServer {
    private static final String TAG = "gamebox";
    private static final int[] PORTS = {8020, 8021, 8022, 8023};

    public interface Status {
        void onChange(String text);
    }

    private final Status status;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket socket;
    private Thread thread;
    private int port;

    public SourceServer(Status status) {
        this.status = status;
    }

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
                Log.i(TAG, "port " + p + " unavailable: " + e.getMessage());
                closeQuietly();
            }
        }
        if (socket == null) {
            running.set(false);
            port = 0;
            return false;
        }
        thread =
                new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                loop();
                            }
                        },
                        "source-server");
        thread.setDaemon(true);
        thread.start();
        Log.i(TAG, "source page listening on " + url());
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
        if (socket != null)
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        socket = null;
    }

    private void loop() {
        while (running.get()) {
            Socket client = null;
            try {
                client = socket.accept();
                handle(client);
            } catch (Exception e) {
                if (running.get()) Log.w(TAG, "source page request failed: " + e);
            } finally {
                if (client != null)
                    try {
                        client.close();
                    } catch (IOException ignored) {
                    }
            }
        }
    }

    // ---------------------------------------------------------------- 处理

    private void handle(Socket s) throws IOException {
        s.setSoTimeout(15000);
        BufferedReader in =
                new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"), 4096);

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
                try {
                    length = Integer.parseInt(line.substring(colon + 1).trim());
                } catch (Exception ignored) {
                }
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

        if (path.equals("/save") && method.equals("POST")) {
            renderSave(s, body);
            return;
        }
        if (path.equals("/delete") && method.equals("POST")) {
            renderDelete(s, body);
            return;
        }
        if (path.startsWith("/use")) {
            renderUse(s, path);
            return;
        }
        renderHome(s, null, path);
    }

    /**
     * 新增（无 id）或保存修改（有 id）。
     *
     * <p>只有「多了一条源」或「地址变了」才下载；纯改名不碰目录。
     */
    private void renderSave(Socket s, String body) throws IOException {
        int id = number(value(body, "id"));
        String name = value(body, "name");
        String url = value(body, "url");
        Source.Entry before = id > 0 ? findById(id) : null;
        String oldUrl = before == null ? null : before.url;
        Source.Entry cur = Source.current();
        boolean wasCurrent = cur != null && id > 0 && cur.id == id;
        try {
            Source.Entry e;
            if (id > 0) {
                if (!Source.update(id, name, url))
                    throw new IOException(str(R.string.source_missing));
                e = findById(id);
            } else {
                e = Source.add(name, url);
            }
            if (e == null) throw new IOException(str(R.string.source_missing));

            boolean urlChanged = oldUrl != null && !e.url.equals(oldUrl);
            if (id <= 0 || (urlChanged && wasCurrent)) {
                Source.install(e.url, new StreamProgress());
            }
            String ok =
                    id <= 0
                            ? str(R.string.source_added, Source.displayName(e))
                            : (urlChanged
                                    ? str(R.string.source_saved_url)
                                    : str(R.string.source_saved));
            status.onChange(ok);
            redirect(s, "/?done=" + escape(ok));
        } catch (Exception ex) {
            String err = str(R.string.source_save_fail, str(Fail.textOf(ex)));
            Log.w(TAG, err);
            status.onChange(err);
            renderHome(s, err);
        }
    }

    private void renderDelete(Socket s, String body) throws IOException {
        int id = number(value(body, "id"));
        String name = findById(id) == null ? "" : Source.displayName(findById(id));
        if (!Source.remove(id)) {
            renderHome(s, str(R.string.source_missing));
            return;
        }
        String ok = str(R.string.source_deleted, name);
        status.onChange(ok);
        redirect(s, "/?done=" + escape(ok));
    }

    private void renderUse(Socket s, String path) throws IOException {
        int id = number(query(path, "id"));
        Source.Entry e = findById(id);
        if (e == null) {
            renderHome(s, str(R.string.source_missing));
            return;
        }
        try {
            Source.install(e.url, new StreamProgress());
            String ok = str(R.string.source_switched, Source.displayName(e));
            status.onChange(ok);
            redirect(s, "/?done=" + escape(ok));
        } catch (Exception ex) {
            String err = str(R.string.source_switch_fail, str(Fail.textOf(ex)));
            Log.w(TAG, err);
            status.onChange(err);
            renderHome(s, err);
        }
    }

    private static Source.Entry findById(int id) {
        for (Source.Entry e : Source.all()) if (e.id == id) return e;
        return null;
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** 取查询串里的一个参数（/use?id=3）。 */
    private static String query(String path, String key) {
        int q = path.indexOf('?');
        if (q < 0) return "";
        return value(path.substring(q + 1), key);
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
        renderHome(s, error, "/");
    }

    /** 列表 / 编辑某条 / 新增，三种状态都由这一个页面渲染。 */
    private void renderHome(Socket s, String error, String path) throws IOException {
        int editId = number(query(path, "edit"));
        boolean adding = "1".equals(query(path, "new"));
        Feed.Manifest m = Feed.manifest();
        Source.Entry cur = Source.current();
        java.util.List<Source.Entry> entries = Source.all();

        // 配色跟盒子当前主题一致（选择器在设置里），危险色固定，不跟主题走
        Theme t = Theme.load(App.ctx());
        String bg1 = hex(Theme.BG1), bg2 = hex(Theme.BG2), bg3 = hex(Theme.BG3);
        String fg = hex(Theme.TEXT), dim = hex(Theme.TEXT2), line = hex(Theme.BG3);
        String accent = hex(t.primary), onAccent = hex(t.onPrimary);
        String accentBorder = argb(t.primary, 0.32f), accentDim = argb(t.primary, 0.12f);
        String danger = hex(Theme.DANGER);

        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><meta charset=utf-8>")
                .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
                .append("<title>")
                .append(str(R.string.source_page_title))
                .append("</title><style>")
                .append("*{box-sizing:border-box}")
                .append("body{margin:0;padding:22px 20px 40px;background:")
                .append(bg1)
                .append(";color:")
                .append(fg)
                .append(";-webkit-text-size-adjust:100%;")
                .append("font:16px/1.45 system-ui,-apple-system,'Noto Sans SC',sans-serif}")
                .append("h1{font-size:22px;margin:0 0 2px;font-weight:650}")
                .append(".sub{color:")
                .append(dim)
                .append(";font-size:13px;margin-bottom:16px}")
                .append(".card{background:")
                .append(bg2)
                .append(";border:1px solid transparent;border-radius:14px;")
                .append("padding:14px 16px;margin-bottom:12px}")
                .append(".card.on{border-color:")
                .append(accentBorder)
                .append("}")
                .append(".head{display:flex;align-items:center;gap:8px}")
                .append("h3{margin:0;font-size:17px;font-weight:600;flex:1;min-width:0;")
                .append("white-space:nowrap;overflow:hidden;text-overflow:ellipsis}")
                .append(".card.on h3{color:")
                .append(accent)
                .append("}")
                .append(".badge{font-size:12px;color:")
                .append(accent)
                .append(";background:")
                .append(accentDim)
                .append(";border-radius:999px;padding:2px 9px;flex:0 0 auto}")
                .append(".url{color:")
                .append(dim)
                .append(";font-size:12.5px;margin-top:3px;")
                .append("white-space:nowrap;overflow:hidden;text-overflow:ellipsis}")
                .append("a{color:inherit;text-decoration:none}")
                .append(".tap{display:block}")
                .append(".foot{display:flex;gap:8px;margin-top:12px;align-items:center}")
                .append(".spacer{flex:1}")
                .append(
                        "button,a.btn{font:inherit;font-weight:600;font-size:14px;border:0;border-radius:9px;")
                .append("padding:9px 14px;display:inline-block;cursor:pointer}")
                .append(".ghost{background:")
                .append(bg3)
                .append(";color:")
                .append(fg)
                .append(";border:1px solid ")
                .append(line)
                .append("}")
                .append(".primary{background:")
                .append(accent)
                .append(";color:")
                .append(onAccent)
                .append(";flex:1}")
                .append(".danger{background:none;color:")
                .append(danger)
                .append(";font-weight:500;padding:9px 4px}")
                .append(".add{display:block;text-align:center;color:")
                .append(accent)
                .append(";font-size:15px;font-weight:600;padding:18px 0 2px}")
                .append("label{display:block;color:")
                .append(dim)
                .append(";font-size:12px;margin:14px 0 6px}")
                .append("input{width:100%;font:inherit;color:")
                .append(fg)
                .append(";background:")
                .append(bg3)
                .append(";border:1px solid ")
                .append(line)
                .append(";border-radius:10px;padding:11px 12px}")
                .append("input:focus{outline:none;border-color:")
                .append(accent)
                .append("}")
                .append(".err{color:")
                .append(danger)
                .append(";font-size:14px;margin:0 0 12px}")
                .append(".empty{color:")
                .append(dim)
                .append(";font-size:15px;padding:6px 0 2px}")
                .append(".note{color:")
                .append(dim)
                .append(";font-size:12px;margin-top:12px}")
                .append("</style>")
                .append("<h1>")
                .append(str(R.string.source_heading))
                .append("</h1><div class=sub>")
                .append(str(R.string.source_platform_count, m.gameFiles.size()))
                .append("</div>");

        if (error != null) h.append("<div class=err>").append(escape(error)).append("</div>");

        if (entries.isEmpty()) {
            h.append("<div class=card><div class=empty>")
                    .append(str(R.string.source_empty))
                    .append("</div></div>");
        }
        for (Source.Entry e : entries) {
            boolean active = e.id == cur.id;
            if (editId == e.id) {
                h.append(editCard(e, active));
                continue;
            }
            h.append("<div class='card").append(active ? " on" : "").append("'>");
            String head =
                    "<div class=head><h3>"
                            + escape(Source.displayName(e))
                            + "</h3>"
                            + (active
                                    ? "<span class=badge>"
                                            + str(R.string.source_current)
                                            + "</span>"
                                    : "")
                            + "</div>";
            String url = "<div class=url>" + escape(Source.shortUrl(e.url)) + "</div>";
            if (active) {
                h.append(head).append(url);
            } else {
                h.append("<a class=tap href='/use?id=")
                        .append(e.id)
                        .append("'>")
                        .append(head)
                        .append(url)
                        .append("</a>");
            }
            h.append("<div class=foot><a class='btn ghost' href='/?edit=")
                    .append(e.id)
                    .append("'>")
                    .append(str(R.string.source_edit))
                    .append("</a><div class=spacer></div>");
            h.append("<form method=post action=/delete style='margin:0'>")
                    .append("<input type=hidden name=id value=")
                    .append(e.id)
                    .append(">")
                    .append("<button class=danger>")
                    .append(str(R.string.source_delete))
                    .append("</button></form>");
            h.append("</div></div>");
        }

        if (adding) {
            h.append("<div class=card style='border-color:rgba(167,192,128,.32)'>")
                    .append("<div class=head><h3>")
                    .append(str(R.string.source_add))
                    .append("</h3></div>")
                    .append("<form method=post action=/save>")
                    .append("<label>")
                    .append(str(R.string.source_name))
                    .append("</label>")
                    .append("<input name=name placeholder='")
                    .append(str(R.string.source_name_hint))
                    .append("'>")
                    .append("<label>")
                    .append(str(R.string.source_url))
                    .append("</label>")
                    .append("<input name=url placeholder='")
                    .append(escape(Source.DEFAULT_URL))
                    .append("'>")
                    .append("<div class=foot><button class=primary>")
                    .append(str(R.string.source_save))
                    .append("</button><a class='btn ghost' href='/'>")
                    .append(str(R.string.source_cancel))
                    .append("</a></div></form></div>");
        } else {
            h.append("<a class=add href='/?new=1'>")
                    .append(str(R.string.source_add))
                    .append("</a>");
        }
        respond(s, 200, h.toString());
    }

    /** 一条进入编辑态的卡片。 */
    private static String editCard(Source.Entry e, boolean active) {
        StringBuilder h = new StringBuilder();
        h.append("<div class=card")
                .append(active ? " on" : "")
                .append(">")
                .append("<div class=head><h3>")
                .append(str(R.string.source_edit_title))
                .append("</h3>")
                .append(
                        active
                                ? "<span class=badge>" + str(R.string.source_current) + "</span>"
                                : "")
                .append("</div>")
                .append("<form method=post action=/save>")
                .append("<input type=hidden name=id value=")
                .append(e.id)
                .append(">")
                .append("<label>")
                .append(str(R.string.source_name))
                .append("</label>")
                .append("<input name=name value='")
                .append(escape(e.name))
                .append("' placeholder='")
                .append(str(R.string.source_name_hint))
                .append("'>")
                .append("<label>")
                .append(str(R.string.source_url))
                .append("</label>")
                .append("<input name=url value='")
                .append(escape(e.url))
                .append("'>")
                .append("<div class=foot><button class=primary>")
                .append(str(R.string.source_save))
                .append("</button><a class='btn ghost' href='/'>")
                .append(str(R.string.source_cancel))
                .append("</a></div>")
                .append("<div class=note>")
                .append(str(R.string.source_edit_note))
                .append("</div>")
                .append("</form></div>");
        return h.toString();
    }

    /** 取一条本地化文案：网页和提示都跟盒子的语言走。 */
    private static String str(int id, Object... args) {
        android.content.Context c = App.ctx();
        return c == null ? "" : c.getString(id, args);
    }

    private static String hex(int c) {
        return String.format("#%06X", 0xFFFFFF & c);
    }

    /** #RRGGBB + alpha 百分比，给半透明强调色用。 */
    private static String argb(int c, float alpha) {
        int a = Math.round(Math.max(0f, Math.min(1f, alpha)) * 255);
        return "rgba("
                + ((c >> 16) & 0xFF)
                + ","
                + ((c >> 8) & 0xFF)
                + ","
                + (c & 0xFF)
                + ","
                + String.format("%.2f", a / 255f)
                + ")";
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static void redirect(Socket s, String location) throws IOException {
        String head =
                "HTTP/1.1 303 See Other\r\nLocation: "
                        + location
                        + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        write(s, head.getBytes("UTF-8"));
    }

    private static void respond(Socket s, int code, String html) throws IOException {
        byte[] body = html.getBytes("UTF-8");
        String head =
                "HTTP/1.1 "
                        + code
                        + " OK\r\nContent-Type: text/html; charset=utf-8\r\n"
                        + "Content-Length: "
                        + body.length
                        + "\r\nConnection: close\r\n\r\n";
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
        @Override
        public void onStep(int done, int total, String name) {
            status.onChange(str(R.string.source_downloading, done, total) + "  " + name);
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
