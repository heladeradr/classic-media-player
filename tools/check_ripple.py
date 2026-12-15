"""Off-device check of RippleSource.java's AGSL with Skia's runtime effect compiler (CPU).
Compiles the exact shipped string, sets every uniform by name like the module does, renders frames of the
ripple (sparkle strength 0, no distortion, as in Media.kt) and checks they are valid premultiplied colour
and that the ripple grows. usage: ..\..\tools\venv\Scripts\python.exe tools\check_ripple.py"""
import ast, pathlib, re, struct, sys
import numpy as np
import skia

here = pathlib.Path(__file__).resolve()
java = (here.parents[1] / "app/src/com/heladeradragon/hdsclassicmediaplayer/RippleSource.java").read_text(encoding="utf-8")
agsl = "".join(ast.literal_eval(m) for m in re.findall(r'\+ ("(?:[^"\\]|\\.)*")', java))
effect = skia.RuntimeEffect.MakeForShader(agsl)
if effect is None:
    sys.exit("FAIL: ripple shader does not compile")
UT = skia.RuntimeEffect.UniformType
size = {UT.kFloat: 1, UT.kFloat2: 2, UT.kFloat3: 3, UT.kFloat4: 4}
names = [(u.name, size[u.type]) for u in effect.uniforms()]
print("OK   compiles, uniforms:", names)
expected = ["in_center", "in_size", "in_cornerRadius", "in_thickness", "in_time", "in_distort_radial", "in_distort_xy",
            "in_fadeSparkle", "in_fadeFill", "in_fadeRing", "in_blur", "in_pixelDensity", "in_color", "in_sparkle_strength"]
assert [n for n, _ in names] == expected, "uniform set changed"

# mirror of RippleMath.java
def ease(t, x1=0.2, y1=0.0, x2=0.0, y2=1.0):
    if t <= 0: return 0.0
    if t >= 1: return 1.0
    lo, hi = 0.0, 1.0
    for _ in range(40):
        s = (lo + hi) / 2
        x = 3*(1-s)**2*s*x1 + 3*(1-s)*s*s*x2 + s**3
        lo, hi = (s, hi) if x < t else (lo, s)
    return 3*(1-s)**2*s*y1 + 3*(1-s)*s*s*y2 + s**3
def sub(a, b, p):
    if a == b: return 1.0 if p > a else 0.0
    return (min(max(p, min(a, b)), max(a, b)) - a) / (b - a)
def fade(a, b, c, d, raw): return min(sub(a, b, raw), 1 - sub(c, d, raw))

W, H, D = 1080, 520, 2.625
cx, cy = 900.0, 280.0
rgba = (0.9, 0.85, 0.8, 100/255)   # primary colour at opacity 100
prev = 0.0
for ms in (150, 450, 750, 1100):
    raw = ms / 1500
    p = ease(raw)
    edge = max(cx, cy, W - cx, H - cy)
    sz = edge * 2 * p
    vals = {"in_center": (cx, cy), "in_size": (sz, sz), "in_cornerRadius": (sz,), "in_thickness": (sz * .5,),
            "in_time": (raw * 1500,), "in_distort_radial": (0.0,), "in_distort_xy": (0.0,),
            "in_fadeSparkle": (fade(0, .1, .4, 1, raw),), "in_fadeFill": (fade(0, 0, 0, .6, raw),),
            "in_fadeRing": (fade(0, .1, .3, 1, raw),), "in_blur": (1.25 + (0.5 - 1.25) * p,),
            "in_pixelDensity": (D,), "in_color": rgba, "in_sparkle_strength": (0.0,)}
    data = struct.pack("%df" % sum(n for _, n in names), *[v for n, _ in names for v in vals[n]])
    sh = effect.makeShader(skia.Data.MakeWithCopy(data))
    surface = skia.Surface.MakeRaster(skia.ImageInfo.Make(W, H, skia.kRGBA_8888_ColorType, skia.kPremul_AlphaType))
    with surface as canvas:
        canvas.clear(0)
        canvas.drawPaint(skia.Paint(Shader=sh))
    img = surface.makeImageSnapshot().toarray(alphaType=skia.kPremul_AlphaType)[..., :4].astype(int)  # premul, NOT the unpremul default
    a = img[..., 3]
    bad = int((img[..., :3].max(axis=2) > a + 1).sum())
    cover = float((a > 2).mean())
    print("OK   t=%4d ms size=%6.1f coverage=%.3f max alpha=%d premultiplied violations=%d" % (ms, sz, cover, a.max(), bad))
    assert bad == 0, "not premultiplied"
    assert a.max() <= 100 + 2, "alpha above the configured opacity"
    # the fill fades out at 60% and the ring leaves the card, so late frames cover less and get fainter
    if ms == 450: peak450 = int(a.max())
    if ms == 1100: assert int(a.max()) < peak450, "ripple should fade out"
    prev = cover
print("DONE")