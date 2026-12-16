package com.heladeradragon.hdsclassicmediaplayer;

import android.graphics.Shader;
import android.os.Build;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import com.heladeradragon.hdsclassicmediaplayer.a13.A13Palette;

/**
 * Restores Android 13 media player traits on Android 17's Compose ("remedia") player: artwork
 * and text colouring, the 48x48 play button and its corner morph, the layout spacing, and the
 * turbulence noise over the artwork.
 * Verified statically against Pixel 8 build CP4A.261205.008.B2.
 */
public final class MainHook implements IXposedHookLoadPackage {
    static final int VERSION = 29;
    static final String VERSION_NAME = "2.6";   // build.ps1 checks this against the manifest
    private static final String TAG = "A13Media: ";
    private static final String UI = "com.android.systemui.media.remedia.ui.compose.";
    private static final String MEDIA_KT = UI + "MediaKt";
    private static final String REPO = "com.android.systemui.media.remedia.data.repository.MediaRepositoryImpl";

    private static boolean installed;
    private ClassLoader cl;

    /** Feature name -> "" when hooked, otherwise why not (install order). Shown in Settings. */
    private static final Map<String, String> RESULTS =
            Collections.synchronizedMap(new LinkedHashMap<>());

    static void publishStatus() {
        try {
            String text;
            synchronized (RESULTS) {
                text = Status.build(VERSION_NAME, Build.ID, RESULTS);
            }
            ConfigWatcher.publish(text);
        } catch (Throwable t) {
            log("status failed: " + t);
        }
    }

    private static void publishIdle(String reason) {
        try {
            ConfigWatcher.publish(Status.idle(VERSION_NAME, Build.ID, reason));
        } catch (Throwable t) {
            log("status failed: " + t);
        }
    }

    @Override
    public void handleLoadPackage(LoadPackageParam lp) {
        if ("com.android.settings".equals(lp.packageName)) {
            try {
                SettingsUi.install(lp.classLoader);
            } catch (Throwable t) {
                log("settings hook failed: " + t);
            }
            return;
        }
        if (!"com.android.systemui".equals(lp.packageName)
                || !"com.android.systemui".equals(lp.processName)) return;
        synchronized (MainHook.class) {
            if (installed) return;
            try {
                cl = lp.classLoader;
                if (XposedHelpers.findClassIfExists(MEDIA_KT, cl) == null) {
                    log("media UI (MediaKt) not found: nothing hooked, stock player stays");
                    publishIdle("media player UI not found in this System UI (stock look)");
                    return;
                }
                installed = true;
                Guard guard = new Guard(
                        new File(lp.appInfo.deviceProtectedDataDir, "hdsclassicmediaplayer_guard"), VERSION);
                if (!guard.onStart(System.currentTimeMillis())) {
                    log("SAFE MODE, nothing hooked");
                    publishIdle("SAFE MODE after repeated System UI restarts (update or reinstall the module to retry)");
                    return;
                }
                watchCrashes(guard);
                new Handler(Looper.getMainLooper()).postDelayed(guard::onHealthy, 3 * 60_000L);
                apkPath = lp.appInfo.sourceDir;
                ConfigWatcher.start();
                Extras extras = new Extras(cl);
                install("artwork", Config.Group.ALWAYS, this::hookArtwork);
                install("colours", Config.Group.TINT_OR_NOISE, this::hookColours);
                install("scrim", Config.Group.TINT_OR_NOISE, this::hookScrim);
                install("noise", Config.Group.NOISE, this::hookNoise);
                install("textTint", Config.Group.TINT, new TextTint(cl, palettes)::install);
                install("cornerMorph", Config.Group.PLAY, this::hookCornerMorph);
                install("playButton", Config.Group.PLAY, this::hookPlayButton);
                install("spacing", Config.Group.LAYOUT, this::hookSpacing);
                install("iconSize", Config.Group.LAYOUT, this::hookIconSize);
                install("metadataRow", Config.Group.LAYOUT, this::hookMetadataRow);
                install("artSharpness", Config.Group.ALWAYS, this::hookArtDecode);
                install("carousel", Config.Group.CARDS, this::hookCarousel);
                install("inactiveCardHeight", Config.Group.LAYOUT, this::hookInactiveCardHeight);
                install("squiggleCap", Config.Group.ALWAYS, extras::installSquiggleCap);
                install("pageDots", Config.Group.DOTS, extras::installPageDots);
                log("deoptimized " + deoptimize());
                publishStatus();
            } catch (Throwable t) {
                log("init failed: " + t);
            }
        }
    }

    // ---- safety ----------------------------------------------------------------------------

    /** A feature switches itself off after 5 exceptions; its hooks then leave everything alone. */
    static final class Feature {
        final String name;
        final AtomicInteger errors = new AtomicInteger();
        final Config.Group group;
        volatile boolean on;
        final List<XC_MethodHook.Unhook> hooks = new ArrayList<>();

        Feature(String name, Config.Group group) {
            this.name = name;
            this.group = group;
        }

        /** Installed, healthy, and switched on in the settings. */
        boolean enabled() { return on && ConfigWatcher.current.allows(group); }

        void fail(Throwable t) {
            int n = errors.incrementAndGet();
            if (n <= 5) log(name + " error " + n + ": " + t);
            if (n == 5) {
                on = false;
                RESULTS.put(name, "switched off after 5 errors: " + t);
                publishStatus();
            }
        }
    }

    interface Installer { void run(Feature f) throws Throwable; }

    interface Body { void run(XC_MethodHook.MethodHookParam p) throws Throwable; }

    /** All-or-nothing: if any hook of a feature cannot be installed, the others are removed. */
    private void install(String name, Config.Group group, Installer installer) {
        Feature f = new Feature(name, group);
        try {
            installer.run(f);
            f.on = true;
            RESULTS.put(name, "");
            log(name + " hooked");
        } catch (Throwable t) {
            for (XC_MethodHook.Unhook u : f.hooks) u.unhook();
            RESULTS.put(name, String.valueOf(t));
            log(name + " NOT hooked: " + t);
        }
    }

    static XC_MethodHook hook(Feature f, Body before, Body after) {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (before == null || !f.enabled()) return;
                try { before.run(p); } catch (Throwable t) { f.fail(t); }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (after == null || !f.on) return;
                try { after.run(p); } catch (Throwable t) { f.fail(t); }
            }
        };
    }

    private void watchCrashes(Guard guard) {
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                if (isMediaRelated(error)) guard.onCrash(System.currentTimeMillis());
            } catch (Throwable ignored) {
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    private static boolean isMediaRelated(Throwable error) {
        for (int depth = 0; error != null && depth < 8; depth++, error = error.getCause()) {
            for (StackTraceElement e : error.getStackTrace()) {
                String c = e.getClassName();
                if (c.startsWith("com.heladeradragon.hdsclassicmediaplayer") || c.contains(".media.remedia.")) return true;
            }
        }
        return false;
    }

    private static final Set<String> FIRED = ConcurrentHashMap.newKeySet();

    static void fired(String what) {
        if (FIRED.add(what)) log("fired: " + what);
    }

    /** Name of the closest MediaKt method on the stack, or "". */
    private static String mediaKtCaller() {
        StackTraceElement[] s = new Throwable().getStackTrace();
        for (int i = 0; i < s.length && i < 32; i++) {
            if (s[i].getClassName().equals(MEDIA_KT)) return s[i].getMethodName();
        }
        return "";
    }

    private static boolean calledFromMediaKt() {
        StackTraceElement[] s = new Throwable().getStackTrace();
        for (int i = 0; i < s.length && i < 32; i++) {
            if (s[i].getClassName().startsWith(MEDIA_KT)) return true;
        }
        return false;
    }

    // ---- colours ---------------------------------------------------------------------------

    /** Non-null while getScheme runs on this thread; slot 0 receives the WallpaperColors. */
    private final ThreadLocal<Object[]> scheme = new ThreadLocal<>();
    /** A13 card colour (A2-800) -> {scrim centre A2-700, scrim edge A1-700}. */
    private final Map<Integer, int[]> scrims = new ConcurrentHashMap<>();
    /** A13 card colour -> the whole palette, for the text tints. */
    private final Map<Integer, A13Palette> palettes = new ConcurrentHashMap<>();

    private void hookColours(Feature f) throws Throwable {
        Class<?> repo = XposedHelpers.findClass(REPO, cl);
        Class<?> schemeClass = XposedHelpers.findClass("com.android.systemui.monet.ColorScheme", cl);
        Class<?> result = XposedHelpers.findClass(
                "com.android.systemui.media.remedia.shared.model.MediaColorScheme", cl);
        for (String field : new String[] {"primary", "onPrimary", "background"}) {
            XposedHelpers.findField(result, field);
        }
        f.hooks.add(XposedBridge.hookMethod(
                XposedHelpers.findConstructorExact(schemeClass,
                        "android.app.WallpaperColors", boolean.class, int.class),
                hook(f, p -> {
                    Object[] box = scheme.get();
                    if (box != null) box[0] = p.args[0];
                }, null)));
        Method getScheme = only(repo, "getScheme");
        f.hooks.add(XposedBridge.hookMethod(getScheme, hook(f,
                p -> scheme.set(new Object[1]),
                p -> {
                    Object[] box = scheme.get();
                    scheme.remove();
                    Object r = p.getResult();
                    if (box == null || box[0] == null || r == null || r.getClass() != result) return;
                    A13Palette a13 = palette(box[0]);
                    if (!ConfigWatcher.current.tint) {
                        long own = XposedHelpers.getLongField(r, "background");
                        accents.put((int) (own >>> 32) | 0xFF000000, a13.playBg);
                        return;
                    }
                    scrims.put(a13.surface, new int[] {a13.scrimStart, a13.scrimEnd});
                    accents.put(a13.surface, a13.playBg);
                    palettes.put(a13.surface, a13);
                    XposedHelpers.setLongField(r, "primary", composeColor(a13.playBg));
                    XposedHelpers.setLongField(r, "onPrimary", composeColor(a13.playIcon));
                    XposedHelpers.setLongField(r, "background", composeColor(a13.surface));
                    fired("colour scheme (seed #" + Integer.toHexString(a13.seed) + ")");
                })));
    }

    @SuppressWarnings("unchecked")
    static A13Palette palette(Object wallpaperColors) {
        Map<Integer, Integer> all = (Map<Integer, Integer>)
                XposedHelpers.callMethod(wallpaperColors, "getAllColors");
        List<Integer> main = new ArrayList<>();
        for (Object c : (List<?>) XposedHelpers.callMethod(wallpaperColors, "getMainColors")) {
            main.add((Integer) XposedHelpers.callMethod(c, "toArgb"));
        }
        return A13Palette.from(all, main);
    }

    /** Compose packs an sRGB Color as argb in the upper 32 bits. */
    static long composeColor(int argb) {
        return ((long) argb) << 32;
    }

    // ---- artwork scrim ---------------------------------------------------------------------

    private void hookScrim(Feature f) throws Throwable {
        Class<?> gradient = XposedHelpers.findClass("androidx.compose.ui.graphics.RadialGradient", cl);
        Class<?> color = XposedHelpers.findClass("androidx.compose.ui.graphics.Color", cl);
        Method box = XposedHelpers.findMethodExact(color, "box-impl", long.class);
        XposedHelpers.findField(color, "value");
        f.hooks.add(XposedBridge.hookMethod(
                XposedHelpers.findConstructorExact(gradient,
                        List.class, List.class, long.class, float.class),
                hook(f, p -> {
                    List<?> colors = (List<?>) p.args[0];
                    if (colors == null || colors.size() != 2 || colors.get(0).getClass() != color) return;
                    long first = XposedHelpers.getLongField(colors.get(0), "value");
                    long second = XposedHelpers.getLongField(colors.get(1), "value");
                    // A17 scrim: background at alpha .65 (centre) and .75 (edge)
                    if ((first >>> 56) != 0xA6 || (second >>> 56) != 0xBF) return;
                    long center = (Long) p.args[2];
                    float cx = Float.intBitsToFloat((int) (center >>> 32));
                    float cy = Float.intBitsToFloat((int) center);
                    if (Math.abs((Float) p.args[3] - Math.max(cx, cy)) > 0.5f) return;
                    if (!calledFromMediaKt()) return;
                    int background = (int) (first >>> 32) | 0xFF000000;
                    Integer accent = A13Palette.findNearest(accents, background, 3);
                    if (accent != null) lastAccent = accent;
                    p.setObjectExtra("accent", lastAccent);
                    if (ConfigWatcher.current.balanced) {
                        p.setObjectExtra("filmPalette", background);
                        // Dynamic computes its own soft film from the actual crop.
                        // Multiplying the stock scrim and the film would flatten the artwork again.
                        List<Object> transparent = new ArrayList<>(2);
                        transparent.add(box.invoke(null, composeColor(background & 0xFFFFFF)));
                        transparent.add(box.invoke(null, composeColor(background & 0xFFFFFF)));
                        p.args[0] = transparent;
                        return;
                    }
                    if (!ConfigWatcher.current.tint) return;
                    int[] scrim = A13Palette.findNearest(scrims, background, 3);
                    // not in the map while the colour scheme animates between tracks
                    if (scrim == null) scrim = A13Palette.scrimFor(background);
                    List<Object> replaced = new ArrayList<>(2);
                    replaced.add(box.invoke(null, composeColor((scrim[0] & 0xFFFFFF) | 0x3F000000)));   // A13: (int) (0.25f * 255)
                    replaced.add(box.invoke(null, composeColor(scrim[1] | 0xFF000000)));
                    p.args[0] = replaced;
                    int[] art = artSize.get();
                    p.args[3] = A13Palette.scrimRadius(2f * cx, 2f * cy,
                            art == null ? 0 : art[0], art == null ? 0 : art[1]);
                    fired("artwork scrim");
                }, p -> {
                    Object accent = p.getObjectExtra("accent");
                    if (accent != null) scrimAccent.set((Integer) accent);
                    Object palette = p.getObjectExtra("filmPalette");
                    if (palette != null) scrimFilmPalette.set((Integer) palette);
                })));
    }

    /** Pixel size of the artwork whose draw lambda is running on this thread. */
    private final ThreadLocal<int[]> artSize = new ThreadLocal<>();
    /** The artwork Icon whose draw lambda is running on this thread (identifies the card). */
    private final ThreadLocal<Integer> scrimFilmPalette = new ThreadLocal<>();
    private final ThreadLocal<Drawable> filmArtwork = new ThreadLocal<>();
    /** Lambda classes already looked at. */
    private final Set<Class<?>> drawLambdas = ConcurrentHashMap.newKeySet();
    /** Accent colour for the noise, set by the scrim hook while the artwork draw lambda runs. */
    private final ThreadLocal<Integer> scrimAccent = new ThreadLocal<>();

    /**
     * CardBackground draws with Modifier.drawWithContent. Its lambda is a compiler-named class, so
     * it is not looked up by name: every lambda handed to the (library) DrawWithContentElement is
     * checked for the shape "one artwork Icon and one colour".
     */
    private void hookArtwork(Feature f) throws Throwable {
        Class<?> element = XposedHelpers.findClass("androidx.compose.ui.draw.DrawWithContentElement", cl);
        Class<?> icon = XposedHelpers.findClass("com.android.systemui.common.shared.model.Icon", cl);
        XposedHelpers.findField(element, "onDraw");
        for (String name : new String[] {"create", "update"}) {
            f.hooks.add(XposedBridge.hookMethod(only(element, name), hook(f, null, p -> {
                Object lambda = XposedHelpers.getObjectField(p.thisObject, "onDraw");
                if (lambda != null && drawLambdas.add(lambda.getClass())) {
                    considerArtwork(f, lambda.getClass(), icon);
                }
            })));
        }
    }

    private void considerArtwork(Feature f, Class<?> lambda, Class<?> icon) {
        java.lang.reflect.Field image = null;
        int icons = 0, longs = 0, others = 0;
        for (java.lang.reflect.Field field : lambda.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            if (field.getType() == icon) {
                image = field;
                icons++;
            } else if (field.getType() == long.class) {
                longs++;
            } else {
                others++;
            }
        }
        if (icons != 1 || longs != 1 || others != 0) return;
        java.lang.reflect.Field source = image;
        source.setAccessible(true);
        for (Method method : lambda.getDeclaredMethods()) {
            if (!method.getName().equals("invoke") || method.getParameterTypes().length != 1) continue;
            f.hooks.add(XposedBridge.hookMethod(method, hook(f, p -> {
                scrimAccent.remove();
                scrimFilmPalette.remove();
                filmArtwork.remove();
                Object loaded = source.get(p.thisObject);
                if (loaded == null) return;
                Drawable drawable = (Drawable) XposedHelpers.getObjectField(loaded, "drawable");
                artSize.set(new int[] {drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight()});
                if (ConfigWatcher.current.balanced) filmArtwork.set(drawable);
                fired("artwork size " + drawable.getIntrinsicWidth() + "x" + drawable.getIntrinsicHeight());
            }, p -> {
                artSize.remove();
                Integer accent = scrimAccent.get();
                scrimAccent.remove();
                Integer filmBg = scrimFilmPalette.get();
                Drawable art = filmArtwork.get();
                scrimFilmPalette.remove();
                filmArtwork.remove();
                if (accent == null) return;  // no media scrim, no artwork pass
                Feature n = noise;
                boolean balanced = ConfigWatcher.current.balanced;
                boolean animate = n != null && n.enabled();
                if (!animate && !balanced) return;

                Object scope = p.args[0];
                long size = (Long) XposedHelpers.callMethod(scope, "getSize-NH-jbRc");
                float w = Float.intBitsToFloat((int) (size >>> 32));
                float h = Float.intBitsToFloat((int) size);
                Object composeCanvas = XposedHelpers.callMethod(
                        XposedHelpers.callMethod(scope, "getDrawContext"), "getCanvas");
                Canvas canvas = (Canvas) XposedHelpers.getObjectField(composeCanvas, "internalCanvas");
                if (balanced && filmBg != null) {
                    A13Palette a13 = A13Palette.findNearest(palettes, filmBg, 3);
                    int title = a13 == null ? 0xFFF4F4F4 : a13.textPrimary;
                    int tint = a13 == null ? A13Palette.scrimFor(filmBg)[1] : a13.scrimEnd;
                    float density = android.app.AndroidAppHelper.currentApplication().getResources()
                            .getDisplayMetrics().density;
                    ColorFilm.draw(canvas, art, w, h, density, accent, title, tint, 1f);
                }
                // Dynamic also observes the Compose state while Off. A settings change
                // then redraws an already composed card without waiting for a track switch.
                if (n != null && n.on) {
                    try {
                        if (drawNoise(n, canvas, w, h, source.get(p.thisObject), accent, balanced)) return;
                    } catch (Throwable t) {
                        n.fail(t);
                    }
                }

            })));
            log("artwork draw lambda found");
        }
    }

    // ---- turbulence noise ------------------------------------------------------------------

    private final Map<Integer, Integer> accents = new ConcurrentHashMap<>();
    /** Used while the colour scheme animates between tracks. */
    private volatile int lastAccent = 0xFFE2E2E2;

    /** MediaUiEvent TAP_ACTION_PLAY_PAUSE, _PREV, _NEXT, _OTHER. */
    private static final int FIRST_TAP_EVENT = 1023;
    private static final int LAST_TAP_EVENT = 1026;

    private final CardRegistry cards = new CardRegistry();
    /** One noise (clock, redraw state, ticker) per card, so a card only animates while it plays. */
    private final Map<CardRegistry.Entry, Noise> noises = new ConcurrentHashMap<>();
    private volatile boolean unknownCardLogged;
    private volatile Feature noise;
    private Class<?> snapshotStateKt;
    private Class<?> mutationPolicy;

    /**
     * A13 drew the noise as its own view over the artwork, BlendMode.PLUS. Here the artwork draw
     * lambda (art, then scrim) gets a second pass right after it: the noise shader painted with
     * PLUS (or Balanced's Normal + Overlay) on the same canvas. Only drawn over art; when it
     * shows is up to the setting: after a button press, or while the card's own session plays.
     */
    private void hookNoise(Feature f) throws Throwable {
        Class<?> viewModel = XposedHelpers.findClass(
                "com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel", cl);
        Method getCards = XposedHelpers.findMethodExact(viewModel, "getCards");
        snapshotStateKt = XposedHelpers.findClass("androidx.compose.runtime.SnapshotStateKt", cl);
        mutationPolicy = XposedHelpers.findClass("androidx.compose.runtime.SnapshotMutationPolicy", cl);
        XposedHelpers.findField(XposedHelpers.findClass(
                "androidx.compose.ui.graphics.AndroidCanvas", cl), "internalCanvas");

        // Register after composition (before drawing). A before-hook is gated by the
        // Noise option and would miss any Dynamic card composed while it was Off.
        f.hooks.add(XposedBridge.hookMethod(only(XposedHelpers.findClass(MEDIA_KT, cl), "Card"),
                hook(f, null, p -> {
                    Config.Snapshot config = ConfigWatcher.current;
                    if (!config.trackTurbulence() || p.hasThrowable()) return;
                    List<?> list = (List<?>) getCards.invoke(p.args[0]);
                    int index = (Integer) p.args[1];
                    if (list == null || index < 0 || index >= list.size()) return;
                    if (cards.register(list.get(index))) fired("noise card registered");
                })));

        // "After press". MediaUiEventLogger.logTapAction is inlined by R8, but what it calls is
        // the framework's logger: ids 1023-1026 are the media button taps, with the card's key.
        f.hooks.add(XposedHelpers.findAndHookMethod(
                XposedHelpers.findClass("com.android.internal.logging.UiEventLoggerImpl", cl),
                "logWithInstanceId",
                XposedHelpers.findClass("com.android.internal.logging.UiEventLogger$UiEventEnum", cl),
                int.class, String.class,
                XposedHelpers.findClass("com.android.internal.logging.InstanceId", cl),
                hook(f, p -> {
                    if (p.args[0] == null) return;
                    int id = (Integer) XposedHelpers.callMethod(p.args[0], "getId");
                    if (id < FIRST_TAP_EVENT || id > LAST_TAP_EVENT) return;
                    if (cards.press(p.args[3], SystemClock.uptimeMillis())) fired("noise button press");
                }, null)));
        noise = f;
        ConfigWatcher.onNoiseModeChanged = () -> {
            if (!f.on) return;
            try {
                for (Noise n : noises.values()) n.refresh();
            } catch (Throwable t) {
                f.fail(t);
            }
        };
    }

    private boolean drawNoise(Feature f, Canvas canvas, float w, float h, Object loadedIcon,
                              int accent, boolean balanced) {
        CardRegistry.Entry card = cards.find(loadedIcon);
        if (card == null) {
            // fail closed: no noise rather than noise on the wrong card
            if (f.enabled() && !unknownCardLogged) {
                unknownCardLogged = true;
                log("noise: artwork of no known card, no noise for it");
            }
            return false;
        }
        Noise n = noises.get(card);
        if (n == null) {
            // own redraw state per card, so only that card is redrawn by its ticker
            Object redraw = XposedHelpers.callStaticMethod(snapshotStateKt, "mutableStateOf$default",
                    new Class<?>[] {Object.class, mutationPolicy, int.class, Object.class}, 0, null, 2, null);
            n = new Noise(f, redraw, card);
            noises.put(card, n);
            if (noises.size() > 32) noises.keySet().removeIf(e -> !e.alive());
        }
        boolean painted = n.draw(canvas, w, h, accent, balanced);
        if (painted) fired("noise");
        return painted;
    }

    // ---- carousel --------------------------------------------------------------------------

    /**
     * A17 shows the next card peeking in at the edge (Material 3 hero carousel with 48dp "small
     * items" and an 8dp gap). A13 had full-width cards 16dp apart. Material 3 itself falls back to
     * ONE full-width item when the small items would not fit (Keylines.kt heroKeylineList:
     * container < minSmall * count + minSmall * 1.25), so the small-item widths are set far above
     * any screen width. Static analysis only, see PROGRESS 0189-0197.
     *
     * HorizontalCenteredHeroCarousel(state, modifier, maxItemWidth, itemSpacing, fling,
     * userScrollEnabled, minSmallItemWidth, maxSmallItemWidth, contentPadding, content,
     * composer, changed): Dp values are raw floats.
     */
    private void hookCarousel(Feature f) throws Throwable {
        Class<?> carouselKt = XposedHelpers.findClass("androidx.compose.material3.carousel.CarouselKt", cl);
        Method carousel = only(carouselKt, "HorizontalCenteredHeroCarousel-p2lB3Bg");
        Class<?>[] types = carousel.getParameterTypes();
        if (types.length != 12 || types[3] != float.class || types[6] != float.class
                || types[7] != float.class || types[5] != boolean.class) {
            throw new NoSuchMethodException("HorizontalCenteredHeroCarousel signature changed");
        }
        f.hooks.add(XposedBridge.hookMethod(carousel, hook(f, p -> {
            float spacing = (Float) p.args[3];
            float minSmall = (Float) p.args[6];
            float maxSmall = (Float) p.args[7];
            // only the peeking configuration (48dp small items), never collapsed/zero or ours
            if (minSmall <= 0f || minSmall >= CAROUSEL_NO_PEEK_DP || maxSmall < minSmall) return;
            p.args[6] = CAROUSEL_NO_PEEK_DP;
            p.args[7] = CAROUSEL_NO_PEEK_DP;
            p.args[3] = spacing * 2f;   // 8dp -> 16dp (A13 qs_media_padding)
            fired("full-width carousel");
        }, null)));
    }

    private static final float CAROUSEL_NO_PEEK_DP = 2000f;
    // ---- play button -----------------------------------------------------------------------

    private final ThreadLocal<Boolean> inPlayPause = new ThreadLocal<>();

    private void hookPlayButton(Feature f) throws Throwable {
        Class<?> mediaKt = XposedHelpers.findClass(MEDIA_KT, cl);
        Class<?> dpKt = XposedHelpers.findClass("androidx.compose.ui.unit.DpKt", cl);
        Class<?> buttons = XposedHelpers.findClass("com.android.compose.PlatformButtonsKt", cl);
        Class<?> rounded = XposedHelpers.findClass(
                "androidx.compose.foundation.shape.RoundedCornerShape", cl);
        Object zeroPadding = XposedHelpers.newInstance(XposedHelpers.findClass(
                "androidx.compose.foundation.layout.PaddingValuesImpl", cl), 0f, 0f, 0f, 0f);

        f.hooks.add(XposedBridge.hookMethod(only(mediaKt, "PlayPauseAction-Y0xEhic"),
                hook(f, p -> inPlayPause.set(true), p -> inPlayPause.remove())));
        f.hooks.add(XposedBridge.hookMethod(
                XposedHelpers.findMethodExact(dpKt, "DpSize-YgX7TsA", float.class, float.class),
                hook(f, p -> {
                    if (inPlayPause.get() == null) return;
                    if ((Float) p.args[0] == 72f && (Float) p.args[1] == 48f) p.args[0] = 48f;
                }, null)));
        // Without this the default 16dp side padding squashes the icon inside a 48dp button.
        Method button = only(buttons, "PlatformButton");
        if (button.getParameterTypes().length != 10) throw new NoSuchMethodException("PlatformButton");
        f.hooks.add(XposedBridge.hookMethod(button, hook(f, p -> {
            int defaults = (Integer) p.args[9];
            // play/pause: padding left default, shape given (the guts button defaults both)
            if ((defaults & 0x10) == 0 || (defaults & 0x20) != 0) return;
            if (p.args[5] == null || p.args[5].getClass() != rounded || !calledFromMediaKt()) return;
            p.args[4] = zeroPadding;
            fired("48x48 play button");
            p.args[9] = defaults & ~0x10;
        }, null)));
    }

    // ---- seek bar and button row -----------------------------------------------------------

    private final ThreadLocal<Boolean> inSeekRow = new ThreadLocal<>();

    private void hookSpacing(Feature f) throws Throwable {
        Class<?> mediaKt = XposedHelpers.findClass(MEDIA_KT, cl);
        Class<?> rowKt = XposedHelpers.findClass("androidx.compose.foundation.layout.RowKt", cl);
        Class<?> paddingKt = XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingKt", cl);
        Class<?> modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", cl);
        Object start = XposedHelpers.getStaticObjectField(
                XposedHelpers.findClass("androidx.compose.foundation.layout.Arrangement", cl), "Start");

        // Navigation(scope, vm, isSeekBarVisible, ...): only the expanded player shows the seek bar
        f.hooks.add(XposedBridge.hookMethod(only(mediaKt, "Navigation"), hook(f,
                p -> inSeekRow.set((Boolean) p.args[2]),
                p -> inSeekRow.remove())));

        f.hooks.add(XposedBridge.hookMethod(only(rowKt, "rowMeasurePolicy"), hook(f, p -> {
            if (inSeekRow.get() != Boolean.TRUE || p.args[0] == null) return;
            if (p.args[0].getClass().getName().endsWith("Arrangement$SpacedAligned")) {
                p.args[0] = start;
                fired("seek bar row spacing");
            }
        }, null)));

        // Third row: A17 padding(top=8, bottom=8) -> A13 top=16, bottom=0.
        // A13's ConstraintSet puts the bottom row (prev | seek bar | next | actions, all 48dp)
        // flush with the bottom of the card with no margins, and the play button ends 16dp above
        // that row. The row keeps its 64dp total height, so nothing can be clipped.
        Method padDefault = XposedHelpers.findMethodExact(paddingKt, "padding-qDBjuR0$default",
                modifier, float.class, float.class, float.class, float.class, int.class, Object.class);
        f.hooks.add(XposedBridge.hookMethod(padDefault, hook(f, p -> {
            if ((Integer) p.args[5] != 5 || (Float) p.args[2] != 8f || (Float) p.args[4] != 8f) return;
            if (!calledFromMediaKt()) return;
            p.args[2] = 16f;
            p.args[4] = 0f;
            fired("button row position");
        }, null)));

        // A13 card height is 184dp (A17: 176dp). In the normal (Default) shade and lock screen card
        // the height is just the three rows (see hookMetadataRow, +8dp on the title row). Only the
        // Compressed card (QS / in-row shade) is given an explicit height, lerp(128, 176), which
        // would clip the taller rows, so that value is raised too. Best effort: if the hooks
        // cannot be installed that card keeps A17's height.
        if (!hookHeight(f)) log("card height NOT patched (cosmetic only)");
    }

    private static final float A17_HEIGHT = 176f;
    private static final float A17_COMPRESSED_HEIGHT = 128f;
    private static final float A13_HEIGHT = 184f;

    /**
     * Only the Compressed card (QS / in-row shade) is given an explicit height, lerp(128, 176)dp.
     * The normal card is as tall as its rows. Best effort: without this the Compressed card keeps
     * A17's height.
     */
    private boolean hookHeight(Feature f) {
        try {
            Class<?> dpKt = XposedHelpers.findClass("androidx.compose.ui.unit.DpKt", cl);
            Method lerp = XposedHelpers.findMethodExact(dpKt, "lerp-Md-fbLM",
                    float.class, float.class, float.class);
            f.hooks.add(XposedBridge.hookMethod(lerp, hook(f, p -> {
                if ((Float) p.args[0] != A17_COMPRESSED_HEIGHT || (Float) p.args[1] != A17_HEIGHT) return;
                // no caller check: QS and the shade size the card's slot with this same lerp
                p.args[1] = A13_HEIGHT;
                fired("184dp height (animated)");
            }, null)));
            return true;
        } catch (Throwable t) {
            log("height hook unavailable: " + t);
            return false;
        }
    }

    // ---- inactive card height ----------------------------------------------------------------

    /**
     * The carousel shows every page except the current one as a "thumbnail": a Spacer whose height
     * is Media.DEFAULT_HEIGHT (176dp) in the normal style. The current card is 184dp tall (A13
     * height, see hookMetadataRow), so the pages differed by 8dp and the row jumped while dragging.
     * The spacer is sized with com.android.compose.modifiers.height { ... }, a public library
     * function whose only MediaKt caller is that spacer. Its height lambda is wrapped and a result
     * of exactly 176dp in pixels becomes 184dp. Matched by value, no compiler generated names.
     * (The compressed style animates lerp(128, 176), which hookHeight already patches.)
     */
    private void hookInactiveCardHeight(Feature f) throws Throwable {
        Class<?> sizeKt = XposedHelpers.findClass("com.android.compose.modifiers.SizeKt", cl);
        Class<?> modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", cl);
        Class<?> function1 = XposedHelpers.findClass("kotlin.jvm.functions.Function1", cl);
        Class<?> density = XposedHelpers.findClass("androidx.compose.ui.unit.Density", cl);
        Method height = XposedHelpers.findMethodExact(sizeKt, "height", modifier, function1);
        Method invoke = function1.getMethod("invoke", Object.class);
        Method roundToPx = density.getMethod("roundToPx-0680j_4", float.class);
        f.hooks.add(XposedBridge.hookMethod(height, hook(f, p -> {
            Object original = p.args[1];
            if (original == null || !calledFromMediaKt()) return;
            p.args[1] = Proxy.newProxyInstance(function1.getClassLoader(), new Class<?>[] {function1},
                    (self, m, a) -> {
                        String name = m.getName();
                        if (a == null && name.equals("hashCode")) return original.hashCode();
                        if (a == null && name.equals("toString")) return original.toString();
                        if (a != null && a.length == 1 && name.equals("equals")) {
                            return self == a[0] || original.equals(a[0]);
                        }
                        Object result;
                        try {
                            result = invoke.invoke(original, a);
                        } catch (InvocationTargetException e) {
                            throw e.getCause() != null ? e.getCause() : e;
                        }
                        try {
                            if (f.enabled() && result instanceof Integer && a != null && a.length == 1
                                    && density.isInstance(a[0])
                                    && ((Integer) result).intValue()
                                    == ((Integer) roundToPx.invoke(a[0], A17_HEIGHT)).intValue()) {
                                fired("inactive card 184dp");
                                return roundToPx.invoke(a[0], A13_HEIGHT);
                            }
                        } catch (Throwable t) {
                            f.fail(t);
                        }
                        return result;
                    });
        }, null)));
    }

    // ---- play button corners ---------------------------------------------------------------

    /**
     * A13: circle (24dp radius) <-> 16dp rounded square in 250ms. A17 animates 48dp <-> 16dp on a
     * 48dp tall button, where everything above 24dp clamps to the same circle, so most of the
     * spring is invisible and the rest snaps.
     */
    private void hookCornerMorph(Feature f) throws Throwable {
        Class<?> animate = XposedHelpers.findClass(
                "androidx.compose.animation.core.AnimateAsStateKt", cl);
        Class<?> bezier = XposedHelpers.findClass(
                "androidx.compose.animation.core.CubicBezierEasing", cl);
        Class<?> tween = XposedHelpers.findClass("androidx.compose.animation.core.TweenSpec", cl);
        Object toSquare = XposedHelpers.newInstance(tween, 250, 0,
                XposedHelpers.newInstance(bezier, 0.518f, 0f, 0f, 1f));
        Object toCircle = XposedHelpers.newInstance(tween, 250, 0,
                XposedHelpers.newInstance(bezier, 0.526f, 0f, 0f, 1f));
        Method method = only(animate, "animateDpAsState-AjpBEmI");
        if (method.getParameterTypes().length != 6) throw new NoSuchMethodException("animateDp");
        f.hooks.add(XposedBridge.hookMethod(method, hook(f, p -> {
            if (!"PlayPauseAction.cornerRadius".equals(p.args[2])) return;
            float target = Math.min((Float) p.args[0], 24f);
            p.args[0] = target;
            p.args[1] = target < 24f ? toSquare : toCircle;
            p.args[5] = (Integer) p.args[5] & ~0x2;     // animationSpec is no longer defaulted
            fired("play button corner morph");
        }, null)));
    }

    // ---- secondary button icons ------------------------------------------------------------

    /** A13: 24dp glyph in a 48dp button (12dp padding). A17 pads 13dp, leaving 22dp. */
    private void hookIconSize(Feature f) throws Throwable {
        Class<?> paddingKt = XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingKt", cl);
        Class<?> modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", cl);
        Method all = XposedHelpers.findMethodExact(paddingKt, "padding-3ABfNKs", modifier, float.class);
        f.hooks.add(XposedBridge.hookMethod(all, hook(f, p -> {
            if ((Float) p.args[1] != 13f || !mediaKtCaller().startsWith("SecondaryActionContent")) return;
            p.args[1] = 12f;
            fired("24dp button icons");
        }, null)));
    }

    // ---- title and artist position ---------------------------------------------------------

    /** Set while CardForegroundContent lays out the three row (expanded) player. */
    private final ThreadLocal<Boolean> inExpandedCard = new ThreadLocal<>();

    /**
     * A13 pins the artist line 16dp above the button row, level with the bottom of the 48dp play
     * button (so the two lines sit low beside it, "Classic" spacing), and leaves 16dp before the
     * play button. A17 centres the two lines against the button and leaves 8dp. "Comfortable"
     * spacing is A13's but keeps A17's centring; "Compact" is stock (this feature is then off).
     */
    private void hookMetadataRow(Feature f) throws Throwable {
        Class<?> mediaKt = XposedHelpers.findClass(MEDIA_KT, cl);
        Class<?> rowKt = XposedHelpers.findClass("androidx.compose.foundation.layout.RowKt", cl);
        Class<?> paddingKt = XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingKt", cl);
        Class<?> modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", cl);
        Class<?> alignment = XposedHelpers.findClass("androidx.compose.ui.Alignment$Companion", cl);
        Object centre = XposedHelpers.getStaticObjectField(alignment, "CenterVertically");
        Object bottom = XposedHelpers.getStaticObjectField(alignment, "Bottom");
        Object start = XposedHelpers.getStaticObjectField(
                XposedHelpers.findClass("androidx.compose.foundation.layout.Arrangement", cl), "Start");
        Method content = only(mediaKt, "CardForegroundContent");
        if (content.getParameterTypes()[4] != boolean.class) {
            throw new NoSuchMethodException("CardForegroundContent threeRows");
        }
        f.hooks.add(XposedBridge.hookMethod(content, hook(f,
                p -> inExpandedCard.set((Boolean) p.args[4]),
                p -> inExpandedCard.remove())));
        f.hooks.add(XposedBridge.hookMethod(only(rowKt, "rowMeasurePolicy"), hook(f, p -> {
            if (inExpandedCard.get() != Boolean.TRUE || p.args[0] != start || p.args[1] != centre) return;
            if (ConfigWatcher.current.centred) return;   // Comfortable: keep the text centred on the button
            // only the title row itself, not rows built by composables nested inside it
            if (!"CardForegroundContent".equals(mediaKtCaller())) return;
            p.args[1] = bottom;
            fired("title and artist position");
        }, null)));
        Method padDefault = XposedHelpers.findMethodExact(paddingKt, "padding-qDBjuR0$default",
                modifier, float.class, float.class, float.class, float.class, int.class, Object.class);
        f.hooks.add(XposedBridge.hookMethod(padDefault, hook(f, p -> {
            if (inExpandedCard.get() != Boolean.TRUE) return;
            int mask = (Integer) p.args[5];
            if (mask == 0xB && (Float) p.args[3] == 8f) {
                // title block: end gap 8dp -> 16dp (A13: 16dp before the play button)
                if (!"CardForegroundContent".equals(mediaKtCaller())) return;
                p.args[3] = 16f;
            } else if (mask == 0xA && (Float) p.args[1] == 16f && (Float) p.args[3] == 16f) {
                // Title/play button row: padding(start = 16, end = 16) with top and bottom
                // defaulted. A13 has the play button 72dp below the top of the card, A17 64dp,
                // and the card is not given a height here, it is as tall as its three rows
                // (64 + 48 + 64 = 176dp). 8dp of top padding makes the rows 184dp like A13
                // and puts the play button 72dp below the top of the card, as in A13.
                if (!"CardForegroundContent".equals(mediaKtCaller())) return;
                p.args[2] = 8f;
                p.args[5] = 0x8; // top is now given, bottom stays default (0)
                fired("title row top gap (184dp card)");
            }
        }, null)));
    }

    // ---- album art sharpness ---------------------------------------------------------------

    private static final String ART_LOADER = "com.android.systemui.media.controls.domain.pipeline.MediaDataLoader";
    /** Decode limit for art that apps supply as a URI. A13 decoded it at full size. */
    private static final int ART_MAX_PX = 1440;

    private final Map<Object, int[]> artLimits = new java.util.WeakHashMap<>();

    /**
     * A17 decodes URI artwork to fit 320dp x 184dp (about 820 x 473 px) and then stretches it over a
     * card that is about 1000px wide, which is what makes it soft. A13 decoded it at full size.
     * MediaDataLoader reads its artworkWidth / artworkHeight fields for every decode; they are
     * raised here, never lowered.
     */
    private void hookArtDecode(Feature f) throws Throwable {
        Class<?> loader = XposedHelpers.findClass(ART_LOADER, cl);
        XposedHelpers.findField(loader, "artworkWidth");
        XposedHelpers.findField(loader, "artworkHeight");
        f.hooks.add(XposedBridge.hookMethod(only(loader, "loadBitmapFromUriAsUser"), hook(f, p -> {
            Object self = p.thisObject;
            synchronized (artLimits) {
                int[] limits = artLimits.get(self);
                if (limits == null) {
                    limits = new int[] {XposedHelpers.getIntField(self, "artworkWidth"),
                            XposedHelpers.getIntField(self, "artworkHeight")};
                    artLimits.put(self, limits);
                }
                if (limits[0] <= 0 || limits[1] <= 0) return;
                XposedHelpers.setIntField(self, "artworkWidth", Math.max(limits[0], ART_MAX_PX));
                XposedHelpers.setIntField(self, "artworkHeight", Math.max(limits[1], ART_MAX_PX));
                fired("sharp artwork decode " + limits[0] + "x" + limits[1] + " -> " + ART_MAX_PX);
            }
        }, null)));
    }

    // ---- helpers ---------------------------------------------------------------------------

    /** The single declared method with this name; refuses to guess between overloads. */
    static Method only(Class<?> c, String name) throws NoSuchMethodException {
        Method found = null;
        for (Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(name)) continue;
            if (found != null) throw new NoSuchMethodException("ambiguous " + name);
            found = m;
        }
        if (found == null) throw new NoSuchMethodException(c.getName() + "." + name);
        return found;
    }

    /** ART may have inlined the hooked methods into their callers; deoptimize those callers. */
    private int deoptimize() {
        Method deopt;
        try {
            deopt = XposedBridge.class.getDeclaredMethod("deoptimizeMethod", Member.class);
            deopt.setAccessible(true);
        } catch (Throwable t) {
            log("deoptimizeMethod unavailable");
            return 0;
        }
        List<String> names = new ArrayList<>();
        names.add(MEDIA_KT);
        names.add(ART_LOADER);
        names.add(ART_LOADER + "$loadBitmapFromUriChecked$1");
        for (int i = 0; i < 200; i++) names.add(MEDIA_KT + "$$ExternalSyntheticLambda" + i);
        // getScheme and its two callers
        names.add(REPO);
        names.add(REPO + "$getScheme$1");
        names.add(REPO + "$toDataModel$2");
        names.add("androidx.compose.material3.carousel.CarouselKt");
        // the other users of the card height
        names.add("com.android.systemui.qs.composefragment.QSFragmentComposeKt$MediaObject$1$1");
        names.add("com.android.systemui.shade.ui.composable.ShadeSceneKt$SingleShade$4$2$3$mediaModifier$1$1");
        // plus everything compiled from these source files, whatever the compiler called it
        names.addAll(dexClasses("com.android.systemui.media.remedia.",
                "com.android.systemui.qs.composefragment.QSFragmentComposeKt",
                "com.android.systemui.shade.ui.composable.ShadeSceneKt"));
        int count = 0;
        for (String name : new java.util.LinkedHashSet<>(names)) {
            Class<?> c = XposedHelpers.findClassIfExists(name, cl);
            if (c == null) continue;
            for (Method m : c.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) continue;
                try {
                    deopt.invoke(null, m);
                    count++;
                } catch (Throwable ignored) {
                }
            }
        }
        return count;
    }

    private String apkPath;

    /** Class names in the System UI apk with one of these prefixes; empty if it cannot be listed. */
    @SuppressWarnings("deprecation")
    private List<String> dexClasses(String... prefixes) {
        List<String> found = new ArrayList<>();
        try {
            dalvik.system.DexFile dex = new dalvik.system.DexFile(apkPath);
            for (java.util.Enumeration<String> e = dex.entries(); e.hasMoreElements(); ) {
                String name = e.nextElement();
                for (String prefix : prefixes) {
                    if (name.startsWith(prefix)) found.add(name);
                }
            }
            dex.close();
        } catch (Throwable t) {
            log("class listing unavailable: " + t);
        }
        log("class listing: " + found.size());
        return found;
    }

    static void log(String s) {
        XposedBridge.log(TAG + s);
    }
}
