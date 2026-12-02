package org.local.gamebox.ui;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.GridView;

import org.local.gamebox.Theme;
import org.local.gamebox.scrape.GameEntry;

import java.util.List;

/**
 * 海报墙：五列网格 + 卡片适配器 + 焦点/选中同步 + 第一行上键的出口。
 *
 * <p>这段编排以前在每个界面各抄一遍（大厅、搜索页，逐行相同）。电视盒子上最容易 坏的就是这一摊：touch mode 里 setSelection 不生效、系统默认高亮是橙色的、
 * AdapterView 不会把 selected 转发给子 view（所以有 Selection 这个类）、 冷启动第一项没焦点。
 *
 * <p>调用方只要给数据、给「选中了做什么」「上键去哪」。
 */
public class PosterGrid extends GridView {
    public interface OnPick {
        void onPick(int position);
    }

    public interface OnMove {
        void onMove(int position);
    }

    public interface UpFromTop {
        void onUp();
    }

    private static final int COLS = 5;

    private final CoverGridAdapter adapter;
    private OnPick onPick;
    private OnMove onMove;
    private UpFromTop upFromTop;

    public PosterGrid(Activity a, Theme theme, List<GameEntry> games) {
        super(a);
        setNumColumns(COLS);
        setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        setVerticalSpacing(Ui.dp(16));
        setPadding(Ui.dp(20), Ui.dp(6), Ui.dp(20), Ui.dp(8));
        setClipToPadding(false);
        setClipChildren(false);
        // 盒子系统自带的选中高亮是橙色的，卡片自己画环
        setSelector(new ColorDrawable(0x00000000));

        adapter = new CoverGridAdapter(a, theme, games, COLS);
        setAdapter(adapter);
        adapter.attach(this);

        setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean has) {
                        // 冷启动是在 touch mode 里的，selected 还是 -1
                        if (has && getCount() > 0 && getSelectedItemPosition() < 0) setSelection(0);
                        Selection.sync(PosterGrid.this);
                    }
                });
        setOnItemClickListener(
                new AdapterView.OnItemClickListener() {
                    @Override
                    public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                        if (onPick != null) onPick.onPick(pos);
                    }
                });
        setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        Selection.sync(p, pos);
                        if (onMove != null) onMove.onMove(pos);
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> p) {}
                });
        setOnKeyListener(
                new View.OnKeyListener() {
                    @Override
                    public boolean onKey(View v, int keyCode, KeyEvent ev) {
                        // 第一行再往上，焦点交回顶栏 / 搜索框
                        if (ev.getAction() == KeyEvent.ACTION_DOWN
                                && keyCode == KeyEvent.KEYCODE_DPAD_UP
                                && getSelectedItemPosition() < COLS
                                && upFromTop != null) {
                            upFromTop.onUp();
                            return true;
                        }
                        return false;
                    }
                });
    }

    public void setOnPick(OnPick cb) {
        this.onPick = cb;
    }

    public void setOnMove(OnMove cb) {
        this.onMove = cb;
    }

    public void setUpFromTop(UpFromTop cb) {
        this.upFromTop = cb;
    }

    /** 数据改了（列表是调用方的，切完 notify 一下）。 */
    public void notifyChanged() {
        adapter.notifyDataSetChanged();
    }

    /** 让墙拿到焦点并选中第一项（电视上的惯例：开机就落在海报墙上）。 */
    public void focusFirst() {
        Selection.focusFirst(this);
    }

    /** 焦点在墙内时，把 selected 同步给子卡片。 */
    public void syncSelection() {
        Selection.sync(this);
    }
}
