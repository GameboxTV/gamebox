package org.local.gamebox.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Card surface: rounded fill + optional hairline ring + soft outer glow/shadow.
 *
 * <p>The glow is painted inside the drawable's own padding band, so the content area never shrinks
 * when the card is focused. Used as the background of {@link GameCard}; pair two instances in a
 * StateListDrawable to react to state_selected.
 */
public class CardDrawable extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF temp = new RectF();

    private final int radiusDp;
    private final int ringDp;
    private final int glowDp;
    private int glowColor = 0;
    private int glowMaxAlpha = 0;

    public CardDrawable(int fillColor, int ringColor, int radiusDp, int ringDp, int glowDp) {
        this.radiusDp = radiusDp;
        this.ringDp = ringDp;
        this.glowDp = glowDp;
        fill.setColor(fillColor);
        fill.setStyle(Paint.Style.FILL);
        ring.setColor(ringColor);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(ringDp));
        glow.setStyle(Paint.Style.FILL);
    }

    /** Colour used for the soft outer halo when focused. */
    public CardDrawable withGlow(int color) {
        this.glowColor = color & 0x00FFFFFF;
        this.glowMaxAlpha = 0x38;
        return this;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        int glowPx = Ui.dp(glowDp);
        float r = Ui.dp(radiusDp);

        // Soft concentric outer halo: drawn outside the card body inside the padding band
        if (glowPx > 0 && glowMaxAlpha > 0) {
            int steps = 4;
            for (int i = 0; i < steps; i++) {
                float inset = glowPx * (i / (float) steps);
                temp.set(b);
                temp.inset(inset, inset);
                float rr = r + (glowPx - inset);
                // Outer layers are faintest; inner layers build up smoothly toward the ring
                int alpha = glowMaxAlpha * (i + 1) / (steps * steps);
                glow.setColor(glowColor | (alpha << 24));
                canvas.drawRoundRect(temp, rr, rr, glow);
            }
        }

        rect.set(b);
        rect.inset(glowPx, glowPx);
        canvas.drawRoundRect(rect, r, r, fill);

        if (ringDp > 0) {
            float half = Ui.dp(ringDp) / 2f;
            temp.set(rect);
            temp.inset(half, half);
            canvas.drawRoundRect(temp, r, r, ring);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fill.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        fill.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
