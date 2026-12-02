package org.local.gamebox.ui;

import android.view.View;
import android.widget.AdapterView;
import android.widget.GridView;

/**
 * Bridges an AdapterView's focus + selection onto its child views, so components such as {@link
 * GameCard} can react to state_selected themselves.
 *
 * <p>AdapterView does not forward `selected` to children, and starts in touch mode (selected = -1)
 * on cold launch. Call {@link #sync} on item selection / focus changes, and {@link #focusFirst}
 * when a TV grid should immediately take focus.
 */
public class Selection {
    public static void sync(AdapterView<?> parent) {
        int pos =
                parent.hasFocus() ? parent.getSelectedItemPosition() : AdapterView.INVALID_POSITION;
        sync(parent, pos);
    }

    public static void sync(AdapterView<?> parent, int selectedPos) {
        if (!parent.hasFocus()) selectedPos = AdapterView.INVALID_POSITION;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            child.setSelected(parent.getPositionForView(child) == selectedPos);
        }
    }

    /** Exit touch mode on TV and highlight item 0 when the grid has items. */
    public static void focusFirst(final GridView grid) {
        if (grid.getCount() <= 0) return;
        grid.requestFocusFromTouch();
        int cur = grid.getSelectedItemPosition();
        final int target = cur >= 0 && cur < grid.getCount() ? cur : 0;
        grid.setSelection(target);
        grid.post(
                new Runnable() {
                    @Override
                    public void run() {
                        sync(grid, target);
                    }
                });
    }
}
