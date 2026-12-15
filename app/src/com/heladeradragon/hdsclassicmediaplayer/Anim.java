package com.heladeradragon.hdsclassicmediaplayer;

/**
 * A number that glides to its target (exponential approach), used so the settings preview moves
 * smoothly to its new look when an option changes. Pure Java.
 */
public final class Anim {
    /** Seconds for about two thirds of the way; small = snappy. */
    public static final float TAU = 0.09f;

    public float value, target;
    private final float eps;

    public Anim(float start, float eps) {
        value = target = start;
        this.eps = eps;
    }

    public void to(float t) {
        target = t;
    }

    public void snap(float v) {
        value = target = v;
    }

    public boolean moving() {
        return value != target;
    }

    /** Advances by dt seconds; true while it is still moving. */
    public boolean step(float dt) {
        if (value == target) return false;
        if (!(dt > 0f)) return true;
        value += (target - value) * (1f - (float) Math.exp(-dt / TAU));
        if (Math.abs(target - value) <= eps) value = target;
        return value != target;
    }

    public static float lerp(float a, float b, float f) {
        return a + (b - a) * f;
    }

    /** Linear blend of two ARGB colours. */
    public static int lerpColour(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int out = 0;
        for (int shift = 24; shift >= 0; shift -= 8) {
            int ca = (a >>> shift) & 255, cb = (b >>> shift) & 255;
            out |= (Math.round(ca + (cb - ca) * f) & 255) << shift;
        }
        return out;
    }
}