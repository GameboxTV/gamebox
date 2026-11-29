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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.scrape.GameEntry;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.ActionMenu;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.CoverGridAdapter;
import org.local.gamebox.ui.HintBar;
import org.local.gamebox.ui.Notify;
import org.local.gamebox.ui.TopBar;
import org.local.gamebox.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/** Local search across all platforms (system IME). */
public class SearchActivity extends BaseActivity {
    private Theme theme;
    private EditText input;
    private TextView count;
    private GridView grid;
    private CoverGridAdapter adapter;
    private final List<GameEntry> results = new ArrayList<>();
    private List<GameEntry> all = new ArrayList<>();
    private Handler ui;
    private Runnable debounce;

    private int dp(int v) { return Ui.dp(v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        ui = new Handler();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(TopBar.build(this, theme, Icons.ARROW_BACK + "  游戏盒 / 搜索本地游戏"),
                new LinearLayout.LayoutParams(-1, -2));

        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("输入游戏名，支持中文与英文");
        input.setTextSize(18);
        input.setTextColor(Theme.TEXT);
        input.setPadding(dp(16), dp(6), dp(16), dp(6));
        input.setBackgroundDrawable(Ui.card(Theme.BG2, 10, theme.primary));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.setMargins(dp(24), dp(8), dp(24), dp(6));
        root.addView(input, ilp);

        count = new TextView(this);
        count.setTextSize(12);
        count.setTextColor(Theme.TEXT3);
        count.setPadding(dp(28), 0, dp(24), dp(6));
        root.addView(count);

        adapter = new CoverGridAdapter(this, theme, results, 5);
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
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        grid.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent ev) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN
                        && keyCode == KeyEvent.KEYCODE_DPAD_UP
                        && grid.getSelectedItemPosition() < 5) {
                    input.requestFocus();
                    return true;
                }
                return false;
            }
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(HintBar.build(this, new String[][]{
                {"A", "开始游戏"}, {"Y", "操作菜单"}, {"B", "返回"},
        }));

        setContentView(root);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence c, int a, int b, int n) {}
            @Override public void afterTextChanged(Editable e) {
                if (debounce != null) ui.removeCallbacks(debounce);
                debounce = new Runnable() { @Override public void run() { doFilter(); } };
                ui.postDelayed(debounce, 250);
            }
        });
        input.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent ev) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    org.local.gamebox.ui.Selection.focusFirst(grid);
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

        new Thread(new Runnable() {
            @Override public void run() {
                final List<GameEntry> loaded = Library.scanAll();
                ui.post(new Runnable() {
                    @Override public void run() {
                        all = loaded;
                        count.setText(scopeText());
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void doFilter() {
        String q = input.getText().toString().toLowerCase().trim();
        results.clear();
        if (q.length() > 0) {
            String[] terms = q.split("\\s+");
            for (GameEntry g : all) {
                String hay = (g.displayName() + " " + g.romBase + " " + g.platform).toLowerCase();
                boolean hit = true;
                for (String t : terms) if (!hay.contains(t)) { hit = false; break; }
                if (hit) results.add(g);
            }
        }
        adapter.notifyDataSetChanged();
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

    private void launch(int pos) {
        if (pos < 0 || pos >= results.size()) return;
        GameEntry g = results.get(pos);
        Library.markPlayed(g);
        Intent i = new Intent(this, EmuActivity.class);
        i.putExtra("emu", g.platform.id);
        i.putExtra("rom", g.file.getAbsolutePath());
        startActivity(i);
    }

    private void showMenu() {
        final int pos = grid.getSelectedItemPosition();
        if (pos < 0 || pos >= results.size()) return;
        final GameEntry g = results.get(pos);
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
                        Intent d = new Intent(SearchActivity.this, DetailActivity.class);
                        d.putExtra("emu", g.platform.id);
                        d.putExtra("rom", g.file.getAbsolutePath());
                        startActivity(d);
                        break;
                    case 2:
                        ActionMenu.input(SearchActivity.this, "重命名", g.displayName(), new ActionMenu.OnText() {
                            @Override public void onText(String text) {
                                g.customName = text.trim();
                                org.local.gamebox.scrape.GameDb.store(g);
                                adapter.notifyDataSetChanged();
                                Notify.success("已重命名");
                            }
                        });
                        break;
                    case 3:
                        Library.scrapeOne(g);
                        Notify.info("正在刷新封面…");
                        break;
                    case 4:
                        ActionMenu.confirm(SearchActivity.this, "删除 " + g.displayName() + "？", "删除游戏", new Runnable() {
                            @Override public void run() {
                                if (g.file.delete()) {
                                    results.remove(g);
                                    all.remove(g);
                                    adapter.notifyDataSetChanged();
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
            if (code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_MENU) { showMenu(); return true; }
            if (code == KeyEvent.KEYCODE_BUTTON_B) { finish(); return true; }
            if ((code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER) && grid.hasFocus()) {
                launch(grid.getSelectedItemPosition());
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }
}
