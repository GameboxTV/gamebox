package org.local.gamebox;

import org.local.gamebox.feed.FeedGame;
import org.local.gamebox.scrape.GameEntry;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Flash 游戏的按键映射：**键码对键码**，没有名字，没有词表。
 *
 * <p>feed 里是一组一组的数组：{@code "1P": [[游戏键, 设备键], …]}。
 * 左边是游戏自己认的键码（它监听的那个键盘键），右边是我们设备发出来的键码。
 *
 * <p>玩家号（0=1P, 1=2P）由运行时按**手柄设备的枚举下标**算出（第 0 个手柄=1P），
 * 与 RetroArch（`[设备索引].cfg`）/ Dolphin 一致；两个同型号手柄靠下标区分。
 *
 * <p>输出给运行时的是三元组 {@code [player, src, dst, …]}。
 */
public final class Controls {

    public static final String[] PLAYERS = {"1P", "2P"};

    /**
     * feed 没写 {@code controls} 时的兜底 1P 模板：常用动作键默认绑到手柄按钮，
     * WASD 留 0（未绑定，不抢方向键透传；玩家打开键位弹窗可随时绑定）。
     */
    private static final int[][] DEFAULT_1P = {
            {62, 96},   // SPACE -> BUTTON_A
            {54, 97},   // Z -> BUTTON_B
            {52, 99},   // X -> BUTTON_X
            {31, 100},  // C -> BUTTON_Y
            {66, 102},  // ENTER -> BUTTON_L1
            {59, 103},  // SHIFT_LEFT -> BUTTON_R1
            {51, 0},    // W -> unbound
            {47, 0},    // S -> unbound
            {29, 0},    // A -> unbound
            {32, 0},    // D -> unbound
    };

    private Controls() {
    }

    /** feed 的映射 + 玩家改过的映射（玩家优先，按游戏键覆盖）。 */
    public static Map<String, int[][]> remap(FeedGame feed, GameEntry g) {
        Map<String, int[][]> out = new LinkedHashMap<>();
        if (feed != null && feed.remap != null && !feed.remap.isEmpty()) {
            for (Map.Entry<String, int[][]> e : feed.remap.entrySet()) {
                out.put(e.getKey(), copy(e.getValue()));
            }
        } else {
            out.put("1P", copy(DEFAULT_1P));
        }
        if (g != null && g.remap != null) {
            for (Map.Entry<String, int[][]> e : g.remap.entrySet()) {
                int[][] base = out.get(e.getKey());
                if (base == null) continue;      // feed 没有这个玩家分区：玩家加不出来
                out.put(e.getKey(), merge(base, e.getValue()));
            }
        }
        return out;
    }

    /** 用 over 里的 (游戏键 -> 设备键) 覆盖 base；over 里 feed 没有的游戏键忽略。 */
    private static int[][] merge(int[][] base, int[][] over) {
        int[][] out = copy(base);
        for (int[] pair : over) {
            if (pair == null || pair.length < 2) continue;
            for (int[] row : out) {
                if (row[0] == pair[0]) {
                    row[1] = pair[1];            // 同一个游戏键出现多组时只改第一组
                    break;
                }
            }
        }
        return out;
    }

    private static int[][] copy(int[][] a) {
        int[][] out = new int[a.length][];
        for (int i = 0; i < a.length; i++) out[i] = a[i].clone();
        return out;
    }

    /** 玩家改一个键：写进本地 diff（同一个游戏键只留一组）。 */
    public static void bind(GameEntry g, String player, int gameKey, int devKey) {
        if (g == null || gameKey <= 0 || devKey <= 0) return;
        if (g.remap == null) g.remap = new LinkedHashMap<>();
        int[][] cur = g.remap.get(player);
        if (cur == null) cur = new int[0][];
        int[][] tmp = new int[cur.length + 1][];
        int n = 0;
        boolean replaced = false;
        for (int[] pair : cur) {
            if (pair[0] == gameKey) {
                tmp[n++] = new int[]{gameKey, devKey};
                replaced = true;
            } else {
                tmp[n++] = pair;
            }
        }
        if (!replaced) tmp[n++] = new int[]{gameKey, devKey};
        int[][] out = new int[n][];
        System.arraycopy(tmp, 0, out, 0, n);
        g.remap.put(player, out);
    }

    /** 这个游戏是不是双人（有 2P 分区就是）。 */
    public static int players(FeedGame feed, GameEntry g) {
        return remap(feed, g).containsKey("2P") ? 2 : 1;
    }

    /** 运行时用：三元组 [player, src(设备键), dst(游戏键), …]；没有就是 null（透传）。 */
    public static int[] keymap(FeedGame feed, GameEntry g) {
        Map<String, int[][]> map = remap(feed, g);
        int total = 0;
        for (int[][] pairs : map.values()) total += pairs.length * 3;
        if (total == 0) return null;
        int[] out = new int[total];
        int n = 0;
        for (int player = 0; player < PLAYERS.length; player++) {
            int[][] table = map.get(PLAYERS[player]);
            if (table == null) continue;
            for (int[] pair : table) {
                if (pair[0] <= 0 || pair[1] <= 0) continue;
                out[n++] = player;
                out[n++] = pair[1];              // src: 设备键
                out[n++] = pair[0];              // dst: 游戏键
            }
        }
        if (n == 0) return null;
        if (n == out.length) return out;
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    /** 110 -> BUTTON_MODE（列表里省地方）。 */
    public static String shortName(int code) {
        String n = android.view.KeyEvent.keyCodeToString(code);
        return n.startsWith("KEYCODE_") ? n.substring(8) : n;
    }
}
