package org.local.gamebox;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.feed.Feed;
import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.scrape.GameEntry;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.HintBar;
import org.local.gamebox.ui.Icons;
import org.local.gamebox.ui.Notify;
import org.local.gamebox.ui.TopBar;
import org.local.gamebox.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/** Poster-wall hall. */
public class HallActivity extends BaseActivity {
    /** 大厅 tab 的顺序就是 Platform.all() 的顺序。 */
    private static final Platform[] PLATFORMS = Platform.all();

    private Theme theme;
    int platform = 0;
    private final List<GameEntry> games = new ArrayList<>();
    private org.local.gamebox.ui.PosterGrid posterGrid;
    private TextView detailName, detailSub;
    private LinearLayout tabsBar;
    private final List<TextView> tabs = new ArrayList<>();
    private int tabFocus = 0;
    private boolean initialFocusDone = false;
    private Handler ui;
    private volatile long scanGen = 0;

    /** 后台预热其余平台只做一次（onCreate + onResume 都会走 loadGames）。 */
    private static boolean prefetched = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        ui = new Handler();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);

        root.addView(
                TopBar.build(this, theme, getString(R.string.hall_title)),
                new LinearLayout.LayoutParams(-1, -2));

        tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setPadding(Ui.dp(24), Ui.dp(6), Ui.dp(24), Ui.dp(10));
        for (int i = 0; i < PLATFORMS.length; i++) {
            final int idx = i;
            makeTab(
                    getString(PLATFORMS[i].labelRes) + " " + PLATFORMS[i].id,
                    new Runnable() {
                        @Override
                        public void run() {
                            setPlatform(idx);
                            posterGrid.focusFirst();
                        }
                    });
        }
        makeTab(
                Icons.SEARCH + "  " + getString(R.string.tab_search),
                new Runnable() {
                    @Override
                    public void run() {
                        startActivity(new Intent(HallActivity.this, SearchActivity.class));
                    }
                });
        makeTab(
                Icons.DOWNLOAD + "  " + getString(R.string.tab_download),
                new Runnable() {
                    @Override
                    public void run() {
                        openDownloads();
                    }
                });
        makeTab(
                Icons.SETTINGS + "  " + getString(R.string.tab_settings),
                new Runnable() {
                    @Override
                    public void run() {
                        startActivity(new Intent(HallActivity.this, SettingsActivity.class));
                    }
                });
        root.addView(tabsBar);

        posterGrid = new org.local.gamebox.ui.PosterGrid(this, theme, games);
        posterGrid.setOnPick(
                new org.local.gamebox.ui.PosterGrid.OnPick() {
                    @Override
                    public void onPick(int pos) {
                        launch(pos);
                    }
                });
        posterGrid.setOnMove(
                new org.local.gamebox.ui.PosterGrid.OnMove() {
                    @Override
                    public void onMove(int pos) {
                        showDetail(pos);
                    }
                });
        posterGrid.setUpFromTop(
                new org.local.gamebox.ui.PosterGrid.UpFromTop() {
                    @Override
                    public void onUp() {
                        focusTab(tabFocus);
                    }
                });
        root.addView(posterGrid, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setPadding(Ui.dp(24), Ui.dp(8), Ui.dp(24), Ui.dp(10));
        strip.setBackgroundColor(Theme.BG0);
        detailName = new TextView(this);
        detailName.setTextSize(20);
        detailName.setTextColor(Theme.TEXT);
        detailName.getPaint().setFakeBoldText(true);
        detailSub = new TextView(this);
        detailSub.setTextSize(12);
        detailSub.setTextColor(Theme.TEXT2);
        detailSub.setPadding(0, Ui.dp(4), 0, 0);
        strip.addView(detailName);
        strip.addView(detailSub);
        root.addView(strip);

        root.addView(
                HintBar.build(
                        this,
                        new String[][] {
                            {"A", getString(R.string.menu_play)},
                            {"Y", getString(R.string.hint_menu)},
                            {"X", getString(R.string.hint_download)},
                            {"B", getString(R.string.hint_exit)},
                        }));

        setContentView(root);
        refreshTabs();
        loadGames();
        // TV convention: land on the poster wall; UP reaches the tab row
        ui.post(
                new Runnable() {
                    @Override
                    public void run() {
                        posterGrid.focusFirst();
                    }
                });
        checkNet();
    }

    private void checkNet() {
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (org.local.gamebox.feed.Source.sync()) {
                                        ui.post(
                                                new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        loadGames();
                                                    }
                                                });
                                    }
                                } catch (Exception e) {
                                    android.util.Log.w("gamebox", "feed sync failed: " + e);
                                }
                                try {
                                    ProviderRegistry.rom().probe();
                                    TopBar.setNetState(HallActivity.this, TopBar.NET_OK);
                                } catch (Exception e) {
                                    TopBar.setNetState(HallActivity.this, TopBar.NET_BAD);
                                }
                            }
                        })
                .start();
    }

    private void makeTab(String label, final Runnable action) {
        TextView t = new TextView(this);
        t.setTypeface(Ui.icons(this));
        t.setText(label);
        t.setTextSize(15);
        t.setPadding(Ui.dp(18), Ui.dp(8), Ui.dp(18), Ui.dp(8));
        t.setFocusable(true);
        final int myIndex = tabs.size();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, Ui.dp(10), 0);
        tabsBar.addView(t, lp);
        t.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        action.run();
                    }
                });
        t.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean has) {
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

    private void loadGames() {
        loadGames(false);
    }

    private void loadGames(final boolean focusGridAfterLoad) {
        final long gen = ++scanGen;
        detailName.setText(getString(R.string.hall_scanning));
        detailSub.setText("");
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                final List<GameEntry> found = Library.scan(PLATFORMS[platform]);
                                ui.post(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                if (gen != scanGen) return;
                                                games.clear();
                                                games.addAll(found);
                                                posterGrid.notifyChanged();
                                                View cur = getCurrentFocus();
                                                if (!games.isEmpty()) {
                                                    showDetail(0);
                                                    if (focusGridAfterLoad
                                                            || !initialFocusDone
                                                            || cur == null
                                                            || cur == getWindow().getDecorView()
                                                            || cur == posterGrid) {
                                                        initialFocusDone = true;
                                                        posterGrid.focusFirst();
                                                    } else {
                                                        posterGrid.syncSelection();
                                                    }
                                                } else {
                                                    detailName.setText(
                                                            getString(
                                                                    R.string.hall_empty_platform));
                                                    detailSub.setText(
                                                            getString(
                                                                    R.string.hall_empty_hint,
                                                                    Library.romDir(
                                                                                    PLATFORMS[
                                                                                            platform])
                                                                            .getPath()));
                                                    if (focusGridAfterLoad
                                                            || cur == null
                                                            || cur == posterGrid) {
                                                        focusTab(platform);
                                                    }
                                                }
                                            }
                                        });
                                // 其余平台在后台挨个解析好：切 tab 时零等待。
                                // 一个线程、低优先级：并发解析会互相抢 GC（实测每份从 0.4 s 涨到 2 s）。
                                // 整个进程只做一次（onCreate 和 onResume 都会走到这里）。
                                if (!prefetched && org.local.gamebox.feed.Source.hasCache()) {
                                    prefetched = true;
                                    new Thread(
                                                    new Runnable() {
                                                        @Override
                                                        public void run() {
                                                            android.os.Process.setThreadPriority(
                                                                    android.os.Process
                                                                            .THREAD_PRIORITY_BACKGROUND);
                                                            // 只预热名字表（每份 250 ms 上下）：大厅、本地搜索要的是显示名，
                                                            // 条目（url/crc/封面）留给下载页，打开时再读。
                                                            for (Platform p : PLATFORMS) {
                                                                if (p != PLATFORMS[platform])
                                                                    Feed.i18n(p);
                                                            }
                                                        }
                                                    })
                                            .start();
                                }
                                Library.scrapeAsync(
                                        found,
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                ui.post(
                                                        new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                if (gen == scanGen)
                                                                    posterGrid.notifyChanged();
                                                            }
                                                        });
                                            }
                                        });
                            }
                        })
                .start();
    }

    private void showDetail(int pos) {
        if (pos < 0 || pos >= games.size()) return;
        GameEntry g = games.get(pos);
        detailName.setText(g.displayName());
        StringBuilder sb = new StringBuilder(g.romBase);
        sb.append("   ·   ")
                .append(PLATFORMS[platform])
                .append("   ·   ")
                .append(g.size / 1024)
                .append(" KB");
        if (g.lastPlayed > 0)
            sb.append("   ·   ").append(getString(R.string.hall_last_played, ago(g.lastPlayed)));
        detailSub.setText(sb.toString());
    }

    private String ago(long t) {
        long d = System.currentTimeMillis() - t;
        long min = d / 60000;
        if (min < 60) return getString(R.string.hall_minutes_ago, min);
        long h = min / 60;
        if (h < 24) return getString(R.string.hall_hours_ago, h);
        return getString(R.string.hall_days_ago, h / 24);
    }

    private void launch(int pos) {
        if (pos < 0 || pos >= games.size()) return;
        Library.play(this, games.get(pos));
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
        i.putExtra("emu", PLATFORMS[focusedPlatform()].id);
        startActivity(i);
    }

    /** Y: unified action menu for the selected game. */
    private void showGameMenu() {
        final int pos = posterGrid.getSelectedItemPosition();
        if (pos < 0 || pos >= games.size()) return;
        final GameEntry g = games.get(pos);
        ActionMenu.show(
                this,
                g.displayName(),
                new ActionMenu.Item[] {
                    new ActionMenu.Item(Icons.PLAY_ARROW, getString(R.string.menu_play)),
                    new ActionMenu.Item(Icons.INFO, getString(R.string.menu_detail)),
                    new ActionMenu.Item(Icons.EDIT, getString(R.string.menu_rename)),
                    new ActionMenu.Item(Icons.REFRESH, getString(R.string.menu_refresh_cover)),
                    new ActionMenu.Item(Icons.DELETE, getString(R.string.menu_delete_game))
                            .danger(),
                },
                new ActionMenu.OnPick() {
                    @Override
                    public void onPick(int i) {
                        switch (i) {
                            case 0:
                                launch(pos);
                                break;
                            case 1:
                                Library.openDetail(HallActivity.this, g);
                                break;
                            case 2:
                                rename(g);
                                break;
                            case 3:
                                refreshCover(g);
                                break;
                            case 4:
                                delete(g);
                                break;
                        }
                    }
                });
    }

    private void rename(final GameEntry g) {
        ActionMenu.input(
                this,
                getString(R.string.menu_rename),
                g.displayName(),
                new ActionMenu.OnText() {
                    @Override
                    public void onText(String text) {
                        Library.rename(g, text);
                        posterGrid.notifyChanged();
                        showDetail(posterGrid.getSelectedItemPosition());
                        if (g.customName.length() > 0)
                            Notify.success(getString(R.string.hall_renamed, g.customName));
                    }
                });
    }

    /** 刷封面：三种结局由 coverState 区分，提示语留在界面层。 */
    private void refreshCover(final GameEntry g) {
        Library.refreshCover(
                g,
                new Runnable() {
                    @Override
                    public void run() {
                        posterGrid.notifyChanged();
                        if ("ok".equals(g.coverState))
                            Notify.success(getString(R.string.cover_updated));
                        else if ("missing".equals(g.coverState))
                            Notify.error(getString(R.string.cover_missing));
                        else Notify.error(getString(R.string.cover_fail));
                    }
                });
    }

    private void delete(final GameEntry g) {
        ActionMenu.confirm(
                this,
                getString(R.string.hall_delete_confirm, g.displayName()),
                getString(R.string.menu_delete_game),
                new Runnable() {
                    @Override
                    public void run() {
                        if (Library.delete(g)) {
                            Notify.success(getString(R.string.hall_deleted, g.displayName()));
                            loadGames();
                        } else {
                            Notify.error(getString(R.string.delete_fail));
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
            if (code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_MENU) {
                showGameMenu();
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_X) {
                openDownloads();
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_B) {
                finish();
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_A
                    || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_DPAD_CENTER) {
                View f = getCurrentFocus();
                if (f == posterGrid || posterGrid.hasFocus()) {
                    launch(posterGrid.getSelectedItemPosition());
                    return true;
                }
                if (f != null) {
                    f.performClick();
                    return true;
                }
            }
            if (code == KeyEvent.KEYCODE_BUTTON_L1) {
                setPlatform((platform + PLATFORMS.length - 1) % PLATFORMS.length);
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_R1) {
                setPlatform((platform + 1) % PLATFORMS.length);
                return true;
            }
            if (tabFocused()) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT && tabFocus > 0) {
                    focusTab(tabFocus - 1);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT && tabFocus < tabs.size() - 1) {
                    focusTab(tabFocus + 1);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    posterGrid.focusFirst();
                    return true;
                }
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
        if (t.index != theme.index) {
            recreate();
            return;
        }
        loadGames();
        refreshTabs();
    }
}
