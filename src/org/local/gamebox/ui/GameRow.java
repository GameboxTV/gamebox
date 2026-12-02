package org.local.gamebox.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.Theme;

/** 一行「小封面 + 名字 + 副标题 + 右侧图标」。下载页和本地搜索页共用同一套样式。 */
public final class GameRow {
    public static final class Holder {
        public LinearLayout row;
        public ImageView cover;
        public TextView name;
        public TextView sub;
        public TextView state;
    }

    private GameRow() {}

    public static Holder build(Context c) {
        Holder h = new Holder();

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));

        ImageView cover = new ImageView(c);
        cover.setBackgroundColor(Theme.BG3);
        row.addView(cover, new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(52)));

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Ui.dp(14), 0, 0, 0);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        TextView name = new TextView(c);
        name.setTextSize(15);
        name.setTextColor(Theme.TEXT);
        name.setSingleLine(true);
        texts.addView(name);

        TextView sub = new TextView(c);
        sub.setTextSize(11);
        sub.setTextColor(Theme.TEXT3);
        sub.setSingleLine(true);
        texts.addView(sub);

        TextView state = new TextView(c);
        state.setTypeface(Ui.icons(c));
        state.setTextSize(16);
        row.addView(state);

        h.row = row;
        h.cover = cover;
        h.name = name;
        h.sub = sub;
        h.state = state;
        row.setTag(h);
        return h;
    }
}
