package com.heladeradragon.hdsclassicmediaplayer;

/**
 * "After press" timing of the noise, as Android 13 did it (MediaControlPanel): a button press
 * plays a 1.5s touch ripple; when the last ripple ends the noise starts, and it is told to finish
 * 7.5s later. Presses while it is running or fading out do not extend it.
 */
public final class PressWindow {
    static final long RIPPLE_MS = 1500;
    static final long PLAY_MS = 7500;
    static final long EASE_OUT_MS = 750;
    private static final long NONE = -1;

    private long rippleEnd = NONE;
    private long start = NONE;

    public synchronized void press(long now) {
        settle(now);
        rippleEnd = now + RIPPLE_MS;
    }

    /** True while the noise should be on (it then eases in and out by itself). */
    public synchronized boolean showing(long now) {
        settle(now);
        return start != NONE && now >= start && now < start + PLAY_MS;
    }

    /** True between a press and the end of its ripple. */
    public synchronized boolean pending(long now) {
        settle(now);
        return rippleEnd != NONE;
    }

    private void settle(long now) {
        if (rippleEnd == NONE || now < rippleEnd) return;
        if (start == NONE || rippleEnd >= start + PLAY_MS + EASE_OUT_MS) start = rippleEnd;
        rippleEnd = NONE;
    }
}