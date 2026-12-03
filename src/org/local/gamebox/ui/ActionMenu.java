package org.local.gamebox.ui;

import android.app.Activity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.Theme;

/**
 * The ONE popup for the whole app: Y-key action menus, in-game menu, theme picker, confirms, text
 * input. Dark right-side drawer, dpad + stick navigable.
 */
public class ActionMenu {
    public static class Item {
        public final String icon, label;
        public boolean danger;

        public Item(String icon, String label) {
            this.icon = icon;
            this.label = label;
        }

        public Item danger() {
            danger = true;
            return this;
        }
    }

    public interface OnPick {
        void onPick(int index);
    }

    public interface OnText {
        void onText(String text);
    }

    private static Menu active;

    /** Called from BaseActivity.dispatchKeyEvent: menus own the pad while open. */
    public static boolean handleKeyEvent(KeyEvent ev) {
        Menu m = active;
        if (m == null) return false;
        return m.handleKey(ev.getKeyCode(), ev);
    }

    /**
     * Called from BaseActivity / EmuActivity onGenericMotionEvent: hat & stick navigate the menu.
     */
    public static boolean handleMotionEvent(MotionEvent ev) {
        Menu m = active;
        if (m == null) return false;
        if ((ev.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK) == 0) return false;
        return m.handleMotion(ev);
    }

    public static boolean isOpen() {
        return active != null;
    }

    public static void show(Activity a, String title, Item[] items, OnPick cb) {
        show(a, title, items, cb, null);
    }

    public static void show(Activity a, String title, Item[] items, OnPick cb, Runnable onDismiss) {
        new Menu(a, title, onDismiss).addItems(items, cb).open();
    }

    public static void confirm(Activity a, String title, String dangerLabel, final Runnable onYes) {
        new Menu(a, title, null)
                .addItems(
                        new Item[] {
                            new Item(Icons.CLOSE, a.getString(org.local.gamebox.R.string.cancel)),
                            new Item(Icons.DELETE, dangerLabel).danger(),
                        },
                        new OnPick() {
                            @Override
                            public void onPick(int i) {
                                if (i == 1) onYes.run();
                            }
                        })
                .open();
    }

    public static void input(Activity a, String title, String initial, OnText cb) {
        new Menu(a, title, null).addInput(initial, cb).open();
    }

    // ---- implementation ----

    private static class Menu {
        private final Activity a;
        private final Theme t;
        private final View mask;
        private final LinearLayout panel;
        private final Runnable onDismiss;
        private LinearLayout[] rows = new LinearLayout[0];
        private int sel = 0;
        private int stickDir = 0; // -1 up, 0 center, +1 down
        private OnPick onPick;
        private OnText onText;
        private EditText edit;

        Menu(Activity a, String title, Runnable onDismiss) {
            this.a = a;
            this.t = Theme.load(a);
            this.onDismiss = onDismiss;
            mask = new View(a);
            mask.setBackgroundColor(0x73000000);
            panel = new LinearLayout(a);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(Theme.BG2);
            panel.setPadding(Ui.dp(18), Ui.dp(18), Ui.dp(18), Ui.dp(18));
            panel.setFocusable(true);
            panel.setFocusableInTouchMode(true);
            if (title != null) {
                TextView h = new TextView(a);
                h.setText(title);
                h.setTextSize(16);
                h.setTextColor(Theme.TEXT);
                h.getPaint().setFakeBoldText(true);
                h.setPadding(Ui.dp(8), 0, 0, Ui.dp(12));
                panel.addView(h);
            }
        }

        Menu addItems(Item[] items, OnPick cb) {
            this.onPick = cb;
            rows = new LinearLayout[items.length];
            for (int i = 0; i < items.length; i++) {
                final int idx = i;
                rows[i] = buildRow(items[i]);
                rows[i].setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                dismiss(false);
                                if (onPick != null) onPick.onPick(idx);
                            }
                        });
                panel.addView(rows[i]);
            }
            return this;
        }

        Menu addInput(String initial, OnText cb) {
            this.onText = cb;
            edit = new EditText(a);
            edit.setSingleLine(true);
            edit.setText(initial);
            edit.setSelection(edit.getText().length());
            edit.setTextSize(16);
            edit.setTextColor(Theme.TEXT);
            edit.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(4));
            edit.setBackgroundDrawable(Ui.card(Theme.BG3, 8, t.primary));
            edit.setOnEditorActionListener(
                    new TextView.OnEditorActionListener() {
                        @Override
                        public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                            String text = edit.getText().toString();
                            dismiss(false);
                            if (onText != null) onText.onText(text);
                            return true;
                        }
                    });
            panel.addView(edit);
            return this;
        }

        private LinearLayout buildRow(Item it) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            TextView ic = new TextView(a);
            ic.setTypeface(Ui.icons(a));
            ic.setText(it.icon);
            ic.setTextSize(18);
            ic.setTextColor(it.danger ? Theme.DANGER : Theme.TEXT2);
            row.addView(ic);
            TextView lb = new TextView(a);
            lb.setText("  " + it.label);
            lb.setTextSize(15);
            lb.setTextColor(it.danger ? Theme.DANGER : Theme.TEXT);
            row.addView(lb);
            return row;
        }

        private void highlight() {
            for (int i = 0; i < rows.length; i++) {
                rows[i].setBackgroundDrawable(
                        i == sel ? Ui.card(Theme.BG3, 8, t.primary) : Ui.card(0x00000000, 8, 0));
            }
        }

        void open() {
            active = this;
            Ui.decor(a).addView(mask, new ViewGroup.LayoutParams(-1, -1));
            mask.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            dismiss(true);
                        }
                    });
            android.widget.FrameLayout.LayoutParams lp =
                    new android.widget.FrameLayout.LayoutParams(
                            Ui.dp(340), -1, android.view.Gravity.RIGHT);
            Ui.decor(a).addView(panel, lp);
            panel.setTranslationX(Ui.dp(340));
            panel.animate().translationX(0).setDuration(160).start();
            if (edit != null) {
                edit.requestFocus();
                edit.postDelayed(
                        new Runnable() {
                            @Override
                            public void run() {
                                InputMethodManager imm =
                                        (InputMethodManager)
                                                a.getSystemService(
                                                        android.content.Context
                                                                .INPUT_METHOD_SERVICE);
                                imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT);
                            }
                        },
                        200);
            } else {
                highlight();
            }
            panel.requestFocus();
        }

        private boolean handleMotion(MotionEvent ev) {
            if (edit != null || rows.length == 0) return true;
            float y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if (Math.abs(y) < 0.01f) y = ev.getAxisValue(MotionEvent.AXIS_Y);
            int dir = y < -0.5f ? -1 : (y > 0.5f ? 1 : 0);
            if (dir != stickDir) {
                stickDir = dir;
                if (dir < 0 && sel > 0) {
                    sel--;
                    highlight();
                } else if (dir > 0 && sel < rows.length - 1) {
                    sel++;
                    highlight();
                }
            }
            return true;
        }

        private boolean handleKey(int keyCode, KeyEvent ev) {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return true;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (edit == null && sel > 0) {
                        sel--;
                        highlight();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (edit == null && sel < rows.length - 1) {
                        sel++;
                        highlight();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BUTTON_A:
                case 190: // legacy XiaoJi A
                    if (edit != null) {
                        String text = edit.getText().toString();
                        dismiss(false);
                        if (onText != null) onText.onText(text);
                    } else {
                        int pick = sel;
                        dismiss(false);
                        if (onPick != null) onPick.onPick(pick);
                    }
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_BUTTON_MODE:
                case 189: // legacy XiaoJi B
                    dismiss(true);
                    return true;
            }
            return true;
        }

        void dismiss(boolean cancelled) {
            if (active == this) active = null;
            if (edit != null) {
                InputMethodManager imm =
                        (InputMethodManager)
                                a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                imm.hideSoftInputFromWindow(edit.getWindowToken(), 0);
            }
            panel.animate()
                    .translationX(Ui.dp(340))
                    .setDuration(140)
                    .withEndAction(
                            new Runnable() {
                                @Override
                                public void run() {
                                    Ui.decor(a).removeView(panel);
                                    Ui.decor(a).removeView(mask);
                                }
                            })
                    .start();
            if (cancelled && onDismiss != null) onDismiss.run();
        }
    }
}
