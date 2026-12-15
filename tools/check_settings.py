"""Conformance check for SettingsUi against apktool smali of SettingsGoogle.
usage: python tools/check_settings.py <apktool-output-dir>"""
import glob, os, re, sys

root = sys.argv[1]
dirs = [d for d in glob.glob(os.path.join(root, 'smali*')) if os.path.isdir(d)]
bad = 0

def load(name):
    for d in dirs:
        p = os.path.join(d, *name.split('.')) + '.smali'
        if os.path.isfile(p):
            return open(p, encoding='utf-8').read().splitlines()
    return None

def method(cls, name, desc):
    global bad
    s = load(cls)
    found = [l.split()[-1][len(name):] for l in (s or []) if l.startswith('.method ') and l.split()[-1].split('(')[0] == name]
    ok = desc in found
    bad += not ok
    print(('OK   ' if ok else 'FAIL ') + cls.split('.')[-1] + '.' + name + '  ' + (' | '.join(found) or ('class missing' if s is None else 'none')))

def exists(cls):
    global bad
    ok = load(cls) is not None
    bad += not ok
    print(('OK   ' if ok else 'FAIL ') + 'class ' + cls)

S = 'com.android.settingslib.widget.SegmentedButtonPreference'
method(S, '<init>', '(Landroid/content/Context;)V')
method(S, 'setUpButton', '(ILjava/lang/String;Landroid/graphics/drawable/Drawable;)V')
method(S, 'setButtonVisibility', '(IZ)V')
method(S, 'setCheckedIndex', '(I)V')
method(S, 'setOnButtonClickListener', '(Lcom/google/android/material/button/MaterialButtonToggleGroup$OnButtonCheckedListener;)V')
exists('com.google.android.material.button.MaterialButtonToggleGroup$OnButtonCheckedListener')
method('com.google.android.material.button.MaterialButtonToggleGroup$OnButtonCheckedListener', 'onButtonChecked', '(Lcom/google/android/material/button/MaterialButtonToggleGroup;IZ)V')
F = 'com.android.settingslib.widget.FooterPreference'
method(F, '<init>', '(Landroid/content/Context;)V')
method(F, 'setSummary', '(Ljava/lang/CharSequence;)V')
exists('androidx.preference.PreferenceCategory')
exists('androidx.preference.SwitchPreferenceCompat')
method('androidx.preference.PreferenceGroup', 'removeAll', '()V')
method('androidx.preference.PreferenceGroup', 'addPreference', '(Landroidx/preference/Preference;)Z')
method('androidx.preference.PreferenceGroup', 'findPreference', '(Ljava/lang/CharSequence;)Landroidx/preference/Preference;')
L = 'com.android.settings.core.SubSettingLauncher'
method(L, '<init>', '(Landroid/content/Context;)V')
method(L, 'setDestination', '(Ljava/lang/String;)Lcom/android/settings/core/SubSettingLauncher;')
method(L, 'setArguments', '(Landroid/os/Bundle;)Lcom/android/settings/core/SubSettingLauncher;')
method(L, 'setTitleText', '(Ljava/lang/CharSequence;)Lcom/android/settings/core/SubSettingLauncher;')
method(L, 'setSourceMetricsCategory', '(I)Lcom/android/settings/core/SubSettingLauncher;')
method(L, 'launch', '()V')
method('com.android.settings.sound.MediaControlsSettings', 'getMetricsCategory', '()I')
method('com.android.settings.dashboard.DashboardFragment', 'onCreatePreferences', '(Landroid/os/Bundle;Ljava/lang/String;)V')
method('com.android.settings.dashboard.DashboardFragment', 'onResume', '()V')
method('com.android.settings.core.SettingsBaseActivity', 'setTitle', '(Ljava/lang/CharSequence;)V')
R = 'com.android.settingslib.widget.SelectorWithWidgetPreference'
method(R, '<init>', '(Landroid/content/Context;)V')
method(R, 'setOnClickListener', '(Lcom/android/settingslib/widget/SelectorWithWidgetPreference$OnClickListener;)V')
method(R + '$OnClickListener', 'onRadioButtonClicked', '(Lcom/android/settingslib/widget/SelectorWithWidgetPreference;)V')
method(F, 'setLearnMoreText', '(Ljava/lang/CharSequence;)V')
method(F, 'setLearnMoreAction', '(Landroid/view/View$OnClickListener;)V')
# connected button groups (spacing, turbulence noise) and the card behind them
method(S, 'onBindViewHolder', '(Landroidx/preference/PreferenceViewHolder;)V')
method(S, 'setButtonEnabled', '(IZ)V')
method(S, 'getCheckedIndex', '()I')
method('androidx.preference.Preference', 'setWidgetLayoutResource', '(I)V')
method('androidx.preference.Preference', 'getKey', '()Ljava/lang/String;')
method('androidx.preference.Preference', 'setSelectable', '(Z)V')
method('androidx.preference.PreferenceGroupAdapter', 'getItem', '(I)Landroidx/preference/Preference;')
method('com.android.settingslib.widget.SettingsPreferenceGroupAdapter', 'onBindViewHolder', '(Landroidx/preference/PreferenceViewHolder;I)V')
B = 'com.google.android.material.button.MaterialButton'
method(B, 'setIcon', '(Landroid/graphics/drawable/Drawable;)V')
method(B, 'setInsetTop', '(I)V')
method(B, 'setInsetBottom', '(I)V')
# the preview pinned above the list
P = 'com.android.settings.SettingsPreferenceFragment'
method(P, 'onCreateView', '(Landroid/view/LayoutInflater;Landroid/view/ViewGroup;Landroid/os/Bundle;)Landroid/view/View;')
method(P, 'setPinnedHeaderView', '(Landroid/view/View;)V')
print('dirs:', len(dirs), 'failures:', bad)
sys.exit(1 if bad else 0)