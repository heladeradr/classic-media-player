package com.heladeradragon.hdsclassicmediaplayer;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * Settings > Sound & vibration > Media gets one row, "Customize media player". It opens a real
 * Settings sub page: the same fragment class is launched through Settings' own SubSettingLauncher
 * with a flag, and this hook then fills it with Settings' own preference widgets (segmented
 * button, switches and radio buttons in categories, footer), so it looks and behaves like the
 * rest of the app.
 */
final class SettingsUi {
    private static final String SCREEN = "com.android.settings.sound.MediaControlsSettings";
    private static final String LAUNCHER = "com.android.settings.core.SubSettingLauncher";
    private static final String SEGMENTED = "com.android.settingslib.widget.SegmentedButtonPreference";
    private static final String FOOTER = "com.android.settingslib.widget.FooterPreference";
    private static final String CATEGORY = "androidx.preference.PreferenceCategory";
    private static final String SWITCH = "androidx.preference.SwitchPreferenceCompat";
    private static final String RADIO = "com.android.settingslib.widget.SelectorWithWidgetPreference";
    private static final String RADIO_CLICK = RADIO + "$OnClickListener";
    private static final String PLAIN = "androidx.preference.Preference";
    private static final String CHANGE = "androidx.preference.Preference$OnPreferenceChangeListener";
    private static final String CLICK = "androidx.preference.Preference$OnPreferenceClickListener";
    private static final String CHECKED =
            "com.google.android.material.button.MaterialButtonToggleGroup$OnButtonCheckedListener";

    private static final String ARG_PAGE = "a13media_page";
    private static final String KEY_CUSTOMIZE = "a13media_customize";
    private static final String KEY_PRESET = "a13media_preset_segments";
    private static final String KEY_FOOTER = "a13media_footer";
    private static final String PAGE_TITLE = "Customize media player";
    private static final String ABOUT = "HD's Classic Media Player for LSPosed, v";
    private static final String GITHUB = "https://github.com/heladeradr/classic-media-player";

    /** {settings key, title, summary} of the switches. */
    private static final String[][] PLAYER = {
            {Config.K_PLAY, "Square play button", "Turn off for the Android 17 pill"},
            {Config.K_LAYOUT, "Taller card and spacing", "Android 13 height and button positions"},
            {Config.K_TINT, "Album art colours", "Android 13 tinting, updates with the next track"}};
    private static final String[][] CARDS = {
            {Config.K_CARDS, "Full-width cards", "Turn off to peek at the next card"},
            {Config.K_DOTS, "Page dots", "Shown when there is more than one player"}};
    /** {value of Config.K_NOISE, title, summary} of the radio buttons. */
    private static final String[][] NOISE = {
            {Config.NOISE_PRESS, "After press", "For a few seconds after you press a button, like Android 13"},
            {Config.NOISE_ALWAYS, "Always", "All the time music plays"},
            {Config.NOISE_OFF, "Off", "No turbulence noise"}};
    /** Segment order. */
    private static final String[] PRESETS = {Config.PRESET_CLASSIC, Config.PRESET_CUSTOM, Config.PRESET_NEW};
    static void install(ClassLoader cl) {
        XposedHelpers.findAndHookMethod("com.android.settings.dashboard.DashboardFragment", cl,
                "onCreatePreferences", Bundle.class, String.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (!SCREEN.equals(p.thisObject.getClass().getName())) return;
                        try {
                            Bundle args = (Bundle) XposedHelpers.callMethod(p.thisObject, "getArguments");
                            if (args != null && args.getBoolean(ARG_PAGE, false)) {
                                page(p.thisObject, cl);
                            } else {
                                add(p.thisObject, cl);
                            }
                        } catch (Throwable t) {
                            MainHook.log("settings menu failed: " + t);
                        }
                    }
                });
        try {
            titleSubPage(cl);
        } catch (Throwable t) {
            MainHook.log("settings page title not hooked: " + t);
        }
        MainHook.log("Settings hooked");
    }

    /**
     * This screen is built from Settings' preference metadata, and the sub page ended up headed
     * "Media" instead of the launcher's title. onResume runs after that, so set ours there.
     */
    private static void titleSubPage(ClassLoader cl) {
        XposedHelpers.findAndHookMethod("com.android.settings.dashboard.DashboardFragment", cl,
                "onResume", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (!SCREEN.equals(p.thisObject.getClass().getName())) return;
                        try {
                            Bundle args = (Bundle) XposedHelpers.callMethod(p.thisObject, "getArguments");
                            if (args == null || !args.getBoolean(ARG_PAGE, false)) return;
                            Activity activity = (Activity) XposedHelpers.callMethod(p.thisObject, "getActivity");
                            if (activity != null) activity.setTitle(PAGE_TITLE);
                        } catch (Throwable t) {
                            MainHook.log("settings page title failed: " + t);
                        }
                    }
                });
    }

    // ---- main page: the entry to the sub page -----------------------------------------------------

    private static void add(Object fragment, ClassLoader cl) throws Throwable {
        Context context = (Context) XposedHelpers.callMethod(fragment, "getContext");
        Object screen = XposedHelpers.callMethod(fragment, "getPreferenceScreen");
        if (context == null || screen == null
                || XposedHelpers.callMethod(screen, "findPreference", KEY_CUSTOMIZE) != null) return;
        Object customize = preference(cl, PLAIN, context, KEY_CUSTOMIZE,
                PAGE_TITLE, "Change the look of the media player");
        listen(cl, customize, "setOnPreferenceClickListener", CLICK, args -> openPage(fragment, context, cl));
        XposedHelpers.callMethod(screen, "addPreference", customize);
    }
    /** Settings' own launcher: a normal sub page with the usual toolbar, title and transitions. */
    private static void openPage(Object fragment, Context context, ClassLoader cl) {
        try {
            Object launcher = cl.loadClass(LAUNCHER).getConstructor(Context.class).newInstance(context);
            Bundle args = new Bundle();
            args.putBoolean(ARG_PAGE, true);
            XposedHelpers.callMethod(launcher, "setDestination", SCREEN);
            XposedHelpers.callMethod(launcher, "setArguments", args);
            XposedHelpers.callMethod(launcher, "setTitleText", (CharSequence) PAGE_TITLE);
            XposedHelpers.callMethod(launcher, "setSourceMetricsCategory",
                    XposedHelpers.callMethod(fragment, "getMetricsCategory"));
            XposedHelpers.callMethod(launcher, "launch");
        } catch (Throwable t) {
            MainHook.log("settings page launch failed: " + t);
        }
    }

    // ---- sub page --------------------------------------------------------------------------------

    private static void page(Object fragment, ClassLoader cl) throws Throwable {
        Context context = (Context) XposedHelpers.callMethod(fragment, "getContext");
        Object screen = XposedHelpers.callMethod(fragment, "getPreferenceScreen");
        if (context == null || screen == null
                || XposedHelpers.callMethod(screen, "findPreference", KEY_PRESET) != null) return;
        ContentResolver resolver = context.getContentResolver();
        Function<String, String> saved = k -> Settings.Secure.getString(resolver, k);

        // this fragment normally shows the stock media settings: start from an empty screen
        XposedHelpers.callMethod(screen, "removeAll");

        // Classic | Custom | New, Settings' segmented button
        Object segments = cl.loadClass(SEGMENTED).getConstructor(Context.class).newInstance(context);
        XposedHelpers.callMethod(segments, "setKey", KEY_PRESET);
        XposedHelpers.callMethod(segments, "setPersistent", false);
        Method setUp = XposedHelpers.findMethodExact(segments.getClass(), "setUpButton",
                int.class, String.class, Drawable.class);
        setUp.invoke(segments, 0, "Classic", icon(context, "ic_history"));
        setUp.invoke(segments, 1, "Custom", icon(context, "ic_edit"));
        setUp.invoke(segments, 2, "New", icon(context, "ic_android"));
        for (int i = 0; i < PRESETS.length; i++) {
            XposedHelpers.callMethod(segments, "setButtonVisibility", i, true);
        }
        XposedHelpers.callMethod(segments, "setCheckedIndex",
                Arrays.asList(PRESETS).indexOf(Config.preset(saved)));
        XposedHelpers.callMethod(screen, "addPreference", segments);

        // the options; they can only be changed under Custom, otherwise they show what is in effect
        Map<String, Object> switches = new LinkedHashMap<>();
        Map<String, Object> radios = new LinkedHashMap<>();
        Runnable refresh = () -> {
            String preset = Config.preset(saved);
            boolean custom = Config.PRESET_CUSTOM.equals(preset);
            for (Map.Entry<String, Object> e : switches.entrySet()) {
                XposedHelpers.callMethod(e.getValue(), "setChecked", !Config.PRESET_NEW.equals(preset)
                        && (!custom || Config.on(saved, e.getKey())));
                XposedHelpers.callMethod(e.getValue(), "setEnabled", custom);
            }
            String noise = Config.noiseMode(saved);
            for (Map.Entry<String, Object> e : radios.entrySet()) {
                XposedHelpers.callMethod(e.getValue(), "setChecked", e.getKey().equals(noise));
                XposedHelpers.callMethod(e.getValue(), "setEnabled", custom);
            }
        };

        addSwitches(cl, context, resolver, category(cl, context, screen, 0, "Player"), PLAYER, switches);

        Object noiseCategory = category(cl, context, screen, 1, "Turbulence noise");
        for (String[] option : NOISE) {
            final String value = option[0];
            Object radio = preference(cl, RADIO, context, "a13media_noise_" + value, option[1], option[2]);
            listen(cl, radio, "setOnClickListener", RADIO_CLICK, args -> {
                Settings.Secure.putString(resolver, Config.K_NOISE, value);
                refresh.run();
            });
            XposedHelpers.callMethod(noiseCategory, "addPreference", radio);
            radios.put(value, radio);
        }

        addSwitches(cl, context, resolver, category(cl, context, screen, 2, "Multiple players"),
                CARDS, switches);
        refresh.run();

        listen(cl, segments, "setOnButtonClickListener", CHECKED, args -> {
            if (!(Boolean) args[2]) return;
            ViewGroup group = (ViewGroup) args[0];
            int index = group.indexOfChild(group.findViewById((Integer) args[1]));
            if (index < 0 || index >= PRESETS.length) return;
            Settings.Secure.putString(resolver, Config.K_PRESET, PRESETS[index]);
            // the old on/off switch, which "New" replaces
            Settings.Secure.putString(resolver, Config.K_CLASSIC,
                    Config.PRESET_NEW.equals(PRESETS[index]) ? "0" : "1");
            refresh.run();
        });

        status(cl, context, resolver, screen);
        about(cl, context, screen);
    }

    /** What System UI reports: which parts of the module attach on this Android build. */
    private static void status(ClassLoader cl, Context context, ContentResolver resolver,
                               Object screen) {
        try {
            Object category = category(cl, context, screen, 3, "Module status");
            String text = Settings.Secure.getString(resolver, Config.K_STATUS);
            if (text == null || text.isEmpty()) {
                text = "Not reported yet. Enable the module for System UI in your LSPosed manager,"
                        + " then restart System UI.";
            } else if (!text.startsWith("v" + MainHook.VERSION_NAME + " ")) {
                text += " | Settings runs v" + MainHook.VERSION_NAME + ": restart System UI and Settings";
            }
            Object row = preference(cl, PLAIN, context, "a13media_status", "Status", text);
            try {
                XposedHelpers.callMethod(row, "setSelectable", false);
            } catch (Throwable ignored) {
            }
            XposedHelpers.callMethod(category, "addPreference", row);
        } catch (Throwable t) {
            MainHook.log("status row failed: " + t);
        }
    }

    private static Object category(ClassLoader cl, Context context, Object screen, int index,
                                   String title) throws Throwable {
        Object category = cl.loadClass(CATEGORY).getConstructor(Context.class).newInstance(context);
        XposedHelpers.callMethod(category, "setKey", "a13media_category_" + index);
        XposedHelpers.callMethod(category, "setTitle", (CharSequence) title);
        XposedHelpers.callMethod(screen, "addPreference", category);
        return category;
    }

    private static void addSwitches(ClassLoader cl, Context context, ContentResolver resolver,
                                    Object category, String[][] options,
                                    Map<String, Object> switches) throws Throwable {
        for (String[] option : options) {
            final String key = option[0];
            Object sw = preference(cl, SWITCH, context, key, option[1], option[2]);
            listen(cl, sw, "setOnPreferenceChangeListener", CHANGE, args ->
                    Settings.Secure.putString(resolver, key, (Boolean) args[1] ? "1" : "0"));
            XposedHelpers.callMethod(category, "addPreference", sw);
            switches.put(key, sw);
        }
    }

    /** Footer: name and version, with a link to the source. */
    private static void about(ClassLoader cl, Context context, Object screen) throws Throwable {
        Object footer = cl.loadClass(FOOTER).getConstructor(Context.class).newInstance(context);
        XposedHelpers.callMethod(footer, "setKey", KEY_FOOTER);
        XposedHelpers.callMethod(footer, "setSummary", (CharSequence) (ABOUT + MainHook.VERSION_NAME));
        XposedHelpers.callMethod(footer, "setLearnMoreText", (CharSequence) "View on GitHub");
        View.OnClickListener open = view -> {
            try {
                view.getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB)));
            } catch (Throwable t) {
                MainHook.log("could not open the GitHub page: " + t);
            }
        };
        XposedHelpers.callMethod(footer, "setLearnMoreAction", open);
        XposedHelpers.callMethod(screen, "addPreference", footer);
    }
    /** A drawable from Settings' own resources, or an empty one: the segmented button needs an icon. */
    private static Drawable icon(Context context, String name) {
        try {
            int id = context.getResources().getIdentifier(name, "drawable", context.getPackageName());
            Drawable d = id != 0 ? context.getDrawable(id) : null;
            if (d != null) return d;
        } catch (Throwable ignored) {
        }
        return new ColorDrawable(Color.TRANSPARENT);
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static Object preference(ClassLoader cl, String type, Context context,
                                     String key, String title, String summary) throws Throwable {
        Object p = cl.loadClass(type).getConstructor(Context.class).newInstance(context);
        XposedHelpers.callMethod(p, "setKey", key);
        XposedHelpers.callMethod(p, "setTitle", (CharSequence) title);
        XposedHelpers.callMethod(p, "setSummary", (CharSequence) summary);
        XposedHelpers.callMethod(p, "setPersistent", false);
        return p;
    }

    private interface Action { void run(Object[] args); }

    /** The preference listeners return true; the segmented button's listener is void (value ignored). */
    private static void listen(ClassLoader cl, Object preference, String setter, String type,
                               Action action) throws Throwable {
        Class<?> listener = cl.loadClass(type);
        Object proxy = Proxy.newProxyInstance(cl, new Class<?>[] {listener}, (self, method, args) -> {
            switch (method.getName()) {
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self == args[0];
                case "toString": return "A13MediaListener";
                default:
                    try {
                        action.run(args);
                    } catch (Throwable t) {
                        MainHook.log("settings action failed: " + t);
                    }
                    return method.getReturnType() == boolean.class ? (Object) Boolean.TRUE : null;
            }
        });
        XposedHelpers.callMethod(preference, setter, proxy);
    }
}