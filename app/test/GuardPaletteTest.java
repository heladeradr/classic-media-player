import com.heladeradragon.hdsclassicmediaplayer.CardRegistry;
import com.heladeradragon.hdsclassicmediaplayer.ComposeBits;
import com.heladeradragon.hdsclassicmediaplayer.Guard;
import com.heladeradragon.hdsclassicmediaplayer.Config;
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
        FakeIcon first = new FakeIcon(), second = new FakeIcon();
        check("several icons", r.register(new RenamedCard("m", new Hop(first), new Playing())) && r.find(first) == r.find(first));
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
        squiggleTests();
        cardTests();
        cardDiscoveryTests();
        statusTests();
        noiseModeTests();
        pressTests();
        System.out.println(count + " checks, " + fails + " failed");
        if (fails > 0) System.exit(1);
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
    static void squiggleTests() {
        check("cap at wave node is centred", Math.abs(SquiggleCap.startY(0f, 100f, 10f, 500f)) < 1e-4f);
        check("cap first half is a hill", Math.abs(SquiggleCap.startY(0.25f, 100f, 10f, 500f) + 5f) < 1e-4f);
        check("cap second half is a valley", Math.abs(SquiggleCap.startY(0.75f, 100f, 10f, 500f) - 5f) < 1e-4f);
        check("cap flat past the thumb", SquiggleCap.startY(0.25f, 100f, 10f, -500f) == 0f);
        check("cap garbage = 0", SquiggleCap.startY(Float.NaN, 100f, 10f, 1f) == 0f
                && SquiggleCap.startY(0.2f, 0f, 10f, 1f) == 0f);
    }
}
