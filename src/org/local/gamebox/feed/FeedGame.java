package org.local.gamebox.feed;

import org.local.gamebox.Platform;

/**
 * 一条目录条目：身份 + 下载方式。
 *
 * 只有 {@link Feed} 会构造它。字段解析完就不再变，除了 search() 临时写进去的
 * score（省一次装箱分配，这个盒子每次按键要过 2500 条）。
 *
 * 注意 name 与 file 不是一回事：name 是**身份**（No-Intro 规范名，不带扩展名），
 * file 是**落盘文件名**（由 URL 末段决定，通常是 name + ".zip"）。
 *
 * 条目里没有任何人类可读的名字 —— 名字全在 feed 的 i18n 段（见 Feed.displayName）。
 */
public final class FeedGame {
    public Platform platform;
    /** 规范名：身份的另一半，也是 i18n 的键。不带扩展名。 */
    public String name;
    /** 下载地址，按顺序试（镜像）。 */
    public String[] urls;
    /** 容器的 crc32（8 位小写十六进制），没有则 null。 */
    public String crc32;
    /** 容器字节数，0 = 不知道。 */
    public long size;

    /** 包内 ROM 的文件名 / crc32 / 字节数，没有 DAT 的条目全为 null / 0。 */
    public String romFile;
    public String romCrc32;
    public long romSize;

    /** 封面图地址（生成期算好的），没有封面则 null。 */
    public String cover;

    /** search() 的临时排序键。 */
    int score;

    private String file;

    /**
     * 落盘文件名：URL 末段（百分号解码），取不到才退回 name + ".zip"。
     * 容器格式由发布者决定，App 不改名 —— 改了就得靠后缀猜怎么解包。
     */
    public String fileName() {
        if (file == null) {
            String f = null;
            if (urls != null && urls.length > 0) f = lastSegment(urls[0]);
            if (f == null || f.length() == 0) f = name + ".zip";
            file = f;
        }
        return file;
    }

    private static String lastSegment(String url) {
        int q = url.indexOf('?');
        if (q >= 0) url = url.substring(0, q);
        int hash = url.indexOf('#');
        if (hash >= 0) url = url.substring(0, hash);
        int slash = url.lastIndexOf('/');
        String seg = slash >= 0 ? url.substring(slash + 1) : url;
        return decode(seg);
    }

    /** 只解 %XX。不用 URLDecoder：它会把 "+" 变成空格，而 URL 里的 "+" 是加号。 */
    private static String decode(String s) {
        if (s.indexOf('%') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = hex(s.charAt(i + 1)), lo = hex(s.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    b.append((char) (hi * 16 + lo));
                    i += 2;
                    continue;
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    @Override public String toString() { return platform + "/" + name; }
}
