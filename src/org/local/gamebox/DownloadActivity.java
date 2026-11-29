package org.local.gamebox;

import org.local.gamebox.ui.Icons;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.view.ViewGroup;
import android.widget.TextView;

import org.local.gamebox.provider.ArcadeCatalog;
import org.local.gamebox.provider.ContentProvider;
import org.local.gamebox.provider.LibretroThumbnailsProvider;
import org.local.gamebox.provider.ProviderRegistry;
import org.local.gamebox.scrape.Files;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.HintBar;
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

    private EditText input;
    private TextView statusView, countView;
    private ListView list;
    private ResultAdapter adapter;
    private final List<ContentProvider.RomEntry> results = new ArrayList<>();
    private List<ContentProvider.RomEntry> catalog = new ArrayList<>();
    private Runnable debounce;
    private String boardFilter = null;         // null = 全部
    private LinearLayout boardBar;

    private int dp(int v) { return Ui.dp(v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        ui = new Handler();
        ProviderRegistry.attach(getApplicationContext());
        String e = getIntent().getStringExtra("emu");
        Platform fromIntent = Platform.of(e);
        if (fromIntent != null) platform = fromIntent;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(TopBar.build(this, theme, Icons.ARROW_BACK + "  游戏盒 / 下载 / " + platform),
                new LinearLayout.LayoutParams(-1, -2));

        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(platform.arcade ? "输入中文或英文名，如 合金弹头 / mslug" : "输入游戏英文名，如 snow bros");
        input.setTextSize(18);
        input.setTextColor(Theme.TEXT);
        input.setPadding(dp(16), dp(6), dp(16), dp(6));
        input.setBackgroundDrawable(Ui.card(Theme.BG2, 10, theme.primary));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.setMargins(dp(24), dp(8), dp(24), dp(4));
        root.addView(input, ilp);

        countView = new TextView(this);
        countView.setTextSize(12);
        countView.setTextColor(Theme.TEXT3);
        countView.setPadding(dp(28), 0, dp(24), dp(4));
        root.addView(countView);

        // Board categories: on a TV it is far easier to page through "CPS2" than
        // to type a driver name, so the arcade catalog is also browsable.
        boardBar = new LinearLayout(this);
        boardBar.setOrientation(LinearLayout.HORIZONTAL);
        boardBar.setPadding(dp(24), 0, dp(24), dp(6));
        boardBar.setFocusable(false);
        root.addView(boardBar);

        adapter = new ResultAdapter();
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setPadding(dp(24), 0, dp(24), 0);
        // theme-tinted selection instead of the platform's default orange highlight
        android.graphics.drawable.ColorDrawable selector =
                new android.graphics.drawable.ColorDrawable((theme.primary & 0x00FFFFFF) | 0x33000000);
        list.setSelector(selector);
        list.setDrawSelectorOnTop(false);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { download(pos); }
        });
        list.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent ev) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN
                        && keyCode == KeyEvent.KEYCODE_DPAD_UP
                        && list.getSelectedItemPosition() <= 0) {
                    input.requestFocus();
                    return true;
                }
                return false;
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        statusView = new TextView(this);
        statusView.setTextSize(12);
        statusView.setTextColor(Theme.TEXT2);
        statusView.setPadding(dp(28), dp(4), dp(24), dp(4));
        root.addView(statusView);

        root.addView(HintBar.build(this, new String[][]{
                {"A", "下载"}, {"Y", "操作菜单"}, {"B", "返回"},
        }));
        setContentView(root);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence c, int a, int b, int n) {}
            @Override public void afterTextChanged(Editable e) {
                if (debounce != null) ui.removeCallbacks(debounce);
                debounce = new Runnable() { @Override public void run() { doFilter(); } };
                ui.postDelayed(debounce, 400);
            }
        });
        input.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent ev) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    // arcade has a category row between the field and the list
                    if (boardBar.getChildCount() > 0) boardBar.getChildAt(0).requestFocus();
                    else list.requestFocus();
                    return true;
                }
                return false;
            }
        });

        input.requestFocus();
        input.postDelayed(new Runnable() {
            @Override public void run() {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 250);

        loadCatalog();
    }

    /** Category buttons for the arcade catalog (CPS1/CPS2/NeoGeo/... by count). */
    private void buildBoardChips() {
        boardBar.removeAllViews();
        if (!platform.arcade) return;
        final java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        for (ContentProvider.RomEntry e : catalog) {
            String b = ArcadeCatalog.boardOf(stripExt(e.name));
            if (b == null) continue;
            Integer c = counts.get(b);
            counts.put(b, c == null ? 1 : c + 1);
        }
        java.util.List<java.util.Map.Entry<String, Integer>> ranked =
                new java.util.ArrayList<>(counts.entrySet());
        java.util.Collections.sort(ranked, new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
            @Override public int compare(java.util.Map.Entry<String, Integer> a,
                                         java.util.Map.Entry<String, Integer> b) {
                return b.getValue() - a.getValue();
            }
        });
        addChip("全部", null);
        int shown = 0;
        boolean hasMisc = false;
        for (int i = 0; i < ranked.size() && shown < 8; i++) {
            String b = ranked.get(i).getKey();
            if ("Miscellaneous".equals(b)) { hasMisc = true; continue; }  // catch-all, goes last
            addChip(b, b);
            shown++;
        }
        if (hasMisc) addChip("其他", "Miscellaneous");
    }

    private void addChip(String label, final String board) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12);
        t.setPadding(dp(12), dp(5), dp(12), dp(5));
        boolean active = (board == null) ? boardFilter == null : board.equals(boardFilter);
        t.setTextColor(active ? theme.onPrimary : Theme.TEXT2);
        t.setBackgroundDrawable(Ui.round(active ? theme.primary : Theme.BG2, 14));
        t.setFocusable(true);
        t.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent ev) {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { list.requestFocus(); return true; }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { input.requestFocus(); return true; }
                return false;
            }
        });
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boardFilter = board;
                buildBoardChips();
                doFilter();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(8), 0);
        boardBar.addView(t, lp);
    }

    private void loadCatalog() {
        status("正在读取游戏目录…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<ContentProvider.RomEntry> cat = ProviderRegistry.rom().catalog(platform);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            catalog = cat;
                            buildBoardChips();
                            String prefill = getIntent().getStringExtra("q");
                            if (prefill != null) {
                                input.setText(prefill);
                                input.setSelection(prefill.length());
                            }
                            doFilter();
                            status("数据源 " + ProviderRegistry.rom().id());
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            status("目录读取失败：" + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    /** Fold a string for matching: lowercase, drop punctuation/spaces. Keeps CJK. */
    /** Chinese display name from the arcade name table (consoles have none). */
    private static String cnOf(String driver) {
        return ArcadeCatalog.chineseName(driver);
    }

    private static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    private void doFilter() {
        String q = input.getText().toString().trim();
        results.clear();
        if (!platform.arcade) {
            // consoles: one search implementation only — the provider's, which
            // ranks canonical names (exact base title > prefix > token order >
            // substring, junk dumps pushed down). The UI previously re-implemented
            // a crude rank and buried "Super Mario World" under "New Super Mario
            // Land", so it is gone.
            if (q.length() > 0) {
                try {
                    results.addAll(ProviderRegistry.rom().search(platform, q, 200));
                } catch (Exception ignored) { }
            }
            adapter.notifyDataSetChanged();
            countView.setText(q.length() == 0
                    ? "目录共 " + catalog.size() + " 个游戏，输入英文关键字（No-Intro 标准名）"
                    : (results.isEmpty() ? "没有匹配结果" : results.size() + " 个结果"));
            return;
        }
        // arcade keeps the board-category filter, which needs the local walk
        String foldedQuery = fold(q);
        if (q.length() > 0) {
            java.util.ArrayList<ContentProvider.RomEntry> hits = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> ranks = new java.util.ArrayList<>();
            for (ContentProvider.RomEntry e : catalog) {
                String driver = stripExt(e.name);
                if (boardFilter != null
                        && !boardFilter.equals(ArcadeCatalog.boardOf(driver))) continue;
                String cnName = cnOf(driver);
                String foldedHay = fold((cnName != null ? cnName + "\n" : "") + e.name);
                boolean hit = true;
                for (String t : q.toLowerCase().split("\\s+")) {
                    String ft = fold(t);
                    if (ft.length() > 0 && !foldedHay.contains(ft)) { hit = false; break; }
                }
                if (!hit) continue;
                int rank = 3;
                String fd = fold(driver);
                if (fd.equals(foldedQuery)) rank = 0;
                else if (fd.startsWith(foldedQuery)) rank = 1;
                else if (cnName != null && fold(cnName).startsWith(foldedQuery)) rank = 2;
                hits.add(e);
                ranks.add(rank);
            }
            Integer[] order = new Integer[hits.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            final java.util.List<Integer> rk = ranks;
            java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
                @Override public int compare(Integer a, Integer b) { return rk.get(a) - rk.get(b); }
            });
            for (Integer i : order) {
                results.add(hits.get(i));
                if (results.size() >= 200) break;
            }
        } else {
            for (ContentProvider.RomEntry e : catalog) {
                if (boardFilter != null
                        && !boardFilter.equals(ArcadeCatalog.boardOf(stripExt(e.name)))) continue;
                results.add(e);
                if (results.size() >= 200) break;
            }
        }
        adapter.notifyDataSetChanged();
        String scope = boardFilter == null ? "全部" : boardFilter;
        countView.setText(q.length() == 0 && boardFilter == null
                ? "目录共 " + catalog.size() + " 个游戏，可输入中文/英文关键字，或选上面的分类"
                : "「" + scope + "」" + (q.length() == 0 ? "" : "搜索 " + q + "：")
                  + results.size() + " 个" + (results.size() >= 200 ? "+" : ""));
    }

    private void download(final int pos) {
        if (pos < 0 || pos >= results.size()) return;
        final ContentProvider.RomEntry e = results.get(pos);
        final File dest = new File(Files.gamesDir(platform), e.name);
        if (dest.exists()) {
            Notify.info("已存在：" + e.name);
            return;
        }
        status("开始下载 " + e.name);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ProviderRegistry.rom().download(e, dest, new ContentProvider.Progress() {
                        long last = 0;
                        @Override public void onProgress(final long got, final long total) {
                            long now = System.currentTimeMillis();
                            if (now - last < 400) return;
                            last = now;
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    status(total > 0
                                            ? "下载中 " + (got * 100 / total) + "%   " + got / 1024 + " / " + total / 1024 + " KB"
                                            : "下载中 " + got / 1024 + " KB");
                                }
                            });
                        }
                    });
                    ui.post(new Runnable() {
                        @Override public void run() {
                            status("完成：" + e.name);
                            Notify.success("下载完成：" + stripExt(e.name));
                            adapter.notifyDataSetChanged();
                        }
                    });
                } catch (final Exception ex) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            status("下载失败：" + ex.getMessage());
                            Notify.error("下载失败：" + ex.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }

    private void status(final String s) {
        ui.post(new Runnable() { @Override public void run() { statusView.setText(s); } });
    }

    private void showMenu() {
        final int pos = list.getSelectedItemPosition();
        if (pos < 0 || pos >= results.size()) return;
        final ContentProvider.RomEntry e = results.get(pos);
        final File dest = new File(Files.gamesDir(platform), e.name);
        boolean exists = dest.exists();
        ActionMenu.Item[] items = exists
                ? new ActionMenu.Item[]{
                    new ActionMenu.Item(Icons.PLAY_ARROW, "开始游戏"),
                    new ActionMenu.Item(Icons.DELETE, "删除本地文件").danger()}
                : new ActionMenu.Item[]{
                    new ActionMenu.Item(Icons.DOWNLOAD, "下载"),
                    new ActionMenu.Item(Icons.INFO, "查看详情")};
        ActionMenu.show(this, stripExt(e.name), items, new ActionMenu.OnPick() {
            @Override public void onPick(int i) {
                if (exists) {
                    if (i == 0) {
                        Intent it = new Intent(DownloadActivity.this, EmuActivity.class);
                        it.putExtra("emu", platform.id);
                        it.putExtra("rom", dest.getAbsolutePath());
                        startActivity(it);
                    } else {
                        ActionMenu.confirm(DownloadActivity.this, "删除本地文件？", "删除", new Runnable() {
                            @Override public void run() {
                                if (dest.delete()) {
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
            if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK) { finish(); return true; }
            if (code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_MENU) { showMenu(); return true; }
            if ((code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER) && list.hasFocus()) {
                download(list.getSelectedItemPosition());
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    private class ResultAdapter extends BaseAdapter {
        @Override public int getCount() { return results.size(); }
        @Override public Object getItem(int i) { return results.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int position, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                LinearLayout row = new LinearLayout(DownloadActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(8), dp(10), dp(8));

                ImageView cover = new ImageView(DownloadActivity.this);
                cover.setBackgroundColor(Theme.BG3);
                row.addView(cover, new LinearLayout.LayoutParams(dp(40), dp(52)));

                LinearLayout texts = new LinearLayout(DownloadActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(14), 0, 0, 0);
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
                h.row = row; h.cover = cover; h.name = nm; h.sub = sub; h.state = st;
                row.setTag(h);
                convert = row;
            } else {
                h = (Holder) convert.getTag();
            }

            ContentProvider.RomEntry e = results.get(position);
            String base = stripExt(e.name);
            String cn = cnOf(base);
            h.name.setText(cn != null ? cn + "  " + base : base);
            File dest = new File(Files.gamesDir(platform), e.name);
            boolean exists = dest.exists();
            long sz = exists ? dest.length() : 0;
            h.sub.setText(exists
                    ? (sz / 1024 + " KB · 已下载")
                    : ("来自 " + ProviderRegistry.rom().id()
                       + (e.size > 0 ? " · " + (e.size / 1024) + " KB" : "")));
            h.state.setText(exists ? Icons.CHECK_CIRCLE : Icons.CLOUD_DOWNLOAD);
            h.state.setTextColor(exists ? Theme.OK : theme.primary);

            h.cover.setImageBitmap(null);
            h.cover.setBackgroundColor(Theme.BG3);
            File cov = LibretroThumbnailsProvider.cacheFile(platform, base);
            if (cov.exists()) {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 4;
                h.cover.setImageBitmap(android.graphics.BitmapFactory.decodeFile(cov.getPath(), o));
            } else {
                final String fb = base;
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            if (ProviderRegistry.cover().cover(platform, fb) != null) {
                                ui.post(new Runnable() {
                                    @Override public void run() { adapter.notifyDataSetChanged(); }
                                });
                            }
                        } catch (Exception ignored) {}
                    }
                }).start();
            }
            return convert;
        }
    }

    private static class Holder {
        LinearLayout row; ImageView cover; TextView name; TextView sub; TextView state;
    }
}
