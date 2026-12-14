package com.heladeradragon.hdsclassicmediaplayer.a13;

/** Pure-Java stand-ins for the few android.* helpers the ported AOSP colour code needs. */
public final class ColorMath {
    private ColorMath() {}

    public static int red(int c) { return (c >> 16) & 0xFF; }
    public static int green(int c) { return (c >> 8) & 0xFF; }
    public static int blue(int c) { return c & 0xFF; }

    public static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Verbatim maths of com.android.internal.graphics.ColorUtils.XYZToColor (A13). */
    public static int XYZToColor(double x, double y, double z) {
        double r = (x * 3.2406 + y * -1.5372 + z * -0.4986) / 100;
        double g = (x * -0.9689 + y * 1.8758 + z * 0.0415) / 100;
        double b = (x * 0.0557 + y * -0.2040 + z * 1.0570) / 100;

        r = r > 0.0031308 ? 1.055 * Math.pow(r, 1 / 2.4) - 0.055 : 12.92 * r;
        g = g > 0.0031308 ? 1.055 * Math.pow(g, 1 / 2.4) - 0.055 : 12.92 * g;
        b = b > 0.0031308 ? 1.055 * Math.pow(b, 1 / 2.4) - 0.055 : 12.92 * b;

        return 0xFF000000
                | (clamp((int) Math.round(r * 255)) << 16)
                | (clamp((int) Math.round(g * 255)) << 8)
                | clamp((int) Math.round(b * 255));
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
}
