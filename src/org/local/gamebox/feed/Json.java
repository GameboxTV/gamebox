package org.local.gamebox.feed;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 手写的 JSON 扫描器：只为读 feed 存在。
 *
 * <p>---- 为什么不用 android.util.JsonReader ---- 实测（EC6108V9C，Cortex-A7）：4.4 MB 的 feed，JsonReader 走一遍
 * token 要 **2.5 秒**， 其中 0 毫秒花在"建对象"上 —— 全是它自己的开销：经 InputStreamReader 逐字符解码 UTF-8， 而且每个字段名都 `new
 * String`（9892 条 × 6 个字段名 ≈ 6 万次小分配）。 换成"整块读进 byte[] + 按字节扫"之后，同样的活是百毫秒级：字段名直接和已知键比字节， 只有真要保留的值才分配
 * String（走 `new String(bytes, UTF-8)` 的原生快路径）。
 *
 * <p>---- 边界 ---- 只认标准 JSON（RFC 8259）：对象/数组/字符串/数字/true/false/null，转义按规范处理。 不校验重复键、不保证深拷贝语义 —— feed
 * 是我们自己生成的，够用。
 */
final class Json {
    private final byte[] b;
    private final int n;
    private int i;

    private Json(byte[] bytes) {
        this.b = bytes;
        this.n = bytes.length;
    }

    /** 把流整个读进来（调用方已经 gunzip 过）。 */
    static Json read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
        byte[] buf = new byte[1 << 16];
        int k;
        while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
        in.close();
        return new Json(out.toByteArray());
    }

    int size() {
        return n;
    }

    // ---------------------------------------------------------------- 结构

    /** 跳过空白，看一眼下一个字符（不消费）。 */
    byte peek() {
        while (i < n) {
            byte c = b[i];
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                i++;
                continue;
            }
            return c;
        }
        return 0;
    }

    void expect(char c) throws IOException {
        if (peek() != c) throw err("expected " + c);
        i++;
    }

    /** peek() == close 时吃掉并返回 true（用于 "trailing data"）。 */
    boolean closed(char close) {
        if (peek() == close) {
            i++;
            return true;
        }
        return false;
    }

    /** 值后面：有逗号就吃掉，没有就是到结尾了。 */
    void commaUnlessEnd() {
        if (peek() == ',') i++;
    }

    // ---------------------------------------------------------------- 键

    /** 读一个键（含冒号），和候选逐个比对，返回命中的下标；没命中返回 -1。 不分配字符串：键按字节比 ASCII 名字。 */
    int keyOf(String[] names) throws IOException {
        peek();
        if (b[i] != '"') throw err("expected key");
        i++;
        int start = i;
        boolean esc = false;
        while (i < n) {
            byte c = b[i];
            if (c == '\\') {
                esc = true;
                i += 2;
                continue;
            }
            if (c == '"') break;
            i++;
        }
        int len = i - start;
        i++;
        peek();
        if (b[i] != ':') throw err("expected :");
        i++;
        if (!esc) {
            for (int k = 0; k < names.length; k++) {
                if (asciiEquals(start, len, names[k])) return k;
            }
            return -1;
        }
        String s = new String(b, start, len, StandardCharsets.UTF_8);
        for (int k = 0; k < names.length; k++) if (names[k].equals(s)) return k;
        return -1;
    }

    /** 读一个任意键（i18n 的名字表 / 语言 tag 用），必须分配。会把冒号一起吃掉。 */
    String key() throws IOException {
        String s = string();
        peek();
        if (b[i] != ':') throw err("expected :");
        i++;
        return s;
    }

    private boolean asciiEquals(int off, int len, String s) {
        if (s.length() != len) return false;
        for (int k = 0; k < len; k++) {
            char c = s.charAt(k);
            if (c > 127 || b[off + k] != (byte) c) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- 值

    String string() throws IOException {
        peek();
        if (b[i] != '"') throw err("expected string");
        i++;
        int start = i;
        boolean esc = false;
        while (i < n) {
            byte c = b[i];
            if (c == '\\') {
                esc = true;
                i += 2;
                continue;
            }
            if (c == '"') break;
            i++;
        }
        int len = i - start;
        i++;
        if (!esc) return new String(b, start, len, StandardCharsets.UTF_8);
        return unescape(start, len);
    }

    /** 有转义时才走这里：把非转义段照常解码，转义逐个处理。 */
    private String unescape(int start, int len) throws IOException {
        StringBuilder sb = new StringBuilder(len);
        int runStart = start;
        int end = start + len;
        int p = start;
        while (p < end) {
            if (b[p] != '\\') {
                p++;
                continue;
            }
            if (p > runStart)
                sb.append(new String(b, runStart, p - runStart, StandardCharsets.UTF_8));
            p++; // 跳过反斜杠
            if (p >= end) throw err("truncated escape");
            byte c = b[p++];
            switch (c) {
                case '"':
                    sb.append('"');
                    break;
                case '\\':
                    sb.append('\\');
                    break;
                case '/':
                    sb.append('/');
                    break;
                case 'b':
                    sb.append('\b');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 't':
                    sb.append('\t');
                    break;
                case 'u':
                    if (p + 4 > end) throw err("truncated \\u");
                    int v = 0;
                    for (int k = 0; k < 4; k++) v = v * 16 + hex(b[p++]);
                    sb.append((char) v);
                    break;
                default:
                    throw err("unknown escape \\" + (char) c);
            }
            runStart = p;
        }
        if (end > runStart)
            sb.append(new String(b, runStart, end - runStart, StandardCharsets.UTF_8));
        return sb.toString();
    }

    private int hex(byte c) throws IOException {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        throw err("bad \\u escape");
    }

    /** 整数（feed 里的 size 之类；负号与小数顺带兼容）。 */
    long number() throws IOException {
        peek();
        boolean neg = false;
        if (b[i] == '-') {
            neg = true;
            i++;
        }
        long v = 0;
        boolean any = false, frac = false;
        while (i < n) {
            byte c = b[i];
            if (c >= '0' && c <= '9') {
                if (!frac) v = v * 10 + (c - '0');
                any = true;
                i++;
            } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                frac = true; // 小数/指数：只吃字符，不当真
                i++;
            } else break;
        }
        if (!any) throw err("expected number");
        return neg ? -v : v;
    }

    void skip() throws IOException {
        byte c = peek();
        if (c == '"') {
            string();
            return;
        }
        if (c == '{' || c == '[') {
            int depth = 0;
            while (i < n) {
                byte d = b[i];
                if (d == '"') {
                    i++;
                    while (i < n) {
                        byte e = b[i];
                        if (e == '\\') {
                            i += 2;
                            continue;
                        }
                        i++;
                        if (e == '"') break;
                    }
                    continue;
                }
                if (d == '{' || d == '[') depth++;
                else if (d == '}' || d == ']') {
                    depth--;
                    if (depth == 0) {
                        i++;
                        return;
                    }
                }
                i++;
            }
            throw err("unclosed object");
        }
        while (i < n) {
            byte d = b[i];
            if (d == ',' || d == '}' || d == ']' || d == ' ' || d == '\n' || d == '\r' || d == '\t')
                return;
            i++;
        }
    }

    private IOException err(String what) {
        int from = Math.max(0, i - 40);
        String near = new String(b, from, Math.min(90, n - from), StandardCharsets.UTF_8);
        return new IOException("feed JSON: " + what + " @" + i + " near " + near);
    }
}
