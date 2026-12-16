package com.heladeradragon.hdsclassicmediaplayer;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import com.heladeradragon.hdsclassicmediaplayer.a13.A13Palette;

/**
 * A13 text tints for the expanded player, where A17 hardcodes white: title, buttons and seek bar
 * are N1-50 and the artist is N2-200 (A13 ColorSchemeTransition) or the animated play fill
 * in Dynamic mode.
 *
 * <p>Each card is recognised by the ContentScope that CardForegroundContent, Metadata, Navigation
 * and SecondaryAction all receive. Cards without one (the compact player) are left alone.
 */
final class TextTint {
    private static final String UI = "com.android.systemui.media.remedia.ui.compose.";
    private static final int WHITE = 0xFFFFFF;

    private final ClassLoader cl;
    private final Map<Integer, A13Palette> palettes;
    private static final class States {
        final Object background, primary;

        States(Object background, Object primary) {
            this.background = background;
            this.primary = primary;
        }
    }

    /** ContentScope -> the animated colours of this card, not the last track to load. */
    private final Map<Object, States> cards = Collections.synchronizedMap(new WeakHashMap<>());
    /** Balanced passes the fill down to both labels; only the title needs its N1-50 restored. */
    private final Map<Integer, Integer> balancedTitles = new ConcurrentHashMap<>();
    /** Artist text -> {title tint it was composed with, artist tint}. */
    private final Map<String, int[]> artists = new ConcurrentHashMap<>();
    /** RGB values handed out as title tint, so that a restarted composable can be re-tinted. */
    private final Set<Integer> handedOut = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<int[]> seekRow = new ThreadLocal<>();

    TextTint(ClassLoader cl, Map<Integer, A13Palette> palettes) {
        this.cl = cl;
        this.palettes = palettes;
    }

    void install(MainHook.Feature f) throws Throwable {
        Class<?> mediaKt = XposedHelpers.findClass(UI + "MediaKt", cl);
        Class<?> textKt = XposedHelpers.findClass("androidx.compose.material3.TextKt", cl);
        Class<?> slider = XposedHelpers.findClass("androidx.compose.material3.SliderDefaults", cl);

        f.hooks.add(XposedBridge.hookMethod(MainHook.only(mediaKt, "CardForegroundContent"),
                MainHook.hook(f, p -> {
                    Object scheme = p.args[6];
                    java.lang.reflect.Field primary = XposedHelpers.findFieldIfExists(
                            scheme.getClass(), "$animatedPrimary$delegate");
                    cards.put(p.args[0], new States(backgroundState(scheme),
                            primary == null ? null : primary.get(scheme)));
                }, null)));

        // Metadata(scope, title, subtitle, isExplicit, color, modifier, composer, changed)
        f.hooks.add(XposedBridge.hookMethod(MainHook.only(mediaKt, "Metadata-FHprtrg"),
                MainHook.hook(f, p -> {
                    boolean balanced = ConfigWatcher.current.balanced;
                    int[] tint = tintFor(p.args[0], balanced);
                    if (tint == null || !tintable((Long) p.args[4])) return;
                    p.args[7] = ComposeBits.different((Integer) p.args[7], 13);
                    if (balanced) {
                        // The subtitle always gets the live button fill, even if title and artist
                        // are identical, two cards share an artist, or the track is crossfading.
                        if (balancedTitles.size() > 512) balancedTitles.clear();
                        balancedTitles.put(tint[1], tint[0]);
                        handedOut.add(tint[1] & WHITE);
                        p.args[4] = MainHook.composeColor(tint[1]);
                    } else {
                        p.args[4] = MainHook.composeColor(tint[0]);
                        String title = (String) p.args[1];
                        String artist = (String) p.args[2];
                        if (artist != null && !artist.equals(title)) {
                            if (artists.size() > 32) artists.clear();
                            artists.put(artist, tint);
                        }
                    }
                    MainHook.fired("title tint");
                }, null)));

        // Text(text, modifier, color, ...): the artist line shares Metadata's colour parameter
        f.hooks.add(XposedBridge.hookMethod(MainHook.only(textKt, "Text-Nvy7gAk"),
                MainHook.hook(f, p -> {
                    if (!(p.args[0] instanceof String)) return;
                    int supplied = (int) ((Long) p.args[2] >>> 32);
                    if (ConfigWatcher.current.balanced) {
                        Integer title = balancedTitles.get(supplied);
                        Object modifier = p.args[1];
                        if (title == null || modifier == null || !modifier.getClass().getName().equals(
                                "androidx.compose.ui.platform.TestTagElement")) return;
                        if (!"com.android.systemui:id/header_title".equals(
                                XposedHelpers.getObjectField(modifier, "tag"))) return;
                        p.args[2] = MainHook.composeColor(title);
                    } else {
                        int[] tint = artists.get(p.args[0]);
                        if (tint == null || supplied != tint[0]) return;
                        p.args[2] = MainHook.composeColor(tint[1]);
                        MainHook.fired("artist tint");
                    }
                    p.args[15] = ComposeBits.different((Integer) p.args[15], 7);
                }, null)));

        // SecondaryAction(scope, vm, modifier, resId, element, color, composer, changed, default)
        f.hooks.add(XposedBridge.hookMethod(MainHook.only(mediaKt, "SecondaryAction-V-9fs2A"),
                MainHook.hook(f, p -> {
                    int[] tint = tintFor(p.args[0]);
                    if (tint == null) return;
                    int changed = (Integer) p.args[7];
                    int defaults = (Integer) p.args[8];
                    if ((defaults & 0x10) != 0) {
                        // the callee would overwrite the colour; with it passed explicitly the
                        // changed bits must say so without making it call composer.changed()
                        p.args[8] = defaults & ~0x10;
                        p.args[7] = (changed & ~(7 << 16)) | (2 << 16);
                    } else if (tintable((Long) p.args[5])) {
                        p.args[7] = ComposeBits.different(changed, 16);
                    } else {
                        return;
                    }
                    p.args[5] = MainHook.composeColor(tint[0]);
                    MainHook.fired("button tint");
                }, null)));

        // the seek bar colours are built inside Navigation
        f.hooks.add(XposedBridge.hookMethod(MainHook.only(mediaKt, "Navigation"),
                MainHook.hook(f,
                        p -> seekRow.set(tintFor(p.args[0])),
                        p -> seekRow.remove())));
        f.hooks.add(XposedBridge.hookMethod(MainHook.only(slider, "colors-q0g_0yA"),
                MainHook.hook(f, p -> {
                    int[] tint = seekRow.get();
                    if (tint == null) return;
                    for (int i = 0; i < 7; i++) {
                        long c = (Long) p.args[i];
                        // white at any alpha -> the tint at that alpha (A13 track: 30%)
                        if ((c >>> 56) == 0 || ((c >>> 32) & WHITE) != WHITE) continue;
                        p.args[i] = (c & 0xFF00000000000000L) | ((long) (tint[0] & WHITE) << 32);
                        MainHook.fired("seek bar tint");
                    }
                }, null)));
    }

    /**
     * The State holding the card's animated background colour. Normally a captured delegate field
     * of the scheme object; if that compiler-made name is gone, any State-valued field of the
     * scheme whose Color is one of our A13 card colours is the one.
     */
    private Object backgroundState(Object scheme) throws Exception {
        try {
            return XposedHelpers.getObjectField(scheme, "$animatedBackground$delegate");
        } catch (Throwable named) {
            for (Class<?> c = scheme.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (java.lang.reflect.Field field : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                            || field.getType().isPrimitive()) continue;
                    try {
                        field.setAccessible(true);
                        Object state = field.get(scheme);
                        if (state == null) continue;
                        Object colour = XposedHelpers.callMethod(state, "getValue");
                        if (colour == null
                                || !"androidx.compose.ui.graphics.Color".equals(colour.getClass().getName())) continue;
                        int rgb = (int) (XposedHelpers.getLongField(colour, "value") >>> 32) | 0xFF000000;
                        if (A13Palette.findNearest(palettes, rgb, 3) != null) {
                            MainHook.fired("background state found by value");
                            return state;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            throw new NoSuchFieldException("card background state");
        }
    }
    private int[] tintFor(Object scope) {
        return tintFor(scope, false);
    }

    /** Read the same Compose state as PlayPauseAction.buttonColor, never onPrimary (the icon). */
    private int[] tintFor(Object scope, boolean useFill) {
        States states = cards.get(scope);
        if (states == null || (palettes.isEmpty() && !useFill)) return null;
        Object colour = XposedHelpers.callMethod(states.background, "getValue");
        int background = (int) (XposedHelpers.getLongField(colour, "value") >>> 32) | 0xFF000000;
        A13Palette a13 = A13Palette.findNearest(palettes, background, 3);
        int[] tint = a13 != null ? new int[] {a13.textPrimary, a13.textSecondary}
                : A13Palette.textFor(background);    // while the scheme animates between tracks
        if (useFill) {
            if (states.primary != null) {
                Object primary = XposedHelpers.callMethod(states.primary, "getValue");
                tint[1] = (int) (XposedHelpers.getLongField(primary, "value") >>> 32);
            } else if (a13 != null) {
                tint[1] = a13.playBg;
            }
        }
        if (handedOut.size() > 512) handedOut.clear();
        handedOut.add(tint[0] & WHITE);
        return tint;
    }

    /** Opaque white, or a tint from an earlier pass. */
    private boolean tintable(long color) {
        if ((color >>> 56) != 0xFF) return false;
        int rgb = (int) (color >>> 32) & WHITE;
        return rgb == WHITE || handedOut.contains(rgb);
    }
}
