"""Conformance check: every reflective lookup MainHook performs, against apktool smali.
usage: python tools/check_hooks.py <apktool-output-dir>"""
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

def report(ok, what, detail=''):
    global bad
    bad += not ok
    print(('OK   ' if ok else 'FAIL ') + what + (('  ' + detail) if detail else ''))

def methods(lines, name):
    out = []
    for l in lines:
        if l.startswith('.method '):
            sig = l.split()[-1]
            if sig.split('(')[0] == name:
                out.append(sig[len(name):])
    return out

def method(cls, name, desc=None):
    s = load(cls)
    if s is None:
        return report(False, cls, 'class missing')
    found = methods(s, name)
    ok = (desc in found) if desc else len(found) == 1
    report(ok, cls.split('.')[-1] + '.' + name, ' | '.join(found) or 'none')

def field(cls, name, type_=None, static=None):
    c = cls
    while c:
        s = load(c)
        if s is None:
            break
        for l in s:
            m = re.match(r'\.field (.*?)(\S+):(\S+)', l)
            if m and m.group(2) == name:
                ok = (type_ is None or m.group(3) == type_) and (static is None or ('static' in m.group(1)) == static)
                return report(ok, cls.split('.')[-1] + '.' + name, m.group(1) + m.group(3))
        sup = [l.split()[1] for l in s if l.startswith('.super ')]
        c = sup[0][1:-1].replace('/', '.') if sup and not sup[0].startswith('Ljava/') else None
    report(False, cls.split('.')[-1] + '.' + name, 'field missing')

def exists(cls):
    report(load(cls) is not None, 'class ' + cls)

S = 'com.android.systemui.'
R = S + 'media.remedia.'
UI = R + 'ui.compose.'
MK = UI + 'MediaKt'
C = 'androidx.compose.'
MOD = 'Landroidx/compose/ui/Modifier;'
method(S + 'monet.ColorScheme', '<init>', '(Landroid/app/WallpaperColors;ZI)V')
for f in ('primary', 'onPrimary', 'background'):
    field(R + 'shared.model.MediaColorScheme', f, 'J', False)
method(R + 'data.repository.MediaRepositoryImpl', 'getScheme')
method(C + 'ui.graphics.RadialGradient', '<init>', '(Ljava/util/List;Ljava/util/List;JF)V')
method(C + 'ui.graphics.Color', 'box-impl', '(J)Landroidx/compose/ui/graphics/Color;')
field(C + 'ui.graphics.Color', 'value', 'J', False)
method(MK, 'PlayPauseAction-Y0xEhic')
method(MK, 'Navigation')
method(MK, 'SecondaryAction-V-9fs2A')
method(C + 'ui.unit.DpKt', 'DpSize-YgX7TsA', '(FF)J')
method(C + 'ui.unit.DpKt', 'lerp-Md-fbLM', '(FFF)F')
method('com.android.compose.PlatformButtonsKt', 'PlatformButton')
exists(C + 'foundation.shape.RoundedCornerShape')
method(C + 'foundation.layout.PaddingValuesImpl', '<init>', '(FFFF)V')
method(C + 'foundation.layout.RowKt', 'rowMeasurePolicy')
method(C + 'foundation.layout.PaddingKt', 'padding-qDBjuR0', '(' + MOD + 'FFFF)' + MOD)
method(C + 'foundation.layout.PaddingKt', 'padding-qDBjuR0$default', '(' + MOD + 'FFFFILjava/lang/Object;)' + MOD)
field(C + 'ui.Modifier', 'Companion', static=True)
field(C + 'foundation.layout.Arrangement', 'Start', static=True)
exists(C + 'foundation.layout.Arrangement$SpacedAligned')
field('com.android.compose.animation.scene.Key', 'debugName')
method(C + 'ui.unit.Density', 'getDensity', '()F')
exists(R + 'data.repository.MediaRepositoryImpl$getScheme$1')
# v1.2 turbulence noise targets
# v1.6 noise = separate PLUS pass drawn on the native canvas right after the artwork draw lambda
method(C + 'ui.node.LayoutNodeDrawScope', 'getDrawContext', '()Landroidx/compose/ui/graphics/drawscope/CanvasDrawScope$drawContext$1;')
method(C + 'ui.node.LayoutNodeDrawScope', 'getSize-NH-jbRc', '()J')
method(C + 'ui.graphics.drawscope.CanvasDrawScope$drawContext$1', 'getCanvas', '()Landroidx/compose/ui/graphics/Canvas;')
field(C + 'ui.graphics.AndroidCanvas', 'internalCanvas', 'Landroid/graphics/Canvas;', False)
method(C + 'runtime.SnapshotStateKt', 'mutableStateOf$default', '(Ljava/lang/Object;Landroidx/compose/runtime/SnapshotMutationPolicy;ILjava/lang/Object;)Landroidx/compose/runtime/MutableState;')
exists(C + 'runtime.SnapshotMutationPolicy')
# R8 merged SnapshotMutableStateImpl into the Parcelable subclass
method(C + 'runtime.ParcelableSnapshotMutableState', 'getValue', '()Ljava/lang/Object;')
method(C + 'runtime.ParcelableSnapshotMutableState', 'setValue', '(Ljava/lang/Object;)V')
# v1.3 corner morph, text tints, icon size, title row
method(C + 'animation.core.AnimateAsStateKt', 'animateDpAsState-AjpBEmI')
method(C + 'animation.core.CubicBezierEasing', '<init>', '(FFFF)V')
method(C + 'animation.core.TweenSpec', '<init>', '(IILandroidx/compose/animation/core/Easing;)V')
method(MK, 'CardForegroundContent')
method(MK, 'Metadata-FHprtrg')
method(C + 'material3.TextKt', 'Text-Nvy7gAk')
method(C + 'material3.SliderDefaults', 'colors-q0g_0yA')
field(UI + 'MediaKt$rememberAnimatedColorScheme$1$1', '$animatedBackground$delegate')
# Balanced: same animated primary as the play fill; identify the title by its modifier.
field(UI + 'MediaKt$rememberAnimatedColorScheme$1$1', '$animatedPrimary$delegate')
field(C + 'ui.platform.TestTagElement', 'tag', 'Ljava/lang/String;', False)
method(C + 'animation.core.AnimateAsState', 'getValue', '()Ljava/lang/Object;')
method(C + 'foundation.layout.PaddingKt', 'padding-3ABfNKs', '(' + MOD + 'F)' + MOD)
for f in ('CenterVertically', 'Bottom'):
    field(C + 'ui.Alignment$Companion', f, static=True)
exists(S + 'qs.composefragment.QSFragmentComposeKt$MediaObject$1$1')
exists(S + 'shade.ui.composable.ShadeSceneKt$SingleShade$4$2$3$mediaModifier$1$1')
# v1.4 artwork size for the scrim radius
exists(S + 'common.shared.model.Icon')
field(S + 'common.shared.model.Icon$Loaded', 'drawable', 'Landroid/graphics/drawable/Drawable;', False)
# v1.6 per-card noise: Card(), card view model fields as read by CardRegistry
method(MK, 'Card', '(L' + R.replace('.', '/') + 'ui/viewmodel/MediaViewModel;IL' + UI.replace('.', '/') + 'MediaPresentationStyle;L' + UI.replace('.', '/') + 'MediaPresentationStyle;' + MOD + 'Lkotlin/jvm/functions/Function0;Lkotlin/jvm/functions/Function0;Landroidx/compose/foundation/shape/RoundedCornerShape;Lkotlinx/coroutines/CoroutineScope;Landroidx/compose/runtime/Composer;I)V')
method(R + 'ui.viewmodel.MediaViewModel', 'getCards', '()Ljava/util/List;')
CARD = R + 'ui.viewmodel.MediaViewModel$cards$2$1$1'
for f in ('key', '$session', 'playPauseAction'):
    field(CARD, f, static=False)
field(R + 'domain.interactor.MediaInteractorImpl$toMediaSessionModel$1', '$dataModel', static=False)
field(R + 'data.model.MediaDataModel', 'background', static=False)
field(R + 'ui.viewmodel.MediaPlayPauseActionViewModel', 'state', static=False)
exists(R + 'shared.model.MediaSessionState$Playing')
exists(R + 'shared.model.MediaSessionState$Paused')
# v1.6 full-width carousel
method(C + 'material3.carousel.CarouselKt', 'HorizontalCenteredHeroCarousel-p2lB3Bg', '(Landroidx/compose/material3/carousel/CarouselState;Landroidx/compose/ui/Modifier;FFLandroidx/compose/foundation/gestures/snapping/SnapFlingBehavior;ZFFLandroidx/compose/foundation/layout/PaddingValues;Lkotlin/jvm/functions/Function4;Landroidx/compose/runtime/Composer;I)V')
# v2.0
E = C + 'ui.draw.DrawWithContentElement'
for m in ('create', 'update'):
    method(E, m)
field(E, 'onDraw', static=False)
method(C + 'ui.draw.DrawModifierKt', 'drawWithContent', '(' + MOD + 'Lkotlin/jvm/functions/Function1;)' + MOD)
exists(C + 'foundation.CanvasKt')
for c in ('material3.SliderState', 'ui.graphics.AndroidPath', 'animation.core.Animatable', 'animation.core.AnimateAsState', 'material3.SliderColors'):
    exists(C + c)
method(C + 'material3.SliderState', 'getCoercedValueAsFraction', '()F')
field(C + 'material3.SliderColors', 'activeTrackColor', 'J')
method(C + 'animation.core.Animatable', 'getValue', '()Ljava/lang/Object;')
field(C + 'ui.unit.Dp', 'value', 'F')
for m, d in (('getDensity', '()F'), ('drawContent', '()V')):
    method(C + 'ui.node.LayoutNodeDrawScope', m, d)
field(C + 'material3.carousel.CarouselState', 'pagerState', static=False)
method(C + 'foundation.pager.PagerState', 'getCurrentPage', '()I')
method(C + 'foundation.pager.PagerState', 'getCurrentPageOffsetFraction', '()F')
method(C + 'material3.carousel.CarouselPagerState', 'getPageCount', '()I')
L = S + 'media.controls.domain.pipeline.MediaDataLoader'
method(L, 'loadBitmapFromUriAsUser')
for f in ('artworkWidth', 'artworkHeight'):
    field(L, f, 'I', False)
# v2.1 inactive carousel page height (SizeKt.height wrap, value match via Density.roundToPx)
method('com.android.compose.modifiers.SizeKt', 'height', '(' + MOD + 'Lkotlin/jvm/functions/Function1;)' + MOD)
method('kotlin.jvm.functions.Function1', 'invoke', '(Ljava/lang/Object;)Ljava/lang/Object;')
method(C + 'ui.unit.Density', 'roundToPx-0680j_4', '(F)I')
print('dirs:', len(dirs), 'failures:', bad)
sys.exit(1 if bad else 0)
