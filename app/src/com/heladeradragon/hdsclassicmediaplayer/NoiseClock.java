package com.heladeradragon.hdsclassicmediaplayer;

/** Timing of the noise: fades over 750ms like A13, and only drifts while it is visible. */
public final class NoiseClock {
    static final float EASE_SECONDS = 0.75f;
    static final float SPEED_Z = 0.3f;
    /**
     * float32 precision of the simplex hash degrades past z~300 (audit_noise.py: fine <=300, glitchy
     * >=500). The noise is not periodic, so at Z_WRAP (~13 min of continuous playback) it fades out,
     * restarts at z=0 and fades back in.
     */
    public static final float Z_WRAP = 240f;

    public float level;
    public float z;
    private boolean wrapping;

    /** Returns true if something visible changed. */
    public boolean advance(boolean playing, float seconds) {
        float dt = Math.max(0f, Math.min(seconds, 0.1f));   // no jumps after a sleep
        float before = level;
        if (z >= Z_WRAP) wrapping = true;
        boolean show = playing && !wrapping;
        level = show ? Math.min(1f, level + dt / EASE_SECONDS)
                : Math.max(0f, level - dt / EASE_SECONDS);
        if (wrapping && level <= 0f) {   // invisible now: safe to restart the pattern
            z = 0f;
            wrapping = false;
            return before != 0f;
        }
        if (show) z += dt * SPEED_Z;
        return level != before || (show && dt > 0f);
    }
}