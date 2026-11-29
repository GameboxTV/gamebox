package org.local.gamebox;

import org.local.gamebox.ui.Icons;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.provider.CoverSource;
import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.provider.RomIndex;
import org.local.gamebox.provider.RomSource;
import org.local.gamebox.scrape.Files;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.HintBar;
import org.local.gamebox.ui.Notify;
import org.local.gamebox.ui.TopBar;
import org.local.gamebox.ui.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Settings: theme / content providers / storage / about. */
public class SettingsActivity extends BaseActivity {
    private Theme theme;
    private LinearLayout container;
    private final List<View> focusables = new ArrayList<>();
    private int focusIndex = 0;

    private int dp(int v) { return Ui.dp(v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(TopBar.build(this, theme, Icons.ARROW_BACK + "  游戏盒 / 设置"),
                new LinearLayout.LayoutParams(-1, -2));

        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(40), dp(4), dp(40), dp(16));
        sv.addView(container);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(HintBar.build(this, new String[][]{{"A", "确认"}, {"B", "返回"}}));
        setContentView(root);

        buildTheme();
        buildContent();
        buildProviders();
        buildStorage();
        buildAbout();

        if (!focusables.isEmpty()) {
            final View first = focusables.get(0);
            first.post(new Runnable() {
                @Override public void run() {
                    sv.scrollTo(0, 0);
                    first.requestFocus();
                }
            });
        }
    }

    private void group(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(12);
        t.setTextColor(Theme.TEXT3);
        t.setPadding(dp(4), dp(16), 0, dp(8));
        container.addView(t);
    }

    private LinearLayout rowsBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundDrawable(Ui.round(Theme.BG2, 12));
        container.addView(box, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private LinearLayout row(LinearLayout box, String icon, String label, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(13), dp(18), dp(13));
        TextView ic = new TextView(this);
        ic.setTypeface(Ui.icons(this));
        ic.setText(icon);
        ic.setTextSize(17);
        ic.setTextColor(Theme.TEXT2);
        row.addView(ic);
        TextView lb = new TextView(this);
        lb.setText("  " + label);
        lb.setTextSize(15);
        lb.setTextColor(Theme.TEXT);
        row.addView(lb, new LinearLayout.LayoutParams(0, -2, 1));
        if (value != null) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextSize(12);
            v.setTextColor(Theme.TEXT2);
            row.addView(v);
        }
        row.setFocusable(true);
        final View.OnClickListener c = click;
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (c != null) c.onClick(v); }
        });
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                v.setBackgroundDrawable(has ? Ui.card(Theme.BG3, 8, theme.primary) : Ui.round(0x00000000, 8));
            }
        });
        box.addView(row);
        focusables.add(row);
        return row;
    }

    private void divider(LinearLayout box) {
        View d = new View(this);
        d.setBackgroundColor(0x0DFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.setMargins(dp(18), 0, dp(18), 0);
        box.addView(d, lp);
    }

    private void buildTheme() {
        group("外观");
        LinearLayout box = rowsBox();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(13), dp(18), dp(13));
        TextView ic = new TextView(this);
        ic.setTypeface(Ui.icons(this));
        ic.setText(Icons.PALETTE);
        ic.setTextSize(17);
        ic.setTextColor(Theme.TEXT2);
        row.addView(ic);
        TextView lb = new TextView(this);
        lb.setText("  主题色");
        lb.setTextSize(15);
        lb.setTextColor(Theme.TEXT);
        row.addView(lb, new LinearLayout.LayoutParams(0, -2, 1));

        for (int i = 0; i < Theme.NAMES.length; i++) {
            final int idx = i;
            TextView sw = new TextView(this);
            sw.setText("");
            Theme t = Theme.at(i);
            sw.setBackgroundDrawable(i == theme.index
                    ? Ui.card(t.primary, 18, 0xFFFFFFFF)
                    : Ui.round(t.primary, 18));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(28), dp(28));
            slp.setMargins(dp(6), 0, 0, 0);
            row.addView(sw, slp);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Theme.save(SettingsActivity.this, idx);
                    Notify.info("主题已切换：" + Theme.LABELS[idx]);
                    recreate();
                }
            });
            sw.setFocusable(false);
        }
        row.setFocusable(true);
        focusables.add(row);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ActionMenu.Item[] items = new ActionMenu.Item[Theme.NAMES.length];
                for (int i = 0; i < Theme.NAMES.length; i++)
                    items[i] = new ActionMenu.Item(Icons.PALETTE, Theme.LABELS[i] + (i == theme.index ? "  ✓" : ""));
                ActionMenu.show(SettingsActivity.this, "选择主题色", items, new ActionMenu.OnPick() {
                    @Override public void onPick(int i) {
                        Theme.save(SettingsActivity.this, i);
                        recreate();
                        Notify.info("主题已切换：" + Theme.LABELS[i]);
                    }
                });
            }
        });
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                v.setBackgroundDrawable(has ? Ui.card(Theme.BG3, 8, theme.primary) : Ui.round(0x00000000, 8));
            }
        });
        box.addView(row);
    }

    private void buildContent() {
        group("内容");
        LinearLayout box = rowsBox();
        row(box, Icons.REFRESH, "重新刮削全部", "封面与元数据", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Notify.info("开始重新刮削…");
                new Thread(new Runnable() { @Override public void run() {
                    final int n = Library.scanAll().size();
                    // 只清主机平台的库：街机没封面可刮，清了会把用户重命名丢光
                    for (Platform p : Platform.consoles()) {
                        File db = Files.db(p);
                        if (db.exists()) db.delete();
                    }
                    org.local.gamebox.scrape.Library.scrapeAsync(Library.scanAll(), null);
                    runOnUiThread(new Runnable() { @Override public void run() {
                        Notify.success("已开始刮削 " + n + " 个游戏");
                    }});
                }}).start();
            }
        });
        divider(box);
        // 目录是随包带的索引，没有「同步」这回事 —— 这里只重新读一遍并按平台报数，
        // 以前它一个网络请求都不发，却提示「目录同步完成」。
        row(box, Icons.SYNC, "校验下载目录", "重读随包索引", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Notify.info("正在重读目录…");
                new Thread(new Runnable() { @Override public void run() {
                    try {
                        final StringBuilder detail = new StringBuilder();
                        int total = 0;
                        for (Platform p : Platform.consoles()) {
                            int n = RomIndex.reload(p).size();
                            total += n;
                            if (detail.length() > 0) detail.append(" · ");
                            detail.append(p.label).append(' ').append(n);
                        }
                        final String text = "目录正常：" + total + " 个游戏（" + detail + "）";
                        runOnUiThread(new Runnable() { @Override public void run() {
                            Notify.success(text);
                        }});
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() { @Override public void run() {
                            Notify.error("目录读取失败：" + e.getMessage());
                        }});
                    }
                }}).start();
            }
        });
    }

    private void buildProviders() {
        group("内容源");
        LinearLayout box = rowsBox();
        boolean first = true;
        for (final RomSource p : ProviderRegistry.romSources()) {
            if (!first) divider(box);
            first = false;
            providerRow(box, Icons.CLOUD_DOWNLOAD, p.label(), p);
        }
        for (final CoverSource p : ProviderRegistry.coverSources()) {
            if (!first) divider(box);
            first = false;
            providerRow(box, Icons.IMAGE, p.label(), p);
        }
    }

    /** 一个内容源一行：名字 + 当场探测的延迟。两种 seam 的 probe() 长得一样。 */
    private void providerRow(LinearLayout box, String icon, String label, final Object source) {
        final LinearLayout r = row(box, icon, label, "检测中…", null);
        new Thread(new Runnable() { @Override public void run() {
            String result;
            try {
                long ms = source instanceof RomSource
                        ? ((RomSource) source).probe()
                        : ((CoverSource) source).probe();
                result = "正常 · " + ms + " ms";
            } catch (Exception e) {
                result = "不可用";
            }
            final String statusText = result;
            runOnUiThread(new Runnable() { @Override public void run() {
                TextView v = (TextView) r.getChildAt(2);
                if (v != null) {
                    v.setText(statusText);
                    v.setTextColor(statusText.startsWith("正常") ? Theme.OK : Theme.DANGER);
                }
            }});
        }}).start();
    }

    private void buildStorage() {
        group("存储");
        LinearLayout box = rowsBox();
        new Thread(new Runnable() { @Override public void run() {
            final StringBuilder counts = new StringBuilder();
            for (Platform p : Platform.all()) {
                if (counts.length() > 0) counts.append(" · ");
                counts.append(p.label).append(' ').append(Library.scan(p).size());
            }
            final long free = Files.sdcard().getFreeSpace();
            runOnUiThread(new Runnable() { @Override public void run() {
                row(box, Icons.FOLDER, "游戏目录", counts.toString(),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) { Notify.info(Files.gamesDir(Platform.FC).getParent()); }
                        });
                divider(box);
                row(box, Icons.CACHED, "封面缓存", countCovers() + " 个 · 清理", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ActionMenu.confirm(SettingsActivity.this, "清空封面缓存？下次会自动重新下载", "清空缓存", new Runnable() {
                            @Override public void run() {
                                clearCovers();
                                Notify.success("封面缓存已清空");
                                recreate();
                            }
                        });
                    }
                });
                divider(box);
                row(box, Icons.STORAGE, "可用空间", (free / 1024 / 1024 / 1024) + " GB", null);
            }});
        }}).start();
    }

    private int countCovers() {
        int n = 0;
        for (Platform p : Platform.all()) {
            File[] f = new File(Files.dataRoot(), "covers/" + p.id).listFiles();
            if (f != null) n += f.length;
        }
        return n;
    }

    private void clearCovers() {
        for (Platform p : Platform.all()) {
            File[] f = new File(Files.dataRoot(), "covers/" + p.id).listFiles();
            if (f != null) for (File x : f) x.delete();
        }
        org.local.gamebox.ui.GameCard.clearCache();
    }

    private void buildAbout() {
        group("关于");
        LinearLayout box = rowsBox();
        row(box, Icons.INFO, "游戏盒 Game Box", "v0.4", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ActionMenu.show(SettingsActivity.this, "数据来源", new ActionMenu.Item[]{
                        new ActionMenu.Item(Icons.IMAGE, "封面 libretro-thumbnails"),
                        new ActionMenu.Item(Icons.CLOUD_DOWNLOAD, "ROM archive.org"),
                        new ActionMenu.Item(Icons.SPORTS_ESPORTS, "核心 小鸡模拟器"),
                }, null);
            }
        });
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
