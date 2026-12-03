package org.local.gamebox;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.Source;
import org.local.gamebox.ui.BaseActivity;
import org.local.gamebox.ui.HintBar;
import org.local.gamebox.ui.Icons;
import org.local.gamebox.ui.Qr;
import org.local.gamebox.ui.SourceServer;
import org.local.gamebox.ui.TopBar;
import org.local.gamebox.ui.Ui;

/**
 * 内容源：电视上只看不填。
 *
 * <p>盒子只有遥控器，输 URL 是折磨，所以这屏只做两件事：列出内容源、可切换； 增删改（尤其是名字）在手机上（{@link SourceServer}）。
 *
 * <p>网页服务只在这屏显示期间开着，退出就关。
 */
public class SourceActivity extends BaseActivity {
    private Theme theme;
    private final Handler ui = new Handler();
    private SourceServer server;
    private TextView where, status, addr;
    private ImageView qr;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.load(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG1);
        root.addView(
                TopBar.build(
                        this, theme, Icons.ARROW_BACK + "  " + getString(R.string.source_tv_title)),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setPadding(Ui.dp(32), Ui.dp(12), Ui.dp(32), 0);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        body.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        TextView current = new TextView(this);
        current.setTextSize(13);
        current.setTextColor(Theme.TEXT3);
        current.setText(getString(R.string.source_tv_current));
        left.addView(current);

        where = new TextView(this);
        where.setTextSize(20);
        where.setTextColor(Theme.TEXT);
        where.getPaint().setFakeBoldText(true);
        where.setPadding(0, Ui.dp(4), 0, Ui.dp(10));
        left.addView(where);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        left.addView(list);

        TextView how = new TextView(this);
        how.setTextSize(13);
        how.setTextColor(Theme.TEXT2);
        how.setPadding(0, Ui.dp(10), 0, 0);
        how.setText(getString(R.string.source_tv_hint));
        left.addView(how);

        TextView addrLabel = new TextView(this);
        addrLabel.setTextSize(13);
        addrLabel.setTextColor(Theme.TEXT3);
        addrLabel.setPadding(0, Ui.dp(18), 0, Ui.dp(4));
        addrLabel.setText(getString(R.string.source_tv_scan));
        left.addView(addrLabel);

        addr = new TextView(this);
        addr.setTextSize(26);
        addr.setTextColor(theme.primary);
        addr.setText("…");
        left.addView(addr);

        status = new TextView(this);
        status.setTextSize(13);
        status.setTextColor(Theme.TEXT3);
        status.setPadding(0, Ui.dp(14), 0, 0);
        left.addView(status);

        qr = new ImageView(this);
        qr.setBackgroundColor(Color.WHITE);
        qr.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(Ui.dp(230), Ui.dp(230));
        qlp.setMargins(Ui.dp(24), Ui.dp(8), 0, 0);
        body.addView(qr, qlp);

        root.addView(body, new LinearLayout.LayoutParams(-1, -2));
        root.addView(HintBar.build(this, new String[][] {{"B", getString(R.string.hint_back)}}));
        setContentView(root);

        where.setText(Source.label());
    }

    @Override
    protected void onResume() {
        super.onResume();
        server =
                new SourceServer(
                        new SourceServer.Status() {
                            @Override
                            public void onChange(final String text) {
                                ui.post(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                status.setText(text);
                                                refresh();
                                            }
                                        });
                            }
                        });
        boolean ok = server.start();
        String url = ok ? server.url() : null;
        refresh();
        if (url == null) {
            addr.setText(getString(R.string.source_no_network));
            status.setText(getString(R.string.source_need_wifi));
            qr.setVisibility(View.GONE);
            return;
        }
        addr.setText(url.replace("http://", ""));
        qr.setVisibility(View.VISIBLE);
        qr.setImageBitmap(qrBitmap(url));
        Feed.Manifest m = Feed.manifest();
        status.setText(
                m.errorRes != 0
                        ? m.error()
                        : getString(R.string.source_platforms, m.gameFiles.size()));
    }

    /** 重画「当前源 + 源列表」。 */
    private void refresh() {
        java.util.List<Source.Entry> entries = Source.all();
        where.setText(entries.isEmpty() ? getString(R.string.source_empty) : Source.label());
        if (list == null) return;
        list.removeAllViews();
        if (entries.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText(getString(R.string.source_empty_hint_tv));
            hint.setTextSize(14);
            hint.setTextColor(Theme.TEXT3);
            hint.setPadding(Ui.dp(4), Ui.dp(6), 0, 0);
            list.addView(hint, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        for (final Source.Entry e : entries) {
            final boolean active = e.id == Source.current().id;
            TextView row = new TextView(this);
            row.setText(
                    (active ? "● " : "○ ")
                            + Source.displayName(e)
                            + "    "
                            + Source.shortUrl(e.url));
            row.setTextSize(15);
            row.setTextColor(active ? theme.primary : Theme.TEXT2);
            row.setPadding(Ui.dp(4), Ui.dp(7), Ui.dp(4), Ui.dp(7));
            row.setFocusable(true);
            row.setBackgroundColor(active ? Theme.BG2 : Color.TRANSPARENT);
            row.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            switchTo(e);
                        }
                    });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** 切到这条源：先整份下载，成功了才算切换（旧的目录继续可用）。 */
    private void switchTo(final Source.Entry e) {
        status.setText(getString(R.string.source_switching, Source.displayName(e)));
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Source.install(
                                            e.url,
                                            new Source.Progress() {
                                                @Override
                                                public void onStep(
                                                        final int done,
                                                        final int total,
                                                        String name) {
                                                    ui.post(
                                                            new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    status.setText(
                                                                            getString(
                                                                                    R.string
                                                                                            .source_downloading,
                                                                                    done,
                                                                                    total));
                                                                }
                                                            });
                                                }
                                            });
                                    ui.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    refresh();
                                                    status.setText(
                                                            getString(
                                                                    R.string.source_switched_tv,
                                                                    Source.label()));
                                                }
                                            });
                                } catch (final Exception ex) {
                                    ui.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {
                                                    android.util.Log.w(
                                                            "gamebox", "switch source failed", ex);
                                                    status.setText(
                                                            getString(
                                                                    R.string.source_switch_fail,
                                                                    getString(Fail.textOf(ex))));
                                                }
                                            });
                                }
                            }
                        })
                .start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    /** 白底黑模块，四周留 4 个模块的静区。 */
    private Bitmap qrBitmap(String text) {
        Qr q = Qr.encode(text);
        if (q == null) return null;
        int quiet = 2; // ImageView 自带白边，这里再留一点
        int modules = q.size() + quiet * 2;
        int px = 512 / modules;
        if (px < 2) px = 2;
        int side = modules * px;
        Bitmap bm = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        int[] row = new int[side];
        for (int y = 0; y < side; y++) {
            int my = y / px - quiet;
            for (int x = 0; x < side; x++) {
                int mx = x / px - quiet;
                boolean dark =
                        my >= 0 && mx >= 0 && my < q.size() && mx < q.size() && q.isDark(mx, my);
                row[x] = dark ? 0xFF000000 : 0xFFFFFFFF;
            }
            bm.setPixels(row, 0, side, 0, y, side, 1);
        }
        return bm;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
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
