package org.local.gamebox;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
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

/** Game detail: big cover, metadata, actions (play/rename/refresh/delete). */
public class DetailActivity extends BaseActivity {
    private Theme theme;
    private GameEntry g;
    private ImageView cover;
    private TextView nameView, badgeView, metaView;
    private final java.util.List<TextView> actions = new java.util.ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);
        String rom = getIntent().getStringExtra(Library.EXTRA_ROM);
        Platform plat = Platform.of(getIntent().getStringExtra(Library.EXTRA_PLATFORM));
        if (plat == null) {
            finish();
            return;
        }
        g = Library.find(plat, rom);
        if (g == null) {
            finish();
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(
                TopBar.build(
                        this,
                        theme,
                        Icons.ARROW_BACK
                                + "  "
                                + getString(
                                        R.string.detail_title, plat + " / " + g.displayName(), "")),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.HORIZONTAL);
        main.setPadding(Ui.dp(40), Ui.dp(20), Ui.dp(40), Ui.dp(10));

        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(Theme.BG3);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(250), Ui.dp(334));
        main.addView(cover, clp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(Ui.dp(36), 0, 0, 0);
        main.addView(info, new LinearLayout.LayoutParams(0, -1, 1));

        nameView = new TextView(this);
        nameView.setTextSize(26);
        nameView.setTextColor(Theme.TEXT);
        nameView.getPaint().setFakeBoldText(true);
        info.addView(nameView);

        badgeView = new TextView(this);
        badgeView.setTextSize(13);
        badgeView.setTextColor(theme.primary);
        badgeView.setPadding(0, Ui.dp(8), 0, 0);
        info.addView(badgeView);

        metaView = new TextView(this);
        metaView.setTextSize(13);
        metaView.setTextColor(Theme.TEXT2);
        metaView.setPadding(0, Ui.dp(14), 0, 0);
        metaView.setLineSpacing(Ui.dp(4), 1f);
        info.addView(metaView);

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.VERTICAL);
        acts.setPadding(0, Ui.dp(16), 0, 0);
        String[][] defs = {
            {Icons.PLAY_ARROW, getString(R.string.menu_play)},
            {Icons.EDIT, getString(R.string.menu_rename)},
            {Icons.REFRESH, getString(R.string.menu_refresh_cover)},
            {Icons.DELETE, getString(R.string.menu_delete_game)},
        };
        for (int i = 0; i < defs.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(16), Ui.dp(11), Ui.dp(16), Ui.dp(11));
            row.setFocusable(true);
            TextView ic = new TextView(this);
            ic.setTypeface(Ui.icons(this));
            ic.setText(defs[i][0]);
            ic.setTextSize(17);
            ic.setTextColor(i == 3 ? Theme.DANGER : Theme.TEXT2);
            row.addView(ic);
            TextView lb = new TextView(this);
            lb.setText("  " + defs[i][1]);
            lb.setTextSize(15);
            lb.setTextColor(i == 3 ? Theme.DANGER : Theme.TEXT);
            row.addView(lb);
            row.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            doAction(idx);
                        }
                    });
            row.setOnFocusChangeListener(
                    new View.OnFocusChangeListener() {
                        @Override
                        public void onFocusChange(View v, boolean has) {
                            v.setBackgroundDrawable(
                                    has
                                            ? Ui.card(Theme.BG3, 8, theme.primary)
                                            : Ui.round(0x00000000, 8));
                        }
                    });
            acts.addView(row);
            if (i == 0) {
                final LinearLayout r0 = row;
                row.post(
                        new Runnable() {
                            @Override
                            public void run() {
                                r0.requestFocus();
                            }
                        });
            }
            actions.add(lb);
        }
        info.addView(acts);

        root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(
                HintBar.build(
                        this,
                        new String[][] {
                            {"A", getString(R.string.hint_ok)},
                            {"Y", getString(R.string.hint_menu)},
                            {"B", getString(R.string.hint_back)},
                        }));
        setContentView(root);
        render();
    }

    private void render() {
        nameView.setText(g.displayName());
        badgeView.setText(g.platform + "  ·  " + getString(R.string.detail_downloaded));

        StringBuilder m = new StringBuilder();
        m.append(getString(R.string.detail_rom)).append("    ").append(g.romBase).append(".zip\n");
        m.append(getString(R.string.detail_size))
                .append("    ")
                .append(g.size / 1024)
                .append(" KB\n");
        m.append(getString(R.string.detail_cover))
                .append("    ")
                .append(
                        "ok".equals(g.coverState)
                                ? getString(R.string.detail_scraped)
                                : ("missing".equals(g.coverState)
                                        ? getString(R.string.detail_no_cover_upstream)
                                        : getString(R.string.detail_not_scraped)))
                .append("\n");
        m.append(getString(R.string.detail_last_played))
                .append("    ")
                .append(g.lastPlayed > 0 ? ago(g.lastPlayed) : getString(R.string.detail_never));
        metaView.setText(m);

        cover.setImageBitmap(null);
        cover.setBackgroundColor(Theme.BG3);
        android.graphics.Bitmap bm = org.local.gamebox.ui.CoverImage.load(g.platform, g.romBase, 2);
        if (bm != null) cover.setImageBitmap(bm);
    }

    private String ago(long t) {
        long min = (System.currentTimeMillis() - t) / 60000;
        if (min < 60) return getString(R.string.hall_minutes_ago, min);
        long h = min / 60;
        if (h < 24) return getString(R.string.hall_hours_ago, h);
        return getString(R.string.hall_days_ago, h / 24);
    }

    private void doAction(int i) {
        switch (i) {
            case 0:
                Library.play(this, g);
                break;
            case 1:
                ActionMenu.input(
                        this,
                        getString(R.string.menu_rename),
                        g.displayName(),
                        new ActionMenu.OnText() {
                            @Override
                            public void onText(String text) {
                                Library.rename(g, text);
                                render();
                                Notify.success(getString(R.string.renamed));
                            }
                        });
                break;
            case 2:
                Library.refreshCover(
                        g,
                        new Runnable() {
                            @Override
                            public void run() {
                                render();
                                if ("ok".equals(g.coverState))
                                    Notify.success(getString(R.string.cover_updated));
                                else if ("missing".equals(g.coverState))
                                    Notify.error(getString(R.string.cover_missing));
                                else Notify.error(getString(R.string.cover_fail));
                            }
                        });
                break;
            case 3:
                ActionMenu.confirm(
                        this,
                        getString(R.string.delete_ask, g.displayName()),
                        getString(R.string.menu_delete_game),
                        new Runnable() {
                            @Override
                            public void run() {
                                if (Library.delete(g)) {
                                    Notify.success(getString(R.string.deleted));
                                    finish();
                                } else Notify.error(getString(R.string.delete_fail));
                            }
                        });
                break;
        }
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
        }
        return super.dispatchKeyEvent(ev);
    }
}
