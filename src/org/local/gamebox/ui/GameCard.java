package org.local.gamebox.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.Theme;
import org.local.gamebox.provider.LibretroThumbnailsProvider;
import org.local.gamebox.scrape.GameEntry;

import java.io.File;
import java.util.HashMap;

/** Poster card: cover (full-bleed CENTER_CROP) + title, with its own border and glow. */
public class GameCard extends FrameLayout {
    private static final int GLOW_DP = 6;
    private static final int RADIUS_DP = 10;
    private static final int RING_DP = 2;

    private static final HashMap<String, Bitmap> coverCache = new HashMap<>();

    private final ImageView cover;
    private final TextView placeholder;
    private final TextView name;

    public GameCard(Activity a, Theme theme, int widthPx) {
        super(a);

        CardDrawable off = new CardDrawable(Theme.BG2, 0, RADIUS_DP, 0, GLOW_DP);
        CardDrawable on = new CardDrawable(Theme.BG2, theme.primary, RADIUS_DP, RING_DP, GLOW_DP)
                .withGlow(theme.primary);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_selected}, on);
        bg.addState(new int[]{}, off);
        setBackgroundDrawable(bg);
        int pad = Ui.dp(GLOW_DP);
        setPadding(pad, pad, pad, pad);

        LinearLayout inner = new LinearLayout(a);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(8));
        addView(inner, new FrameLayout.LayoutParams(-1, -2));

        int coverH = (int) ((widthPx - pad * 2) * 1.33f);

        FrameLayout coverBox = new FrameLayout(a);
        coverBox.setBackgroundColor(Theme.BG3);
        inner.addView(coverBox, new LinearLayout.LayoutParams(-1, coverH));

        cover = new ImageView(a);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverBox.addView(cover, new FrameLayout.LayoutParams(-1, -1));

        placeholder = new TextView(a);
        placeholder.setTypeface(Ui.icons(a));
        placeholder.setText(Icons.VIDEOGAME);
        placeholder.setTextSize(34);
        placeholder.setTextColor(0xFF3A424E);
        placeholder.setGravity(Gravity.CENTER);
        coverBox.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));

        name = new TextView(a);
        name.setTextSize(13);
        name.setTextColor(Theme.TEXT);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(0, Ui.dp(8), 0, Ui.dp(2));
        inner.addView(name);
    }

    @Override
    public void setSelected(boolean selected) {
        boolean changed = isSelected() != selected;
        super.setSelected(selected);
        if (changed) {
            float s = selected ? 1.03f : 1f;
            animate().scaleX(s).scaleY(s).setDuration(120).start();
        }
    }

    public void bind(GameEntry g) {
        name.setText(g.displayName());

        Bitmap bm = loadCover(g);
        cover.setImageBitmap(bm);
        placeholder.setVisibility(bm == null ? VISIBLE : GONE);
    }

    private static Bitmap loadCover(GameEntry g) {
        if (!"ok".equals(g.coverState)) return null;
        String key = g.platform + "/" + g.romBase;
        Bitmap cached = coverCache.get(key);
        if (cached != null) return cached;
        File f = LibretroThumbnailsProvider.cacheFile(g.platform, g.romBase);
        if (!f.exists()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 2;
        Bitmap bm = BitmapFactory.decodeFile(f.getPath(), o);
        if (bm != null) {
            if (coverCache.size() > 40) coverCache.clear();
            coverCache.put(key, bm);
        }
        return bm;
    }

    public static void clearCache() { coverCache.clear(); }
}
