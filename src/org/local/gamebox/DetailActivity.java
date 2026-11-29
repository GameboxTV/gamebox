package org.local.gamebox;

import org.local.gamebox.ui.Icons;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.provider.LibretroThumbnailsProvider;
import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.scrape.GameDb;
import org.local.gamebox.scrape.GameEntry;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.HintBar;
import org.local.gamebox.ui.Notify;
import org.local.gamebox.ui.TopBar;
import org.local.gamebox.ui.Ui;

import java.io.File;

/** Game detail: big cover, metadata, actions (play/rename/refresh/delete). */
public class DetailActivity extends BaseActivity {
    private Theme theme;
    private GameEntry g;
    private ImageView cover;
    private TextView nameView, badgeView, metaView;
    private int actionFocus = 0;
    private final java.util.List<TextView> actions = new java.util.ArrayList<>();

    private int dp(int v) { return Ui.dp(v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        String rom = getIntent().getStringExtra("rom");
        Platform plat = Platform.of(getIntent().getStringExtra("emu"));
        if (plat == null) { finish(); return; }
        g = find(plat, rom);
        if (g == null) { finish(); return; }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(TopBar.build(this, theme, Icons.ARROW_BACK + "  游戏盒 / " + plat + " / " + g.displayName()),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.HORIZONTAL);
        main.setPadding(dp(40), dp(20), dp(40), dp(10));

        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(Theme.BG3);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(250), dp(334));
        main.addView(cover, clp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(36), 0, 0, 0);
        main.addView(info, new LinearLayout.LayoutParams(0, -1, 1));

        nameView = new TextView(this);
        nameView.setTextSize(26);
        nameView.setTextColor(Theme.TEXT);
        nameView.getPaint().setFakeBoldText(true);
        info.addView(nameView);

        badgeView = new TextView(this);
        badgeView.setTextSize(13);
        badgeView.setTextColor(theme.primary);
        badgeView.setPadding(0, dp(8), 0, 0);
        info.addView(badgeView);

        metaView = new TextView(this);
        metaView.setTextSize(13);
        metaView.setTextColor(Theme.TEXT2);
        metaView.setPadding(0, dp(14), 0, 0);
        metaView.setLineSpacing(dp(4), 1f);
        info.addView(metaView);

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.VERTICAL);
        acts.setPadding(0, dp(16), 0, 0);
        String[][] defs = {
                {Icons.PLAY_ARROW, "开始游戏"},
                {Icons.EDIT, "重命名"},
                {Icons.REFRESH, "刷新封面"},
                {Icons.DELETE, "删除游戏"},
        };
        for (int i = 0; i < defs.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(11), dp(16), dp(11));
            row.setFocusable(true);
            TextView ic = new TextView(this);
            ic.setTypeface(Ui.icons(this));
            ic.setText(defs[i][0]);
            ic.setTextSize(17);
            ic.setTextColor(i == 3 ? Theme.DANGER : Theme.TEXT2);
            row.addView(ic);
            TextView lb = new TextView(this);
            lb.setText("  " + defs[i][1]);
            lb.setTextSize(15);
            lb.setTextColor(i == 3 ? Theme.DANGER : Theme.TEXT);
            row.addView(lb);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { doAction(idx); }
            });
            row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) {
                    v.setBackgroundDrawable(has ? Ui.card(Theme.BG3, 8, theme.primary) : Ui.round(0x00000000, 8));
                }
            });
            acts.addView(row);
            if (i == 0) { final LinearLayout r0 = row; row.post(new Runnable() { @Override public void run() { r0.requestFocus(); } }); }
            actions.add(lb);
        }
        info.addView(acts);

        root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(HintBar.build(this, new String[][]{
                {"A", "确认"}, {"Y", "操作菜单"}, {"B", "返回"},
        }));
        setContentView(root);
        render();
    }

    private GameEntry find(Platform platform, String romPath) {
        if (platform == null || romPath == null) return null;
        for (GameEntry e : Library.scan(platform)) {
            if (e.file.getAbsolutePath().equals(romPath)) return e;
        }
        return null;
    }

    private void render() {
        nameView.setText(g.displayName());
        badgeView.setText(g.platform + "  ·  已下载");

        StringBuilder m = new StringBuilder();
        m.append("ROM    ").append(g.romBase).append(".zip\n");
        m.append("大小    ").append(g.size / 1024).append(" KB\n");
        m.append("封面    ").append("ok".equals(g.coverState) ? "已刮削"
                : ("missing".equals(g.coverState) ? "上游无封面" : "未刮削")).append("\n");
        m.append("上次游玩    ").append(g.lastPlayed > 0 ? ago(g.lastPlayed) : "从未");
        metaView.setText(m);

        cover.setImageBitmap(null);
        cover.setBackgroundColor(Theme.BG3);
        File f = LibretroThumbnailsProvider.cacheFile(g.platform, g.romBase);
        if (f.exists()) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 2;
            cover.setImageBitmap(android.graphics.BitmapFactory.decodeFile(f.getPath(), o));
        }
    }

    private static String ago(long t) {
        long min = (System.currentTimeMillis() - t) / 60000;
        if (min < 60) return min + " 分钟前";
        long h = min / 60;
        if (h < 24) return h + " 小时前";
        return (h / 24) + " 天前";
    }

    private void doAction(int i) {
        switch (i) {
            case 0:
                Library.markPlayed(g);
                Intent e = new Intent(this, EmuActivity.class);
                e.putExtra("emu", g.platform.id);
                e.putExtra("rom", g.file.getAbsolutePath());
                startActivity(e);
                break;
            case 1:
                ActionMenu.input(this, "重命名", g.displayName(), new ActionMenu.OnText() {
                    @Override public void onText(String text) {
                        g.customName = text.trim();
                        GameDb.store(g);
                        render();
                        Notify.success("已重命名");
                    }
                });
                break;
            case 2:
                new Thread(new Runnable() { @Override public void run() {
                    File cached = LibretroThumbnailsProvider.cacheFile(g.platform, g.romBase);
                    if (cached.exists()) cached.delete();
                    org.local.gamebox.ui.GameCard.clearCache();
                    boolean ok = false;
                    String msg;
                    try {
                        File f = ProviderRegistry.cover().cover(g.platform, g.romBase);
                        g.coverState = f != null ? "ok" : "missing";
                        GameDb.store(g);
                        ok = f != null;
                        msg = ok ? "封面已更新" : "没有找到封面";
                    } catch (Exception e) {
                        msg = "封面获取失败，请稍后重试";
                    }
                    final boolean got = ok;
                    final String text = msg;
                    runOnUiThread(new Runnable() { @Override public void run() {
                        render();
                        if (got) Notify.success(text); else Notify.error(text);
                    }});
                }}).start();
                break;
            case 3:
                ActionMenu.confirm(this, "删除 " + g.displayName() + "？", "删除游戏", new Runnable() {
                    @Override public void run() {
                        if (g.file.delete()) {
                            Notify.success("已删除");
                            finish();
                        } else Notify.error("删除失败");
                    }
                });
                break;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleKeyEvent(ev)) return true;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK) { finish(); return true; }
        }
        return super.dispatchKeyEvent(ev);
    }
}
