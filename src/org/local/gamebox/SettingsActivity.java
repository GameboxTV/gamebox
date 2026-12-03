package org.local.gamebox;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.Source;
import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.scrape.Files;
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

/** Settings: theme / content providers / storage / about. */
public class SettingsActivity extends BaseActivity {
    private Theme theme;
    private LinearLayout container;
    private final List<View> focusables = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(
                TopBar.build(
                        this, theme, Icons.ARROW_BACK + "  " + getString(R.string.settings_title)),
                new LinearLayout.LayoutParams(-1, -2));

        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(Ui.dp(40), Ui.dp(4), Ui.dp(40), Ui.dp(16));
        sv.addView(container);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(
                HintBar.build(
                        this,
                        new String[][] {
                            {"A", getString(R.string.hint_ok)},
                            {"B", getString(R.string.hint_back)}
                        }));
        setContentView(root);

        buildTheme();
        buildContent();
        buildProviders();
        buildStorage();
        buildAbout();

        if (!focusables.isEmpty()) {
            final View first = focusables.get(0);
            first.post(
                    new Runnable() {
                        @Override
                        public void run() {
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
        t.setPadding(Ui.dp(4), Ui.dp(16), 0, Ui.dp(8));
        container.addView(t);
    }

    private LinearLayout rowsBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundDrawable(Ui.round(Theme.BG2, 12));
        container.addView(box, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private LinearLayout row(
            LinearLayout box, String icon, String label, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(18), Ui.dp(13), Ui.dp(18), Ui.dp(13));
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
        row.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (c != null) c.onClick(v);
                    }
                });
        row.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean has) {
                        v.setBackgroundDrawable(
                                has
                                        ? Ui.card(Theme.BG3, 8, theme.primary)
                                        : Ui.round(0x00000000, 8));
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
        lp.setMargins(Ui.dp(18), 0, Ui.dp(18), 0);
        box.addView(d, lp);
    }

    private void buildTheme() {
        group(getString(R.string.settings_section_appearance));
        LinearLayout box = rowsBox();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(18), Ui.dp(13), Ui.dp(18), Ui.dp(13));
        TextView ic = new TextView(this);
        ic.setTypeface(Ui.icons(this));
        ic.setText(Icons.PALETTE);
        ic.setTextSize(17);
        ic.setTextColor(Theme.TEXT2);
        row.addView(ic);
        TextView lb = new TextView(this);
        lb.setText("  " + getString(R.string.settings_theme));
        lb.setTextSize(15);
        lb.setTextColor(Theme.TEXT);
        row.addView(lb, new LinearLayout.LayoutParams(0, -2, 1));

        for (int i = 0; i < Theme.NAMES.length; i++) {
            final int idx = i;
            TextView sw = new TextView(this);
            sw.setText("");
            Theme t = Theme.at(i);
            sw.setBackgroundDrawable(
                    i == theme.index
                            ? Ui.card(t.primary, 18, 0xFFFFFFFF)
                            : Ui.round(t.primary, 18));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(28), Ui.dp(28));
            slp.setMargins(Ui.dp(6), 0, 0, 0);
            row.addView(sw, slp);
            sw.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            Theme.save(SettingsActivity.this, idx);
                            Notify.info(
                                    getString(
                                            R.string.settings_theme_changed,
                                            getString(Theme.LABEL_RES[idx])));
                            recreate();
                        }
                    });
            sw.setFocusable(false);
        }
        row.setFocusable(true);
        focusables.add(row);
        row.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ActionMenu.Item[] items = new ActionMenu.Item[Theme.NAMES.length];
                        for (int i = 0; i < Theme.NAMES.length; i++)
                            items[i] =
                                    new ActionMenu.Item(
                                            Icons.PALETTE,
                                            getString(Theme.LABEL_RES[i])
                                                    + (i == theme.index ? "  ✓" : ""));
                        ActionMenu.show(
                                SettingsActivity.this,
                                getString(R.string.settings_theme_pick),
                                items,
                                new ActionMenu.OnPick() {
                                    @Override
                                    public void onPick(int i) {
                                        Theme.save(SettingsActivity.this, i);
                                        recreate();
                                        Notify.info(
                                                getString(
                                                        R.string.settings_theme_changed,
                                                        getString(Theme.LABEL_RES[i])));
                                    }
                                });
                    }
                });
        row.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean has) {
                        v.setBackgroundDrawable(
                                has
                                        ? Ui.card(Theme.BG3, 8, theme.primary)
                                        : Ui.round(0x00000000, 8));
                    }
                });
        box.addView(row);
    }

    private void buildContent() {
        group(getString(R.string.settings_section_content));
        LinearLayout box = rowsBox();
        row(
                box,
                Icons.REFRESH,
                getString(R.string.settings_rescrape),
                getString(R.string.settings_rescrape_hint),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Notify.info(getString(R.string.settings_rescrape_start));
                        new Thread(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                // 清库这件事由 Library/GameDb 自己做（以前界面直接删文件，
                                                // 内存里的旧数据还在，重刮时又被原样写回去）
                                                final int n = Library.resetConsolesMetadata();
                                                Library.scrapeAsync(Library.scanAll(), null);
                                                runOnUiThread(
                                                        new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                Notify.success(
                                                                        getString(
                                                                                R.string
                                                                                        .settings_rescrape_done,
                                                                                n));
                                                            }
                                                        });
                                            }
                                        })
                                .start();
                    }
                });
        divider(box);
        // 重新读一遍本地缓存的清单与游戏条目并按平台报数。
        row(
                box,
                Icons.SYNC,
                getString(R.string.settings_verify),
                getString(R.string.settings_verify_hint),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Notify.info(getString(R.string.settings_verify_start));
                        new Thread(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                try {
                                                    // 只读清单（260 字节），不解析任何游戏
                                                    final Feed.Manifest m = Feed.reload();
                                                    if (m.errorRes != 0)
                                                        throw new Fail(
                                                                Fail.Kind.BAD_FEED, m.errorDetail);
                                                    final StringBuilder detail =
                                                            new StringBuilder();
                                                    int total = 0;
                                                    for (Platform p : Platform.all()) {
                                                        int n = Feed.of(p).size();
                                                        total += n;
                                                        if (detail.length() > 0)
                                                            detail.append(" · ");
                                                        detail.append(getString(p.labelRes))
                                                                .append(' ')
                                                                .append(n);
                                                    }
                                                    final String text =
                                                            m.updatedAt == null
                                                                    ? getString(
                                                                            R.string
                                                                                    .settings_verify_ok,
                                                                            total,
                                                                            detail)
                                                                    : getString(
                                                                            R.string
                                                                                    .settings_verify_ok_dated,
                                                                            total,
                                                                            detail,
                                                                            day(m.updatedAt));
                                                    runOnUiThread(
                                                            new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    Notify.success(text);
                                                                }
                                                            });
                                                } catch (final Exception e) {
                                                    runOnUiThread(
                                                            new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    android.util.Log.w(
                                                                            "gamebox",
                                                                            "catalog verify failed",
                                                                            e);
                                                                    Notify.error(
                                                                            getString(
                                                                                    R.string
                                                                                            .settings_verify_fail,
                                                                                    getString(
                                                                                            Fail
                                                                                                    .textOf(
                                                                                                            e))));
                                                                }
                                                            });
                                                }
                                            }
                                        })
                                .start();
                    }
                });
    }

    /** "2026-11-29T17:32:48Z" → "2026-11-29"；不合格式就原样给。 */
    private static String day(String iso) {
        return iso.length() >= 10 ? iso.substring(0, 10) : iso;
    }

    /**
     * 内容源：一行。按 A 进「内容源」那一屏 —— 地址在手机上填（{@link SourceActivity}）。
     *
     * <p>以前这里是两行「ROM 目录 / 封面源」，各自探活。封面源现在由 feed 里的地址决定， 不再是用户可选的独立来源（ADR-0001 更正），所以并成一行。
     */
    private void buildProviders() {
        group(getString(R.string.settings_section_source));
        LinearLayout box = rowsBox();
        Feed.Manifest m = Feed.manifest();
        boolean none = Source.all().isEmpty();
        String detail =
                none
                        ? getString(R.string.settings_no_source)
                        : (m.errorRes != 0 ? m.error() : Source.label());
        row(
                box,
                Icons.CLOUD_DOWNLOAD,
                getString(R.string.settings_source),
                detail,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, SourceActivity.class));
                    }
                });
    }

    private void buildStorage() {
        group(getString(R.string.settings_section_storage));
        LinearLayout box = rowsBox();
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                final StringBuilder counts = new StringBuilder();
                                for (Platform p : Platform.all()) {
                                    if (counts.length() > 0) counts.append(" · ");
                                    counts.append(getString(p.labelRes))
                                            .append(' ')
                                            .append(Library.scan(p).size());
                                }
                                final long free = Files.sdcard().getFreeSpace();
                                runOnUiThread(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                row(
                                                        box,
                                                        Icons.FOLDER,
                                                        getString(R.string.settings_games_dir),
                                                        counts.toString(),
                                                        new View.OnClickListener() {
                                                            @Override
                                                            public void onClick(View v) {
                                                                Notify.info(
                                                                        Library.romDir(Platform.FC)
                                                                                .getParent());
                                                            }
                                                        });
                                                divider(box);
                                                row(
                                                        box,
                                                        Icons.CACHED,
                                                        getString(R.string.settings_cover_cache),
                                                        getString(
                                                                R.string.settings_cover_count,
                                                                ProviderRegistry.cover().count()),
                                                        new View.OnClickListener() {
                                                            @Override
                                                            public void onClick(View v) {
                                                                ActionMenu.confirm(
                                                                        SettingsActivity.this,
                                                                        getString(
                                                                                R.string
                                                                                        .settings_cover_clear_confirm),
                                                                        getString(
                                                                                R.string
                                                                                        .settings_cover_clear),
                                                                        new Runnable() {
                                                                            @Override
                                                                            public void run() {
                                                                                ProviderRegistry
                                                                                        .cover()
                                                                                        .clearAll();
                                                                                Notify.success(
                                                                                        getString(
                                                                                                R
                                                                                                        .string
                                                                                                        .settings_cover_cleared));
                                                                                recreate();
                                                                            }
                                                                        });
                                                            }
                                                        });
                                                divider(box);
                                                row(
                                                        box,
                                                        Icons.STORAGE,
                                                        getString(R.string.settings_free_space),
                                                        getString(
                                                                R.string.settings_size_gb,
                                                                (int) (free / 1024 / 1024 / 1024)),
                                                        null);
                                            }
                                        });
                            }
                        })
                .start();
    }

    private void buildAbout() {
        group(getString(R.string.settings_section_about));
        LinearLayout box = rowsBox();
        row(
                box,
                Icons.INFO,
                getString(R.string.settings_app_title),
                "v" + Update.installedName(this),
                null);
        divider(box);
        row(
                box,
                Icons.REFRESH,
                getString(R.string.settings_check_update),
                getString(R.string.settings_check_update_hint),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        checkUpdate();
                    }
                });
    }

    /** 问 GitHub Releases 有没有比当前包更新的版本。 */
    private void checkUpdate() {
        Notify.info(getString(R.string.settings_checking_update));
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    final Update.Info info = Update.check();
                                    if (info.code <= Update.installedCode(SettingsActivity.this)) {
                                        runOnUiThread(
                                                new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        Notify.success(
                                                                getString(
                                                                        R.string
                                                                                .settings_up_to_date,
                                                                        Update.installedName(
                                                                                SettingsActivity
                                                                                        .this)));
                                                    }
                                                });
                                        return;
                                    }
                                    runOnUiThread(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    ActionMenu.confirm(
                                                            SettingsActivity.this,
                                                            getString(
                                                                    R.string.settings_update_found,
                                                                    info.tag),
                                                            getString(
                                                                    R.string
                                                                            .settings_update_action),
                                                            new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    Update.install(
                                                                            SettingsActivity.this,
                                                                            info);
                                                                }
                                                            });
                                                }
                                            });
                                } catch (final Exception e) {
                                    runOnUiThread(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    android.util.Log.w(
                                                            "gamebox", "update check failed", e);
                                                    Notify.error(
                                                            getString(
                                                                    R.string.settings_update_fail,
                                                                    getString(Fail.textOf(e))));
                                                }
                                            });
                                }
                            }
                        })
                .start();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleKeyEvent(ev)) return true;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK) {
                finish();
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }
}
