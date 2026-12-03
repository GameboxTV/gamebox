package org.local.gamebox;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.FeedGame;
import org.local.gamebox.scrape.GameEntry;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.Icons;
import org.local.gamebox.ui.Ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 「键位」Dialog：居中暗色弹窗，支持滚动与 ←/→ (L1/R1) 切换 1P/2P。
 *
 * <p>照开源模拟器的做法（RetroArch 的 bind dialog / PPSSPP 的 "Map Key"）：
 *
 * <ol>
 *   <li>每行只显示「原始游戏键 → 手柄映射键」；选中某行按 A 进入录制态；
 *   <li>录制态下<b>下一个 key-down</b>（{@code repeatCount == 0}）直接写入绑定；
 *   <li>录制态 5 秒无输入或按返回取消；
 *   <li>支持 D-Pad / 摇杆上下滚动，←/→ 或 L1/R1 切换 1P / 2P。
 * </ol>
 */
public class KeymapDialog extends Dialog {

    /** 保存完回调：把新的三元组推给正在跑的运行时。 */
    public interface OnSaved {
        void onSaved(GameEntry game);
    }

    private static final long CAPTURE_TIMEOUT_MS = 5000L;

    private final GameEntry game;
    private final FeedGame feed;
    private final OnSaved onSaved;
    private final Theme theme;

    private final List<String> playerKeys = new ArrayList<>();
    private final List<TextView> tabViews = new ArrayList<>();
    private final MaxHeightScrollView scrollView;
    private final LinearLayout scrollContent;

    private Map<String, int[][]> remap;
    private int player = 0;

    /** 正在录制的行（在 pairs 里的下标）；-1 = 普通态。 */
    private int recording = -1;

    /** 当前玩家的映射表：一组一个 [游戏键, 设备键]。 */
    private int[][] pairs = new int[0][];

    private final Map<Integer, TextView> valueViews = new LinkedHashMap<>();
    private final List<View> rowViews = new ArrayList<>();

    /** 行下标 -> pairs 下标；-1 = 恢复默认，-2 = 完成。 */
    private final List<Integer> rowTarget = new ArrayList<>();

    private int sel = 0;
    private int stickDirY = 0;
    private int stickDirX = 0;

    private final Runnable timeout =
            new Runnable() {
                @Override
                public void run() {
                    cancelCapture();
                }
            };

    public KeymapDialog(Context c, GameEntry game, OnSaved onSaved) {
        super(c, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        Ui.init(c);
        this.game = game;
        this.onSaved = onSaved;
        this.theme = Theme.load(c);
        this.feed = Feed.of(game.platform).find(game.romBase);
        this.remap = Controls.remap(feed, game);
        initPlayerKeys();

        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int modalW = Math.min(Ui.dp(680), Math.max(Ui.dp(480), dm.widthPixels - Ui.dp(120)));
        int maxScrollH = Math.max(Ui.dp(220), Math.round(dm.heightPixels * 0.84f) - Ui.dp(136));

        FrameLayout backdrop = new FrameLayout(c);
        backdrop.setBackgroundColor(0xCC0D1014);
        backdrop.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (recording < 0) saveAndClose();
                    }
                });

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundDrawable(Ui.card(Theme.BG1, 14, Theme.BG3));
        card.setClickable(true); // 拦住点击事件，不穿透到 backdrop

        // ---- 顶栏：标题 + 1P/2P 切换胶囊 ----
        card.addView(buildHeader(c));
        card.addView(hairline(0x14FFFFFF, 0));

        // ---- 中部可滚动区 ----
        scrollView = new MaxHeightScrollView(c, maxScrollH);
        scrollView.setVerticalScrollBarEnabled(true);
        scrollView.setFocusable(false);
        scrollContent = new LinearLayout(c);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
        scrollContent.setPadding(Ui.dp(18), Ui.dp(12), Ui.dp(18), Ui.dp(12));
        scrollView.addView(scrollContent, new ViewGroup.LayoutParams(-1, -2));
        card.addView(scrollView, new LinearLayout.LayoutParams(-1, -2));

        // ---- 底栏提示 ----
        card.addView(hairline(0x14FFFFFF, 0));
        card.addView(buildFooterHints(c));

        FrameLayout.LayoutParams cardLp =
                new FrameLayout.LayoutParams(
                        modalW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        backdrop.addView(card, cardLp);
        setContentView(backdrop);

        refreshTabs();
        buildRows();
    }

    private void initPlayerKeys() {
        playerKeys.clear();
        for (String p : Controls.PLAYERS) {
            int[][] table = remap.get(p);
            if (table != null && table.length > 0) playerKeys.add(p);
        }
        if (playerKeys.isEmpty()) playerKeys.add(Controls.PLAYERS[0]);
    }

    private String currentPlayer() {
        return playerKeys.get(player);
    }

    private View buildHeader(Context c) {
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(20), Ui.dp(14), Ui.dp(20), Ui.dp(12));

        TextView icon = new TextView(c);
        icon.setTypeface(Ui.icons(c));
        icon.setText(Icons.SPORTS_ESPORTS);
        icon.setTextSize(20);
        icon.setTextColor(theme.primary);
        icon.setPadding(0, 0, Ui.dp(10), 0);
        header.addView(icon);

        TextView title = new TextView(c);
        title.setText(c.getString(R.string.keymap_title, game.displayName()));
        title.setTextSize(17);
        title.setTextColor(Theme.TEXT);
        title.getPaint().setFakeBoldText(true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout tabs = new LinearLayout(c);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabViews.clear();
        for (int i = 0; i < playerKeys.size(); i++) {
            final int idx = i;
            TextView tab = new TextView(c);
            tab.setText(playerKeys.get(i));
            tab.setTextSize(13);
            tab.getPaint().setFakeBoldText(true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(Ui.dp(14), Ui.dp(5), Ui.dp(14), Ui.dp(5));
            tab.setClickable(true);
            tab.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            switchPlayer(idx);
                        }
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) lp.leftMargin = Ui.dp(8);
            tabs.addView(tab, lp);
            tabViews.add(tab);
        }
        header.addView(tabs);
        return header;
    }

    private void refreshTabs() {
        for (int i = 0; i < tabViews.size(); i++) {
            TextView tab = tabViews.get(i);
            boolean active = i == player;
            if (active) {
                tab.setBackgroundDrawable(Ui.round(theme.primary, 16));
                tab.setTextColor(theme.onPrimary);
            } else {
                tab.setBackgroundDrawable(Ui.card(Theme.BG2, 16, Theme.BG3));
                tab.setTextColor(Theme.TEXT2);
            }
        }
    }

    private void switchPlayer(int target) {
        if (playerKeys.size() <= 1) return;
        int next = (target % playerKeys.size() + playerKeys.size()) % playerKeys.size();
        if (next == player) return;
        cancelCapture();
        player = next;
        refreshTabs();
        buildRows();
    }

    private View buildFooterHints(Context c) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(20), Ui.dp(10), Ui.dp(20), Ui.dp(10));
        bar.setBackgroundDrawable(roundBottom(Theme.BG0, 14));

        addHint(bar, c, "A", c.getString(R.string.keymap_change), Theme.KEY_A);
        if (playerKeys.size() > 1) {
            addHint(bar, c, "←/→", c.getString(R.string.keymap_switch_player), Theme.KEY_NEUTRAL);
        }
        addHint(bar, c, "X", c.getString(R.string.keymap_restore), Theme.KEY_X);
        addHint(bar, c, "B", c.getString(R.string.keymap_save_back), Theme.KEY_B);
        return bar;
    }

    private static void addHint(LinearLayout bar, Context c, String key, String label, int color) {
        TextView k = new TextView(c);
        k.setText(key);
        k.setTextSize(11);
        k.setTextColor(0xFFFFFFFF);
        k.getPaint().setFakeBoldText(true);
        k.setBackgroundDrawable(Ui.round(color, 10));
        k.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        bar.addView(k);

        TextView l = new TextView(c);
        l.setText(" " + label + "   ");
        l.setTextSize(12);
        l.setTextColor(Theme.TEXT2);
        bar.addView(l);
    }

    private static GradientDrawable roundBottom(int color, int radiusDp) {
        float r = Ui.dp(radiusDp);
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadii(new float[] {0, 0, 0, 0, r, r, r, r});
        return d;
    }

    private View hairline(int color, int horizontalMarginDp) {
        View d = new View(getContext());
        d.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        if (horizontalMarginDp > 0) {
            int m = Ui.dp(horizontalMarginDp);
            lp.setMargins(m, 0, m, 0);
        }
        d.setLayoutParams(lp);
        return d;
    }

    /** 标定框：选中行 BG3 底 + 主题色描边（与 ActionMenu / SettingsActivity 一致）。 */
    private void highlight() {
        for (int i = 0; i < rowViews.size(); i++) {
            rowViews.get(i)
                    .setBackgroundDrawable(
                            i == sel
                                    ? Ui.card(Theme.BG3, 8, theme.primary)
                                    : Ui.round(0x00000000, 8));
        }
    }

    private void ensureVisible(final View row) {
        if (row == null) return;
        scrollView.post(
                new Runnable() {
                    @Override
                    public void run() {
                        int top = 0;
                        View cur = row;
                        while (cur != null && cur != scrollContent) {
                            top += cur.getTop();
                            Object p = cur.getParent();
                            cur = p instanceof View ? (View) p : null;
                        }
                        int bottom = top + row.getHeight();
                        int scrollY = scrollView.getScrollY();
                        int height = scrollView.getHeight();
                        int pad = Ui.dp(10);
                        if (top - pad < scrollY) {
                            scrollView.smoothScrollTo(0, Math.max(0, top - pad));
                        } else if (bottom + pad > scrollY + height) {
                            scrollView.smoothScrollTo(0, bottom + pad - height);
                        }
                    }
                });
    }

    /** 建一次：按键行组 + 底部操作组（恢复默认 / 完成）。之后录键只改右侧胶囊文本。 */
    private void buildRows() {
        Context c = getContext();
        scrollContent.removeAllViews();
        rowViews.clear();
        rowTarget.clear();
        valueViews.clear();
        sel = 0;

        int[][] table = remap.get(currentPlayer());
        pairs = table != null ? table : new int[0][];

        LinearLayout bindingsBox = new LinearLayout(c);
        bindingsBox.setOrientation(LinearLayout.VERTICAL);
        bindingsBox.setBackgroundDrawable(Ui.round(Theme.BG2, 10));
        bindingsBox.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        scrollContent.addView(bindingsBox, new LinearLayout.LayoutParams(-1, -2));

        for (int i = 0; i < pairs.length; i++) {
            if (i > 0) bindingsBox.addView(hairline(0x0DFFFFFF, 10));
            final int idx = i;
            LinearLayout row = bindingRowView(c, i, Controls.shortName(pairs[i][0]));
            rowTarget.add(i);
            rowViews.add(row);
            bindingsBox.addView(row, new LinearLayout.LayoutParams(-1, -2));
            row.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            sel = rowViews.indexOf(v);
                            highlight();
                            ensureVisible(v);
                            startCapture(idx);
                        }
                    });
        }

        LinearLayout actionsBox = new LinearLayout(c);
        actionsBox.setOrientation(LinearLayout.VERTICAL);
        actionsBox.setBackgroundDrawable(Ui.round(Theme.BG2, 10));
        actionsBox.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(-1, -2);
        actLp.topMargin = Ui.dp(10);
        scrollContent.addView(actionsBox, actLp);

        LinearLayout reset =
                actionRowView(
                        c,
                        Icons.RESTORE,
                        c.getString(R.string.keymap_restore),
                        c.getString(R.string.keymap_reset_hint, currentPlayer()),
                        false);
        reset.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        resetCurrentPlayer();
                    }
                });
        actionsBox.addView(reset, new LinearLayout.LayoutParams(-1, -2));
        rowTarget.add(-1);
        rowViews.add(reset);

        actionsBox.addView(hairline(0x0DFFFFFF, 10));

        LinearLayout done =
                actionRowView(
                        c,
                        Icons.CHECK_CIRCLE,
                        c.getString(R.string.keymap_done),
                        c.getString(R.string.keymap_back_to_game),
                        true);
        done.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        saveAndClose();
                    }
                });
        actionsBox.addView(done, new LinearLayout.LayoutParams(-1, -2));
        rowTarget.add(-2);
        rowViews.add(done);

        refreshValues();
        highlight();
        scrollView.post(
                new Runnable() {
                    @Override
                    public void run() {
                        scrollView.scrollTo(0, 0);
                    }
                });
    }

    private LinearLayout bindingRowView(Context c, int key, String srcKeyName) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(14), Ui.dp(9), Ui.dp(14), Ui.dp(9));
        row.setClickable(true);

        TextView srcCap = new TextView(c);
        srcCap.setText(srcKeyName);
        srcCap.setTextSize(13);
        srcCap.setTextColor(Theme.TEXT);
        srcCap.getPaint().setFakeBoldText(true);
        srcCap.setGravity(Gravity.CENTER);
        srcCap.setMinWidth(Ui.dp(56));
        srcCap.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(4));
        srcCap.setBackgroundDrawable(Ui.card(Theme.BG0, 6, 0x22FFFFFF));
        row.addView(srcCap);

        TextView arrow = new TextView(c);
        arrow.setText("→");
        arrow.setTextSize(14);
        arrow.setTextColor(Theme.TEXT3);
        arrow.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        row.addView(arrow);

        row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView value = new TextView(c);
        value.setTextSize(13);
        value.getPaint().setFakeBoldText(true);
        value.setGravity(Gravity.CENTER);
        value.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(4));
        row.addView(value);
        valueViews.put(key, value);
        return row;
    }

    private LinearLayout actionRowView(
            Context c, String iconGlyph, String label, String sub, boolean accent) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        row.setClickable(true);

        TextView ic = new TextView(c);
        ic.setTypeface(Ui.icons(c));
        ic.setText(iconGlyph);
        ic.setTextSize(17);
        ic.setTextColor(accent ? theme.primary : Theme.TEXT2);
        ic.setPadding(0, 0, Ui.dp(10), 0);
        row.addView(ic);

        TextView lb = new TextView(c);
        lb.setText(label);
        lb.setTextSize(14);
        lb.setTextColor(accent ? theme.primary : Theme.TEXT);
        lb.getPaint().setFakeBoldText(accent);
        row.addView(lb, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView right = new TextView(c);
        right.setText(sub);
        right.setTextSize(12);
        right.setTextColor(Theme.TEXT3);
        row.addView(right);
        return row;
    }

    /** 只刷右侧映射键胶囊：录制中高亮红框，其余显示手柄键名。 */
    private void refreshValues() {
        for (Map.Entry<Integer, TextView> e : valueViews.entrySet()) {
            int idx = e.getKey();
            TextView v = e.getValue();
            if (idx >= 0 && idx == recording) {
                v.setText(v.getContext().getString(R.string.keymap_press));
                v.setTextColor(Theme.DANGER);
                v.setBackgroundDrawable(Ui.card(0x28FF5A5F, 6, Theme.DANGER));
            } else if (idx >= 0 && idx < pairs.length && pairs[idx][1] > 0) {
                v.setText(Controls.shortName(pairs[idx][1]));
                v.setTextColor(Theme.TEXT);
                v.setBackgroundDrawable(Ui.card(Theme.BG3, 6, 0));
            } else {
                v.setText("—");
                v.setTextColor(Theme.TEXT3);
                v.setBackgroundDrawable(Ui.card(Theme.BG2, 6, 0x18FFFFFF));
            }
        }
    }

    private void startCapture(int row) {
        scrollContent.removeCallbacks(timeout);
        recording = row;
        refreshValues();
        scrollContent.postDelayed(timeout, CAPTURE_TIMEOUT_MS);
    }

    private void cancelCapture() {
        if (recording < 0) return;
        scrollContent.removeCallbacks(timeout);
        recording = -1;
        refreshValues();
    }

    private void resetCurrentPlayer() {
        cancelCapture();
        if (game.remap != null) game.remap.remove(currentPlayer());
        this.remap = Controls.remap(feed, game);
        buildRows();
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (recording >= 0) return true;
        if ((ev.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK) == 0) {
            return super.onGenericMotionEvent(ev);
        }
        float y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (Math.abs(y) < 0.01f) y = ev.getAxisValue(MotionEvent.AXIS_Y);
        int dy = y < -0.5f ? -1 : (y > 0.5f ? 1 : 0);
        if (dy != stickDirY) {
            stickDirY = dy;
            if (dy != 0) moveSelection(dy);
        }

        float x = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
        if (Math.abs(x) < 0.01f) x = ev.getAxisValue(MotionEvent.AXIS_X);
        int dx = x < -0.5f ? -1 : (x > 0.5f ? 1 : 0);
        if (dx != stickDirX) {
            stickDirX = dx;
            if (dx != 0) switchPlayer(player + dx);
        }
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (recording >= 0) {
            // 录制态：下一个 key-down 就是绑定值（只认 down/repeat0，避开"确认键"的 up）
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                int code = ev.getKeyCode();
                if (code == KeyEvent.KEYCODE_BACK) { // 取消本次录制
                    cancelCapture();
                    return true;
                }
                if (code != KeyEvent.KEYCODE_BUTTON_MODE // 菜单键/模式键不参与绑定
                        && code != KeyEvent.KEYCODE_MENU
                        && code != KeyEvent.KEYCODE_BUTTON_SELECT) {
                    bind(recording, code);
                }
                return true;
            }
            return true;
        }
        if (ev.getAction() == KeyEvent.ACTION_UP) {
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_BACK
                    || code == KeyEvent.KEYCODE_BUTTON_B
                    || code == KeyEvent.KEYCODE_DPAD_UP
                    || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT
                    || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_BUTTON_L1
                    || code == KeyEvent.KEYCODE_BUTTON_R1
                    || code == KeyEvent.KEYCODE_BUTTON_X
                    || code == KeyEvent.KEYCODE_DPAD_CENTER
                    || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_BUTTON_A) {
                return true;
            }
            return super.dispatchKeyEvent(ev);
        }
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B) {
                if (ev.getRepeatCount() == 0) saveAndClose();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                moveSelection(code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_BUTTON_L1) {
                if (ev.getRepeatCount() == 0) switchPlayer(player - 1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_BUTTON_R1) {
                if (ev.getRepeatCount() == 0) switchPlayer(player + 1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_X) {
                if (ev.getRepeatCount() == 0) resetCurrentPlayer();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER
                    || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_BUTTON_A) {
                if (ev.getRepeatCount() == 0) activateSel();
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    private void moveSelection(int delta) {
        if (rowViews.isEmpty()) return;
        int next = Math.max(0, Math.min(rowViews.size() - 1, sel + delta));
        if (next == sel) return;
        sel = next;
        highlight();
        ensureVisible(rowViews.get(sel));
    }

    private void bind(int row, int code) {
        if (row < 0 || row >= pairs.length) return;
        Controls.bind(game, currentPlayer(), pairs[row][0], code);
        scrollContent.removeCallbacks(timeout);
        recording = -1;
        this.remap = Controls.remap(feed, game);
        int[][] table = remap.get(currentPlayer());
        pairs = table != null ? table : new int[0][];
        refreshValues(); // 就地更新，不重建
    }

    private void activateSel() {
        if (sel < 0 || sel >= rowTarget.size()) return;
        int key = rowTarget.get(sel);
        if (key == -1) {
            resetCurrentPlayer();
        } else if (key == -2) {
            saveAndClose();
        } else {
            startCapture(key);
        }
    }

    private void saveAndClose() {
        cancelCapture();
        Library.save(game);
        if (onSaved != null) onSaved.onSaved(game);
        dismiss();
    }

    /** 高度上限夹紧的 ScrollView：短列表贴合内容，长列表内部平稳滚动。 */
    private static final class MaxHeightScrollView extends ScrollView {
        private final int maxH;

        MaxHeightScrollView(Context context, int maxH) {
            super(context);
            this.maxH = maxH;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int hMode = MeasureSpec.getMode(heightMeasureSpec);
            int hSize = MeasureSpec.getSize(heightMeasureSpec);
            int capped = hMode == MeasureSpec.UNSPECIFIED ? maxH : Math.min(hSize, maxH);
            super.onMeasure(
                    widthMeasureSpec, MeasureSpec.makeMeasureSpec(capped, MeasureSpec.AT_MOST));
        }
    }
}
