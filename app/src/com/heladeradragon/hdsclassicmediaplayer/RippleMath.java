package com.heladeradragon.hdsclassicmediaplayer;

/**
 * The per-frame numbers of SystemUI's card ripple (a CIRCLE RippleShader driven the way Media.kt's
 * multiRippleEffect does it): linear progress over 1500 ms, eased for the size, fades from the raw
 * progress. Ported from AOSP android17-qpr2 RippleShader.kt. Pure Java.
 */
public final class RippleMath {
    private RippleMath() { }

    public static final long DURATION_MS = 1500;
    private static final Bezier STANDARD = new Bezier(0.2f, 0f, 0f, 1f);

    /** The uniforms that change per frame. Sizes are in the same units as the inputs (pixels). */
    public static final class Frame {
        public float width, height, thickness, cornerRadius, blur, fadeSparkle, fadeRing, fadeFill, time;
    }

    /** Whether the ripple has finished. */
    public static boolean done(long elapsedMs) {
        return elapsedMs >= DURATION_MS;
    }

    public static Frame at(long elapsedMs, float cardWidth, float cardHeight, float centreX, float centreY) {
        float raw = Math.max(0f, Math.min(1f, elapsedMs / (float) DURATION_MS));
        float progress = STANDARD.at(raw);
        float maxEdge = Math.max(Math.max(centreX, centreY), Math.max(cardWidth - centreX, cardHeight - centreY));
        Frame f = new Frame();
        f.width = f.height = maxEdge * 2 * progress;
        f.thickness = f.height * 0.5f;
        f.cornerRadius = Math.min(f.width, f.height);
        f.blur = 1.25f + (0.5f - 1.25f) * progress;
        f.fadeSparkle = fade(0f, 0.1f, 0.4f, 1f, raw);
        f.fadeRing = fade(0f, 0.1f, 0.3f, 1f, raw);
        f.fadeFill = fade(0f, 0f, 0f, 0.6f, raw);
        f.time = raw * DURATION_MS;
        return f;
    }

    static float sub(float start, float end, float progress) {
        if (start == end) return progress > start ? 1f : 0f;
        float min = Math.min(start, end), max = Math.max(start, end);
        float s = Math.min(Math.max(progress, min), max);
        return (s - start) / (end - start);
    }

    static float fade(float inStart, float inEnd, float outStart, float outEnd, float raw) {
        return Math.min(sub(inStart, inEnd, raw), 1f - sub(outStart, outEnd, raw));
    }
}