package org.local.gamebox;

import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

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

/** Local search across all platforms (system IME). */
public class SearchActivity extends BaseActivity {
    private Theme theme;
    private org.local.gamebox.ui.SearchField input;
    private TextView count;
    private org.local.gamebox.ui.GameListView list;
    private final List<GameEntry> results = new ArrayList<>();
    private List<GameEntry> all = new ArrayList<>();
    private Handler ui;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        ui = new Handler();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(
                TopBar.build(this, theme, Icons.ARROW_BACK + "  游戏盒 / 搜索本地游戏"),
                new LinearLayout.LayoutParams(-1, -2));

        input =
                new org.local.gamebox.ui.SearchField(
                        this,
                        theme,
                        "输入游戏名，支持中文与英文",
                        250,
                        new org.local.gamebox.ui.SearchField.OnQuery() {
                            @Override
                            public void onQuery(String q) {
                                doFilter();
                            }
                        });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.setMargins(Ui.dp(24), Ui.dp(8), Ui.dp(24), Ui.dp(6));
        root.addView(input, ilp);

        count = new TextView(this);
        count.setTextSize(12);
        count.setTextColor(Theme.TEXT3);
        count.setPadding(Ui.dp(28), 0, Ui.dp(24), Ui.dp(6));
        root.addView(count);

        list =
                new org.local.gamebox.ui.GameListView(
                        this,
                        theme,
                        new android.widget.AdapterView.OnItemClickListener() {
                            @Override
                            public void onItemClick(
                                    android.widget.AdapterView<?> p, View v, int pos, long id) {
                                launch(pos);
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
                        bindLocal(h, position);
                    }
                });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(
                HintBar.build(
                        this,
                        new String[][] {
                            {"A", "开始游戏"}, {"Y", "操作菜单"}, {"B", "返回"},
                        }));

        setContentView(root);

        input.setDownTarget(
                new org.local.gamebox.ui.SearchField.DownTarget() {
                    @Override
                    public void focus() {
                        if (results.isEmpty()) return;
                        list.requestFocus();
                        list.setSelection(0);
                    }
                });
        // 带 q 起来就直接搜（和下载页同一个约定：这台盒子的输入法会吃掉 adb 注入的字符）
        String prefill = getIntent().getStringExtra("q");
        if (prefill != null) {
            input.setText(prefill);
            input.setSelection(prefill.length());
        }

        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                final List<GameEntry> loaded = Library.scanAll();
                                ui.post(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                all = loaded;
                                                // 目录是后台扫的：过滤可能跑得比它早（带 q 起来时），扫完再过滤一遍
                                                doFilter();
                                                // 等这一帧布局完成再要焦点，否则 ListView 还拿不到
                                                list.post(
                                                        new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                list.requestFocus();
                                                            }
                                                        });
                                            }
                                        });
                            }
                        })
                .start();
    }

    private void doFilter() {
        String q = input.getText().toString().toLowerCase().trim();
        results.clear();
        if (q.length() > 0) {
            String[] terms = q.split("\\s+");
            for (GameEntry g : all) {
                String hay = (g.displayName() + " " + g.romBase + " " + g.platform).toLowerCase();
                boolean hit = true;
                for (String t : terms)
                    if (!hay.contains(t)) {
                        hit = false;
                        break;
                    }
                if (hit) results.add(g);
            }
        } else {
            // 空查询：列出全部本地游戏，直接挑
            results.addAll(all);
        }
        list.notifyChanged();
        if (q.length() == 0) count.setText(scopeText());
        else if (results.isEmpty()) count.setText("没有匹配「" + input.getText() + "」的游戏");
        else count.setText("匹配 " + results.size() + " 个");
    }

    /** 「本地共 12 个游戏（红白机 / 超任 / 世嘉 / 街机）」。平台清单从 Platform 来，不写死。 */
    private String scopeText() {
        StringBuilder names = new StringBuilder();
        for (Platform p : Platform.all()) {
            if (names.length() > 0) names.append(" / ");
            names.append(p.label);
        }
        return "本地共 " + all.size() + " 个游戏（" + names + "）";
    }

    /** 只算当前要显示的这一行。 */
    private void bindLocal(org.local.gamebox.ui.GameRow.Holder h, int pos) {
        GameEntry g = results.get(pos);
        String name = g.displayName();
        h.name.setText(name);
        // 和下载页同一规则：标题是显示名，规范名放副标题，相同时不重复
        h.sub.setText(
                name.equals(g.romBase) ? g.platform.label : (g.platform.label + " · " + g.romBase));
        h.state.setText(Icons.PLAY_ARROW);
        h.state.setTextColor(theme.primary);
        list.cover().load(h, g.platform, g.romBase);
    }

    private void launch(int pos) {
        if (pos < 0 || pos >= results.size()) return;
        Library.play(this, results.get(pos));
    }

    private void showMenu() {
        final int pos = list.getSelectedItemPosition();
        if (pos < 0 || pos >= results.size()) return;
        final GameEntry g = results.get(pos);
        ActionMenu.show(
                this,
                g.displayName(),
                new ActionMenu.Item[] {
                    new ActionMenu.Item(Icons.PLAY_ARROW, "开始游戏"),
                    new ActionMenu.Item(Icons.INFO, "查看详情"),
                    new ActionMenu.Item(Icons.EDIT, "重命名"),
                    new ActionMenu.Item(Icons.REFRESH, "刷新封面"),
                    new ActionMenu.Item(Icons.DELETE, "删除游戏").danger(),
                },
                new ActionMenu.OnPick() {
                    @Override
                    public void onPick(int i) {
                        switch (i) {
                            case 0:
                                launch(pos);
                                break;
                            case 1:
                                Library.openDetail(SearchActivity.this, g);
                                break;
                            case 2:
                                ActionMenu.input(
                                        SearchActivity.this,
                                        "重命名",
                                        g.displayName(),
                                        new ActionMenu.OnText() {
                                            @Override
                                            public void onText(String text) {
                                                Library.rename(g, text);
                                                list.notifyChanged();
                                                Notify.success("已重命名");
                                            }
                                        });
                                break;
                            case 3:
                                Notify.info("正在刷新封面…");
                                Library.refreshCover(
                                        g,
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                list.notifyChanged();
                                                if ("ok".equals(g.coverState))
                                                    Notify.success("封面已更新");
                                                else if ("missing".equals(g.coverState))
                                                    Notify.error("没有找到封面");
                                                else Notify.error("封面获取失败，请稍后重试");
                                            }
                                        });
                                break;
                            case 4:
                                ActionMenu.confirm(
                                        SearchActivity.this,
                                        "删除 " + g.displayName() + "？",
                                        "删除游戏",
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                if (Library.delete(g)) {
                                                    results.remove(g);
                                                    all.remove(g);
                                                    list.notifyChanged();
                                                    Notify.success("已删除");
                                                } else Notify.error("删除失败");
                                            }
                                        });
                                break;
                        }
                    }
                });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleKeyEvent(ev)) return true;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_MENU) {
                showMenu();
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_B) {
                finish();
                return true;
            }
            if ((code == KeyEvent.KEYCODE_BUTTON_A
                            || code == KeyEvent.KEYCODE_ENTER
                            || code == KeyEvent.KEYCODE_DPAD_CENTER)
                    && list.hasFocus()) {
                launch(list.getSelectedItemPosition());
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }
}
