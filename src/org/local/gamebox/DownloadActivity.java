package org.local.gamebox;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.feed.Feed;
import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.provider.RomSource;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.HintBar;
import org.local.gamebox.ui.Icons;
import org.local.gamebox.ui.Notify;
import org.local.gamebox.ui.TopBar;
import org.local.gamebox.ui.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Download page: search remote catalog via Provider, download with progress. */
public class DownloadActivity extends BaseActivity {
    private Theme theme;
    private Platform platform = Platform.FC;
    private Handler ui;

    private org.local.gamebox.ui.SearchField input;
    private TextView statusView, countView;
    private org.local.gamebox.ui.GameListView list;
    private final List<RomSource.RomEntry> results = new ArrayList<>();
    private List<RomSource.RomEntry> catalog = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        ui = new Handler();
        String e = getIntent().getStringExtra("emu");
        Platform fromIntent = Platform.of(e);
        if (fromIntent != null) platform = fromIntent;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(
                TopBar.build(this, theme, Icons.ARROW_BACK + "  游戏盒 / 下载 / " + platform),
                new LinearLayout.LayoutParams(-1, -2));

        input =
                new org.local.gamebox.ui.SearchField(
                        this,
                        theme,
                        "输入中文或英文名，如 魂斗罗 / contra",
                        400,
                        new org.local.gamebox.ui.SearchField.OnQuery() {
                            @Override
                            public void onQuery(String q) {
                                doFilter();
                            }
                        });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.setMargins(Ui.dp(24), Ui.dp(8), Ui.dp(24), Ui.dp(4));
        root.addView(input, ilp);

        countView = new TextView(this);
        countView.setTextSize(12);
        countView.setTextColor(Theme.TEXT3);
        countView.setPadding(Ui.dp(28), 0, Ui.dp(24), Ui.dp(4));
        root.addView(countView);

        list =
                new org.local.gamebox.ui.GameListView(
                        this,
                        theme,
                        new AdapterView.OnItemClickListener() {
                            @Override
                            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                                download(pos);
                            }
                        });
        list.setOnKeyListener(
                new View.OnKeyListener() {
                    @Override
                    public boolean onKey(View v, int keyCode, KeyEvent ev) {
                        if (ev.getAction() == KeyEvent.ACTION_DOWN
                                && keyCode == KeyEvent.KEYCODE_DPAD_UP
                                && list.getSelectedItemPosition() <= 0) {
                            input.focusForInput();
                            return true;
                        }
                        return false;
                    }
                });
        list.setSource(
                new org.local.gamebox.ui.GameListView.Source() {
                    @Override
                    public int size() {
                        return results.size();
                    }

                    @Override
                    public void bind(org.local.gamebox.ui.GameRow.Holder h, int position) {
                        bindRom(h, position);
                    }
                });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        statusView = new TextView(this);
        statusView.setTextSize(12);
        statusView.setTextColor(Theme.TEXT2);
        statusView.setPadding(Ui.dp(28), Ui.dp(4), Ui.dp(24), Ui.dp(4));
        root.addView(statusView);

        root.addView(
                HintBar.build(
                        this,
                        new String[][] {
                            {"A", "下载"}, {"Y", "操作菜单"}, {"B", "返回"},
                        }));
        setContentView(root);

        input.setDownTarget(
                new org.local.gamebox.ui.SearchField.DownTarget() {
                    @Override
                    public void focus() {
                        list.requestFocus();
                    }
                });
        loadCatalog();
    }

    private void loadCatalog() {
        status("正在读取游戏目录…");
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    org.local.gamebox.feed.Source.ensureInstalled(
                                            new org.local.gamebox.feed.Source.Progress() {
                                                @Override
                                                public void onStep(
                                                        int done, int total, String name) {
                                                    status(
                                                            "正在下载游戏目录 "
                                                                    + done
                                                                    + "/"
                                                                    + total
                                                                    + "  "
                                                                    + name);
                                                }
                                            });
                                    final List<RomSource.RomEntry> cat =
                                            ProviderRegistry.rom().catalog(platform);
                                    sortByDisplayName(cat);
                                    ui.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    catalog = cat;
                                                    String prefill =
                                                            getIntent().getStringExtra("q");
                                                    if (prefill != null) {
                                                        input.setText(prefill);
                                                        input.setSelection(prefill.length());
                                                    }
                                                    doFilter();
                                                    list.requestFocus();
                                                    status(ProviderRegistry.rom().label());
                                                }
                                            });
                                } catch (final Exception e) {
                                    ui.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    status("目录读取失败：" + e.getMessage());
                                                }
                                            });
                                }
                            }
                        })
                .start();
    }

    private int querySeq;

    private void doFilter() {
        final String q = input.getText().toString().trim();
        final int seq = ++querySeq;
        if (q.length() == 0) {
            results.clear();
            results.addAll(catalog);
            list.notifyChanged();
            countView.setText(results.isEmpty() ? "目录是空的" : "目录共 " + results.size() + " 个游戏");
            return;
        }
        countView.setText("搜索「" + q + "」…");
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                final List<RomSource.RomEntry> found =
                                        ProviderRegistry.rom().search(platform, q, 200);
                                ui.post(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                if (seq != querySeq) {
                                                    return; // 已经有更新的查询了
                                                }
                                                results.clear();
                                                results.addAll(found);
                                                list.notifyChanged();
                                                countView.setText(
                                                        found.isEmpty()
                                                                ? "没有匹配结果"
                                                                : ("搜索「"
                                                                        + q
                                                                        + "」："
                                                                        + found.size()
                                                                        + " 个"
                                                                        + (found.size() >= 200
                                                                                ? "+"
                                                                                : "")));
                                            }
                                        });
                            }
                        })
                .start();
    }

    /** 按界面显示的名字排序（有中文名就用中文名），空查询时用。 */
    private void sortByDisplayName(List<RomSource.RomEntry> list) {
        java.util.Collections.sort(
                list,
                new java.util.Comparator<RomSource.RomEntry>() {
                    @Override
                    public int compare(RomSource.RomEntry a, RomSource.RomEntry b) {
                        return Feed.displayName(platform, a.name)
                                .compareToIgnoreCase(Feed.displayName(platform, b.name));
                    }
                });
    }

    /** 只算当前要显示的这一行。 */
    private void bindRom(org.local.gamebox.ui.GameRow.Holder h, int pos) {
        RomSource.RomEntry e = results.get(pos);
        String cn = Feed.displayName(platform, e.name);
        h.name.setText(cn);
        File dest = Library.fileFor(platform, e.file);
        boolean exists = dest.exists();
        long sz = exists ? dest.length() : 0;
        String state =
                exists
                        ? (sz / 1024 + " KB · 已下载")
                        : ("未下载" + (e.size > 0 ? " · " + (e.size / 1024) + " KB" : ""));
        // 标题永远是显示名；规范名退到副标题，和显示名相同时不重复
        h.sub.setText(cn.equals(e.name) ? state : (e.name + " · " + state));
        h.state.setText(exists ? Icons.CHECK_CIRCLE : Icons.CLOUD_DOWNLOAD);
        h.state.setTextColor(exists ? Theme.OK : theme.primary);
        list.cover().load(h, platform, e.name);
    }

    private void download(final int pos) {
        if (pos < 0 || pos >= results.size()) return;
        final RomSource.RomEntry e = results.get(pos);
        final File dest = Library.fileFor(platform, e.file);
        if (dest.exists()) {
            Notify.info("已存在：" + e.file);
            return;
        }
        status("开始下载 " + e.name);
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    ProviderRegistry.rom()
                                            .download(
                                                    e,
                                                    dest,
                                                    new RomSource.Progress() {
                                                        long last = 0;

                                                        @Override
                                                        public void onProgress(
                                                                final long got, final long total) {
                                                            long now = System.currentTimeMillis();
                                                            if (now - last < 400) return;
                                                            last = now;
                                                            ui.post(
                                                                    new Runnable() {
                                                                        @Override
                                                                        public void run() {
                                                                            status(
                                                                                    total > 0
                                                                                            ? "下载中 "
                                                                                                    + (got
                                                                                                            * 100
                                                                                                            / total)
                                                                                                    + "%   "
                                                                                                    + got
                                                                                                            / 1024
                                                                                                    + " / "
                                                                                                    + total
                                                                                                            / 1024
                                                                                                    + " KB"
                                                                                            : "下载中 "
                                                                                                    + got
                                                                                                            / 1024
                                                                                                    + " KB");
                                                                        }
                                                                    });
                                                        }
                                                    });
                                    ui.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    status("完成：" + e.name);
                                                    Notify.success("下载完成：" + e.name);
                                                    list.invalidateViews();
                                                }
                                            });
                                } catch (final Exception ex) {
                                    ui.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    status("下载失败：" + ex.getMessage());
                                                    Notify.error("下载失败：" + ex.getMessage());
                                                }
                                            });
                                }
                            }
                        })
                .start();
    }

    private void status(final String s) {
        ui.post(
                new Runnable() {
                    @Override
                    public void run() {
                        statusView.setText(s);
                    }
                });
    }

    private void showMenu() {
        final int pos = list.getSelectedItemPosition();
        if (pos < 0 || pos >= results.size()) return;
        final RomSource.RomEntry e = results.get(pos);
        final File dest = Library.fileFor(platform, e.file);
        boolean exists = dest.exists();
        ActionMenu.Item[] items =
                exists
                        ? new ActionMenu.Item[] {
                            new ActionMenu.Item(Icons.PLAY_ARROW, "开始游戏"),
                            new ActionMenu.Item(Icons.DELETE, "删除本地文件").danger()
                        }
                        : new ActionMenu.Item[] {
                            new ActionMenu.Item(Icons.DOWNLOAD, "下载"),
                            new ActionMenu.Item(Icons.INFO, "查看详情")
                        };
        ActionMenu.show(
                this,
                e.name,
                items,
                new ActionMenu.OnPick() {
                    @Override
                    public void onPick(int i) {
                        if (exists) {
                            if (i == 0) {
                                Intent it = new Intent(DownloadActivity.this, EmuActivity.class);
                                it.putExtra("emu", platform.id);
                                it.putExtra("rom", dest.getAbsolutePath());
                                startActivity(it);
                            } else {
                                ActionMenu.confirm(
                                        DownloadActivity.this,
                                        "删除本地文件？",
                                        "删除",
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                if (Library.delete(platform, e.file)) {
                                                    Notify.success("已删除");
                                                    list.invalidateViews();
                                                } else Notify.error("删除失败");
                                            }
                                        });
                            }
                        } else {
                            if (i == 0) download(pos);
                        }
                    }
                });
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
            if (code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_MENU) {
                showMenu();
                return true;
            }
            if ((code == KeyEvent.KEYCODE_BUTTON_A
                            || code == KeyEvent.KEYCODE_ENTER
                            || code == KeyEvent.KEYCODE_DPAD_CENTER)
                    && list.hasFocus()) {
                download(list.getSelectedItemPosition());
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }
}
