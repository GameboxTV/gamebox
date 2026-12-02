package org.local.gamebox.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import org.local.gamebox.Theme;

/**
 * 搜索框：样式 + 输入防抖 + 按需弹输入法 + 按下键的出口。
 *
 * <p>以前两个界面各写一遍（样式逐行相同、防抖一个 400ms 一个 250ms、 弹输入法的 postDelayed 还各有第三份在弹窗里）。
 */
public class SearchField extends android.widget.EditText {
    public interface OnQuery {
        void onQuery(String query);
    }

    /** 按方向下键时把焦点交给谁。 这里给的是一个动作，不是一个 View：空列表要落到第一项，有的页面中间还夹着一排分类按钮。 */
    public interface DownTarget {
        void focus();
    }

    private final Handler ui = new Handler();
    private Runnable pending;
    private DownTarget downTarget;

    public SearchField(
            Activity a, Theme theme, String hint, final int debounceMs, final OnQuery cb) {
        super(a);
        setSingleLine(true);
        setHint(hint);
        setTextSize(18);
        setTextColor(Theme.TEXT);
        setPadding(Ui.dp(16), Ui.dp(6), Ui.dp(16), Ui.dp(6));
        setBackgroundDrawable(Ui.card(Theme.BG2, 10, theme.primary));

        addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence c, int s, int b, int n) {}

                    @Override
                    public void onTextChanged(CharSequence c, int s, int b, int n) {}

                    @Override
                    public void afterTextChanged(Editable e) {
                        if (pending != null) ui.removeCallbacks(pending);
                        pending =
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        cb.onQuery(getText().toString().trim());
                                    }
                                };
                        ui.postDelayed(pending, debounceMs);
                    }
                });
        setOnKeyListener(
                new View.OnKeyListener() {
                    @Override
                    public boolean onKey(View v, int keyCode, KeyEvent ev) {
                        if (ev.getAction() == KeyEvent.ACTION_DOWN
                                && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                            if (downTarget != null) {
                                downTarget.focus();
                                return true;
                            }
                        }
                        return false;
                    }
                });
    }

    public void setDownTarget(DownTarget t) {
        this.downTarget = t;
    }

    /** 拿到焦点并把输入法叫出来（电视上没有触摸屏，用户看不见光标在哪）。 */
    public void focusForInput() {
        requestFocus();
        postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        InputMethodManager imm =
                                (InputMethodManager)
                                        getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                        imm.showSoftInput(SearchField.this, InputMethodManager.SHOW_IMPLICIT);
                    }
                },
                250);
    }
}
