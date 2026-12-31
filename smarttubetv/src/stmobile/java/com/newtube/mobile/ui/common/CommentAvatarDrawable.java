package com.newtube.mobile.ui.common;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * MeTube(fork): a deterministic, locally generated comment avatar. The background is a two-stop
 * diagonal gradient picked from the commenter's name (never from a network photo) and the
 * foreground is the first letter of that name. Used for downloaded comments and as the fallback
 * whenever an online avatar is missing or fails to load.
 */
public final class CommentAvatarDrawable extends Drawable {
    private static final int[][] GRADIENTS = {
            {0xFF1E88E5, 0xFF42A5F5}, // blue
            {0xFFD81B60, 0xFFF06292}, // pink
            {0xFF43A047, 0xFF66BB6A}, // green
            {0xFFF4511E, 0xFFFF7043}, // deep orange
            {0xFF8E24AA, 0xFFAB47BC}, // purple
            {0xFF00897B, 0xFF26A69A}, // teal
            {0xFF3949AB, 0xFF5C6BC0}, // indigo
            {0xFFC62828, 0xFFEF5350}, // red
            {0xFF6D4C41, 0xFF8D6E63}, // brown
            {0xFF546E7A, 0xFF78909C}, // blue grey
    };

    private static final Typeface BOLD = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);

    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    @Nullable private final String mLetter;
    private final int mColorA;
    private final int mColorB;

    public CommentAvatarDrawable(@Nullable String name, int sizePx) {
        mLetter = initialOf(name);
        String key = name != null ? name.trim().toLowerCase(Locale.ROOT) : "";
        int hash = key.hashCode();
        int index = Math.floorMod(hash, GRADIENTS.length);
        mColorA = GRADIENTS[index][0];
        mColorB = GRADIENTS[index][1];
        mText.setColor(0xFFFFFFFF);
        mText.setTypeface(BOLD);
        mText.setTextAlign(Paint.Align.CENTER);
        if (sizePx > 0) {
            mText.setTextSize(sizePx * 0.46f);
        }
    }

    @Nullable
    public static String initialOf(@Nullable String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        if (trimmed.startsWith("@")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return null;
        }
        int end = trimmed.offsetByCodePoints(0, 1);
        return trimmed.substring(0, end).toUpperCase(Locale.getDefault());
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        mFill.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                mColorA, mColorB, Shader.TileMode.CLAMP));
        // Keep the glyph sized to the view even when the ImageView has padding/scale.
        int w = bounds.width();
        if (w > 0) {
            mText.setTextSize(w * 0.46f);
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) {
            return;
        }
        float radius = Math.min(b.width(), b.height()) / 2f;
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), radius, mFill);
        if (mLetter != null) {
            float baseline = b.exactCenterY() - (mText.descent() + mText.ascent()) / 2f;
            canvas.drawText(mLetter, b.exactCenterX(), baseline, mText);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        mFill.setAlpha(alpha);
        mText.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        mFill.setColorFilter(colorFilter);
        mText.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
