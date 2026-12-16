package com.heladeradragon.hdsclassicmediaplayer;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Settings > Sound & vibration > Media gets one row, "Customize media player". It opens a real
 * Settings sub page: the same fragment class is launched through Settings' own SubSettingLauncher
 * with a flag, and this hook then fills it with Settings' own preference widgets (segmented
 * button, switches, connected button groups in categories, footer), so it looks and behaves like
 * the rest of the app.
 *
 * Spacing, album art tinting and turbulence noise use Settings' own segmented button
 * preference, which already is the Material 3 Expressive connected button group. After Settings
 * has bound it, the labels are moved inside the buttons, the buttons are made smaller and a
 * description of the active option is added under them. Settings treats a segmented button as a
 * divider between cards, so the card behind it is added after the list adapter has bound the row.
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
    private static final String VIEW_HOLDER = "androidx.preference.PreferenceViewHolder";
    private static final String ADAPTER = "com.android.settingslib.widget.SettingsPreferenceGroupAdapter";
    private static final String ANDROIDX_ADAPTER = "androidx.preference.PreferenceGroupAdapter";
    private static final String CHANGE = "androidx.preference.Preference$OnPreferenceChangeListener";
    private static final String CLICK = "androidx.preference.Preference$OnPreferenceClickListener";
    private static final String CHECKED =
            "com.google.android.material.button.MaterialButtonToggleGroup$OnButtonCheckedListener";

    private static final String LAYOUT_PREFERENCE = "com.android.settingslib.widget.LayoutPreference";

    private static final String ARG_PAGE = "a13media_page";
    private static final String KEY_CUSTOMIZE = "a13media_customize";
    private static final String KEY_PRESET = "a13media_preset_segments";
    private static final String KEY_FOOTER = "a13media_footer";
    private static final String GROUP_PREFIX = "a13media_group_";
    private static final Object TAG_DESCRIPTION = "a13media_description";
    private static final String PAGE_TITLE = "Customize media player";
    private static final String ABOUT = "HD's Classic Media Player for LSPosed, v";
    private static final String GITHUB = "https://github.com/heladeradr/classic-media-player";

    /** {settings key, title, summary} of the switches. */
    private static final String[][] PLAYER = {
            {Config.K_PLAY, "Square play button", "Turn off for the Android 17 pill"}};
    private static final String[][] CARDS = {
            {Config.K_CARDS, "Full-width cards", "Turn off to peek at the next card"},
            {Config.K_DOTS, "Page dots", "Shown when there is more than one player"}};

    /** One option of a connected button group: the stored value, the button label and its description. */
    private static final class Choice {
        final String value, label, description;

        Choice(String value, String label, String description) {
            this.value = value;
            this.label = label;
            this.description = description;
        }
    }

    private static final Choice[] SPACING = {
            new Choice(Config.SPACING_CLASSIC, "Classic",
                    "Android 13 as it was: a taller card, with the title and artist sitting low beside the play button."),
            new Choice(Config.SPACING_COMFORTABLE, "Comfortable",
                    "Android 13 spacing, with the title and artist centred on the play button."),
            new Choice(Config.SPACING_COMPACT, "Compact",
                    "The stock Android 17 spacing and card height.")};
    private static final Choice[] TINT = {
            new Choice(Config.TINT_CLASSIC, "Clear",
                    "Android 13 colours, with brighter artwork and a muted artist name."),
            new Choice(Config.TINT_BALANCED, "Dynamic",
                    "Android 13 colours with tint opacity that adapts to artwork brightness and detail for readability. The artist matches the play button."),
            new Choice(Config.TINT_NEW, "Dark",
                    "The darker Android 17 tint and white text.")};
    private static final Choice[] NOISE = {
            new Choice(Config.NOISE_PRESS, "After press",
                    "Noise shows over the album art for a few seconds after you press a button, like Android 13."),
            new Choice(Config.NOISE_ALWAYS, "Always",
                    "Noise moves over the album art the whole time music plays."),
            new Choice(Config.NOISE_OFF, "Off", "No turbulence noise.")};
    /** Segment order. */
    private static final String[] PRESETS = {Config.PRESET_CLASSIC, Config.PRESET_CUSTOM, Config.PRESET_NEW};

    /** Settings preference key -> the card that restyles it. Weak: the preference keeps its card alive. */
    private static final Map<String, WeakReference<GroupCard>> GROUPS = new ConcurrentHashMap<>();
    /** False when Settings' segmented button cannot be restyled here: the page then uses radio buttons. */
    private static volatile boolean groupsHooked;
    /** True when the preview is pinned above the list; false: it is a row of the list instead. */
    private static volatile boolean pinHooked;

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
        try {
            pinPreview(cl);
            pinHooked = true;
        } catch (Throwable t) {
            MainHook.log("preview not pinned, it scrolls with the page: " + t);
        }
        try {
            hookGroups(cl);
        } catch (Throwable t) {
            MainHook.log("connected button groups not hooked, the page uses radio buttons: " + t);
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

    /**
     * Settings gives every screen a frame under the toolbar that does not scroll (R.id.pinned_header).
     * It is created in onCreateView, so the preview goes in there once the view exists.
     */
    private static void pinPreview(ClassLoader cl) throws Throwable {
        Class<?> base = cl.loadClass("com.android.settings.SettingsPreferenceFragment");
        Method setPinned = XposedHelpers.findMethodExact(base, "setPinnedHeaderView", View.class);
        XposedHelpers.findAndHookMethod(base, "onCreateView", LayoutInflater.class, ViewGroup.class, Bundle.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (!SCREEN.equals(p.thisObject.getClass().getName())) return;
                        try {
                            Bundle args = (Bundle) XposedHelpers.callMethod(p.thisObject, "getArguments");
                            if (args == null || !args.getBoolean(ARG_PAGE, false)) return;
                            View root = (View) p.getResult();
                            if (root == null) return;
                            setPinned.invoke(p.thisObject, new PreviewCard(root.getContext()));
                        } catch (Throwable t) {
                            MainHook.log("pinned preview failed: " + t);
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

        // a look-alike card to try the options on; without it the page still works.
        // normally it is pinned above the list (see pinPreview), this is the fallback
        if (!pinHooked) try {
            Object preview = cl.loadClass(LAYOUT_PREFERENCE).getConstructor(Context.class, View.class)
                    .newInstance(context, new PreviewCard(context));
            XposedHelpers.callMethod(preview, "setKey", "a13media_preview");
            XposedHelpers.callMethod(preview, "setSelectable", false);
            XposedHelpers.callMethod(screen, "addPreference", preview);
        } catch (Throwable t) {
            MainHook.log("preview card failed: " + t);
        }

        // Classic | Custom | New, Settings' segmented button
        Object segments = cl.loadClass(SEGMENTED).getConstructor(Context.class).newInstance(context);
        XposedHelpers.callMethod(segments, "setKey", KEY_PRESET);
        XposedHelpers.callMethod(segments, "setPersistent", false);
        XposedHelpers.callMethod(segments, "setSelectable", false);   // only the buttons are tappable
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
        List<Runnable> rows = new ArrayList<>();
        Runnable refresh = () -> {
            String preset = Config.preset(saved);
            boolean custom = Config.PRESET_CUSTOM.equals(preset);
            for (Map.Entry<String, Object> e : switches.entrySet()) {
                XposedHelpers.callMethod(e.getValue(), "setChecked", !Config.PRESET_NEW.equals(preset)
                        && (!custom || Config.on(saved, e.getKey())));
                XposedHelpers.callMethod(e.getValue(), "setEnabled", custom);
            }
            for (Runnable row : rows) row.run();
        };
        Supplier<Boolean> editable = () -> Config.PRESET_CUSTOM.equals(Config.preset(saved));

        addSwitches(cl, context, resolver, category(cl, context, screen, 0, "Player"), PLAYER, switches);

        rows.add(choices(cl, context, category(cl, context, screen, 1, "Spacing"), Config.K_SPACING,
                SPACING, () -> Config.spacing(saved), editable, value -> {
                    Settings.Secure.putString(resolver, Config.K_SPACING, value);
                    // the switch before v2.5, for anything that still reads it
                    Settings.Secure.putString(resolver, Config.K_LAYOUT,
                            Config.SPACING_COMPACT.equals(value) ? "0" : "1");
                }));

        rows.add(choices(cl, context, category(cl, context, screen, 2, "Album art tinting"), Config.K_TINT,
                TINT, () -> Config.tintMode(saved), editable,
                value -> Settings.Secure.putString(resolver, Config.K_TINT, value)));

        rows.add(choices(cl, context, category(cl, context, screen, 3, "Turbulence noise"), Config.K_NOISE,
                NOISE, () -> Config.noiseMode(saved), editable,
                value -> Settings.Secure.putString(resolver, Config.K_NOISE, value)));

        addSwitches(cl, context, resolver, category(cl, context, screen, 4, "Multiple players"),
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
            Object category = category(cl, context, screen, 5, "Module status");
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

    // ---- connected button groups -------------------------------------------------------------------

    /**
     * One multiple-choice option as a connected button group with the description of the active
     * choice under it. Returns what brings it back in step with the stored settings (after the
     * preset changed). If the group cannot be restyled it is a list of radio buttons instead.
     */
    private static Runnable choices(ClassLoader cl, Context context, Object category, String settingKey,
                                    Choice[] options, Supplier<String> current, Supplier<Boolean> editable,
                                    Consumer<String> save) throws Throwable {
        if (groupsHooked) {
            try {
                return group(cl, context, category, settingKey, options, current, editable, save);
            } catch (Throwable t) {
                MainHook.log("connected button group failed, using radio buttons: " + t);
            }
        }
        return radios(cl, context, category, settingKey, options, current, editable, save);
    }

    private static Runnable group(ClassLoader cl, Context context, Object category, String settingKey,
                                  Choice[] options, Supplier<String> current, Supplier<Boolean> editable,
                                  Consumer<String> save) throws Throwable {
        Resources res = context.getResources();
        // its own view type, so a recycled holder that showed these buttons is never given to the
        // preset selector at the top of the page (which keeps Settings' own look)
        int viewType = res.getIdentifier("settingslib_expressive_preference_segmentedbutton",
                "layout", context.getPackageName());
        if (viewType == 0) throw new IllegalStateException("segmented button layout not found");

        GroupCard card = new GroupCard(options, current, editable, save);
        Object group = cl.loadClass(SEGMENTED).getConstructor(Context.class).newInstance(context);
        String key = GROUP_PREFIX + settingKey;
        XposedHelpers.callMethod(group, "setKey", key);
        XposedHelpers.callMethod(group, "setPersistent", false);
        XposedHelpers.callMethod(group, "setSelectable", false);   // only the buttons are tappable, not the card
        XposedHelpers.callMethod(group, "setWidgetLayoutResource", viewType);
        Method setUp = XposedHelpers.findMethodExact(group.getClass(), "setUpButton",
                int.class, String.class, int.class);
        for (int i = 0; i < options.length; i++) {
            // icon resource 0 = no icon, so binding again changes nothing on the button
            setUp.invoke(group, i, options[i].label, 0);
            XposedHelpers.callMethod(group, "setButtonVisibility", i, true);
        }
        XposedHelpers.callMethod(group, "setCheckedIndex", card.index(current.get()));
        // the preference holds this listener, and so keeps the card alive
        listen(cl, group, "setOnButtonClickListener", CHECKED, card::onChecked);
        GROUPS.put(key, new WeakReference<>(card));
        XposedHelpers.callMethod(category, "addPreference", group);
        return () -> {
            for (int i = 0; i < options.length; i++) {
                XposedHelpers.callMethod(group, "setButtonEnabled", i, editable.get());
            }
            XposedHelpers.callMethod(group, "setCheckedIndex", card.index(current.get()));
        };
    }

    private static Runnable radios(ClassLoader cl, Context context, Object category, String settingKey,
                                   Choice[] options, Supplier<String> current, Supplier<Boolean> editable,
                                   Consumer<String> save) throws Throwable {
        Map<String, Object> radios = new LinkedHashMap<>();
        Runnable[] self = new Runnable[1];
        for (Choice option : options) {
            Object radio = preference(cl, RADIO, context, GROUP_PREFIX + settingKey + "_" + option.value,
                    option.label, option.description);
            listen(cl, radio, "setOnClickListener", RADIO_CLICK, args -> {
                save.accept(option.value);
                self[0].run();
            });
            XposedHelpers.callMethod(category, "addPreference", radio);
            radios.put(option.value, radio);
        }
        self[0] = () -> {
            String now = current.get();
            for (Map.Entry<String, Object> e : radios.entrySet()) {
                XposedHelpers.callMethod(e.getValue(), "setChecked", e.getKey().equals(now));
                XposedHelpers.callMethod(e.getValue(), "setEnabled", editable.get());
            }
        };
        return self[0];
    }

    /**
     * Restyles Settings' segmented button preference after it was bound, but only the ones made
     * by {@link #group}: the labels go inside the buttons, the buttons get smaller and the
     * description of the checked option is added under them.
     */
    private static void hookGroups(ClassLoader cl) throws Throwable {
        Class<?> segmented = cl.loadClass(SEGMENTED);
        Method onBind = XposedHelpers.findMethodExact(segmented, "onBindViewHolder", cl.loadClass(VIEW_HOLDER));
        // everything group() and style() call, so that a changed Settings falls back to radio buttons
        XposedHelpers.findMethodExact(segmented, "setButtonEnabled", int.class, boolean.class);
        XposedHelpers.findMethodExact(segmented, "getCheckedIndex");
        XposedHelpers.findMethodExact(cl.loadClass(PLAIN), "setWidgetLayoutResource", int.class);
        XposedHelpers.findMethodExact(cl.loadClass(PLAIN), "getKey");
        XposedHelpers.findMethodExact(cl.loadClass("com.google.android.material.button.MaterialButton"),
                "setIcon", Drawable.class);
        XposedHelpers.findMethodExact(cl.loadClass(ANDROIDX_ADAPTER), "getItem", int.class);
        Method onBindRow = XposedHelpers.findMethodExact(cl.loadClass(ADAPTER), "onBindViewHolder",
                cl.loadClass(VIEW_HOLDER), int.class);
        XposedBridge.hookMethod(onBindRow, new XC_MethodHook() {
            private boolean failed;

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object item = XposedHelpers.callMethod(p.thisObject, "getItem", p.args[1]);
                    if (item == null) return;
                    Object key = XposedHelpers.callMethod(item, "getKey");
                    if (!(key instanceof String) || !GROUPS.containsKey(key)) return;
                    card((View) XposedHelpers.getObjectField(p.args[0], "itemView"));
                } catch (Throwable t) {
                    if (!failed) {
                        failed = true;
                        MainHook.log("connected button group card failed: " + t);
                    }
                }
            }
        });
        XposedBridge.hookMethod(onBind, new XC_MethodHook() {
            private boolean failed;

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object key = XposedHelpers.callMethod(p.thisObject, "getKey");
                    WeakReference<GroupCard> ref = key instanceof String ? GROUPS.get(key) : null;
                    GroupCard card = ref == null ? null : ref.get();
                    if (card == null) return;
                    View root = (View) XposedHelpers.getObjectField(p.args[0], "itemView");
                    card.style(p.thisObject, root);
                } catch (Throwable t) {
                    if (!failed) {
                        failed = true;
                        MainHook.log("connected button group styling failed: " + t);
                    }
                }
            }
        });
        groupsHooked = true;
    }

    /** The card Settings draws behind a row that stands alone in its category. */
    private static void card(View root) {
        Context context = root.getContext();
        Resources res = context.getResources();
        int background = res.getIdentifier("settingslib_round_background", "drawable",
                context.getPackageName());
        if (background == 0) return;
        float dp = res.getDisplayMetrics().density;
        int vertical = Math.round(16 * dp);
        // the card is inset 16dp from the screen edge and its content 16dp from the card's edge; the
        // drawable's own side padding does not survive on this row, so set both here
        int side = Math.round(32 * dp);
        root.setBackgroundResource(background);
        root.setClipToOutline(true);
        root.setPaddingRelative(side, vertical, side, vertical);
    }

    /** The behaviour and look of one connected button group. */
    private static final class GroupCard {
        final Choice[] choices;
        final Supplier<String> current;
        final Supplier<Boolean> editable;
        final Consumer<String> save;

        GroupCard(Choice[] choices, Supplier<String> current, Supplier<Boolean> editable,
                  Consumer<String> save) {
            this.choices = choices;
            this.current = current;
            this.editable = editable;
            this.save = save;
        }

        int index(String value) {
            for (int i = 0; i < choices.length; i++) {
                if (choices[i].value.equals(value)) return i;
            }
            return 0;
        }

        /** OnButtonCheckedListener.onButtonChecked(group, checkedId, isChecked) */
        void onChecked(Object[] args) {
            if (!(Boolean) args[2]) return;
            ViewGroup group = (ViewGroup) args[0];
            int index = group.indexOfChild(group.findViewById((Integer) args[1]));
            if (index < 0 || index >= choices.length || !editable.get()) return;
            save.accept(choices[index].value);
        }

        void style(Object preference, View root) {
            Context context = root.getContext();
            Resources res = context.getResources();
            String pkg = context.getPackageName();
            float dp = res.getDisplayMetrics().density;

            View labels = byName(root, res, pkg, "button_group_text");
            if (labels != null) labels.setVisibility(View.GONE);
            for (int i = 0; i < choices.length; i++) {
                View view = byName(root, res, pkg, "button_" + (i + 1));
                // once per view: re-setting these on a tap re-lays out the button mid press animation
                if (!(view instanceof TextView)
                        || choices[i].label.contentEquals(((TextView) view).getText())) continue;
                TextView button = (TextView) view;
                button.setText(choices[i].label);
                button.setMaxLines(1);
                button.setEllipsize(TextUtils.TruncateAt.END);
                button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                button.setMinHeight(Math.round(40 * dp));
                button.setMinimumHeight(Math.round(40 * dp));
                button.setPaddingRelative(Math.round(8 * dp), 0, Math.round(8 * dp), 0);
                quietly(button, "setInsetTop", int.class, 0);
                quietly(button, "setInsetBottom", int.class, 0);
            }

            // what the checked option does, under the buttons
            View group = byName(root, res, pkg, "button_group");
            if (!(root instanceof LinearLayout) || group == null || group.getParent() != root) return;
            LinearLayout box = (LinearLayout) root;
            int checked = (Integer) XposedHelpers.callMethod(preference, "getCheckedIndex");
            if (checked < 0 || checked >= choices.length) checked = index(current.get());
            TextView old = box.findViewWithTag(TAG_DESCRIPTION);
            if (old != null) {   // same view, only what differs
                if (!choices[checked].description.contentEquals(old.getText())) {
                    old.setText(choices[checked].description);
                }
                old.setAlpha(editable.get() ? 1f : 0.6f);
                return;
            }
            TextView text = new TextView(context);
            text.setTag(TAG_DESCRIPTION);
            text.setText(choices[checked].description);
            TypedValue appearance = new TypedValue();
            if (context.getTheme().resolveAttribute(android.R.attr.textAppearanceListItemSecondary,
                    appearance, true) && appearance.resourceId != 0) {
                text.setTextAppearance(appearance.resourceId);
            }
            TypedArray colours = context.obtainStyledAttributes(new int[] {android.R.attr.textColorSecondary});
            ColorStateList colour = colours.getColorStateList(0);
            colours.recycle();
            if (colour != null) text.setTextColor(colour);
            text.setAlpha(editable.get() ? 1f : 0.6f);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.topMargin = Math.round(12 * dp);
            box.addView(text, box.indexOfChild(group) + 1, params);
        }

        private static View byName(View root, Resources res, String pkg, String name) {
            int id = res.getIdentifier(name, "id", pkg);
            return id != 0 ? root.findViewById(id) : null;
        }

        /** A public setter on the Material button; a missing one just leaves that part of the style. */
        private static void quietly(Object target, String name, Class<?> type, Object value) {
            try {
                target.getClass().getMethod(name, type).invoke(target, value);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- footer ----------------------------------------------------------------------------------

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
