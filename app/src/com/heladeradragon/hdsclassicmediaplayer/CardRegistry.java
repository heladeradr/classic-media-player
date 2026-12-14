package com.heladeradragon.hdsclassicmediaplayer;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Finds out which media card a piece of artwork belongs to, so that per-card effects (the
 * turbulence noise) only run for the card whose session is playing. Pure Java.
 *
 * The card view model is read through two source-level names only: "key" and "playPauseAction"
 * (with its "state"). The artwork is NOT looked up through compiler-generated capture fields
 * (such as $session / $dataModel); instead the card's object graph is searched for every artwork
 * Icon: any value of a field called "background", and any object that looks like an Icon. The
 * draw code later hands over the very same Icon object, which identifies the card.
 */
public final class CardRegistry {
    private static final int MAX_CARDS = 16;
    private static final int MAX_DEPTH = 5;
    private static final int MAX_NODES = 400;
    private static final ConcurrentHashMap<String, Field[]> LAYOUT = new ConcurrentHashMap<>();

    /** Which objects count as artwork Icons besides those found in a field called "background". */
    private static volatile Predicate<Object> iconTest = o -> {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().startsWith("com.android.systemui.common.shared.model.Icon")) return true;
        }
        return false;
    };

    /** Test hook. */
    public static void setIconTest(Predicate<Object> test) { iconTest = test; }

    /** One card. Survives recompositions of the same card (same key). */
    public static final class Entry {
        final Object key;
        /** Button presses of this card, for the "after press" noise. */
        public final PressWindow presses = new PressWindow();
        private WeakReference<Object> card;
        private final List<WeakReference<Object>> icons = new ArrayList<>();

        Entry(Object key) { this.key = key; }

        /** False once the card view model has been garbage collected (the card is gone). */
        public boolean alive() {
            Object c = card == null ? null : card.get();
            return c != null;
        }

        /** True while the session of this card reports Playing. Never throws. */
        public boolean playing() {
            Object c = card == null ? null : card.get();
            return c != null && isPlaying(c);
        }

        boolean owns(Object icon) {
            for (WeakReference<Object> r : icons) {
                if (r.get() == icon) return true;
            }
            return false;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /** Records (or refreshes) a card. Returns false if the card could not be read. */
    public synchronized boolean register(Object card) {
        if (card == null) return false;
        Object key;
        try {
            key = get(card, "key");
        } catch (Throwable t) {
            return false;
        }
        if (key == null) return false;
        Entry entry = null;
        for (Entry e : entries) {
            if (e.key.equals(key)) { entry = e; break; }
        }
        if (entry == null) {
            prune();
            if (entries.size() >= MAX_CARDS) entries.remove(0);
            entry = new Entry(key);
            entries.add(entry);
        }
        boolean same = entry.card != null && entry.card.get() == card && !entry.icons.isEmpty();
        entry.card = new WeakReference<>(card);
        if (!same) {                       // the artwork of one card object never changes
            entry.icons.clear();
            for (Object icon : findIcons(card)) entry.icons.add(new WeakReference<>(icon));
        }
        return true;
    }

    /** A button of the card with this key was pressed. False if no such card is known. */
    public synchronized boolean press(Object key, long now) {
        if (key == null) return false;
        for (Entry e : entries) {
            if (e.key.equals(key)) {
                e.presses.press(now);
                return true;
            }
        }
        return false;
    }

    /** The card drawing this artwork (same object, not merely equal), or null if unknown. */
    public synchronized Entry find(Object icon) {
        if (icon == null) return null;
        for (Entry e : entries) {
            if (e.owns(icon)) return e;
        }
        return null;
    }

    private void prune() {
        entries.removeIf(e -> !e.alive());
    }

    /** Every artwork Icon reachable from the card (breadth first, bounded). */
    static List<Object> findIcons(Object root) {
        List<Object> found = new ArrayList<>();
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Object[]> queue = new ArrayDeque<>();   // {object, depth}
        queue.add(new Object[] {root, 0});
        seen.put(root, true);
        while (!queue.isEmpty() && seen.size() <= MAX_NODES) {
            Object[] item = queue.poll();
            Object node = item[0];
            int depth = (Integer) item[1];
            for (Field field : fieldsOf(node.getClass())) {
                Object value;
                try {
                    value = field.get(node);
                } catch (Throwable t) {
                    continue;
                }
                if (value == null) continue;
                boolean isBackground = field.getName().equals("background");
                if ((isBackground || iconTest.test(value)) && !found.contains(value)) {
                    // identity, not equals(): the draw code hands over this very object
                    boolean dup = false;
                    for (Object o : found) if (o == value) { dup = true; break; }
                    if (!dup) found.add(value);
                }
                if (depth + 1 <= MAX_DEPTH && traversable(value) && seen.put(value, true) == null) {
                    queue.add(new Object[] {value, depth + 1});
                }
            }
        }
        return found;
    }

    /** Only the app's own objects are followed; framework, Kotlin and Compose internals are not. */
    private static boolean traversable(Object value) {
        Class<?> c = value.getClass();
        if (c.isPrimitive() || c.isArray() || c.isEnum()) return false;
        String n = c.getName();
        return !(n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("android.")
                || n.startsWith("kotlin.") || n.startsWith("kotlinx.") || n.startsWith("androidx.")
                || n.startsWith("dalvik.") || n.startsWith("sun.") || n.startsWith("libcore."));
    }

    private static Field[] fieldsOf(Class<?> type) {
        Field[] cached = LAYOUT.get(type.getName());
        if (cached != null) return cached;
        List<Field> list = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    list.add(f);
                } catch (Throwable ignored) {
                }
            }
        }
        Field[] out = list.toArray(new Field[0]);
        LAYOUT.put(type.getName(), out);
        return out;
    }

    static boolean isPlaying(Object card) {
        try {
            Object action = get(card, "playPauseAction");
            if (action == null) return false;
            Object state = get(action, "state");
            return state != null && state.getClass().getName().endsWith("$Playing");
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object get(Object target, String name) throws ReflectiveOperationException {
        if (target == null) return null;
        for (Field f : fieldsOf(target.getClass())) {
            if (f.getName().equals(name)) return f.get(target);
        }
        throw new NoSuchFieldException(target.getClass().getName() + "#" + name);
    }
}