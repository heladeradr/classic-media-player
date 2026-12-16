"""Check the actual Dynamic AGSL (desktop Skia, no device or emulator).
Run with the same skia-python / numpy environment as check_ripple.py.
"""
import ast
import pathlib
import re
import struct

import numpy as np
import skia

root = pathlib.Path(__file__).resolve().parents[1] / 'app/src/com/heladeradragon/hdsclassicmediaplayer'


def agsl(name):
    text = (root / (name + '.java')).read_text(encoding='utf-8').split('static final String AGSL = ', 1)[1]
    literals = re.findall(r'\+ ("(?:[^"\\]|\\.)*")', text.split('";', 1)[0] + '"')
    return ''.join(map(ast.literal_eval, literals))


body = agsl("BalancedArt")
assert skia.RuntimeEffect.MakeForBlender(body)
# skia-python can compile a blender but doesn't expose its return type. Exercise its
# exact body as a shader subroutine with foreground/background child shader samples.
wrapper = body.replace("half4 main(", "half4 combine(") + """
uniform shader fg;
uniform shader bg;
half4 main(float2 p) { return combine(fg.eval(p), bg.eval(p)); }
"""
blend = skia.RuntimeEffect.MakeForShader(wrapper)
noise = skia.RuntimeEffect.MakeForShader(agsl("NoiseShader"))

def render(shader, w, h):
    info = skia.ImageInfo.Make(w, h, skia.kRGBA_8888_ColorType, skia.kPremul_AlphaType, skia.ColorSpace.MakeSRGB())
    surface = skia.Surface.MakeRaster(info)
    canvas = surface.getCanvas()
    canvas.clear(0)
    canvas.drawPaint(skia.Paint(Shader=shader))
    return surface.makeImageSnapshot().toarray(colorType=skia.kRGBA_8888_ColorType, alphaType=skia.kPremul_AlphaType)

def run(image, layer, amount=1.0, enabled=True):
    builder = skia.RuntimeEffectBuilder(blend)
    builder.setUniform("amount", amount)
    builder.setUniform("hasNoise", float(enabled))
    builder.setChild("fg", layer)
    builder.setChild("bg", skia.Image.fromarray(image, colorType=skia.kRGBA_8888_ColorType).makeShader())
    return render(builder.makeShader(), image.shape[1], image.shape[0])

import os, tempfile, subprocess
from pathlib import Path

def v(x):
    return [(int(x,16)>>s)&255 for s in (16,8,0)]
W,H=320,184
# Match Android's center crop and bilinear sampling with the existing Skia stack.
def resize_crop(img,w,h):
    scale=max(w/img.width(),h/img.height())
    sw,sh=w/scale,h/scale
    src=skia.Rect.MakeXYWH((img.width()-sw)/2,(img.height()-sh)/2,sw,sh)
    surface=skia.Surface(w,h)
    surface.getCanvas().drawImageRect(img,src,skia.Rect.MakeWH(w,h),skia.SamplingOptions(skia.FilterMode.kLinear))
    return surface.makeImageSnapshot().toarray(colorType=skia.kRGBA_8888_ColorType)[...,:3].copy()
def load_crop(path):
    return resize_crop(skia.Image.open(path),W,H)
edge=1-104/W
grid=np.indices((H,W))
ck=((grid[0]//4+grid[1]//4)%2)[...,None]
solid=lambda c: np.broadcast_to(c,(H,W,3)).astype(np.uint8).copy()
pat=lambda a,b: (np.array(a)*(1-ck)+np.array(b)*ck).astype(np.uint8)
q=solid((36,23,60)); q[:,240:]=[220,110,141]
cases=[
('dark busy','ff2244cc',pat((19,20,35),(52,59,65))),
('bright busy','ff719030',pat((177,183,137),(254,255,215))),
('flat white','ffffffff',solid((255,255,255))),
('white with dark cutout','ff808080',pat((13,13,13),(255,255,255))),
('near neutral','ff808080',pat((85,85,86),(123,124,122))),
('right-only bright','ff7c25c3',q),
('cyan','ff00ffff',pat((0,63,66),(0,223,240))),
('red','ffff0000',pat((90,0,0),(244,36,30))),
('portrait preview','ff2c824e',load_crop('app/assets/preview_art.webp')),
('landscape preview','ff2244cc',load_crop('app/assets/preview_art_2.jpg'))]
def rgba(rgb):
    return np.dstack((rgb,np.full((H,W),255,np.uint8)))
def shader(accent, z, x, yoff):
    b=skia.RuntimeEffectBuilder(noise)
    for k,val in {'in_gridNum':1.2,'in_noiseMove':(x,yoff,z),'in_size':(W,H),'in_aspectRatio':W/H,
        'in_opacity':1.,'in_coverage':1.,'in_pixelDensity':2.6,
        'in_color':tuple(np.array(accent)/255.)+(150/255.,)}.items():
        b.setUniform(k,val)
    return b.makeShader()
folder=Path(tempfile.mkdtemp(prefix='dynamic-art-', dir=Path('out').resolve())); samples=folder/'film-samples.bin'; cp=str(folder)+os.pathsep+str(Path('out/tmp/test').resolve()); subprocess.check_call(['javac','-cp','out/tmp/test','-d',str(folder),'tools/MeasureFilm.java']); off=skia.Shaders.Color(skia.ColorTRANSPARENT)
stats={}; sheet=[]
# Scale already-cropped image directly, as the Android analysis matrix does.
def stretch(rgb,w,h):
    img=skia.Image.fromarray(rgba(rgb),colorType=skia.kRGBA_8888_ColorType)
    surf=skia.Surface(w,h)
    surf.getCanvas().drawImageRect(img,skia.Rect.MakeWH(w,h),skia.SamplingOptions(skia.FilterMode.kLinear))
    return surf.makeImageSnapshot().toarray(colorType=skia.kRGBA_8888_ColorType)[...,:3].copy()
for label,seed,rgb in cases:
    dry=stretch(rgb,160,96)[37:62,8:int(np.ceil(160*edge)),:]; iw=dry.shape[1]; samples.write_bytes(dry.tobytes())
    film,artist,title,alpha=subprocess.check_output(['java','-cp',cp,'com.heladeradragon.hdsclassicmediaplayer.MeasureFilm',seed,str(iw),str(dry.shape[0]),str(samples)],text=True).strip().split()
    alpha=float(alpha); a=round(255*alpha)/255
    filtered=np.rint(rgb*(1-a)+np.array(v(film))*a).astype(np.uint8)
    muted=rgba(filtered); assert np.array_equal(muted,run(muted,off,enabled=False))
    frames=[run(muted,shader(v(artist),i*.39,(i*.179)%1.,(i*.261)%1.))[...,:3] for i in range(8)]
    vis=np.mean([np.mean(np.abs(f.astype(np.float32)-filtered)) for f in frames])
    print(f'{label:25s} uniform opacity={alpha:.3f} tint=#{film[-6:]} noise={vis:.2f}/255',flush=True)
    assert 0<=alpha<=1 and vis>1.2
    stats[label]=alpha
    if 'preview' in label or label in ('dark busy','bright busy','flat white','right-only bright'):
        sheet.append(np.concatenate([rgb,filtered,frames[3]],axis=1))
assert stats['dark busy']<stats['bright busy']
assert stats['right-only bright']<stats['flat white']
assert stats['flat white']>stats['dark busy']
assert stats['white with dark cutout']>stats['dark busy']

allrgb=np.concatenate(sheet,axis=0); skia.Image.fromarray(np.dstack((allrgb,np.full(allrgb.shape[:2],255,np.uint8))),colorType=skia.kRGBA_8888_ColorType).save(str(folder/'dynamic-qa.png'),skia.kPNG)
print('Adaptive tint QA passed: uniform, clear dark art, bright clutter lift, noise on/off.')
