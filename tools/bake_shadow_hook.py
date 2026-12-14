"""Rebuild the supplied Shadow Hook Lv2 inspection turn. Requires Pillow and NumPy.

Use --pack to compile an edited Blockbench master without regenerating its meshes.
All authoring coordinates are thousandths of a render unit around the ring centre.
The 30 Hz frames 371, 414, 440 and 951–958 expose the silhouette and metal insets.
"""
import base64
import io
import json
import math
import struct
import sys
import uuid
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

BASE = Path(__file__).resolve().parents[1]
BB = BASE / 'models/blockbench/shadow_hook.bbmodel'
ASSETS = BASE / 'src/main/resources/assets/apexduet'
W, H = 1024, 512
METAL, GLASS, FLAME, HOT = 255, 190, 130, 95
TILES = {
    'silver': ('262539', '717487', 'deecf1'),
    'iron': ('181624', '373645', '767684'),
    'black': ('07060d', '131120', '292536'),
    'inner': ('1e1c2a', '444453', '949aaa'),
    'violet': ('120e20', '292044', '5c418e'),
    'leather': ('08060d', '140f1d', '211e28'),
    'ink': ('060510', '0c0919', '15132e'),
    'crest': ('14102d', '332858', '806baf'),
    'facet': ('0b0920', '1b1046', '41237d'),
    'eye': ('100942', '2919ae', '7364ff'),
    'spark': ('3322c3', '7858f5', 'e4ccff'),
}

# Thin edge, raised central ridge and the broken outer silhouette. The notches
# are carved into the strip so their tips remain visible on both sides.
EDGE = [(166,17,3),(174,15,2.5),(179,19,2),(181,26,1.8),(181,34,1.3),
        (187,30,1.25),(193,29,1.2),(198,29,1.1),(206,31,1),(213,34,.9),
        (221,39,.8),(229,45,.7),(236,52,.6),(244,61,.5),(250,69,.42),
        (256,79,.33),(262,90,.26),(267,101,.23),(272,114,.2),(276,126,.16),
        (279,137,.12),(282,149,.09)]
BACK = [(166,-23,6),(178,-20,5),(187,-14,4),(194,-11,3),(200,-10,2),
        (208,-15,1.1),(212,-11,1.4),(218,-5,1.5),(227,1,1.4),(233,2,1.2),
        (235,0,1.1),(232,-8,.75),(246,5,1.3),(255,20,1.4),(262,34,1.2),
        (271,46,.9),(275,47,.8),(273,34,.65),(283,57,.95),(291,88,.75),
        (290,118,.48),(282.38,148.8,.09)]
PARTS, GROUPS = {}, {}


def uid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'apexduet:shadow_hook/' + name))


def mesh(group, name):
    global obj, index
    index = {}
    obj = PARTS[name] = dict(type='mesh', name=name, uuid=uid(name), origin=[0,0,0],
                             rotation=[0,0,0], color=len(PARTS)%8, export=True, vertices={}, faces={})
    GROUPS.setdefault(group, []).append(obj['uuid'])


def project(m, x, y):
    if m == 'blade':
        return 120 + 2.6*x, 395 - 2.45*y
    if m == 'wrap':
        return 12 + 2.7*x, 330 - 2.75*y
    raise ValueError(m)


def unit(p):
    length = np.linalg.norm(p)
    assert length > 1e-12, p
    return p/length


def face(points, material, coords=None):
    p = np.array(points, float)
    if coords is not None:
        uv = coords
    elif material == 'razor':
        uv = [(923 + .8*z, 380-2.4*y+.035*(x-240)) for x,y,z in p]
    elif material in TILES:
        i = list(TILES).index(material)
        a = unit(p[1]-p[0])
        b = unit(np.cross(np.cross(a,p[2]-p[0]), a))
        uv = np.column_stack((p@a, p@b))
        uv = (uv-uv.min(0))/np.ptp(uv,0)*[116,48] + [6+i%4*132,6+i//4*64]
    else:
        uv = [project(material,x,y) for x,y,z in p]
    ids, uvs = [], {}
    for pos, tex in zip(p,uv):
        key = tuple(round(float(a)*.016,7) for a in pos)
        if key not in index:
            index[key] = f'{len(index):05x}'
            obj['vertices'][index[key]] = key
        ids.append(index[key])
        uvs[ids[-1]] = [round(float(c),4) for c in tex]
    assert len(uvs) == len(ids)
    obj['faces'][f'{len(obj["faces"]):05x}'] = dict(vertices=ids,uv=uvs,texture=0)


def pair(points, material):
    coords = None
    if len(points)==4 and material in TILES:
        i = list(TILES).index(material)
        coords = np.array([[5,38],[5,13],[121,13],[121,38]]) + [i%4*132,i//4*64]
    face(points,material,coords)
    face([(x,y,-z) for x,y,z in reversed(points)],material,None if coords is None else coords[::-1])


def strip(high, low, material):
    assert len(high) == len(low)
    for i in range(1,len(high)):
        pair([high[i-1],low[i-1],low[i],high[i]],material)


def wall(line, material):
    for (x,y,z),(u,v,w) in zip(line,line[1:]):
        coords = None
        if material in TILES:
            i = list(TILES).index(material)
            coords = np.array([[5,36],[5,14],[121,14],[121,36]]) + [i%4*132,i//4*64]
        face([(x,y,z),(x,y,-z),(u,v,-w),(u,v,w)],material,coords)


def ring():
    mesh('月环','01 · 镂空指环与冷银内圈')
    rows = []
    for i in range(29):
        theta = i*math.pi/14
        c,s = math.cos(theta),math.sin(theta)
        r = 30.5 + 1.6*math.sin(3*theta-.7)
        rows.append([(c*a,s*a,z) for a,z in [(22,6.4),(23.6,9.4),(r-1.4,10.7),(r,7.1)]])
    hole, rim, top, outer = map(list,zip(*rows))
    wall(hole[::-1],'inner')
    strip(hole,rim,'silver')
    strip(rim,top,'iron')
    strip(top,outer,'silver')
    wall(outer,'iron')

    mesh('月环','02 · 环尾弯角')
    # Swept thorns with an asymmetric silver shoulder, as seen under the finger.
    for sign in (-1,1):
        rows = [(-15,23,10),(-24,16,11),(-29,9,11),(-34,4,10),(-40,0,6),(-46.8,-1.6,.55)]
        cusp = [(-18,25,5),(-26,20,6),(-30,13,5),(-34,8,3),(-39,3,1),(-47,-1,.3)]
        lower = [(-14,20,7),(-21,13,8),(-25,5,8),(-29,-7,7),(-38,-5,4),(-46.6,-1.9,.3)]
        def turn(line):
            return [(x*sign,y*sign,z) for x,y,z in line]
        strip(turn(rows),turn(cusp),'silver')
        strip(turn(lower),turn(rows),'iron')
        wall(turn(cusp),'iron')
        wall(turn(lower[::-1]),'black')
        wall(turn([cusp[-1],rows[-1],lower[-1]]),'inner')
        wall(turn([lower[0],rows[0],cusp[0]]),'iron')


def handle():
    mesh('弧柄','03 · 弧形缠带')
    # Stations along the curve, with broad side panels and chamfered shoulders.
    stations = [(22,15,-16,8),(33,12,-25,11),(47,5,-32,14),(59,3,-39,16),
                (70,2,-44,18),(83,-2,-48,18.5),(98,-3,-51,18.5),(114,-1,-51,18),
                (130,3,-48,17),(143,8,-43,16),(154,14,-37,15),(164,20,-31,14),(171,16,-22,10)]
    rows = []
    for x,h,l,w in stations:
        b = w*.37
        rows.append([(x,h,w*.50),(x,h-b,w*.91),(x,h-(h-l)*.52,w),
                     (x,l+b,w*.86),(x,l,w*.46)])
    top,upper,centre,lower,back = map(list,zip(*rows))
    for first,second in zip((top,upper,centre),(upper,centre,lower)):
        strip(first,second,'wrap')
    # The lower lip of the wrap is inside the shell except at the two forks.
    strip(lower[:5],back[:5],'wrap')
    strip(lower[-3:],back[-3:],'wrap')
    wall(top[::-1],'leather')

    mesh('弧柄','04 · 分叉外脊与镶边')
    # The silver borders surround the grip panel, with a low violet lip along the spine.
    rim = [(22,18,8),(35,7,14),(42,18,14),(49,8,15),(57,4,17),(68,5,18),
           (72,-13,19),(80,-27,20),(93,-35,20),(108,-38,20),(125,-35,19),
           (140,-27,18),(151,-15,17.6),(158,0,17),(162,26,15),(171,17,13),(183,13,11)]
    rib = [(23,9,12),(35,-2,15),(42,9,17),(50,1,18),(57,-4,19),(63,-2,20),
           (69,-17,20.7),(78,-30,21),(92,-39,21),(108,-42,21),(126,-39,20),
           (143,-31,19),(155,-19,18),(162,-1,18),(166,13,17),(171,11,15),(183,7,12)]
    contour = [(24,-16,6),(32,-25,8),(41,-28,9),(49,-32,11),(57,-37,13),(62,-42,13),
               (69,-48,14),(76,-51,14),(90,-53,15),(109,-54,15),(127,-53,14),
               (150,-47,13),(167,-37,13),(171,-29,12),(174,-17,11),(178,-8,10),(187,0,9)]
    root = [(x,y,z*.33) for x,y,z in rim]
    strip(root,rim,'iron')
    strip(rim,rib,'silver')
    strip(rib,contour,'iron')
    wall(root[::-1],'black')
    wall(contour,'violet')
    wall([contour[-1],rib[-1],rim[-1]],'iron')
    wall([rim[0],rib[0],contour[0]],'black')


def hook():
    mesh('影钩','05 · 黑曜钩背与双缺口')
    ridge = [(166,-3,10),(176,-2,10),(185,-1,10),(190,0,10),(197,3,10),
             (202,6,10),(207,9,9.8),(212,12,9.6),(218,16,9.4),(225,21,9.1),
             (231,26,8.7),(239,33,8.3),(245,39,7.9),(252,48,7.4),(259,58,6.9),
             (264,67,6.2),(270,77,5.5),(275,88,4.8),(279,100,4),(282,115,3),
             (283,133,1.6),(282.18,148.87,.11)]
    # The tip of each backwards-pointing barb is outside the span of the next
    # ridge segment. End the quad strip there, leaving one triangular tooth.
    for start,end in [(0,10),(11,16),(17,21)]:
        if start:
            pair([ridge[start-1],BACK[start-1],ridge[start]],'blade')
            pair([ridge[start],BACK[start-1],BACK[start+1]],'blade')
            pair([BACK[start-1],BACK[start],BACK[start+1]],'blade')
            start+=1
            pair([ridge[start-1],BACK[start],ridge[start]],'blade')
        strip(ridge[start:end+1],BACK[start:end+1],'blade')
    wall(BACK,'ink')
    mesh('影钩','06 · 暗紫晶面与亮刃')
    shoulder = [tuple(np.array(a)*.73+np.array(b)*.27) for a,b in zip(EDGE,ridge)]
    shoulder = [(x,y,max(z,w*.75)) for (x,y,z),(_,_,w) in zip(shoulder,ridge)]
    strip(shoulder,ridge,'blade')
    strip(EDGE,shoulder,'blade')
    wall(EDGE[::-1],'razor')
    wall([BACK[-1],ridge[-1],shoulder[-1],EDGE[-1]],'spark')
    wall([EDGE[0],shoulder[0],ridge[0],BACK[0]],'iron')

    mesh('影钩','07 · 银色翼托与星形镶口')
    centre = (171,-5,19.2)
    rim = [(152,-16,16),(163,-15,15),(166,-33,14),(174,-20,13),(183,-14,12),
           (198,-9,10),(185,-6,12),(178,1,14),(172,10,15),(161,24,15),
           (162,5,17),(159,-7,17)]
    for i in range(len(rim)):
        pair([centre,rim[i-1],rim[i]],['silver','iron','inner','black','violet','crest',
                                          'violet','iron','black','silver','iron','inner'][i])
    for (x,y,z),(u,v,w) in zip(rim[2:10],rim[3:11]):
        pair([(x,y,z),(x,y,8),(u,v,8),(u,v,w)],'black')
    mesh('影钩','08 · 斜切幽光晶核')
    gem = [(181,2,13),(190,4,11.4),(196,15,10.6),(197,7,10.6),
           (210,5.5,10.2),(198,2,10.6),(193,-5,10.8),(191,1,11.3)]
    for i in range(len(gem)):
        pair([(194,4,12.8),gem[i],gem[i-1]],['facet','eye','spark','eye','facet','eye','spark','eye'][i])
    for (x,y,z),(u,v,w) in zip(gem,gem[1:]+gem[:1]):
        pair([(x,y,z),(u,v,w),(u,v,7),(x,y,7)],'facet')


def ramp(t, stops, alpha):
    colors = [tuple(bytes.fromhex(color)) for _,color in stops]
    return np.stack([*(np.interp(t, [pos for pos,_ in stops], c) for c in zip(*colors)),
                     np.full_like(t,alpha)],axis=-1)


def atlas():
    pixels = np.zeros((H,W,4),np.uint8)
    for i,(name,(dark,mid,bright)) in enumerate(TILES.items()):
        x,y = i%4*132,i//4*64
        a = {'eye':FLAME, 'spark':HOT, 'facet':GLASS}.get(name,METAL)
        pixels[y:y+60,x:x+128] = ramp(np.arange(60)[:,None],[(0,dark),(36,mid),(59,bright)],a)

    v,u = np.indices((H-192,520),dtype=float)
    x,y = (u-12)/2.7,(330-v-192)/2.75
    # Narrow raised seams track the changing angle of the curved leather wrap.
    d = y+24-.0021*(x-100)**2
    f = (x-(x-98)*d*.004+.16*d)%22
    grip = ramp(d,[(-31,'080711'),(-21,'14111e'),(-7,'100d16'),(8,'1b1620'),(23,'090815')],METAL)
    grip[:,:,:3] += np.interp(f,[0,.9,2.2,6,19,21.9],[-10,-8,11,2,0,-5])[:,:,None]
    grip[:,:,:3] += np.cos(3.6*(x-y))[:,:,None]*1.1
    pixels[192:,:520] = np.clip(grip,0,255)

    v,u = np.indices((H,W-520),dtype=float)
    x,y = (u+520-120)/2.6,(395-v)/2.45
    dist = np.full_like(x,1e3)
    for (sx,sy,_),(ex,ey,_) in zip(EDGE[4:],EDGE[5:]):
        a,b = ex-sx,ey-sy
        t = np.clip(((x-sx)*a+(y-sy)*b)/(a*a+b*b),0,1)
        dist = np.minimum(dist, np.hypot(x-sx-a*t,y-sy-b*t))
    blade = ramp(dist,[(0,'977bff'),(1,'5843ff'),(3.5,'391dcb'),(7,'21107d'),
                       (12,'110843'),(20,'0c0928'),(32,'100933'),(41,'0b0817'),(49,'131222')],GLASS)
    blue = np.exp(-((x-212)**2/800+(y-11)**2/330))
    blade[:,:,:3] += blue[:,:,None]*[11,7,105]
    blade[:,:,:3] += np.exp(-dist[:,:,None]/7)*np.clip((y-85)/50,0,1)[:,:,None]*[105,45,42]
    blade[dist>39,3] = METAL
    blade[dist<3.5,3] = FLAME
    blade[(dist<2.2)&(y>113),3] = HOT
    pixels[:,520:] = np.clip(blade,0,255)
    level = (380-np.arange(H))/2.4
    edge = ramp(level,[(0,'2b1750'),(31,'5435ca'),(90,'7054ff'),(128,'ac7aff'),(150,'efd5ff')],FLAME)
    edge[level>113,3] = HOT
    pixels[:,912:936] = edge[:,None]
    image = Image.fromarray(pixels)
    draw = ImageDraw.Draw(image)

    def carving(points, strokes):
        xy = [tuple(round(c) for c in project('blade',x,y)) for x,y in points]
        for width,h,alpha in strokes:
            draw.line(xy,fill=(*bytes.fromhex(h),alpha),width=width,joint='curve')
    groove = [(8,'28165a',GLASS),(5,'070719',METAL),(2,'141039',GLASS)]
    carving([(186,19),(191,17),(203,17),(218,24),(229,32),(235,40)],groove)
    carving([(187,-7),(198,-5),(207,-1),(216,6),(222,8),(215,8),(209,11),(219,11),
             (233,19),(246,33),(253,45),(247,39),(241,38),(245,46),(257,60),(266,77)],groove)
    carving([(191,5),(195,8),(203,11),(199,8),(205,6),(221,14),(232,22),(240,31),
             (242,36),(236,34),(241,41),(251,52)],[(5,'17114e',GLASS),(2,'38269a',GLASS)])
    carving([(203,0),(210,-1),(217,3),(220,3)],[(3,'5b44be',GLASS),(1,'9784ee',FLAME)])
    carving([(219,14),(227,18),(241,31),(249,43),(251,48)],[(2,'4530a1',GLASS)])
    carving([(264,66),(272,86),(279,109),(282,132)],[(3,'32259d',GLASS),(1,'7f66ea',FLAME)])
    return image


def export():
    stream = io.BytesIO()
    atlas().save(stream,format='PNG')
    source = 'data:image/png;base64,' + base64.b64encode(stream.getvalue()).decode()
    model = dict(meta=dict(format_version='4.10',model_format='free',box_uv=False),
                 name='掠影//2.0 · 影钩 Lv2',resolution=dict(width=W,height=H),elements=list(PARTS.values()),
                 outliner=[dict(name=k,uuid=uid(k),origin=[0,0,0],rotation=[0,0,0],children=v)
                           for k,v in GROUPS.items()],
                 textures=[dict(id='0',uuid=uid('shadow_hook.png'),name='shadow_hook.png',width=W,height=H,
                                uv_width=W,uv_height=H,saved=True,mode='bitmap',source=source)])
    BB.write_text(json.dumps(model,ensure_ascii=False,separators=(',',':')),encoding='utf8')


def pack():
    model = json.loads(BB.read_text(encoding='utf8'))
    png = base64.b64decode(model['textures'][0]['source'].split(',')[1])
    image = Image.open(io.BytesIO(png))
    assert image.size == (W,H) and image.mode == 'RGBA'
    buf,seen,bounds = io.BytesIO(),set(),[]
    for el in model['elements']:
        assert el['type']=='mesh' and not any(el['rotation']) and not any(el['origin'])
        for f in el['faces'].values():
            ids = f['vertices']
            assert 3<=len(ids)<=4 and f['texture']==0
            p = np.array([el['vertices'][k] for k in ids])/16
            key = tuple(sorted(map(tuple,p)))
            assert key not in seen,(el['name'],p)
            seen.add(key)
            bounds.extend(p)
            n = unit(np.cross(p[1]-p[0],p[2]-p[0]))
            uv = np.array([f['uv'][k] for k in ids])/[W,H]
            assert np.isfinite(uv).all() and uv.min()>=0 and uv.max()<1,(el['name'],uv)
            assert abs(np.linalg.det(uv[1:3]-uv[0]))>1e-14,(el['name'],p,uv)
            for j in (0,1,2,len(ids)-1):
                a = image.getpixel(tuple((uv[j]*[W,H]).astype(int)))[3]
                assert a in (METAL,GLASS,FLAME,HOT),(el['name'],uv[j])
                buf.write(struct.pack('>8fB',*p[j],*uv[j],*n,int(a!=METAL)))
    assert len(seen)<950
    (ASSETS/'textures/item/shadow_hook.png').write_bytes(png)
    (ASSETS/'geometry/shadow_hook.bin').write_bytes(struct.pack('>4sI',b'DUET',len(seen)*4)+buf.getvalue())
    print('parts',len(model['elements']),'faces',len(seen),'vertices',len(seen)*4,
          'bounds',np.min(bounds,0),np.max(bounds,0))


if __name__=='__main__':
    if '--pack' not in sys.argv:
        ring()
        handle()
        hook()
        export()
    pack()
