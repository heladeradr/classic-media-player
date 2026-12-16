package com.heladeradragon.hdsclassicmediaplayer;

import java.util.function.Function;

/**
 * Module settings. Stored as Settings.Secure strings so that the Settings app (writer, has
 * WRITE_SECURE_SETTINGS) and System UI (reader) share them. Pure Java: values come in through a
 * getter, so this is unit-testable on a desktop JVM.
 *
 * Meaning: the preset is Classic (the default: everything as in Android 13), Custom (each option
 * follows its own value) or New (the stock Android 17 player, nothing changed). K_CLASSIC is the
 * old on/off switch: "0" still means New, and the Settings page keeps it in step with the preset.
 */
public final class Config {
    public static final String K_CLASSIC = "a13media_classic";        // "1" / "0", default 1
    public static final String K_PRESET = "a13media_preset";         // "classic" / "custom", default classic
    public static final String K_PLAY = "a13media_play_square";      // A13 play button
    public static final String K_LAYOUT = "a13media_tall_layout";    // before v2.5: A13 spacing on/off (see K_SPACING)
    public static final String K_SPACING = "a13media_spacing";       // classic / comfortable / compact
    public static final String K_NOISE = "a13media_turbulence";      // turbulence noise
    public static final String K_TINT = "a13media_art_tint";         // 1 (classic) / balanced / 0 (stock)
    public static final String K_DOTS = "a13media_page_dots";        // page indicator dots
    public static final String K_STATUS = "a13media_status";          // written by System UI, shown in Settings; not a setting
    public static final String K_CARDS = "a13media_full_cards";      // full-width cards (no peeking next card)
    public static final String SPACING_CLASSIC = "classic";          // A13 as it was: text bottom-anchored beside the play button
    public static final String SPACING_COMFORTABLE = "comfortable";  // A13 spacing, text centred on the play button
    public static final String SPACING_COMPACT = "compact";          // A17 stock spacing
    // Clear / Dynamic / Dark reuse the old switch key and both of its stored values.
    public static final String TINT_CLASSIC = "1";
    public static final String TINT_BALANCED = "balanced";
    public static final String TINT_NEW = "0";
    public static final String PRESET_CLASSIC = "classic";
    public static final String PRESET_CUSTOM = "custom";
    public static final String PRESET_NEW = "new";
    public static final String NOISE_PRESS = "press";    // for a while after a button press (A13)
    public static final String NOISE_ALWAYS = "always";  // while the card plays ("1" from v2.1)
    public static final String NOISE_OFF = "0";

    public static final String[] ALL_KEYS = {K_CLASSIC, K_PRESET, K_PLAY, K_LAYOUT, K_SPACING, K_NOISE, K_TINT, K_DOTS, K_CARDS};

    /** What a hook belongs to. ALWAYS = only the master switch decides. */
    public enum Group { ALWAYS, PLAY, LAYOUT, NOISE, TINT, DOTS, CARDS, TINT_OR_NOISE }

    /** The effective state: every option already combined with the master switch and the preset. */
    public static final class Snapshot {
        /** layout = any Android 13 spacing (classic or comfortable); centred = comfortable. */
        public final boolean classic, custom, play, layout, centred, noise, noiseAlways, tint, balanced, dots, cards;
        public final String spacing;

        Snapshot(boolean classic, boolean custom, boolean play, String spacing,
                 String noiseMode, String tintMode, boolean dots, boolean cards) {
            this.classic = classic;
            this.custom = custom;
            this.play = classic && play;
            this.spacing = classic ? spacing : SPACING_COMPACT;
            this.layout = classic && !SPACING_COMPACT.equals(spacing);
            this.centred = classic && SPACING_COMFORTABLE.equals(spacing);
            this.noise = classic && !NOISE_OFF.equals(noiseMode);
            this.noiseAlways = classic && NOISE_ALWAYS.equals(noiseMode);
            this.tint = classic && !TINT_NEW.equals(tintMode);
            this.balanced = custom && TINT_BALANCED.equals(tintMode);
            this.dots = classic && dots;
            this.cards = classic && cards;
        }

        /** Dynamic observes mode changes even while Off, without drawing or ticking. */
        public boolean trackTurbulence() { return balanced || noise; }

        public boolean allows(Group g) {
            switch (g) {
                case PLAY: return play;
                case LAYOUT: return layout;
                case NOISE: return noise;
                case TINT: return tint;
                case DOTS: return dots;
                case CARDS: return cards;
                case TINT_OR_NOISE: return tint || noise;
                default: return classic;
            }
        }

        @Override
        public String toString() {
            if (!classic) return PRESET_NEW;
            return (custom ? "custom" : "classic") + " play=" + b(play) + " spacing=" + spacing
                    + " noise=" + (noiseAlways ? NOISE_ALWAYS : noise ? NOISE_PRESS : "0")
                    + " tint=" + (balanced ? TINT_BALANCED : b(tint)) + " dots=" + b(dots)
                    + " cards=" + b(cards);
        }

        private static String b(boolean v) { return v ? "1" : "0"; }
    }

    /** Everything on: the state before the first read, and the Classic preset. */
    public static final Snapshot DEFAULT = parse(k -> null);

    /** A missing or unreadable value means "on". Only an explicit "0" turns something off. */
    public static boolean on(Function<String, String> get, String key) {
        String v;
        try {
            v = get.apply(key);
        } catch (RuntimeException e) {
            v = null;
        }
        return !"0".equals(v);
    }

    /** PRESET_CLASSIC (default), PRESET_CUSTOM or PRESET_NEW. */
    public static String preset(Function<String, String> get) {
        String v = value(get, K_PRESET);
        if (PRESET_NEW.equals(v) || !on(get, K_CLASSIC)) return PRESET_NEW;
        return PRESET_CUSTOM.equals(v) ? PRESET_CUSTOM : PRESET_CLASSIC;
    }

    /**
     * SPACING_CLASSIC, SPACING_COMFORTABLE or SPACING_COMPACT, as the preset makes it. Before v2.5
     * this was the on/off switch K_LAYOUT: an explicit "0" there means compact, anything else classic.
     */
    public static String spacing(Function<String, String> get) {
        String preset = preset(get);
        if (PRESET_NEW.equals(preset)) return SPACING_COMPACT;
        if (PRESET_CLASSIC.equals(preset)) return SPACING_CLASSIC;
        String v = value(get, K_SPACING);
        if (SPACING_CLASSIC.equals(v) || SPACING_COMFORTABLE.equals(v) || SPACING_COMPACT.equals(v)) return v;
        return on(get, K_LAYOUT) ? SPACING_CLASSIC : SPACING_COMPACT;
    }

    /** The two legacy values retain their behaviour. Only Custom may select Balanced. */
    public static String tintMode(Function<String, String> get) {
        String preset = preset(get);
        if (PRESET_NEW.equals(preset)) return TINT_NEW;
        if (!PRESET_CUSTOM.equals(preset)) return TINT_CLASSIC;
        String v = value(get, K_TINT);
        if (TINT_BALANCED.equals(v)) return TINT_BALANCED;
        return TINT_NEW.equals(v) ? TINT_NEW : TINT_CLASSIC;
    }

    /** NOISE_PRESS, NOISE_ALWAYS or NOISE_OFF, as the preset makes it. */
    public static String noiseMode(Function<String, String> get) {
        String preset = preset(get);
        if (PRESET_NEW.equals(preset)) return NOISE_OFF;
        if (PRESET_CLASSIC.equals(preset)) return NOISE_PRESS;
        String v = value(get, K_NOISE);
        if (NOISE_OFF.equals(v)) return NOISE_OFF;
        return NOISE_ALWAYS.equals(v) || "1".equals(v) ? NOISE_ALWAYS : NOISE_PRESS;
    }

    private static String value(Function<String, String> get, String key) {
        try {
            return get.apply(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static Snapshot parse(Function<String, String> get) {
        String preset = preset(get);
        boolean custom = PRESET_CUSTOM.equals(preset);
        return new Snapshot(!PRESET_NEW.equals(preset), custom,
                !custom || on(get, K_PLAY),
                spacing(get),
                noiseMode(get),
                tintMode(get),
                !custom || on(get, K_DOTS),
                !custom || on(get, K_CARDS));
    }
}
