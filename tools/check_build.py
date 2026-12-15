#!/usr/bin/env python3
"""Will the media module still attach on this Android build?

Usage:  python tools/check_build.py SystemUIGoogle.apk [SettingsGoogle.apk ...]

Searches the DEX string pools (every classes*.dex) of a SystemUI and/or Settings APK for the class
and method names each feature hooks, and reports per feature whether everything it needs is still
there. A feature whose names are missing is simply not installed by the module (it fails closed and
the stock look stays); the Settings > Media page shows the same list as "Module status".

This is a presence check, not a proof: it cannot see changed parameter lists. For the exact
signatures run tools/check_hooks.py against an apktool decode of the same APK.
Exit code 0 = every feature (and the Settings page) can attach.
"""
import sys, zipfile

def c(path):                       # class descriptor as stored in a dex string pool
    return "L" + path.replace(".", "/") + ";"

S = "com.android.systemui."
R = S + "media.remedia."
UI = R + "ui.compose."
A = "androidx.compose."

# features of the module (names as in the module status line) -> identifiers it needs
SYSUI = {
    "artwork": [c(A + "ui.draw.DrawWithContentElement"), c(S + "common.shared.model.Icon"),
                c(S + "common.shared.model.Icon$Loaded")],
    "colours": [c(S + "monet.ColorScheme"), c(R + "shared.model.MediaColorScheme"),
                c(R + "data.repository.MediaRepositoryImpl"), "getScheme"],
    "scrim": [c(A + "ui.graphics.RadialGradient"), c(A + "ui.graphics.Color"), "box-impl"],
    "noise": [c(R + "ui.viewmodel.MediaViewModel"), "getCards", c(UI + "MediaKt"), "Card",
              c(A + "runtime.SnapshotStateKt"), "mutableStateOf$default", c(A + "runtime.SnapshotMutationPolicy"),
              c(A + "ui.graphics.AndroidCanvas"), "internalCanvas",
              c(A + "ui.node.LayoutNodeDrawScope"), "getDrawContext", "getSize-NH-jbRc",
              c("com.android.internal.logging.UiEventLoggerImpl"), "logWithInstanceId",
              c("com.android.internal.logging.InstanceId"), "playPauseAction",
              c(R + "shared.model.MediaSessionState$Playing")],
    "textTint": [c(UI + "MediaKt"), "CardForegroundContent", "Metadata-FHprtrg", "SecondaryAction-V-9fs2A",
                 "Navigation", c(A + "material3.TextKt"), "Text-Nvy7gAk",
                 c(A + "material3.SliderDefaults"), "colors-q0g_0yA"],
    "cornerMorph": [c(A + "animation.core.AnimateAsStateKt"), "animateDpAsState-AjpBEmI",
                    c(A + "animation.core.CubicBezierEasing"), c(A + "animation.core.TweenSpec"),
                    "PlayPauseAction-Y0xEhic"],
    "playButton": [c(UI + "MediaKt"), "PlayPauseAction-Y0xEhic", c(A + "ui.unit.DpKt"), "DpSize-YgX7TsA",
                   c("com.android.compose.PlatformButtonsKt"), "PlatformButton",
                   c(A + "foundation.shape.RoundedCornerShape"), c(A + "foundation.layout.PaddingValuesImpl")],
    "spacing": [c(UI + "MediaKt"), "Navigation", c(A + "foundation.layout.RowKt"), "rowMeasurePolicy",
                c(A + "foundation.layout.Arrangement"), c(A + "foundation.layout.Arrangement$SpacedAligned")],
    "iconSize": [c(A + "foundation.layout.PaddingKt"), "padding-3ABfNKs", "SecondaryAction-V-9fs2A"],
    "metadataRow": [c(UI + "MediaKt"), "CardForegroundContent", c(A + "foundation.layout.PaddingKt"),
                    "padding-qDBjuR0", c(A + "ui.Alignment$Companion"), c(A + "foundation.layout.RowKt")],
    "artSharpness": [c(S + "media.controls.domain.pipeline.MediaDataLoader"), "loadBitmapFromUriAsUser",
                     "artworkWidth", "artworkHeight"],
    "carousel": [c(A + "material3.carousel.CarouselKt"), "HorizontalCenteredHeroCarousel-p2lB3Bg"],
    "inactiveCardHeight": [c("com.android.compose.modifiers.SizeKt"), c(A + "ui.unit.Density"), "roundToPx-0680j_4",
                           c(A + "ui.unit.DpKt"), "lerp-Md-fbLM"],
    "squiggleCap": [c(A + "foundation.CanvasKt"), c(A + "material3.SliderState"), c(A + "ui.graphics.AndroidPath"),
                    c(A + "animation.core.Animatable"), c(A + "animation.core.AnimateAsState"),
                    c(A + "material3.SliderColors")],
    "pageDots": [c(A + "ui.draw.DrawModifierKt"), "drawWithContent", c(A + "material3.carousel.CarouselState"),
                 c(A + "foundation.pager.PagerState"), "getCurrentPage", "getCurrentPageOffsetFraction"],
}
SETTINGS = [c("com.android.settings.sound.MediaControlsSettings"), c("com.android.settings.dashboard.DashboardFragment"),
            "onCreatePreferences", c("androidx.preference.PreferenceCategory"), c("androidx.preference.SwitchPreferenceCompat"),
            c("com.android.settingslib.widget.SegmentedButtonPreference"), c("com.android.settingslib.widget.FooterPreference"),
            c("com.android.settingslib.widget.SelectorWithWidgetPreference"), c("com.android.settings.core.SubSettingLauncher"),
            c("com.android.settingslib.widget.SettingsPreferenceGroupAdapter"),
            c("com.google.android.material.button.MaterialButton")]


def dex_blobs(apk):
    with zipfile.ZipFile(apk) as z:
        return [z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex")]


def has(blobs, s):
    b = s.encode()
    return any(b in blob for blob in blobs)


def check(apk):
    blobs = dex_blobs(apk)
    ok = True
    if has(blobs, c(UI + "MediaKt")):
        print(f"[{apk}] System UI with the Compose media player")
        active = 0
        for feature, names in SYSUI.items():
            missing = [n for n in names if not has(blobs, n)]
            if missing:
                ok = False
                print(f"  OFF  {feature}: missing {', '.join(missing)}")
            else:
                active += 1
                print(f"  ok   {feature}")
        print(f"  -> {active}/{len(SYSUI)} features can attach")
    elif has(blobs, "MediaControlsSettings") or has(blobs, c("com.android.settings.dashboard.DashboardFragment")):
        print(f"[{apk}] Settings")
        for n in SETTINGS:
            r = has(blobs, n)
            ok &= r
            print(("  ok   " if r else "  MISSING ") + n)
    else:
        print(f"[{apk}] neither System UI (MediaKt) nor Settings markers found")
        print("  -> on this build the media player is probably not drawn by the Compose 'remedia' code any more;")
        print("     the module will do nothing there (stock look).")
        ok = False
    return ok


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    results = [check(a) for a in sys.argv[1:]]
    print("RESULT:", "COMPATIBLE" if all(results) else "PARTIAL / NOT COMPATIBLE: see above")
    sys.exit(0 if all(results) else 1)