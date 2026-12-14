package com.heladeradragon.hdsclassicmediaplayer;

/**
 * Geometry of the round cap at the start of the squiggly progress line.
 *
 * Android 13 drew a round dot at x = 0 (SquigglyProgress: canvas.drawPoint(0, startAmp * ...)).
 * Android 17 draws the wave with a round-capped stroke, but clips it to the track at x = 0, in the
 * middle of the curve, which cuts the line off straight. This computes where the wave is at x = 0
 * so a dot can be drawn there. It mirrors SeekBarTrack in Media.kt (A17): a chain of half waves,
 * each a quadratic bezier from y = 0 back to y = 0 with its control point at +-amplitude, hill
 * first, whose amplitude fades from full (left of the thumb) to zero over one wave length.
 */
public final class SquiggleCap {
    private SquiggleCap() {}

    /**
     * @param offsetFraction   animated wave offset, 0..1 of a wave length (the track shifts left by it)
     * @param waveLengthPx     wave length in px
     * @param animatedAmpPx    current (animated) amplitude in px
     * @param thumbPx          thumb position in px from the left of the track
     * @return y of the line at the left edge of the track, relative to the track's centre line;
     *         0 for anything that does not make sense
     */
    public static float startY(float offsetFraction, float waveLengthPx, float animatedAmpPx, float thumbPx) {
        if (!(waveLengthPx > 0f) || Float.isNaN(offsetFraction) || Float.isNaN(animatedAmpPx)
                || Float.isNaN(thumbPx) || Float.isInfinite(waveLengthPx)) {
            return 0f;
        }
        double half = waveLengthPx / 2.0;
        double offsetPx = (double) waveLengthPx * offsetFraction;
        double index = Math.floor(offsetPx / half);
        if (index < 0 || index > 1_000_000) return 0f;
        double t = offsetPx / half - index;
        double centerX = index * half + half / 2.0;
        double posDiff = centerX - (offsetPx + thumbPx);
        double ratio;
        if (posDiff <= 0) ratio = 1.0;
        else if (posDiff < waveLengthPx) ratio = 1.0 - posDiff / waveLengthPx;
        else ratio = 0.0;
        double sign = ((long) index) % 2 == 0 ? -1.0 : 1.0;
        return (float) (sign * animatedAmpPx * ratio * 2.0 * t * (1.0 - t));
    }
}
