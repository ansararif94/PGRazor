package dev.pgrazor.root;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;

/**
 * Apple Liquid Glass materials for the installer UI, rendered the way the material actually
 * behaves rather than as flat tinted rectangles:
 *
 *  - The page is a neutral charcoal canvas with soft silver light bleeds -- vivid-but-neutral
 *    light floating behind the material, so every glass surface has something to transmit.
 *  - Every glass body is a frosted pane: a lighter-than-page translucent core (ground glass
 *    scatters the light behind it), uneven light transmission bleeds inside the pane, a frost
 *    veil, a specular sheen band hugging the top lip, a faint reflected kick on the bottom,
 *    and a key-light spark catching the top-left corner.
 *  - The edge that sells "glass" is a sweep-gradient specular rim: brightest where the light
 *    hits (top), wrapping down the sides, dark at the bottom -- like a real beveled pane.
 *
 * No hue anywhere: pure neutral silver glass. Three recipes share one renderer:
 * SMOKE (floating panes), WELL (the dark log console) and LIT (the luminous primary pill).
 */
final class Glass {
    private Glass() {}

    private static float dp(Context c, float value) {
        return value * c.getResources().getDisplayMetrics().density;
    }

    // ---- Page --------------------------------------------------------------------------

    /** The page: neutral near-black canvas with silver light bleeds for the glass to pick up. */
    static Drawable page(Context c) {
        return new NeutralPage();
    }

    private static final class NeutralPage extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void draw(Canvas canvas) {
            float w = canvas.getWidth();
            float h = canvas.getHeight();
            RectF all = new RectF(0, 0, w, h);
            paint.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{Color.rgb(10, 10, 12), Color.rgb(19, 19, 22)}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(all, paint);
            bleed(canvas, w * 0.14f, -h * 0.08f, w * 1.15f, 0x24FFFFFF);
            bleed(canvas, w * 1.10f, h * 0.30f, w * 0.90f, 0x18FFFFFF);
            bleed(canvas, w * 0.82f, h * 0.02f, w * 0.55f, 0x10FFFFFF);
            bleed(canvas, w * 0.25f, h * 1.06f, w * 1.00f, 0x10FFFFFF);
        }

        private void bleed(Canvas canvas, float cx, float cy, float radius, int color) {
            paint.setShader(new RadialGradient(cx, cy, radius,
                new int[]{color, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, canvas.getWidth(), canvas.getHeight(), paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    // ---- Glass material ----------------------------------------------------------------

    /** A floating glass pane (cards, pills): smoke material, hairline specular rim. */
    static Drawable card(Context c, float radiusDp) {
        return new LiquidGlass(c, Mode.SMOKE, dp(c, radiusDp));
    }

    /** The bottom-sheet material: denser frosted glass -- milky and readable, not transparent. */
    static Drawable sheet(Context c, float radiusDp) {
        return new LiquidGlass(c, Mode.FROST, dp(c, radiusDp));
    }

    /** A secondary pill: the same smoke material at pill geometry, with a touch ripple. */
    static Drawable secondaryPill(Context c) {
        return rippled(c, new LiquidGlass(c, Mode.SMOKE, 9999f), 0x16FFFFFF);
    }

    /** The primary pill: luminous lit glass -- the one bright element on the page. */
    static Drawable primaryPill(Context c) {
        return rippled(c, new LiquidGlass(c, Mode.LIT, 9999f), 0x1F000000);
    }

    /** The log console: a dark glass well -- same rim language, body kept deep for text. */
    static Drawable logBox(Context c) {
        return new LiquidGlass(c, Mode.WELL, dp(c, 22f));
    }

    private static Drawable rippled(Context c, Drawable content, int rippleColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(9999f);
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private enum Mode { SMOKE, WELL, LIT, FROST }

    /**
     * One renderer, three material recipes. Draws a full glass pane: frosted core, uneven
     * transmission, frost veil, top sheen, bottom kick, corner spark, then the sweep-gradient
     * specular rim on top. Everything is neutral silver -- no blue, no tint.
     */
    private static final class LiquidGlass extends Drawable {
        private final Mode mode;
        private final float radius;
        private final float edgeWidth;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF box = new RectF();

        LiquidGlass(Context c, Mode mode, float radiusPx) {
            this.mode = mode;
            this.radius = radiusPx;
            this.edgeWidth = Math.max(1f, dp(c, mode == Mode.WELL ? 1f : 1.25f));
        }

        @Override public void draw(Canvas canvas) {
            box.set(getBounds());
            float r = Math.min(radius, Math.min(box.width(), box.height()) / 2f);
            if (r <= 0f || box.width() <= 0f || box.height() <= 0f) return;
            float l = box.left, t = box.top, w = box.width(), h = box.height();

            clipPath.reset();
            clipPath.addRoundRect(box, r, r, Path.Direction.CW);
            int saved = canvas.save();
            canvas.clipPath(clipPath);

            body(canvas, l, t, w, h);
            transmission(canvas, l, t, w, h);
            veil(canvas, l, t, w, h);
            if (mode == Mode.SMOKE || mode == Mode.FROST) streak(canvas, l, t, w, h);
            sheen(canvas, l, t, w, h);
            kick(canvas, l, t, w, h);
            spark(canvas, l, t, w, h, r);
            canvas.restoreToCount(saved);

            rim(canvas, l, t, w, h, r);
        }

        /** Frosted core: ground glass scatters the light behind it, so it reads lighter than the page. */
        private void body(Canvas canvas, float l, float t, float w, float h) {
            int top;
            int bottom;
            if (mode == Mode.LIT) {
                top = Color.argb(0xF8, 251, 251, 253);
                bottom = Color.argb(0xF0, 200, 202, 208);
            } else if (mode == Mode.WELL) {
                // A dark glass well: kept deep for text, but translucent enough that the
                // moving light behind it shimmers through.
                top = Color.argb(0xEA, 22, 22, 27);
                bottom = Color.argb(0xE2, 28, 28, 34);
            } else if (mode == Mode.FROST) {
                // Frosted sheet: near-opaque milky ground glass. The frost reads through the
                // milk colour + sheen, NOT through transparency -- any real see-through lets
                // the bright page content ghost through and stops reading as ground glass.
                top = Color.argb(0xFA, 74, 76, 84);
                bottom = Color.argb(0xF6, 52, 53, 59);
            } else {
                // Smoke: a deep-tinted frost core. Kept dense enough that the vivid page
                // behind cannot bleed through the anti-aliased edges of the text sitting on
                // it -- at lower alpha the background tints glyph fringes red/cyan and the
                // text reads as chromatically aberrated. The sheen and streaks above still
                // carry the glass feel; only the transmission is reduced.
                top = Color.argb(0xB8, 44, 45, 52);
                bottom = Color.argb(0xA6, 26, 26, 31);
            }
            paint.setShader(new LinearGradient(0, t, 0, t + h, new int[]{top, bottom}, null,
                Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /** Uneven light transmission inside the pane -- the material is not a flat wash. */
        private void transmission(Canvas canvas, float l, float t, float w, float h) {
            int a = mode == Mode.LIT ? 0x10 : mode == Mode.WELL ? 0x09 : mode == Mode.FROST ? 0x0A : 0x18;
            paint.setShader(new RadialGradient(l + w * 0.22f, t - h * 0.30f, Math.max(w, h) * 0.95f,
                new int[]{(a << 24) | 0x00FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
            int b = mode == Mode.LIT ? 0x08 : mode == Mode.WELL ? 0x05 : 0x0C;
            paint.setShader(new RadialGradient(l + w * 1.02f, t + h * 1.18f, Math.max(w, h) * 0.85f,
                new int[]{(b << 24) | 0x00FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /** The frost: a thin white veil that lifts the material off the page. */
        private void veil(Canvas canvas, float l, float t, float w, float h) {
            int topA = mode == Mode.LIT ? 0x14 : mode == Mode.WELL ? 0x0E : mode == Mode.FROST ? 0x12 : 0x26;
            int botA = mode == Mode.LIT ? 0x06 : mode == Mode.WELL ? 0x06 : mode == Mode.FROST ? 0x08 : 0x12;
            paint.setShader(new LinearGradient(0, t, 0, t + h,
                new int[]{(topA << 24) | 0x00FFFFFF, (botA << 24) | 0x00FFFFFF}, null,
                Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /**
         * A soft diagonal refraction streak across the pane -- the bright band you see sweep
         * through real beveled glass when the light moves. Subtle, but it makes the material
         * read as glass instead of a flat tint.
         */
        private void streak(Canvas canvas, float l, float t, float w, float h) {
            int peak = mode == Mode.FROST ? 0x18 : 0x1E;
            paint.setShader(new LinearGradient(l - w * 0.15f, t, l + w * 0.55f, t + h,
                new int[]{0x00FFFFFF, (peak << 24) | 0x00FFFFFF, 0x00FFFFFF}, null,
                Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /** Specular sheen band hugging the top lip -- the fastest tell of real glass. */
        private void sheen(Canvas canvas, float l, float t, float w, float h) {
            float band = mode == Mode.WELL ? 0.30f : mode == Mode.LIT ? 0.42f
                : mode == Mode.FROST ? 0.50f : 0.55f;
            int peak = mode == Mode.LIT ? 0x59 : mode == Mode.WELL ? 0x2A
                : mode == Mode.FROST ? 0x2E : 0x4A;
            paint.setShader(new LinearGradient(0, t, 0, t + h * band,
                new int[]{(peak << 24) | 0x00FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /** Reflected kick along the bottom edge, like light bouncing off the desk below. */
        private void kick(Canvas canvas, float l, float t, float w, float h) {
            int peak = mode == Mode.LIT ? 0x00 : mode == Mode.WELL ? 0x10 : 0x22;
            if (peak == 0) return;
            paint.setShader(new LinearGradient(0, t + h, 0, t + h * 0.70f,
                new int[]{(peak << 24) | 0x00FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /** Key-light spark catching the top-left corner of the pane. */
        private void spark(Canvas canvas, float l, float t, float w, float h, float r) {
            int peak = mode == Mode.LIT ? 0x2E : mode == Mode.WELL ? 0x12 : 0x20;
            float reach = Math.max(w, h) * 0.9f;
            paint.setShader(new RadialGradient(l + r, t + r, reach,
                new int[]{(peak << 24) | 0x00FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(l, t, l + w, t + h, paint);
        }

        /**
         * The specular rim: a sweep gradient around the whole perimeter -- brightest at the
         * top where the light hits, wrapping the sides, fading at the bottom. On the lit pill
         * the rim is near-white; on smoke panes it is the silver catch-light.
         */
        private void rim(Canvas canvas, float l, float t, float w, float h, float r) {
            RectF edgeBox = new RectF(l + edgeWidth / 2f, t + edgeWidth / 2f,
                l + w - edgeWidth / 2f, t + h - edgeWidth / 2f);
            float er = Math.max(0f, r - edgeWidth / 2f);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(edgeWidth);
            int top = mode == Mode.LIT ? 0xC8 : mode == Mode.WELL ? 0x9E
                : mode == Mode.FROST ? 0x96 : 0xC4;
            int side = mode == Mode.LIT ? 0x2E : mode == Mode.WELL ? 0x46
                : mode == Mode.FROST ? 0x44 : 0x62;
            int bot = mode == Mode.LIT ? 0x1A : mode == Mode.WELL ? 0x30
                : mode == Mode.FROST ? 0x28 : 0x38;
            rim.setShader(new SweepGradient(edgeBox.centerX(), edgeBox.centerY(),
                new int[]{side, bot, side, top, side},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}));
            canvas.drawRoundRect(edgeBox, er, er, rim);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
