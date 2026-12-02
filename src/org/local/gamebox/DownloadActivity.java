package org.local.gamebox;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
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
    private ListView list;
    private ResultAdapter adapter;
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

        adapter = new ResultAdapter();
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        // theme-tinted selection instead of the platform's default orange highlight
        android.graphics.drawable.ColorDrawable selector =
                new android.graphics.drawable.ColorDrawable(
                        (theme.primary & 0x00FFFFFF) | 0x33000000);
        list.setSelector(selector);
        list.setDrawSelectorOnTop(false);
        list.setOnItemClickListener(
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

    private void doFilter() {
        String q = input.getText().toString().trim();
        results.clear();
        if (q.length() > 0) {
            // 一条搜索路径，所有平台共用：feed 的规范名 + 中文名，排序在 Feed.search 里
            results.addAll(ProviderRegistry.rom().search(platform, q, 200));
        } else {
            // 空查询：整份目录按显示名排好，直接翻着挑，不用先搜
            results.addAll(catalog);
            sortByDisplayName(results);
        }
        adapter.notifyDataSetChanged();
        if (results.isEmpty()) {
            countView.setText(q.length() > 0 ? "没有匹配结果" : "目录是空的");
        } else if (q.length() > 0) {
            countView.setText(
                    "搜索「" + q + "」：" + results.size() + " 个" + (results.size() >= 200 ? "+" : ""));
        } else {
            countView.setText("目录共 " + results.size() + " 个游戏");
        }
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
                                                    adapter.notifyDataSetChanged();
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
                                                    adapter.notifyDataSetChanged();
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

    private class ResultAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return results.size();
        }

        @Override
        public Object getItem(int i) {
            return results.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                LinearLayout row = new LinearLayout(DownloadActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));

                ImageView cover = new ImageView(DownloadActivity.this);
                cover.setBackgroundColor(Theme.BG3);
                row.addView(cover, new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(52)));

                LinearLayout texts = new LinearLayout(DownloadActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Ui.dp(14), 0, 0, 0);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

                TextView nm = new TextView(DownloadActivity.this);
                nm.setTextSize(15);
                nm.setTextColor(Theme.TEXT);
                nm.setSingleLine(true);
                texts.addView(nm);

                TextView sub = new TextView(DownloadActivity.this);
                sub.setTextSize(11);
                sub.setTextColor(Theme.TEXT3);
                sub.setSingleLine(true);
                texts.addView(sub);

                TextView st = new TextView(DownloadActivity.this);
                st.setTypeface(Ui.icons(DownloadActivity.this));
                st.setTextSize(16);
                row.addView(st);

                h = new Holder();
                h.row = row;
                h.cover = cover;
                h.name = nm;
                h.sub = sub;
                h.state = st;
                row.setTag(h);
                convert = row;
            } else {
                h = (Holder) convert.getTag();
            }

            RomSource.RomEntry e = results.get(position);
            String base = e.name;
            String cn = Feed.displayName(platform, base);
            h.name.setText(cn.equals(base) ? base : cn + "  " + base);
            File dest = Library.fileFor(platform, e.file);
            boolean exists = dest.exists();
            long sz = exists ? dest.length() : 0;
            h.sub.setText(
                    exists
                            ? (sz / 1024 + " KB · 已下载")
                            : ("未下载" + (e.size > 0 ? " · " + (e.size / 1024) + " KB" : "")));
            h.state.setText(exists ? Icons.CHECK_CIRCLE : Icons.CLOUD_DOWNLOAD);
            h.state.setTextColor(exists ? Theme.OK : theme.primary);

            h.cover.setImageBitmap(null);
            h.cover.setBackgroundColor(Theme.BG3);
            android.graphics.Bitmap cov = org.local.gamebox.ui.CoverImage.load(platform, base, 4);
            if (cov != null) {
                h.cover.setImageBitmap(cov);
            } else {
                // 排队去要（Library 里是单线程的，见那里的注释）
                Library.ensureCoverAsync(
                        platform,
                        base,
                        new Runnable() {
                            @Override
                            public void run() {
                                adapter.notifyDataSetChanged();
                            }
                        });
            }
            return convert;
        }
    }

    private static class Holder {
        LinearLayout row;
        ImageView cover;
        TextView name;
        TextView sub;
        TextView state;
    }
}
