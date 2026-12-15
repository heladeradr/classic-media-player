package com.heladeradragon.hdsclassicmediaplayer;

/** A CSS-style cubic bezier easing curve through (0,0) and (1,1), like Compose's CubicBezierEasing. Pure Java. */
public final class Bezier {
    /** Compose's FastOutSlowInEasing, the default of tween(). */
    public static final Bezier FAST_OUT_SLOW_IN = new Bezier(0.4f, 0f, 0.2f, 1f);

    private final float x1, y1, x2, y2;

    public Bezier(float x1, float y1, float x2, float y2) {
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
    }

    /** Eased value for progress t (0..1, clamped). */
    public float at(float t) {
        if (!(t > 0f)) return 0f;
        if (t >= 1f) return 1f;
        float lo = 0f, hi = 1f, s = t;
        for (int i = 0; i < 28; i++) {
            s = (lo + hi) / 2;
            if (coord(s, x1, x2) < t) lo = s;
            else hi = s;
        }
        return coord(s, y1, y2);
    }

    private static float coord(float s, float a, float b) {
        float u = 1 - s;
        return 3 * u * u * s * a + 3 * u * s * s * b + s * s * s;
    }
}