package dev.pgrazor.root;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.View;

/**
 * The page background: vivid ink diffusing in water. Nine saturated ink drops -- magenta,
 * cyan, gold, violet, teal, coral, blue, green, rose -- orbit a Lissajous path over a bright
 * paper-white water canvas. Every drop is drawn in three layers, like real pigment in liquid:
 * a cool indigo ink-shadow behind it, a wide soft wash that bleeds into its neighbours (this
 * is where the colours mix), and a near-opaque saturated core whose alpha falls off with a
 * power curve, so edges diffuse instead of cutting off. Small bright filaments wander the
 * fast lanes between drops. Plain View + Paint on the Canvas -- no SurfaceView, no
 * dependencies -- drawn edge to edge and evenly lit, so there is no vignette anywhere.
 */
final class LiquidGradientView extends View {

    /** The water: paper-bright, so the pigments read as pure colour against it. */
    private static final int WATER = Color.rgb(250, 250, 253);

    /** The ink shadow: a cool indigo pool with mass, drawn under each drop. */
    private static final int SHADOW = Color.rgb(52, 54, 88);

    /** Default palette: nine hues spread around the wheel so colours constantly mix. */
    private static final float[] RAINBOW = {320f, 200f, 45f, 275f, 165f, 15f, 225f, 100f, 340f};

    /** Ink drops: ampX, ampY, freqX, freqY, phaseX, phaseY, radius, weight. */
    private static final float[][] DROPS = {
        {0.30f, 0.24f, 0.43f, 0.31f, 0.0f, 1.7f, 0.52f, 0.46f},
        {0.34f, 0.20f, 0.29f, 0.40f, 2.4f, 0.3f, 0.58f, 0.44f},
        {0.22f, 0.30f, 0.37f, 0.25f, 4.1f, 2.9f, 0.48f, 0.46f},
        {0.28f, 0.26f, 0.23f, 0.47f, 1.2f, 4.6f, 0.55f, 0.43f},
        {0.36f, 0.18f, 0.49f, 0.21f, 5.3f, 1.1f, 0.50f, 0.45f},
        {0.20f, 0.28f, 0.33f, 0.44f, 3.0f, 5.5f, 0.46f, 0.46f},
        {0.32f, 0.22f, 0.27f, 0.35f, 0.8f, 3.7f, 0.56f, 0.42f},
        {0.26f, 0.25f, 0.41f, 0.28f, 5.9f, 0.5f, 0.44f, 0.45f},
        {0.24f, 0.31f, 0.31f, 0.39f, 2.0f, 2.2f, 0.49f, 0.43f},
    };

    /** Bright filaments: ampX, ampY, freqX, freqY, phaseX, phaseY, radius, alpha. */
    private static final float[][] FILAMENTS = {
        {0.38f, 0.30f, 0.90f, 1.10f, 0.4f, 2.6f, 0.075f, 0.84f},
        {0.30f, 0.36f, 1.25f, 0.85f, 3.3f, 5.1f, 0.060f, 0.82f},
        {0.42f, 0.24f, 0.75f, 1.30f, 5.6f, 1.4f, 0.070f, 0.84f},
        {0.26f, 0.40f, 1.10f, 0.95f, 1.9f, 4.0f, 0.055f, 0.80f},
    };

    private volatile float[] hues = RAINBOW;
    /** Per-orb pigment overrides: one ARGB per drop, 0 means "auto" (use `hues`). Null = all auto. */
    private volatile int[] orbColors;
    /** Multiplies every drop's radius: 1.0 is the default bloom; the size slider spans 0.3x - 2.0x. */
    private volatile float sizeScale = 1f;
    /** Scratch for converting a drop's individual colour to HSV (draw thread only). */
    private final float[] hsvScratch = new float[3];

    /** Per-frame scratch for the drop geometry, reused every frame (zero allocations). */
    private final float[] dropX = new float[DROPS.length];
    private final float[] dropY = new float[DROPS.length];
    private final float[] dropR = new float[DROPS.length];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Choreographer.FrameCallback tick = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            // Integrate the clock at the current speed so slider changes pace the flow live.
            if (lastFrame != 0) phase += (frameTimeNanos - lastFrame) / 1_000_000_000f * speed;
            lastFrame = frameTimeNanos;
            postInvalidateOnAnimation();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private boolean running;
    /** Animation clock: elapsed "flow time" in seconds. It accumulates at `speed`x real time,
     * so dragging the speed slider changes the pace smoothly instead of teleporting the field. */
    private float phase;
    /** Timestamp of the previous frame in nanos; 0 means the next frame only re-anchors. */
    private long lastFrame;
    /** How fast the ink flows: 1.0 is the natural pace, the slider spans 0.1 to 3.0. */
    private volatile float speed = 1f;

    LiquidGradientView(Context context) {
        super(context);
        // Paint the canvas colour immediately so nothing flashes before the first frame.
        setBackgroundColor(WATER);
        setWillNotDraw(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /**
     * Retint the ink. 0 (or a fully desaturated color) restores the full rainbow palette; any
     * saturated color spreads the nine drops around ITS hue (+/-170 degrees) instead, so the
     * mixing motion stays identical and the whole field just leans into the chosen colour
     * family.
     */
    void setTint(int argb) {
        if (argb == 0 || Color.alpha(argb) < 40) {
            hues = RAINBOW;
        } else {
            float[] hsv = new float[3];
            Color.colorToHSV(argb, hsv);
            float base = hsv[0];
            // The picked colour IS the orb colour: every drop takes the chosen hue, with a
            // narrow +/-26 degree spread so neighbouring orbs still blend into each other
            // instead of the whole field sitting as one flat disc of colour.
            hues = new float[]{base - 26f, base - 17f, base - 9f, base - 4f, base,
                               base + 4f, base + 9f, base + 17f, base + 26f};
        }
        invalidate();
    }

    /** Sets the animation speed multiplier (clamped to 0.1x - 3.0x); the flow keeps its phase. */
    void setSpeed(float s) {
        speed = Math.max(0.1f, Math.min(3f, s));
        invalidate();
    }

    /** Gives one drop its own pigment (argb 0 hands it back to the palette hue). */
    void setOrbColor(int index, int argb) {
        int[] colors = orbColors == null ? new int[DROPS.length] : orbColors.clone();
        colors[index] = argb;
        orbColors = colors;
        invalidate();
    }

    /** null (or all zeros) returns every drop to palette / hue-spread mode. */
    void setOrbColors(int[] colors) {
        orbColors = colors;
        invalidate();
    }

    /** Scales how big every drop blooms (clamped to 0.3x - 2.0x); orbits and motion are untouched. */
    void setOrbSize(float scale) {
        sizeScale = Math.max(0.3f, Math.min(2f, scale));
        invalidate();
    }

    /** Called from the activity lifecycle: the flow resumes/freezes exactly like before. */
    void onResume() {
        if (running) return;
        running = true;
        lastFrame = 0; // the next frame only re-anchors the clock, so a pause never jumps
        Choreographer.getInstance().postFrameCallback(tick);
        invalidate();
    }

    void onPause() {
        if (!running) return;
        running = false;
        lastFrame = 0;
    }

    @Override protected void onDraw(Canvas canvas) {
        float t = phase;
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float span = Math.max(w, h);

        // Bright, flat water: one single luminance across the whole page, so nothing reads
        // as a vignette and the inks stay the most vivid thing on the canvas.
        paint.setColor(WATER);
        canvas.drawRect(0, 0, w, h, paint);

        // Global swirl: the drops' orbit phases drift with time, so the whole field slowly
        // rotates and the hues slide through each other without the pattern ever repeating.
        float swirl = t * 0.05f;

        float[] hues = this.hues;
        int n = Math.min(hues.length, DROPS.length);

        // Drop geometry: Lissajous orbits around the page centre, each drop breathing in
        // size. Computed once per frame, then used by every pass below.
        for (int i = 0; i < n; i++) {
            float[] d = DROPS[i];
            dropX[i] = w * (0.5f + d[0] * (float) Math.sin(t * d[2] + d[4] + swirl));
            dropY[i] = h * (0.5f + d[1] * (float) Math.cos(t * d[3] + d[5] + swirl * 0.7f));
            dropR[i] = span * d[6] * sizeScale
                     * (1f + 0.20f * (float) Math.sin(t * (0.33f + 0.061f * i) + d[5] * 2f));
        }

        // Pass 1 -- ink shadows: a soft indigo pool directly beneath each drop, at the
        // drop's own centre. It gives every pigment mass and depth without being offset:
        // a shadow displaced from its drop casts a coloured ghost beside it, and through
        // the translucent cards floating over this view that ghost reads as chromatic
        // aberration fringing on the text.
        for (int i = 0; i < n; i++) {
            blobF(canvas, dropX[i], dropY[i], dropR[i] * 1.35f, SHADOW, 0.16f, 1.2f);
        }

        // Pass 2 -- the wash: each drop's wide soft skirt at 1.65x the core radius, drawn
        // light-saturated so overlapping skirts stay luminous where they meet -- this is
        // where the colours genuinely mix, pigment bleeding into pigment.
        for (int i = 0; i < n; i++) {
            orbPigment(i, hsvScratch);
            blobF(canvas, dropX[i], dropY[i], dropR[i] * 1.65f,
                  ink(hsvScratch[0], hsvScratch[1] * 0.79f, hsvScratch[2] * 0.99f), 0.20f, 1.5f);
        }

        // Pass 3 -- the cores: saturated pigment concentrated in the drop, but deliberately
        // softer at the centre than pure opacity: a gentler peak and a longer tail so every
        // orb has a soft heart instead of a hot bright middle.
        for (int i = 0; i < n; i++) {
            orbPigment(i, hsvScratch);
            float peak = Math.min(0.72f, DROPS[i][7] * 1.6f);
            blobF(canvas, dropX[i], dropY[i], dropR[i],
                  ink(hsvScratch[0], hsvScratch[1], hsvScratch[2]), peak, 1.85f);
        }

        // Pass 4 -- filaments: small, bright, fast-moving strands of diluted ink, the
        // wisps that make the water feel alive between the big drops.
        for (int i = 0; i < FILAMENTS.length; i++) {
            float[] f = FILAMENTS[i];
            float cx = w * (0.5f + f[0] * (float) Math.sin(t * f[2] + f[4]));
            float cy = h * (0.5f + f[1] * (float) Math.cos(t * f[3] + f[5]));
            orbPigment((i * 2 + 1) % hues.length, hsvScratch);
            blobF(canvas, cx, cy, span * f[6], ink(hsvScratch[0], 0.55f, hsvScratch[2]), f[7], 1.2f);
        }
    }

    /**
     * One ink blob: alpha follows peak * (1 - rho)^falloff across the radius, sampled into a
     * radial gradient. The power curve gives the drop a dense pigment heart with long,
     * softening skirts -- exactly how ink blooms in water -- instead of a flat disc with a
     * hard linear fade that muddies into grey where drops overlap.
     */
    private void blobF(Canvas canvas, float cx, float cy, float radius,
                       int rgb, float peak, float falloff) {
        int seg = 8;
        int color = rgb & 0x00FFFFFF;
        int[] colors = new int[seg + 1];
        for (int k = 0; k <= seg; k++) {
            float rho = k / (float) seg;
            int a = Math.round(255f * peak * (float) Math.pow(1f - rho, falloff));
            colors[k] = (a << 24) | color;
        }
        paint.setShader(new RadialGradient(cx, cy, radius, colors, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, paint);
    }

    /**
     * Fills `out` with the pigment of drop i as HSV: its individual colour when one has been
     * picked for it, the palette hue otherwise. Individual colours keep their own saturation and
     * brightness (clamped so no drop ever sinks into the water), which is what makes each orb
     * read as its own ink.
     */
    private void orbPigment(int i, float[] out) {
        int[] orbs = orbColors;
        if (orbs != null && i < orbs.length && orbs[i] != 0) {
            Color.colorToHSV(orbs[i], out);
            out[1] = Math.max(0.45f, out[1]);
            out[2] = Math.max(0.60f, out[2]);
        } else {
            out[0] = hues[i];
            out[1] = 0.95f;
            out[2] = 1f;
        }
    }

    /** A vivid pigment colour at the given saturation/value. */
    private static int ink(float hue, float sat, float value) {
        return Color.HSVToColor(new float[]{hue, sat, value});
    }
}
