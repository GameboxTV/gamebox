package org.local.gamebox;

import org.local.gamebox.ui.Icons;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.scrape.Files;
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
import java.util.ArrayList;
import java.util.List;

/** Poster-wall hall. */
public class HallActivity extends BaseActivity {
    private static final String[] PLATFORMS = {"FC", "SFC", "MD", "ARCADE"};
    private static final String[] LABELS = {"红白机", "超任", "世嘉", "街机"};

    private Theme theme;
    int platform = 0;
    private final List<GameEntry> games = new ArrayList<>();
    private org.local.gamebox.ui.CoverGridAdapter adapter;
    private GridView grid;
    private TextView detailName, detailSub;
    private LinearLayout tabsBar;
    private final List<TextView> tabs = new ArrayList<>();
    private int tabFocus = 0;
    private boolean initialFocusDone = false;
    private Handler ui;
    private volatile long scanGen = 0;

    private int dp(int v) { return Ui.dp(v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        ui = new Handler();
        ProviderRegistry.attach(getApplicationContext());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);

        root.addView(TopBar.build(this, theme, "游戏盒  GAME BOX"), new LinearLayout.LayoutParams(-1, -2));

        tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setPadding(dp(24), dp(6), dp(24), dp(10));
        for (int i = 0; i < PLATFORMS.length; i++) {
            final int idx = i;
            makeTab(LABELS[i] + " " + PLATFORMS[i], new Runnable() {
                @Override public void run() { setPlatform(idx); org.local.gamebox.ui.Selection.focusFirst(grid); }
            });
        }
        makeTab(Icons.SEARCH + "  搜索", new Runnable() {
            @Override public void run() { startActivity(new Intent(HallActivity.this, SearchActivity.class)); }
        });
        makeTab(Icons.DOWNLOAD + "  下载", new Runnable() {
            @Override public void run() { openDownloads(); }
        });
        makeTab(Icons.SETTINGS + "  设置", new Runnable() {
            @Override public void run() { startActivity(new Intent(HallActivity.this, SettingsActivity.class)); }
        });
        root.addView(tabsBar);

        adapter = new org.local.gamebox.ui.CoverGridAdapter(this, theme, games, 5);
        grid = new GridView(this);
        grid.setNumColumns(5);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(dp(16));
        grid.setPadding(dp(20), dp(6), dp(20), dp(8));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        // the box's system highlight is orange; GameCard paints its own ring
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        grid.setAdapter(adapter);
        adapter.attach(grid);
        grid.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                if (has && grid.getCount() > 0 && grid.getSelectedItemPosition() < 0) {
                    grid.setSelection(0);
                }
                org.local.gamebox.ui.Selection.sync(grid);
            }
        });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { launch(pos); }
        });
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                org.local.gamebox.ui.Selection.sync(p, pos);
                showDetail(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        grid.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent ev) {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && grid.getSelectedItemPosition() < 5) {
                    focusTab(tabFocus);
                    return true;
                }
                return false;
            }
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setPadding(dp(24), dp(8), dp(24), dp(10));
        strip.setBackgroundColor(Theme.BG0);
        detailName = new TextView(this);
        detailName.setTextSize(20);
        detailName.setTextColor(Theme.TEXT);
        detailName.getPaint().setFakeBoldText(true);
        detailSub = new TextView(this);
        detailSub.setTextSize(12);
        detailSub.setTextColor(Theme.TEXT2);
        detailSub.setPadding(0, dp(4), 0, 0);
        strip.addView(detailName);
        strip.addView(detailSub);
        root.addView(strip);

        root.addView(HintBar.build(this, new String[][]{
                {"A", "开始游戏"}, {"Y", "操作菜单"}, {"X", "下载"}, {"B", "退出"},
        }));

        setContentView(root);
        refreshTabs();
        loadGames();
        // TV convention: land on the poster wall; UP reaches the tab row
        ui.post(new Runnable() { @Override public void run() { org.local.gamebox.ui.Selection.focusFirst(grid); } });
        checkNet();
    }

    private void checkNet() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ProviderRegistry.rom().probe();
                    TopBar.setNetState(HallActivity.this, TopBar.NET_OK);
                } catch (Exception e) {
                    TopBar.setNetState(HallActivity.this, TopBar.NET_BAD);
                }
            }
        }).start();
    }

    private void makeTab(String label, final Runnable action) {
        TextView t = new TextView(this);
        t.setTypeface(Ui.icons(this));
        t.setText(label);
        t.setTextSize(15);
        t.setPadding(dp(18), dp(8), dp(18), dp(8));
        t.setFocusable(true);
        final int myIndex = tabs.size();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(10), 0);
        tabsBar.addView(t, lp);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                if (has) tabFocus = myIndex;
                refreshTabs();
            }
        });
        tabs.add(t);
    }

    private void focusTab(int i) {
        tabFocus = Math.max(0, Math.min(i, tabs.size() - 1));
        tabs.get(tabFocus).requestFocus();
        refreshTabs();
    }

    private void refreshTabs() {
        for (int i = 0; i < tabs.size(); i++) {
            TextView t = tabs.get(i);
            boolean active = i == platform;
            boolean focused = t.isFocused();
            int fill = active ? theme.primary : (focused ? Theme.BG3 : Theme.BG2);
            if (focused) {
                t.setBackgroundDrawable(Ui.card(fill, 20, active ? 0xFFFFFFFF : theme.primary));
            } else {
                t.setBackgroundDrawable(Ui.round(fill, 20));
            }
            t.setTextColor(active ? theme.onPrimary : Theme.TEXT2);
        }
    }

    void setPlatform(int p) {
        platform = p;
        tabFocus = p;
        refreshTabs();
        loadGames(true);
    }

    private void loadGames() { loadGames(false); }

    private void loadGames(final boolean focusGridAfterLoad) {
        final long gen = ++scanGen;
        detailName.setText("扫描中…");
        detailSub.setText("");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<GameEntry> found = Library.scan(PLATFORMS[platform]);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (gen != scanGen) return;
                        games.clear();
                        games.addAll(found);
                        adapter.notifyDataSetChanged();
                        View cur = getCurrentFocus();
                        if (!games.isEmpty()) {
                            showDetail(0);
                            if (focusGridAfterLoad || !initialFocusDone || cur == null
                                    || cur == getWindow().getDecorView() || cur == grid) {
                                initialFocusDone = true;
                                org.local.gamebox.ui.Selection.focusFirst(grid);
                            } else {
                                org.local.gamebox.ui.Selection.sync(grid);
                            }
                        } else {
                            detailName.setText("这个平台还没有游戏");
                            detailSub.setText("按 X 去下载，或把 zip 放进 " + Files.gamesDir(PLATFORMS[platform]).getPath());
                            if (focusGridAfterLoad || cur == null || cur == grid) {
                                focusTab(platform);
                            }
                        }
                    }
                });
                Library.scrapeAsync(found, new Runnable() {
                    @Override public void run() {
                        ui.post(new Runnable() {
                            @Override public void run() { if (gen == scanGen) adapter.notifyDataSetChanged(); }
                        });
                    }
                });
            }
        }).start();
    }

    private void showDetail(int pos) {
        if (pos < 0 || pos >= games.size()) return;
        GameEntry g = games.get(pos);
        detailName.setText(g.displayName());
        StringBuilder sb = new StringBuilder(g.romBase);
        sb.append("   ·   ").append(PLATFORMS[platform]).append("   ·   ").append(g.size / 1024).append(" KB");
        if (g.lastPlayed > 0) sb.append("   ·   上次游玩 ").append(ago(g.lastPlayed));
        detailSub.setText(sb.toString());
    }

    private static String ago(long t) {
        long d = System.currentTimeMillis() - t;
        long min = d / 60000;
        if (min < 60) return min + " 分钟前";
        long h = min / 60;
        if (h < 24) return h + " 小时前";
        return (h / 24) + " 天前";
    }

    private void launch(int pos) {
        if (pos < 0 || pos >= games.size()) return;
        GameEntry g = games.get(pos);
        Library.markPlayed(g);
        Intent i = new Intent(this, EmuActivity.class);
        i.putExtra("emu", PLATFORMS[platform]);
        i.putExtra("rom", g.file.getAbsolutePath());
        startActivity(i);
    }

    /** Platform whose tab currently has focus (falls back to the active one). */
    private int focusedPlatform() {
        for (int i = 0; i < PLATFORMS.length; i++) {
            if (tabs.get(i).isFocused()) return i;
        }
        return platform;
    }

    private void openDownloads() {
        // If the user just moved the highlight onto a platform tab, that is what
        // they mean — using the stale `platform` made the arcade page feel
        // unreachable (you had to press A on the tab first).
        Intent i = new Intent(this, DownloadActivity.class);
        i.putExtra("emu", PLATFORMS[focusedPlatform()]);
        startActivity(i);
    }

    /** Y: unified action menu for the selected game. */
    private void showGameMenu() {
        final int pos = grid.getSelectedItemPosition();
        if (pos < 0 || pos >= games.size()) return;
        final GameEntry g = games.get(pos);
        ActionMenu.show(this, g.displayName(), new ActionMenu.Item[]{
                new ActionMenu.Item(Icons.PLAY_ARROW, "开始游戏"),
                new ActionMenu.Item(Icons.INFO, "查看详情"),
                new ActionMenu.Item(Icons.EDIT, "重命名"),
                new ActionMenu.Item(Icons.REFRESH, "刷新封面"),
                new ActionMenu.Item(Icons.DELETE, "删除游戏").danger(),
        }, new ActionMenu.OnPick() {
            @Override public void onPick(int i) {
                switch (i) {
                    case 0: launch(pos); break;
                    case 1:
                        Intent d = new Intent(HallActivity.this, DetailActivity.class);
                        d.putExtra("emu", PLATFORMS[platform]);
                        d.putExtra("rom", g.file.getAbsolutePath());
                        startActivity(d);
                        break;
                    case 2: rename(g); break;
                    case 3:
                        new Thread(new Runnable() { @Override public void run() {
                            File cached = org.local.gamebox.provider.LibretroThumbnailsProvider.cacheFile(g.platform, g.romBase);
                            if (cached.exists()) cached.delete();
                            org.local.gamebox.ui.GameCard.clearCache();
                            String msg;
                            boolean ok = false;
                            try {
                                File refreshed = ProviderRegistry.cover().cover(g.platform, g.romBase);
                                g.coverState = refreshed != null ? "ok" : "missing";
                                GameDb.store(g);
                                ok = refreshed != null;
                                msg = ok ? "封面已更新" : "没有找到封面";
                            } catch (Exception e) {
                                msg = "封面获取失败，请稍后重试";
                            }
                            final boolean got = ok;
                            final String text = msg;
                            ui.post(new Runnable() { @Override public void run() {
                                adapter.notifyDataSetChanged();
                                if (got) Notify.success(text); else Notify.error(text);
                            }});
                        }}).start();
                        break;
                    case 4: delete(g); break;
                }
            }
        });
    }

    private void rename(final GameEntry g) {
        ActionMenu.input(this, "重命名", g.displayName(), new ActionMenu.OnText() {
            @Override public void onText(String text) {
                g.customName = text.trim();
                GameDb.store(g);
                adapter.notifyDataSetChanged();
                showDetail(grid.getSelectedItemPosition());
                if (g.customName.length() > 0) Notify.success("已重命名为 " + g.customName);
            }
        });
    }

    private void delete(final GameEntry g) {
        ActionMenu.confirm(this, "删除 " + g.displayName() + "？此操作不可恢复", "删除游戏", new Runnable() {
            @Override public void run() {
                if (g.file.delete()) {
                    Notify.success("已删除 " + g.displayName());
                    loadGames();
                } else {
                    Notify.error("删除失败");
                }
            }
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleKeyEvent(ev)) return true;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            initialFocusDone = true;
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_MENU) { showGameMenu(); return true; }
            if (code == KeyEvent.KEYCODE_BUTTON_X) { openDownloads(); return true; }
            if (code == KeyEvent.KEYCODE_BUTTON_B) { finish(); return true; }
            if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER) {
                View f = getCurrentFocus();
                if (f == grid || grid.hasFocus()) { launch(grid.getSelectedItemPosition()); return true; }
                if (f != null) { f.performClick(); return true; }
            }
            if (code == KeyEvent.KEYCODE_BUTTON_L1) { setPlatform((platform + PLATFORMS.length - 1) % PLATFORMS.length); return true; }
            if (code == KeyEvent.KEYCODE_BUTTON_R1) { setPlatform((platform + 1) % PLATFORMS.length); return true; }
            if (tabFocused()) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT && tabFocus > 0) { focusTab(tabFocus - 1); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT && tabFocus < tabs.size() - 1) { focusTab(tabFocus + 1); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) { org.local.gamebox.ui.Selection.focusFirst(grid); return true; }
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    private boolean tabFocused() {
        for (TextView t : tabs) if (t.isFocused()) return true;
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Theme t = Theme.load(this);
        if (t.index != theme.index) { recreate(); return; }
        loadGames();
        refreshTabs();
    }

}
