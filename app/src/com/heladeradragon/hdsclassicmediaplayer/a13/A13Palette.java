package com.heladeradragon.hdsclassicmediaplayer.a13;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Java port of the parts of Android 13 SystemUI media colouring (AOSP, Apache-2.0):
 * monet/ColorScheme.kt (seed scoring with filter=false, Style.CONTENT), monet/Shades.java
 * and media/controls/ui/MediaColorSchemes.kt. Pure Java so it is unit-testable.
 */
public final class A13Palette {
    private static final float ACCENT1_CHROMA = 48.0f;
    private static final int GOOGLE_BLUE = 0xFF1b6ef3;
    private static final float MIDDLE_LSTAR = 49.6f;

    /** accentPrimary, A1-100: play button background. */
    public final int playBg;
    /** textPrimaryInverse, N1-900: play/pause glyph. */
    public final int playIcon;
    /** surface, A2-800: card colour. */
    public final int surface;
    /** backgroundStart, A2-700: artwork scrim centre. */
    public final int scrimStart;
    /** backgroundEnd, A1-700: artwork scrim edge. */
    public final int scrimEnd;
    /** textPrimary, N1-50: title, buttons, seek bar. */
    public final int textPrimary;
    /** textSecondary, N2-200: artist. */
    public final int textSecondary;
    public final int seed;

    private A13Palette(int seed) {
        this.seed = seed;
        Cam cam = Cam.fromInt(seed);
        float hue = cam.getHue();
        double chroma = cam.getChroma();
        int[] a1 = shades(hue, (float) chroma);
        int[] a2 = shades(hue, (float) (chroma * 0.33));
        int[] n1 = shades(hue, (float) (chroma * 0.0833));
        playBg = a1[2];
        playIcon = n1[10];
        surface = a2[9];
        scrimStart = a2[8];
        scrimEnd = a1[8];
        textPrimary = n1[1];
        textSecondary = shades(hue, (float) (chroma * 0.1666))[3];
    }

    /**
     * @param allColors  WallpaperColors.getAllColors(): argb -> population
     * @param mainColors WallpaperColors.getMainColors() as argb, only used when populations are 0
     */
    public static A13Palette from(Map<Integer, Integer> allColors, List<Integer> mainColors) {
        int seed = seed(allColors, mainColors);
        return new A13Palette(seed == 0 ? GOOGLE_BLUE : seed);
    }

    /** {scrim centre, scrim edge} derived back from a card colour (A2-800); for mid-animation colours. */
    public static int[] scrimFor(int surface) {
        Cam cam = Cam.fromInt(surface);
        float hue = cam.getHue();
        float chroma = cam.getChroma();
        return new int[] {shades(hue, chroma)[8], shades(hue, chroma / 0.33f)[8]};
    }

    /**
     * Radius of the A13 artwork scrim. A13 drew the gradient as a layer of the artwork drawable
     * (radius 100%p = its shorter side) and centerCrop scaled both over the card, so the radius
     * follows the artwork's shape, not the card's. Unknown artwork size counts as square.
     */
    public static float scrimRadius(float cardWidth, float cardHeight, float artWidth, float artHeight) {
        if (artWidth <= 0f || artHeight <= 0f) return Math.max(cardWidth, cardHeight);
        float cover = Math.max(cardWidth / artWidth, cardHeight / artHeight);
        return Math.min(artWidth, artHeight) * cover;
    }

    /** {textPrimary, textSecondary} derived back from a card colour (A2-800); for mid-animation colours. */
    public static int[] textFor(int surface) {
        Cam cam = Cam.fromInt(surface);
        float hue = cam.getHue();
        float chroma = cam.getChroma() / 0.33f;
        return new int[] {shades(hue, chroma * 0.0833f)[1], shades(hue, chroma * 0.1666f)[3]};
    }

    /**
     * Looks up {@code argb} in {@code map}, tolerating up to {@code maxChannelDiff} per RGB channel
     * (Compose Oklab->sRGB animation round-trip can shift settled colours by +-1 LSB).
     */
    public static <V> V findNearest(Map<Integer, V> map, int argb, int maxChannelDiff) {
        if (map == null || map.isEmpty()) return null;
        V exact = map.get(argb);
        if (exact != null) return exact;
        int r0 = (argb >> 16) & 0xFF;
        int g0 = (argb >> 8) & 0xFF;
        int b0 = argb & 0xFF;
        V best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Map.Entry<Integer, V> e : map.entrySet()) {
            int k = e.getKey();
            int dr = Math.abs(((k >> 16) & 0xFF) - r0);
            int dg = Math.abs(((k >> 8) & 0xFF) - g0);
            int db = Math.abs((k & 0xFF) - b0);
            if (dr <= maxChannelDiff && dg <= maxChannelDiff && db <= maxChannelDiff) {
                int dist = dr * dr + dg * dg + db * db;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = e.getValue();
                }
            }
        }
        return best;
    }

    /** ColorScheme.getSeedColors(wallpaperColors, filter = false).first() */
    static int seed(Map<Integer, Integer> allColors, List<Integer> mainColors) {
        double total = 0;
        for (int p : allColors.values()) total += p;
        if (total == 0.0) {
            return mainColors == null || mainColors.isEmpty() ? GOOGLE_BLUE : mainColors.get(0);
        }
        Map<Integer, Cam> cams = new LinkedHashMap<>();
        double[] huePop = new double[360];
        for (Map.Entry<Integer, Integer> e : allColors.entrySet()) {
            Cam cam = Cam.fromInt(e.getKey());
            cams.put(e.getKey(), cam);
            huePop[Math.round(cam.getHue()) % 360] += e.getValue() / total;
        }
        Map<Integer, Double> score = new LinkedHashMap<>();
        for (Map.Entry<Integer, Cam> e : cams.entrySet()) {
            int hue = Math.round(e.getValue().getHue());
            double proportion = 0.0;
            for (int i = hue - 15; i <= hue + 15; i++) proportion += huePop[((i % 360) + 360) % 360];
            float chroma = e.getValue().getChroma();
            double chromaScore = chroma < ACCENT1_CHROMA
                    ? 0.1 * (chroma - ACCENT1_CHROMA) : 0.3 * (chroma - ACCENT1_CHROMA);
            score.put(e.getKey(), chromaScore + 0.7 * 100.0 * proportion);
        }
        // Stable sort, highest first; the first pick of every distinctness pass is the top
        // scorer, so it is the seed ColorScheme would use.
        List<Map.Entry<Integer, Double>> ranked = new ArrayList<>(score.entrySet());
        ranked.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        return ranked.isEmpty() ? GOOGLE_BLUE : ranked.get(0).getKey();
    }

    /** monet/Shades.of: index 0=s10, 1=s50, 2=s100, 3=s200 ... 8=s700, 9=s800, 10=s900. */
    static int[] shades(float hue, float chroma) {
        int[] s = new int[12];
        s[0] = Cam.getInt(hue, Math.min(40f, chroma), 99);
        s[1] = Cam.getInt(hue, Math.min(40f, chroma), 95);
        for (int i = 2; i < 12; i++) {
            float lStar = (i == 6) ? MIDDLE_LSTAR : 100 - 10 * (i - 1);
            s[i] = Cam.getInt(hue, chroma, lStar);
        }
        return s;
    }
}
