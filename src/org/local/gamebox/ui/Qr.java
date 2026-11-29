package org.local.gamebox.ui;

/**
 * 二维码编码器：字节模式、纠错级 L、版本 1–4（最多 78 字节）。
 *
 * 只为屏幕上那个「手机打开这个地址」服务，地址长度 20–30 字节，版本 2 就够；
 * 留到版本 4 是防长 IP + 端口 + 路径。不做汉字/混合模式，不做版本 7 以上的版本信息区。
 *
 * 掩码固定用 0：规范允许任意掩码（读端从格式信息里读它），固定下来省掉罚分计算，
 * 也省掉「为什么这张图和别人不一样」的解释成本。已和 qrencode（-l L -m 0）对拍过。
 */
public final class Qr {
    private static final int[] CAPACITY = {17, 32, 53, 78};      // 各版本 L 级的数据字节数
    private static final int[] ECC = {7, 10, 15, 20};            // 各版本 L 级的纠错码字数
    private static final int[] ALIGN = {0, 18, 22, 26};          // 版本 1 没有对齐图案

    private final int version;
    private final int size;
    private final boolean[][] dark;

    private Qr(int version) {
        this.version = version;
        this.size = version * 4 + 17;
        this.dark = new boolean[size][size];
    }

    /** 编码；太长返回 null（调用方自己退化成只显示文字）。 */
    public static Qr encode(String text) {
        byte[] data = utf8(text);
        int ver = -1;
        for (int i = 0; i < CAPACITY.length; i++) {
            if (data.length <= CAPACITY[i]) { ver = i + 1; break; }
        }
        if (ver < 0) return null;
        Qr q = new Qr(ver);
        q.build(data);
        return q;
    }

    public int size() { return size; }
    public boolean isDark(int x, int y) { return dark[y][x]; }

    // ---------------------------------------------------------------- 组装

    private void build(byte[] data) {
        int[] codewords = codewords(data);
        drawFunctionPatterns();
        drawData(codewords);
        drawFormat();
    }

    /** 数据码字 + 纠错码字（版本 1–4 的 L 级都是一个块，不需要交织）。 */
    private int[] codewords(byte[] data) {
        int cap = CAPACITY[version - 1];
        int ecc = ECC[version - 1];
        int[] d = new int[cap];

        // 模式指示符 0100（字节模式）
        int bit = 0;
        bit = putBits(d, bit, 0x4, 4);
        bit = putBits(d, bit, data.length, 8);               // 版本 1–9：字符计数 8 位
        for (byte b : data) bit = putBits(d, bit, b & 0xff, 8);

        // 结束符最多 4 位；不足一字节的补 0
        int remain = cap * 8 - bit;
        bit = putBits(d, bit, 0, Math.min(4, remain));
        if (bit % 8 != 0) bit = putBits(d, bit, 0, 8 - bit % 8);
        // 填充字节 0xEC / 0x11 交替
        for (int pad = 0xEC, i = bit / 8; i < cap; i++, pad ^= 0xEC ^ 0x11) {
            d[i] = pad;
        }

        int[] e = reedSolomon(d, ecc);
        int[] out = new int[cap + ecc];
        System.arraycopy(d, 0, out, 0, cap);
        System.arraycopy(e, 0, out, cap, ecc);
        return out;
    }

    private static int putBits(int[] out, int bit, int value, int len) {
        for (int i = len - 1; i >= 0; i--) {
            if (((value >> i) & 1) != 0) out[bit >> 3] |= 0x80 >> (bit & 7);
            bit++;
        }
        return bit;
    }

    /** GF(256) 上的 RS 纠错码字（生成多项式按 ecc 个数现算）。 */
    private static int[] reedSolomon(int[] data, int ecc) {
        int[] gen = new int[ecc];
        gen[ecc - 1] = 1;
        int root = 1;
        for (int i = 0; i < ecc; i++) {
            for (int j = 0; j < ecc; j++) {
                gen[j] = mul(gen[j], root);
                if (j + 1 < ecc) gen[j] ^= gen[j + 1];
            }
            root = mul(root, 0x02);
        }

        int[] rem = new int[ecc];
        for (int b : data) {
            int factor = (b ^ rem[0]) & 0xff;
            System.arraycopy(rem, 1, rem, 0, ecc - 1);
            rem[ecc - 1] = 0;
            for (int j = 0; j < ecc; j++) rem[j] ^= mul(gen[j], factor);
        }
        return rem;
    }

    /** GF(256) 乘法，模 0x11D。 */
    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xff;
    }

    // ---------------------------------------------------------------- 画图案

    private void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) {
            set(i, 6, i % 2 == 0);                 // 定时图案（横）
            set(6, i, i % 2 == 0);                 // 定时图案（竖）
        }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);

        int a = ALIGN[version - 1];
        if (a > 0) alignment(a, a);

        // 固定的暗模块（在定时图案右侧一格）
        set(8, size - 8, true);

        // 先占位格式信息区，避免数据写进去
        for (int i = 0; i < 9; i++) { set(8, i, false); set(i, 8, false); }
        for (int i = 0; i < 8; i++) { set(8, size - 1 - i, false); set(size - 1 - i, 8, false); }
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                int d = Math.max(Math.abs(dx), Math.abs(dy));
                set(x, y, d != 2 && d != 4);
            }
        }
    }

    private void alignment(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int d = Math.max(Math.abs(dx), Math.abs(dy));
                set(cx + dx, cy + dy, d != 1);
            }
        }
    }

    /** 数据按 zigzag 从右下往上填，两列一组，跳过第 6 列（竖向定时图案）。 */
    private void drawData(int[] codewords) {
        int bit = 0;
        int total = codewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (reserved(x, y)) continue;
                    boolean on = false;
                    if (bit < total) {
                        on = ((codewords[bit >> 3] >> (7 - (bit & 7))) & 1) != 0;
                        bit++;
                    }
                    // 掩码 0：(x + y) % 2 == 0
                    if ((x + y) % 2 == 0) on = !on;
                    set(x, y, on);
                }
            }
        }
    }

    /** 已经画过功能图案的位置不写数据。 */
    private boolean reserved(int x, int y) {
        if (x < 9 && y < 9) return true;                                  // 左上角（含格式信息）
        if (x >= size - 8 && y < 9) return true;                           // 右上角
        if (x < 9 && y >= size - 8) return true;                           // 左下角
        if (x == 6 || y == 6) return true;                                 // 定时图案
        int a = ALIGN[version - 1];
        if (a > 0 && Math.abs(x - a) <= 2 && Math.abs(y - a) <= 2) return true;  // 对齐图案
        return false;
    }

    /** 格式信息：纠错级 L(01) + 掩码 0(000)，BCH(15,5) + 固定异或。 */
    private void drawFormat() {
        int data = (0x01 << 3) | 0;          // L 级 + 掩码 0
        int bits = data << 10;
        for (int i = 14; i >= 10; i--) {
            if (((bits >> i) & 1) != 0) bits ^= 0x537 << (i - 10);
        }
        int value = ((data << 10) | bits) ^ 0x5412;

        for (int i = 0; i <= 5; i++) set(8, i, bit(value, i));
        set(8, 7, bit(value, 6));
        set(8, 8, bit(value, 7));
        set(7, 8, bit(value, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(value, i));

        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(value, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(value, i));
    }

    private static boolean bit(int value, int i) { return ((value >> i) & 1) != 0; }

    private void set(int x, int y, boolean on) {
        if (x >= 0 && y >= 0 && x < size && y < size) dark[y][x] = on;
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (Exception e) {
            return s.getBytes();
        }
    }
}
