import com.heladeradragon.hdsclassicmediaplayer.Anim;
import com.heladeradragon.hdsclassicmediaplayer.Bezier;
import com.heladeradragon.hdsclassicmediaplayer.ButtonFx;
import com.heladeradragon.hdsclassicmediaplayer.CarouselMath;
import com.heladeradragon.hdsclassicmediaplayer.CardRegistry;
import com.heladeradragon.hdsclassicmediaplayer.ComposeBits;
import com.heladeradragon.hdsclassicmediaplayer.Guard;
import com.heladeradragon.hdsclassicmediaplayer.Config;
import com.heladeradragon.hdsclassicmediaplayer.RippleMath;
import com.heladeradragon.hdsclassicmediaplayer.SquiggleCap;
import com.heladeradragon.hdsclassicmediaplayer.NoiseClock;
import com.heladeradragon.hdsclassicmediaplayer.PressWindow;
import com.heladeradragon.hdsclassicmediaplayer.a13.A13Palette;
import com.heladeradragon.hdsclassicmediaplayer.a13.Cam;
import java.io.File;
import java.util.List;
import java.util.Map;

public class GuardPaletteTest {
    static int fails, count;

    static void check(String name, boolean ok) {
        count++;
        if (!ok) { fails++; System.out.println("FAIL " + name); }
    }

    static float lstar(int argb) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = ((argb >> (16 - 8 * i)) & 255) / 255.0;
            c[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        double y = 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
        return (float) (y > 0.008856 ? 116 * Math.cbrt(y) - 16 : 903.3 * y);
    }


    // fakes shaped like the real SystemUI card view model (field names as left by R8)
    static class Playing { }
    static class Paused { }
    static class Action { Object state; Action(Object s) { state = s; } }
    static class DataModel { Object background; }
    static class Session { DataModel $dataModel = new DataModel(); }
    static class Card {
        Object key;
        Session $session = new Session();
        Action playPauseAction;
        Card(Object key, Object icon, Object state) {
            this.key = key;
            $session.$dataModel.background = icon;
            playPauseAction = state == null ? null : new Action(state);
        }
    }


    // v2.3: the artwork is found by object-graph search, not by compiler-generated field names
    static class FakeIcon { }
    static class EqualIcon extends FakeIcon {
        @Override public boolean equals(Object o) { return o instanceof EqualIcon; }
        @Override public int hashCode() { return 1; }
    }
    static class PairOfIcons {
        final FakeIcon first = new EqualIcon(), second = new EqualIcon();
    }
    static class Hop { Object next; Hop(Object n) { next = n; } }
    static class RenamedCard {
        Object key;
        Object zz;                 // an R8/compiler renamed capture field, no $session/$dataModel
        Action playPauseAction;
        RenamedCard(Object key, Object chain, Object state) {
            this.key = key; this.zz = chain; playPauseAction = new Action(state);
        }
    }
    static class Loop { Loop self = this; Object icon; }

    static void cardDiscoveryTests() {
        CardRegistry.setIconTest(o -> o instanceof FakeIcon);
        CardRegistry r = new CardRegistry();
        FakeIcon icon = new FakeIcon();
        check("renamed fields: icon found by type",
                r.register(new RenamedCard("r", new Hop(new Hop(icon)), new Playing())) && r.find(icon) != null && r.find(icon).playing());
        Loop loop = new Loop();
        loop.icon = new FakeIcon();
        check("cyclic object graph terminates", r.register(new RenamedCard("l", loop, new Paused())) && r.find(loop.icon) != null);
        Object far = new FakeIcon();
        Object chain = far;
        for (int i = 0; i < 12; i++) chain = new Hop(chain);
        check("search is depth bounded", r.register(new RenamedCard("d", chain, new Paused())) && r.find(far) == null);
        // two icons in one card (app icon + artwork): either identifies the card
        PairOfIcons pair = new PairOfIcons();
        check("distinct but equal icons are both tracked by identity",
                r.register(new RenamedCard("m", pair, new Playing())) && r.find(pair.first) != null
                        && r.find(pair.first) == r.find(pair.second));
        check("equals alone cannot steal a card's noise", r.find(new EqualIcon()) == null);
        check("card without any icon still registers", r.register(new RenamedCard("n", "no icon here", new Playing())));
    }
    static void cardTests() {
        Object iconA = new Object(), iconB = new Object(), iconC = new Object();
        CardRegistry r = new CardRegistry();
        check("register ok", r.register(new Card("a", iconA, new Playing())));
        check("register second", r.register(new Card("b", iconB, new Paused())));
        CardRegistry.Entry a = r.find(iconA), b = r.find(iconB);
        check("finds both", a != null && b != null && a != b);
        // the bug: one card playing must not make the other one play
        check("playing card plays", a.playing());
        check("other card does not", !b.playing());
        check("unknown artwork", r.find(iconC) == null && r.find(null) == null);
        check("equal but not same icon is not a match", r.find(new String("x")) == null);
        // same card again with a new track: same entry, new artwork, new state
        check("refresh", r.register(new Card("a", iconC, new Paused())));
        check("same entry after refresh", r.find(iconC) == a);
        check("old artwork forgotten", r.find(iconA) == null);
        check("state follows the card", !a.playing());
        Object iconD = new Object();
        check("no play action", r.register(new Card("c", iconD, null)) && r.find(iconD) != null && !r.find(iconD).playing());
        check("unreadable card rejected", !r.register(new Object()) && !r.register(null));
        for (int i = 0; i < 40; i++) r.register(new Card("k" + i, new Object(), new Playing()));
        check("registry stays bounded and usable", r.register(new Card("z", iconA, new Playing())) && r.find(iconA).playing());
    }
    static void statusTests() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        m.put("artwork", "");
        m.put("colours", "");
        check("all active", com.heladeradragon.hdsclassicmediaplayer.Status.build("2.3", "CP4A.1", m)
                .equals("v2.3 | build CP4A.1 | 2/2 features active"));
        m.put("carousel", "java.lang.NoSuchMethodException: androidx.compose.material3.carousel.CarouselKt.HorizontalCenteredHeroCarousel-p2lB3Bg");
        m.put("pageDots", "boom");
        String s = com.heladeradragon.hdsclassicmediaplayer.Status.build("2.3", "CP4A.1", m);
        check("counts active of total", s.contains("2/4 features active"));
        check("lists inactive with reason", s.contains("not active: carousel (NoSuchMethodException") && s.contains("pageDots (boom)"));
        check("reason is shortened", s.length() < 330 && s.contains("\u2026"));
        java.util.Map<String, String> many = new java.util.LinkedHashMap<>();
        for (int i = 0; i < 40; i++) many.put("feature" + i, "some failure reason number " + i + " with a long explanation text");
        check("status is capped", com.heladeradragon.hdsclassicmediaplayer.Status.build("2.3", "B", many).length() <= 600);
        check("idle", com.heladeradragon.hdsclassicmediaplayer.Status.idle("2.3", "B", "media player UI not found").equals("v2.3 | build B | idle: media player UI not found"));
        check("empty map", com.heladeradragon.hdsclassicmediaplayer.Status.build("2.3", "B", new java.util.LinkedHashMap<>()).contains("0/0"));
    }
    public static void main(String[] args) throws Exception {
        File f = File.createTempFile("guard", "");
        f.delete();
        long t = 1_000_000_000L;
        check("start1", new Guard(f, 1).onStart(t));
        check("start2", new Guard(f, 1).onStart(t + 1000));
        check("start3", new Guard(f, 1).onStart(t + 2000));
        check("loop -> safe", !new Guard(f, 1).onStart(t + 3000));
        check("safe is sticky", !new Guard(f, 1).onStart(t + 99_000_000L));
        check("new version resets", new Guard(f, 2).onStart(t));
        for (int i = 1; i < 10; i++) {
            Guard g = new Guard(f, 2);
            check("healthy restarts " + i, g.onStart(t + i));
            g.onHealthy();
        }
        Guard g = new Guard(f, 3);
        check("s", g.onStart(t));
        g.onHealthy();
        g.onCrash(t + 1);
        check("one crash ok", new Guard(f, 3).onStart(t + 2));
        g = new Guard(f, 3);
        g.onStart(t + 3);
        g.onCrash(t + 4);
        check("two crashes -> safe", !new Guard(f, 3).onStart(t + 5));
        check("unwritable fails closed", !new Guard(new File(f, "nope/x"), 1).onStart(t));
        f.delete();

        for (int seed : new int[] {0xFFCC2222, 0xFF22AA44, 0xFF2244CC, 0xFF808080, 0xFF000000, 0xFFFFFFFF}) {
            A13Palette p = A13Palette.from(Map.of(seed, 100), List.of(seed));
            String s = Integer.toHexString(seed);
            check(s + " playBg L90", Math.abs(lstar(p.playBg) - 90) < 2);
            check(s + " playIcon L10", Math.abs(lstar(p.playIcon) - 10) < 2);
            check(s + " surface L20", Math.abs(lstar(p.surface) - 20) < 2);
            int[] scrim = A13Palette.scrimFor(p.surface);
            check(s + " scrim L30", Math.abs(lstar(scrim[0]) - 30) < 2 && Math.abs(lstar(scrim[1]) - 30) < 2);
            check(s + " title L95", Math.abs(lstar(p.textPrimary) - 95) < 2);
            check(s + " artist L80", Math.abs(lstar(p.textSecondary) - 80) < 2);
            int[] text = A13Palette.textFor(p.surface);
            check(s + " text fallback", Math.abs(lstar(text[0]) - 95) < 2 && Math.abs(lstar(text[1]) - 80) < 2);
            System.out.printf("seed %s -> play %08x icon %08x card %08x scrim %08x %08x%n",
                    s, p.playBg, p.playIcon, p.surface, p.scrimStart, p.scrimEnd);
        }
        A13Palette mix = A13Palette.from(Map.of(0xFF808080, 900, 0xFFD02020, 100), List.of());
        // Style.CONTENT uses filter=false in A13 (ColorScheme.kt l.272), so population dominates and a grey-heavy
        // image gives a grey scheme; a colour-heavy image gives its colour.
        A13Palette greyHeavy = A13Palette.from(Map.of(0xFF808080, 900, 0xFFD02020, 100), List.of());
        check("A13: dominant grey wins", Cam.fromInt(greyHeavy.seed).getChroma() < 5);
        A13Palette redHeavy = A13Palette.from(Map.of(0xFF808080, 100, 0xFFD02020, 900), List.of());
        check("A13: dominant colour wins", Math.abs(Cam.fromInt(redHeavy.seed).getHue() - Cam.fromInt(0xFFD02020).getHue()) < 1);
        check("empty falls back", A13Palette.from(Map.of(), List.of()).seed != 0);
        Map<Integer, String> lookup = Map.of(0xFF283040, "trackA", 0xFF2C3444, "trackB");
        check("nearest exact", "trackA".equals(A13Palette.findNearest(lookup, 0xFF283040, 3)));
        check("nearest +-1 LSB", "trackA".equals(A13Palette.findNearest(lookup, 0xFF292F41, 3)));
        check("nearest picks closer", "trackB".equals(A13Palette.findNearest(lookup, 0xFF2B3343, 3)));
        check("nearest outside tolerance", A13Palette.findNearest(lookup, 0xFF353040, 3) == null);
        // static (011) and same (001) become different (010); uncertain (000) is untouched
        check("bits static", ComposeBits.different(0b011 << 13, 13) == 0b010 << 13);
        check("bits same", ComposeBits.different(0b001 << 7, 7) == 0b010 << 7);
        check("bits uncertain", ComposeBits.different(0x36, 13) == 0x36);
        check("bits neighbours kept", ComposeBits.different(0x7FFFFFFF, 16) == (0x7FFFFFFF & ~(0b101 << 16)));
        check("scrim square art = card width", Math.abs(A13Palette.scrimRadius(1000, 500, 600, 600) - 1000f) < 0.01f);
        check("scrim 16:9 art", Math.abs(A13Palette.scrimRadius(1000, 500, 1600, 900) - 562.5f) < 0.01f);
        check("scrim very wide art = card height", Math.abs(A13Palette.scrimRadius(1000, 500, 3000, 1000) - 500f) < 0.01f);
        check("scrim tall art = card width", Math.abs(A13Palette.scrimRadius(1000, 500, 500, 900) - 1000f) < 0.01f);
        check("scrim unknown art assumes square", A13Palette.scrimRadius(1000, 500, -1, -1) == 1000f);
        NoiseClock clock = new NoiseClock();
        check("paused and dark: no redraw", !clock.advance(false, 0.016f) && clock.level == 0f && clock.z == 0f);
        for (int i = 0; i < 46; i++) clock.advance(true, 0.016f);
        check("A13 ease in ~750ms", clock.level > 0.97f);
        clock.advance(true, 0.016f);
        check("full after 750ms", clock.level == 1f);
        float z = clock.z;
        check("drifts while playing", clock.advance(true, 0.1f) && Math.abs(clock.z - z - 0.03f) < 1e-5f);
        z = clock.z;
        clock.advance(true, 3600f);
        check("no jump after sleep", clock.z - z <= 0.031f);
        z = clock.z;
        for (int i = 0; i < 48; i++) clock.advance(false, 0.016f);
        check("eased out, frozen", clock.level == 0f && clock.z == z && !clock.advance(false, 0.016f));
        NoiseClock wrap = new NoiseClock();
        float maxZ = 0f; boolean sawDark = false, sawBack = false;
        for (int i = 0; i < 200000; i++) {   // ~55 min of 16ms frames, playing
            wrap.advance(true, 0.016f);
            maxZ = Math.max(maxZ, wrap.z);
            if (wrap.level == 0f) sawDark = true;
            if (sawDark && wrap.level == 1f) sawBack = true;
        }
        check("z never exceeds wrap limit", maxZ <= NoiseClock.Z_WRAP + 0.1f);
        check("wraps through dark and comes back", sawDark && sawBack);
        configTests();
        spacingTests();
        tintTests();
        squiggleTests();
        cardTests();
        cardDiscoveryTests();
        statusTests();
        noiseModeTests();
        pressTests();
        fxTests();
        rippleTests();
        filmTests();
        carouselTests();
        System.out.println(count + " checks, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }

    static void tintTests() {
        Map<String, String> m = new java.util.HashMap<>();
        check("fresh: classic artwork", Config.tintMode(m::get).equals(Config.TINT_CLASSIC)
                && Config.DEFAULT.tint && !Config.DEFAULT.balanced);
        m.put(Config.K_TINT, Config.TINT_BALANCED);
        check("preset Classic overrides Balanced", !Config.parse(m::get).balanced && Config.parse(m::get).tint);
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        m.put(Config.K_NOISE, Config.NOISE_OFF);
        m.put(Config.K_SPACING, Config.SPACING_COMPACT);
        Config.Snapshot s = Config.parse(m::get);
        check("Balanced applies to art even without noise", s.balanced && s.tint
                && s.allows(Config.Group.TINT_OR_NOISE) && !s.allows(Config.Group.NOISE));
        check("Balanced leaves compact spacing alone", !s.layout);
        check("Dynamic Off observes mode changes without enabling noise", s.trackTurbulence() && !s.noise);
        m.put(Config.K_NOISE, Config.NOISE_ALWAYS);
        check("Balanced + Always", Config.parse(m::get).balanced && Config.parse(m::get).noiseAlways);
        m.put(Config.K_NOISE, Config.NOISE_PRESS);
        check("Balanced + After press", Config.parse(m::get).noise && !Config.parse(m::get).noiseAlways);
        m.put(Config.K_PRESET, Config.PRESET_NEW);
        check("preset New overrides Balanced", !Config.parse(m::get).balanced && !Config.parse(m::get).tint);
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        check("returning to Custom restores Balanced", Config.parse(m::get).balanced);
        m.put(Config.K_CLASSIC, "0");
        check("master off overrides Balanced", !Config.parse(m::get).balanced && !Config.parse(m::get).tint);
        m.remove(Config.K_CLASSIC);
        m.put(Config.K_TINT, "0");
        check("legacy off leaves stock art + independent noise", !Config.parse(m::get).tint
                && !Config.parse(m::get).balanced && Config.parse(m::get).noise);
        for (String v : new String[] {"1", "unknown", null}) {
            m.put(Config.K_TINT, v);
            check("old/unknown setting stays classic: " + v,
                    Config.parse(m::get).tint && !Config.parse(m::get).balanced);
        }
        check("both observers watch the saved tint key",
                java.util.Arrays.asList(Config.ALL_KEYS).contains(Config.K_TINT));

        // The artist is A1-100. Check its actual quantized contrast, not the target
        // tone, over the shader's maximum Y including extra room for 8-bit rounding.
        double minimum = Double.POSITIVE_INFINITY;
        for (int r = 0; r <= 255; r += 51) for (int g = 0; g <= 255; g += 51) {
            for (int b = 0; b <= 255; b += 51) {
                int seed = 0xFF000000 | (r << 16) | (g << 8) | b;
                A13Palette p = A13Palette.from(Map.of(seed, 1), List.of());
                double tone = Math.min(lstar(p.playBg), lstar(p.textPrimary));
                double y = Math.pow((tone + 16) / 116, 3);
                minimum = Math.min(minimum, (y + 0.05) / (0.122 + 0.05));
            }
        }
        check("Balanced title and artist >= 4.5:1 across 216 seed colours", minimum >= 4.5);
        System.out.printf("Balanced minimum at Y=0.122: %.3f:1%n", minimum);
    }

    static void spacingTests() {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        check("spacing fresh install = classic", Config.spacing(m::get).equals(Config.SPACING_CLASSIC)
                && Config.DEFAULT.layout && !Config.DEFAULT.centred);
        m.put(Config.K_SPACING, Config.SPACING_COMFORTABLE);
        check("classic preset ignores saved spacing", !Config.parse(m::get).centred);
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        check("comfortable = A13 spacing, centred", Config.parse(m::get).layout && Config.parse(m::get).centred
                && Config.parse(m::get).allows(Config.Group.LAYOUT));
        m.put(Config.K_SPACING, Config.SPACING_CLASSIC);
        check("classic spacing = A13, not centred", Config.parse(m::get).layout && !Config.parse(m::get).centred);
        m.put(Config.K_SPACING, Config.SPACING_COMPACT);
        check("compact = stock layout", !Config.parse(m::get).layout && !Config.parse(m::get).centred
                && !Config.parse(m::get).allows(Config.Group.LAYOUT));
        m.remove(Config.K_SPACING);
        m.put(Config.K_LAYOUT, "0");
        check("v2.4 spacing switch off = compact", Config.spacing(m::get).equals(Config.SPACING_COMPACT));
        m.put(Config.K_LAYOUT, "1");
        check("v2.4 spacing switch on = classic", Config.spacing(m::get).equals(Config.SPACING_CLASSIC));
        m.put(Config.K_SPACING, "rubbish");
        check("unknown spacing value falls back", Config.spacing(m::get).equals(Config.SPACING_CLASSIC));
        m.put(Config.K_SPACING, Config.SPACING_COMFORTABLE);
        m.put(Config.K_PRESET, Config.PRESET_NEW);
        check("new preset spacing = compact", Config.spacing(m::get).equals(Config.SPACING_COMPACT)
                && !Config.parse(m::get).centred && !Config.parse(m::get).layout);
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        m.put(Config.K_CLASSIC, "0");
        check("master off beats comfortable", !Config.parse(m::get).centred && !Config.parse(m::get).layout);
    }

    static void configTests() {
        check("config fresh install = all on", Config.DEFAULT.classic && Config.DEFAULT.play && Config.DEFAULT.layout
                && Config.DEFAULT.noise && Config.DEFAULT.tint && Config.DEFAULT.dots && Config.DEFAULT.cards
                && !Config.DEFAULT.custom);
        Map<String, String> m = new java.util.HashMap<>();
        m.put(Config.K_NOISE, "0");
        check("classic preset ignores options", Config.parse(m::get).noise);
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        check("custom honours options", !Config.parse(m::get).noise && Config.parse(m::get).tint);
        check("tint-or-noise", Config.parse(m::get).allows(Config.Group.TINT_OR_NOISE));
        m.put(Config.K_CARDS, "0");
        check("custom cards off -> CARDS group denied, others kept",
                !Config.parse(m::get).allows(Config.Group.CARDS) && Config.parse(m::get).allows(Config.Group.DOTS));
        m.put(Config.K_PRESET, Config.PRESET_CLASSIC);
        check("classic preset ignores the cards option", Config.parse(m::get).allows(Config.Group.CARDS));
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        m.put(Config.K_CLASSIC, "0");
        Config.Snapshot off = Config.parse(m::get);
        check("master off disables every group", java.util.Arrays.stream(Config.Group.values()).noneMatch(off::allows));
        check("throwing getter = on", Config.parse(k -> { throw new SecurityException(); }).classic);
    }

    static void noiseModeTests() {
        Map<String, String> m = new java.util.HashMap<>();
        check("classic preset noise = after press", Config.DEFAULT.noise && !Config.DEFAULT.noiseAlways
                && Config.noiseMode(m::get).equals(Config.NOISE_PRESS));
        m.put(Config.K_NOISE, "1");
        check("classic preset ignores a saved always", !Config.parse(m::get).noiseAlways);
        m.put(Config.K_PRESET, Config.PRESET_CUSTOM);
        check("v2.1 value 1 = always", Config.parse(m::get).noiseAlways && Config.parse(m::get).noise);
        m.put(Config.K_NOISE, Config.NOISE_PRESS);
        check("custom after press", Config.parse(m::get).noise && !Config.parse(m::get).noiseAlways);
        m.put(Config.K_NOISE, Config.NOISE_ALWAYS);
        check("custom always", Config.parse(m::get).noiseAlways);
        m.put(Config.K_NOISE, Config.NOISE_OFF);
        check("custom off", !Config.parse(m::get).noise && !Config.parse(m::get).noiseAlways);
        m.put(Config.K_NOISE, Config.NOISE_ALWAYS);
        m.put(Config.K_PRESET, Config.PRESET_NEW);
        Config.Snapshot stock = Config.parse(m::get);
        check("new = stock: every group denied",
                java.util.Arrays.stream(Config.Group.values()).noneMatch(stock::allows));
        check("new preset noise off", Config.noiseMode(m::get).equals(Config.NOISE_OFF));
        check("stock player needs no card tracking", !Config.parse(m::get).trackTurbulence());
        m.clear();
        m.put(Config.K_CLASSIC, "0");
        check("old switch off shows as New", Config.preset(m::get).equals(Config.PRESET_NEW));
        m.put(Config.K_CLASSIC, "1");
        check("default preset = classic", Config.preset(m::get).equals(Config.PRESET_CLASSIC));
    }

    static void pressTests() {
        PressWindow w = new PressWindow();
        check("no press, no noise", !w.showing(0) && !w.pending(0));
        w.press(1000);
        check("waits for the 1.5s ripple", w.pending(2499) && !w.showing(2499));
        check("starts when the ripple ends", w.showing(2500) && !w.pending(2500));
        w.press(5000);
        check("a press while running does not extend", w.showing(9999) && !w.showing(10000));
        check("and does not restart it", !w.showing(11000));
        w.press(20000);
        check("plays again for a later press", !w.showing(21000) && w.showing(21500));
        w = new PressWindow();
        w.press(0);
        w.press(1000);
        check("overlapping ripples: the last one counts", !w.showing(2000) && w.showing(2500));
        w = new PressWindow();
        w.press(0);
        check("late first look keeps A13 timing", w.showing(8999) && !w.showing(9000));
        w = new PressWindow();
        w.press(0);
        w.press(7000);
        check("ripple ending during fade out is ignored", !w.showing(9100) && !w.showing(12000));
        w = new PressWindow();
        w.press(0);
        w.press(8300);
        check("ripple ending after fade out starts again", !w.showing(9500) && w.showing(9800));
    }
    static boolean near(float a, float b, float tol) { return Math.abs(a - b) <= tol; }

    static void fxTests() {
        Bezier e = Bezier.FAST_OUT_SLOW_IN;
        check("ease 0", e.at(0f) == 0f && e.at(-1f) == 0f);
        check("ease 1", e.at(1f) == 1f && e.at(2f) == 1f && e.at(Float.NaN) == 0f);
        check("ease monotonic", e.at(0.2f) < e.at(0.4f) && e.at(0.4f) < e.at(0.8f));
        check("fast out slow in starts slow, ends ahead", e.at(0.25f) < 0.25f && e.at(0.75f) > 0.75f);
        check("ease midpoint", near(e.at(0.5f), 0.8f, 0.05f));   // the curve is ~0.8 at half time
        Bezier a13 = new Bezier(0.518f, 0f, 0f, 1f);
        check("A13 curve ends", a13.at(0f) == 0f && a13.at(1f) == 1f && a13.at(0.5f) > 0.5f);

        check("bounce rest", ButtonFx.bounce(0) == 1f && ButtonFx.bounce(500) == 1f && ButtonFx.bounce(900) == 1f);
        check("bounce peak", near(ButtonFx.bounce(250), 1.125f, 1e-4f));
        check("bounce up then down", ButtonFx.bounce(100) > 1f && ButtonFx.bounce(100) < 1.125f
                && ButtonFx.bounce(400) > 1f && ButtonFx.bounce(400) < 1.125f);

        ButtonFx.Ripple r = new ButtonFx.Ripple();
        check("idle ripple", !r.active(0) && r.alpha(0) == 0f && r.radius(0) == 0f);
        r.press(1000, 10f, 10f, 50f, 20f, 5f, 40f, true);
        check("ripple starts at the touch", near(r.x(1000), 10f, 1e-3f) && near(r.y(1000), 10f, 1e-3f)
                && near(r.radius(1000), 5f, 1e-3f) && r.alpha(1000) == 0f);
        check("ripple fades in over 75 ms", near(r.alpha(1037), 0.493f, 0.02f) && r.alpha(1075) == 1f);
        check("ripple ends centred and full", near(r.x(1300), 50f, 1e-3f) && near(r.radius(1300), 40f, 1e-3f));
        check("held ripple stays", r.alpha(5000) == 1f && r.active(5000));
        r.release(6000);
        check("fades out over 150 ms", near(r.alpha(6075), 0.5f, 0.01f) && r.alpha(6150) == 0f);
        check("inactive after the fade", r.active(6100) && !r.active(6150));
        r = new ButtonFx.Ripple();
        r.press(0, 0f, 0f, 30f, 30f, 14f, 20f, false);
        check("unbounded ripple starts at the centre", near(r.x(0), 30f, 1e-3f) && near(r.y(0), 30f, 1e-3f));
        r.release(20);
        check("quick tap: fade out waits for the fade in", near(r.alpha(75), 1f, 1e-3f) && r.alpha(225) == 0f);
        check("quick tap: grow finishes", r.active(100) && !r.active(225));

        Anim v = new Anim(0f, 0.002f);
        check("anim idle", !v.step(0.016f) && v.value == 0f);
        v.to(1f);
        check("anim moves", v.step(0.016f) && v.value > 0f && v.value < 1f);
        for (int i = 0; i < 200; i++) v.step(0.016f);
        check("anim settles exactly", v.value == 1f && !v.moving());
        v.to(0f);
        check("anim huge dt does not overshoot", v.step(5f) || v.value >= 0f);
        check("anim lerp", Anim.lerp(2f, 4f, 0.5f) == 3f);
        check("colour lerp ends", Anim.lerpColour(0xFF000000, 0xFFFFFFFF, 0f) == 0xFF000000
                && Anim.lerpColour(0xFF000000, 0xFFFFFFFF, 1f) == 0xFFFFFFFF);
        check("colour lerp mid", Anim.lerpColour(0xFF000000, 0xFFFFFFFF, 0.5f) == 0xFF808080);
        check("colour lerp alpha", (Anim.lerpColour(0x00FF0000, 0xFFFF0000, 0.5f) >>> 24) == 128);
    }

    static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.01f;
    }

    static void carouselTests() {
        float w = 360;
        // peek: [anchor 10 | large w-56 | small 48 | anchor 10], 8dp apart
        CarouselMath.Strategy peek = new CarouselMath.Strategy(w, 8, false);
        check("peek large item = width - small - spacing", near(peek.itemSize, w - 56));
        float peekMax = peek.pageScroll(1, 2);
        check("peek page 1 settles at w-104 (M3 max scroll)", near(peekMax, w - 104));
        CarouselMath.Placement a0 = CarouselMath.place(peek, 0, 2, 0), a1 = CarouselMath.place(peek, 1, 2, 0);
        check("peek at rest: card 0 is the large item", near(a0.centre, (w - 56) / 2) && near(a0.mask, w - 56));
        check("peek at rest: card 1 is the 48dp peek at the right edge", near(a1.centre, w - 24) && near(a1.mask, 48));
        CarouselMath.Placement b0 = CarouselMath.place(peek, 0, 2, peekMax), b1 = CarouselMath.place(peek, 1, 2, peekMax);
        check("peek at the end: card 1 is the large item at the right", near(b1.centre, 56 + (w - 56) / 2) && near(b1.mask, w - 56));
        check("peek at the end: card 0 is the 48dp peek at the left", near(b0.centre, 24) && near(b0.mask, 48));
        // full width: [anchor 10 | large w | anchor 10], 16dp apart
        CarouselMath.Strategy full = new CarouselMath.Strategy(w, 16, true);
        float fullMax = full.pageScroll(1, 2);
        check("full width: one item as wide as the carousel", near(full.itemSize, w));
        check("full width: page 1 settles at w+16", near(fullMax, w + 16));
        CarouselMath.Placement c0 = CarouselMath.place(full, 0, 2, 0), c1 = CarouselMath.place(full, 1, 2, 0);
        check("full at rest: card 0 fills the carousel, card 1 is out of sight", near(c0.centre, w / 2) && near(c0.mask, w)
                && c1.centre - c1.mask / 2 >= w);
        CarouselMath.Placement d0 = CarouselMath.place(full, 0, 2, fullMax), d1 = CarouselMath.place(full, 1, 2, fullMax);
        check("full at the end: card 1 fills the carousel, card 0 is out of sight", near(d1.centre, w / 2) && near(d1.mask, w)
                && d0.centre + d0.mask / 2 <= 0);
        // the swipe has no jumps: a card moves and resizes smoothly while the finger travels
        for (int mode = 0; mode < 2; mode++) {
            CarouselMath.Strategy s = mode == 0 ? peek : full;
            float max = s.pageScroll(1, 2);
            boolean smooth = true, inside = true;
            for (int card = 0; card < 2; card++) {
                CarouselMath.Placement last = CarouselMath.place(s, card, 2, 0);
                for (float x = 1; x <= max; x += 1) {
                    CarouselMath.Placement p = CarouselMath.place(s, card, 2, x);
                    if (Math.abs(p.centre - last.centre) > 3f || Math.abs(p.mask - last.mask) > 3f) smooth = false;
                    if (p.mask < 0 || p.mask > s.itemSize + 0.01f) inside = false;
                    last = p;
                }
            }
            check((mode == 0 ? "peek" : "full") + " swipe is continuous", smooth);
            check((mode == 0 ? "peek" : "full") + " masks never exceed the card", inside);
        }
        // halfway through the peek swipe both cards are partly visible and in order
        CarouselMath.Placement m0 = CarouselMath.place(peek, 0, 2, peekMax / 2), m1 = CarouselMath.place(peek, 1, 2, peekMax / 2);
        check("peek halfway: card 0 left of card 1, sizes in between",
                m0.centre < m1.centre && m0.mask > 48 && m0.mask < w - 56 && m1.mask > 48 && m1.mask < w - 56);
        // a single card never scrolls
        CarouselMath.Strategy one = new CarouselMath.Strategy(w, 16, true);
        check("max scroll is 0 for one page", one.pageScroll(0, 1) == 0f);
    }

    static void filmTests() {
        int w=32,h=32; int[] p=new int[w*h];
        java.util.Arrays.fill(p,0xff272727);
        float dark=com.heladeradragon.hdsclassicmediaplayer.FilmMath.opacity(p,w,h);
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) p[y*w+x]=((x/2+y/2)%2==0?0xff050505:0xff494949);
        float darkBusy=com.heladeradragon.hdsclassicmediaplayer.FilmMath.opacity(p,w,h);
        check("dark detail increases opacity independently of brightness",darkBusy>dark+.10f);
        java.util.Arrays.fill(p,0xffc4c4c4);
        float flat=com.heladeradragon.hdsclassicmediaplayer.FilmMath.opacity(p,w,h);
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) p[y*w+x]=((x/2+y/2)%2==0?0xff8c8c8c:0xfffcfcfc);
        float busy=com.heladeradragon.hdsclassicmediaplayer.FilmMath.opacity(p,w,h);
        check("bright detail increases opacity at same mean",busy>flat);
        check("brighter flat increases opacity",flat>dark);
        float last=-1;
        boolean continuous=true;
        for(int i=0;i<256;i++){
            java.util.Arrays.fill(p,0xff000000|i<<16|i<<8|i);
            float next=com.heladeradragon.hdsclassicmediaplayer.FilmMath.opacity(p,w,h);
            continuous &= next>=last && (last<0 || next-last<.01);
            last=next;
        }
        check("continuous monotonic flat brightness spectrum",continuous);
        java.util.Arrays.fill(p,0xff000000);
        check("opacity floor lifted 12 percentage points",Math.abs(com.heladeradragon.hdsclassicmediaplayer.FilmMath.opacity(p,w,h)-.12)<.00001);
        check("white opacity reflects brightness weight",Math.abs(last-(.12+.88*(1-Math.exp(-1.1))))<.00001);
        check("dark tint lightness scaled before cap",Math.abs(com.heladeradragon.hdsclassicmediaplayer.FilmMath.lightness(com.heladeradragon.hdsclassicmediaplayer.FilmMath.filmColor(0xff123456))-.8*com.heladeradragon.hdsclassicmediaplayer.FilmMath.lightness(0xff123456))<.004);
        int capped=com.heladeradragon.hdsclassicmediaplayer.FilmMath.filmColor(0xffd0a080);
        check("OKLab tint lightness capped",com.heladeradragon.hdsclassicmediaplayer.FilmMath.lightness(capped)<.4);
    }
    static void rippleTests() {
        RippleMath.Frame f = RippleMath.at(0, 1000f, 500f, 800f, 100f);
        check("ripple starts empty", f.width == 0f && f.fadeFill == 0f && f.fadeRing == 0f && f.time == 0f);
        f = RippleMath.at(750, 1000f, 500f, 800f, 100f);   // raw 0.5
        check("ripple size uses the farthest edge", f.width == f.height && f.width > 0f && f.width < 2 * 800f);
        f = RippleMath.at(1500, 1000f, 500f, 800f, 100f);
        check("ripple ends at the full diameter", near(f.width, 1600f, 0.01f) && near(f.blur, 0.5f, 1e-4f));
        check("ripple fades are zero or done at the end", f.fadeFill == 0f && f.fadeRing == 0f && f.fadeSparkle == 0f);
        check("ripple time in ms", near(f.time, 1500f, 1e-3f));
        f = RippleMath.at(450, 1000f, 500f, 500f, 250f);   // raw 0.3
        check("centre fill is half faded at 0.3", near(f.fadeFill, 0.5f, 1e-4f));
        check("base ring starts fading at 0.3", near(f.fadeRing, 1f, 1e-4f));
        check("sparkle ring still full at 0.3", near(f.fadeSparkle, 1f, 1e-4f));
        f = RippleMath.at(300, 1000f, 500f, 500f, 250f);   // raw 0.2
        check("fade in is quick (done by 0.1), fill already fading", f.fadeRing == 1f && near(f.fadeFill, 0.6667f, 1e-3f));
        f = RippleMath.at(3000, 1000f, 500f, 500f, 250f);
        check("progress clamps after the end", near(f.width, 1000f, 0.01f) && RippleMath.done(3000) && !RippleMath.done(1499));
        check("size from the corner uses width and height", near(RippleMath.at(1500, 100f, 40f, 0f, 0f).width, 200f, 0.01f));
    }

    static void squiggleTests() {
        check("cap at wave node is centred", Math.abs(SquiggleCap.startY(0f, 100f, 10f, 500f)) < 1e-4f);
        check("cap first half is a hill", Math.abs(SquiggleCap.startY(0.25f, 100f, 10f, 500f) + 5f) < 1e-4f);
        check("cap second half is a valley", Math.abs(SquiggleCap.startY(0.75f, 100f, 10f, 500f) - 5f) < 1e-4f);
        check("cap flat past the thumb", SquiggleCap.startY(0.25f, 100f, 10f, -500f) == 0f);
        check("cap garbage = 0", SquiggleCap.startY(Float.NaN, 100f, 10f, 1f) == 0f
                && SquiggleCap.startY(0.2f, 0f, 10f, 1f) == 0f);
    }
}
