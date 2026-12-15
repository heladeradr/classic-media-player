package com.heladeradragon.hdsclassicmediaplayer;

/**
 * Timing of the touch feedback on the real media card, as plain maths:
 * the play button's size bounce (Media.kt PlayPauseAction) and Material 3's pressed ripple.
 */
public final class ButtonFx {
    private ButtonFx() { }

    /** Play button scale: 1 -> 1.125 -> 1, each leg a 250 ms tween, ms since the click. */
    public static float bounce(long ms) {
        if (ms <= 0 || ms >= 500) return 1f;
        if (ms < 250) return 1f + 0.125f * Bezier.FAST_OUT_SLOW_IN.at(ms / 250f);
        return 1.125f - 0.125f * Bezier.FAST_OUT_SLOW_IN.at((ms - 250) / 250f);
    }

    /**
     * One Material 3 pressed ripple: the radius and the centre ease over 225 ms, the colour fades
     * in over 75 ms, and fades out over 150 ms once the finger is up (and the fade-in has finished).
     */
    public static final class Ripple {
        static final long GROW_MS = 225, FADE_IN_MS = 75, FADE_OUT_MS = 150;
        private static final long NONE = Long.MIN_VALUE;

        private long down = NONE, up = NONE;
        private float x0, y0, cx, cy, r0, r1;

        public void press(long now, float touchX, float touchY, float centreX, float centreY,
                          float startRadius, float endRadius, boolean bounded) {
            down = now;
            up = NONE;
            x0 = bounded ? touchX : centreX;
            y0 = bounded ? touchY : centreY;
            cx = centreX;
            cy = centreY;
            r0 = startRadius;
            r1 = endRadius;
        }

        public void release(long now) {
            if (down != NONE && up == NONE) up = now;
        }

        private float grow(long now) {
            return Bezier.FAST_OUT_SLOW_IN.at((now - down) / (float) GROW_MS);
        }

        public float radius(long now) {
            return down == NONE ? 0f : Anim.lerp(r0, r1, grow(now));
        }

        public float x(long now) {
            return down == NONE ? 0f : Anim.lerp(x0, cx, grow(now));
        }

        public float y(long now) {
            return down == NONE ? 0f : Anim.lerp(y0, cy, grow(now));
        }

        /** 0..1 multiplier for the ripple's colour alpha. */
        public float alpha(long now) {
            if (down == NONE) return 0f;
            float in = Math.max(0f, Math.min(1f, (now - down) / (float) FADE_IN_MS));
            if (up == NONE) return in;
            long fadeStart = Math.max(up, down + FADE_IN_MS);
            float out = 1f - Math.max(0f, Math.min(1f, (now - fadeStart) / (float) FADE_OUT_MS));
            return in * out;
        }

        public boolean active(long now) {
            if (down == NONE) return false;
            if (up == NONE) return true;
            long fadeStart = Math.max(up, down + FADE_IN_MS);
            return now < Math.max(fadeStart + FADE_OUT_MS, down + GROW_MS);
        }
    }
}