package com.heladeradragon.hdsclassicmediaplayer;

import java.util.Map;

/**
 * The one-line module status that System UI publishes and the Settings page shows, so that after
 * an Android update you can SEE which parts of the module still attach. Pure Java.
 */
public final class Status {
    private static final int MAX = 600;
    private static final int REASON = 70;

    private Status() { }

    /** features: name -> "" when hooked, otherwise why it is not active (in install order). */
    public static String build(String version, String buildId, Map<String, String> features) {
        int total = features.size(), active = 0;
        StringBuilder off = new StringBuilder();
        for (Map.Entry<String, String> e : features.entrySet()) {
            String why = e.getValue();
            if (why == null || why.isEmpty()) {
                active++;
            } else {
                if (off.length() > 0) off.append("; ");
                off.append(e.getKey()).append(" (").append(shorten(why)).append(')');
            }
        }
        StringBuilder s = new StringBuilder("v").append(version).append(" | build ").append(buildId)
                .append(" | ").append(active).append('/').append(total).append(" features active");
        if (off.length() > 0) s.append(" | not active: ").append(off);
        return cap(s.toString());
    }

    /** The module loaded but did nothing (media UI not found, or crash-guard safe mode). */
    public static String idle(String version, String buildId, String reason) {
        return cap("v" + version + " | build " + buildId + " | idle: " + reason);
    }

    /** Keeps the exception name and the start of its message; drops package prefixes. */
    static String shorten(String why) {
        String s = why.replace("java.lang.", "").replace("java.lang.reflect.", "")
                .replace("com.android.systemui.", "").replace("androidx.compose.", "").replace('\n', ' ');
        return s.length() <= REASON ? s : s.substring(0, REASON - 1) + "\u2026";
    }

    private static String cap(String s) {
        return s.length() <= MAX ? s : s.substring(0, MAX - 1) + "\u2026";
    }
}