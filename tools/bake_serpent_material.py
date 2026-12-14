"""Map the original Hooksword ILM to a local red-orange heat overlay.
Original geometry, color texture, and UVs are never written by this tool.
"""
from pathlib import Path
import hashlib,json
import numpy as np
from PIL import Image,ImageDraw
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'_work/serpent-red-2.47-worker2'
ASSETS=ROOT/'src/main/resources/assets/apexduet'
SOURCE=ROOT/'_work/serpent-native-source-review/export/mdl/heirloom_hooksword_v24_maniaworld_w/heirloom_hooksword_v24_maniaworld_w'
ILM=SOURCE/'heirloom_hooksword_v24_maniaworld_main_ilm.png'
COLOR=ASSETS/'textures/item/serpent_sting.png'
OUTPUT=ASSETS/'textures/item/serpent_sting_emissive.png'
def sha(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def smooth(a,b,x):
    t=np.clip((x-a)/(b-a),0,1);return t*t*(3-2*t)
def mix(a,b,t):return np.asarray(a)*(1-t[...,None])+np.asarray(b)*t[...,None]
def main():
    WORK.mkdir(parents=True,exist_ok=True)
    color_hash=sha(COLOR)
    source=np.asarray(Image.open(ILM).convert('RGBA'));color=np.asarray(Image.open(COLOR).convert('RGBA'))
    assert source.shape==color.shape==(2048,2048,4)
    # RGB is the grey illumination signal. Keep its UV footprint, but lift the
    # low-mid source values so the original red blade lines remain readable.
    mask=source[:,:,1].astype(np.float32)/255*(color[:,:,3].astype(np.float32)/255)
    signal=np.maximum((mask-.01)/.99,0.)
    emission=signal**.62
    red=smooth(.006,.52,mask)
    rgb=mix((.68,.009,.002),(1.,.12,.008),red)
    orange=smooth(.77,.99,mask)
    rgb=mix(rgb,(1.,.34,.028),orange*.48)
    # Keep white-hot pixels to the tiny peak of the supplied illumination map.
    core=smooth(.988,1.,mask)**5
    rgb=mix(rgb,(1.,.88,.58),core*.76)
    assert np.isfinite(rgb).all() and np.isfinite(mask).all() and np.isfinite(emission).all()
    rgba=np.concatenate((np.rint(np.clip(rgb,0,1)*255).astype(np.uint8),np.rint(emission[:,:,None]*255).astype(np.uint8)),axis=2)
    rgba[rgba[:,:,3]==0,:3]=0
    Image.fromarray(rgba).save(OUTPUT)
    saved=np.asarray(Image.open(OUTPUT).convert('RGBA'))
    expected=np.rint(emission*255).astype(np.uint8)
    assert np.array_equal(saved[:,:,3],expected)
    assert np.all(saved[saved[:,:,3]==0,:3]==0) and sha(COLOR)==color_hash
    assert np.array_equal(saved,rgba)
    active=saved[:,:,3]>0;white=active&(saved[:,:,1]>200)&(saved[:,:,2]>130)
    java=(ROOT/'src/client/java/dev/apexduet/client/SerpentStingMaterial.java').read_text(encoding='utf-8-sig')
    shader=(ASSETS/'shaders/core/serpent_sting.fsh').read_text(encoding='utf-8-sig')
    vertex=(ASSETS/'shaders/core/dorsal_surface.vsh').read_text(encoding='utf-8-sig')
    assert 'public static RenderType base()' in java and 'public static RenderType glow()' in java
    assert 'CompareOp.GREATER_THAN_OR_EQUAL, !emissive' in java and 'BlendFunction.LIGHTNING' in java
    assert '.withCull(false)' in java and 'SERPENT_GLOW' in java and 'SERPENT_BASE' in java
    assert 'texture(Sampler0, fract(surfaceUv))' in shader and '#ifdef SERPENT_GLOW' in shader
    assert 'Color.rgb * 2.0 - 1.0' in vertex and 'surfaceState = vec2(Color.a, ColorModulator.a)' in vertex
    assert 'ColorModulator.rgb' not in vertex
    # One mask comparison image is for offline material acceptance, not a game render.
    sheet=Image.new('RGB',(1024,512),'#10151d');d=ImageDraw.Draw(sheet)
    a=Image.fromarray(source[:,:,1]).convert('RGB').resize((512,512))
    glow=Image.fromarray(saved);background=Image.new('RGBA',glow.size,'#10151d');background.alpha_composite(glow)
    sheet.paste(a,(0,0));sheet.paste(background.convert('RGB').resize((512,512)),(512,0))
    d.text((8,8),'ORIGINAL ILM.G',fill='white');d.text((520,8),'ILM DERIVED HEAT / ALPHA',fill='white');sheet.save(WORK/'ilm-heat-mask-check.png')
    report={'source_ilm':str(ILM.relative_to(ROOT)),'source_sha256':sha(ILM),'output_sha256':sha(OUTPUT),'size':[2048,2048],
        'alpha_mapping':'max((ILM_G*base_coverage-.01)/.99,0)^.62; spatial mask retained, low-mid values lifted',
        'alpha_exact_baked_curve':True,'unmasked_rgb_zero':True,'base_color_unchanged':True,'base_color_sha256':color_hash,
        'active_pixels':int(active.sum()),'warm_white_pixels':int(white.sum()),'warm_white_fraction_of_active':float(white.sum()/active.sum()),
        'uv_repeat':'texture(Sampler0,fract(surfaceUv)) shared by both shader branches','passes':2,'depth':'reverse Z GREATER_THAN_OR_EQUAL; base write, additive glow read only','normal_encoding':'shared dorsal_surface.vsh; Color.rgb is normal, Color.a energy, ColorModulator.a coverage',
        'limitations':['ILM-derived material migration, not copied Apex PBR.','No normal/specular texture sampled.','Shader/API checked statically; no game GPU or runtime validation.']}
    (WORK/'material-validation.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf8')
    print(json.dumps(report,indent=2))
if __name__=='__main__':main()
