package org.local.gamebox.feed;

import org.local.gamebox.Platform;

/**
 * 一条目录条目：身份 + 下载方式。
 *
 * <p>只有 {@link Feed} 会构造它。字段解析完就不再变，除了 search() 临时写进去的 score（省一次装箱分配，这个盒子每次按键要过 2500 条）。
 *
 * <p>注意 name 与 file 不是一回事：name 是**身份**（No-Intro 规范名，不带扩展名）， file 是**落盘文件名**（由 URL 末段决定，通常是 name +
 * ".zip"）。
 *
 * <p>条目里没有任何人类可读的名字 —— 名字全在 feed 的 i18n 段（见 Feed.displayName）。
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

    /** 按键映射：玩家("1P"/"2P") -> 一组一组 {@code [游戏键, 设备键]}。见 docs/feed.md §4.3。 */
    public java.util.Map<String, int[][]> remap;

    /** search() 的临时排序键。 */
    int score;

    private String file;

    /**
     * 落盘文件名 = <b>name</b> + URL 末段里的扩展名（见 docs/feed.md §4.1 的合同）。
     *
     * <p>为什么不用 URL 末段当文件名：身份是 name，本地库按文件名反查 feed（names/keys）。 两者一旦不是同一个字符串，下载完之后中文名和键位就查不到了 —— 这是
     * FLASH 那几个 源（`<sha>.swf`、`game.swf`）踩过的坑。
     */
    public String fileName() {
        if (file == null) file = name + extension(urls);
        return file;
    }

    /** URL 末段的扩展名（含点）；没有就用 .zip。 */
    private static String extension(String[] urls) {
        if (urls == null || urls.length == 0) return ".zip";
        String seg = lastSegment(urls[0]);
        int dot = seg.lastIndexOf('.');
        if (dot <= 0 || dot == seg.length() - 1) return ".zip";
        return seg.substring(dot);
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

    @Override
    public String toString() {
        return platform + "/" + name;
    }
}
