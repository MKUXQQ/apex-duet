"""EX.0 final form, rebuilt from the supplied inspection/equip footage.

Run with Python, Pillow and numpy. --pack only repacks the edited Blockbench
meshes and their embedded atlas. The two rigid objects share the guard pivot.
Coordinates below are 1/1000 of a render unit, +X along the light ribbon.
"""
import base64
import io
import json
import struct
import sys
import uuid
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

BASE = Path(__file__).resolve().parents[1]
BB = BASE / 'models/blockbench/raikiri.bbmodel'
ROOT = BASE / 'src/main/resources/assets/apexduet'
W, H = 2048, 1024
SWORD = '镭切 · 光刃与手柄'
SHEATH = '镭切 · 独立刀鞘'
parts, groups = {}, {}

# In the renderer the alpha channel is a material ID, not opacity.
METAL, GLASS, NEON, WHITE = 255, 200, 150, 100
TILES = {
    'black': (METAL, '09071a', '19132f', '302343'),
    'edge': (METAL, '251743', '483062', '9367b6'),
    'graphite': (METAL, '0f0b25', '282037', '413750'),
    'violet': (METAL, '241047', '431e7c', 'a754d7'),
    'silver': (METAL, '281b47', '685383', 'aa8bcc'),
    'ink': (METAL, '060615', '0e0c1f', '1a152d'),
    'line': (NEON, '9321f2', 'e544fc', 'ffe4ff'),
    'white': (WHITE, 'ff9aff', 'fff0ff', 'ffffff'),
    'lit': (NEON, '620aff', 'ba21ed', 'ff68ff'),
    'plasma': (GLASS, '6812cf', '9e1be4', 'f97afe'),
    'led': (NEON, 'b745df', 'eb7dff', 'fff0ff'),
    'blue': (NEON, '4247c2', '827df1', 'e1e0ff'),
}


def center(x):
    return 80 * (x / 940) ** 2


def project(m, x, y):
    if m == 'beam':
        return 24 + 2.1*x, 96 - 3.15*(y - center(x))
    if m == 'handle':
        return 1180 + 3.75*x, 534 - 3.75*y
    if m == 'wing':
        return 1850 + 4.5*x, 534 - 4.4*y
    if m == 'tail':
        return 1760 + 4.5*(x+278), 690 - 4.4*y
    if m == 'scabbard':
        return 28 + (x-75)*2.22, 916 - 2.36*(y - center(x))
    raise ValueError(m)


def gradient(t, stops, a):
    colors = [list(bytes.fromhex(h)) for _, h in stops]
    rgb = [np.interp(t, [s for s, _ in stops], channel) for channel in zip(*colors)]
    return np.stack([*rgb, np.full_like(t, a)], axis=-1)


def atlas():
    pixels = np.zeros((H, W, 4), dtype=np.uint8)
    v, u = np.indices((190, W), dtype=float)
    blade = gradient(v, [(0, 'fb92ff'), (22, 'e545ff'), (28, '9523e5'),
                         (47, '7127df'), (71, '7834dc'), (92, '9846eb'),
                         (107, 'bf29ff'), (112, 'f55dfd'), (115, 'a81ad3'),
                         (134, 'e632ff'), (153, 'ff9bfc'), (168, 'fff7ff')], GLASS)
    # Diagonal violet facets are visible through the ribbon on frames 15 and 285.
    phase = (u + v*.93) % 445
    facet = np.interp(phase, [0, 6, 86, 124, 209, 251, 347, 444], [-28, -24, -3, 5, 12, 4, 0, -3])
    blade[:, :, :3] += (facet * np.clip((115 - v)/50, 0, 1))[:, :, None]
    blade[v >= 114, 3] = NEON
    blade[v >= 160, 3] = WHITE
    blade[v < 28, 3] = NEON
    pixels[:190] = np.clip(blade, 0, 255)
    v, u = np.indices((606, 1510), dtype=float)
    shell = gradient(v, [(0,'1c113c'),(119,'312149'),(220,'161026'),(244,'392951'),
                         (271,'1c1131'),(300,'130c2b'),(335,'2e2044'),(390,'170f29'),
                         (450,'372254'),(535,'1a1232'),(605,'382457')], METAL)
    shell[:, :, :3] += (np.sin((u+v*.3)/99)*4 + np.cos(v*1.57)*1.3)[:, :, None]
    pixels[210:816, :1510] = shell
    v, u = np.indices((606, W-1510), dtype=float)
    glow = gradient((u*.7 + v) % 234, [(0,'fc62ff'),(38,'ac15eb'),(106,'6105de'),
                    (154,'9605ef'),(214,'ed47fe'),(234,'fc62ff')], NEON)
    glow[:, :, :3] += np.cos(v*.83)[:, :, None] * 6
    pixels[210:816, 1510:] = np.clip(glow, 0, 255)
    v, u = np.indices((194, W), dtype=float)
    pixels[830:] = gradient(v, [(0,'09091c'),(21,'201533'),(29,'544363'),(52,'342943'),
                                 (65,'17152b'),(75,'231933'),(106,'514469'),(112,'372d49'),
                                 (131,'26183a'),(160,'130e25'),(193,'251633')], METAL)
    for i, (a, dark, mid, light) in enumerate(TILES.values()):
        x, y = i%6*135, 218 + (i//6)*68
        pixels[y:y+64, x:x+128] = gradient(np.arange(64)[:, None], [(0,dark),(40,mid),(63,light)],a)
    im = Image.fromarray(pixels)
    draw = ImageDraw.Draw(im)

    def line(m, path, strokes):
        xy = [(round(s),round(t)) for s,t in (project(m,x,y+(center(x) if m in ('beam','scabbard') else 0)) for x,y in path)]
        for width, color, a in strokes:
            draw.line(xy, fill=(*bytes.fromhex(color),a), width=width, joint='curve')

    live = [(14,'8d149a',GLASS),(9,'e533fb',NEON),(5,'ff8afa',NEON),(2,'fff3ff',WHITE)]
    trace = [(9,'751680',GLASS),(5,'d82ff8',NEON),(2,'ffbaff',WHITE)]
    rail = [(8,'0b0719',METAL),(3,'6a3e9a',METAL),(1,'cd6afb',NEON)]
    seam = [(11,'684979',METAL),(8,'100a1c',METAL),(3,'07061a',METAL)]
    line('beam', [(0,-5),(97,-5),(105,0),(268,0),(281,7),(390,7),(402,1),(442,1),(454,7),(493,7),(520,19)], live)
    line('beam', [(0,-9),(103,-9),(112,-4),(275,-4),(288,3),(388,3),(401,-3),(444,-3),(458,3),(498,3),(528,16)], trace)
    line('beam', [(0,10),(53,10),(67,3),(119,3),(130,11),(305,11),(315,17),(444,17),(461,22)], trace)
    line('beam', [(0,-13),(846,-13),(879,-11),(935,-1)], [(6,'fe84fe',NEON),(2,'fff5ff',WHITE)])
    line('beam', [(335,20),(365,10),(382,10),(395,13),(413,13),(425,21)], trace)
    line('beam', [(854,-17),(869,-18),(900,-10),(924,-3),(941,0)], [(22,'f859ff',NEON),(14,'ffc5ff',WHITE),(7,'fffafa',WHITE)])
    line('beam', [(0,21),(433,20),(715,19),(862,17),(926,13),(942,0)], trace)
    line('handle',[(-300,18),(-45,18),(-37,22),(-33,57),(-24,61)],rail)
    line('handle',[(-300,10),(-222,10),(-216,6),(-105,6),(-101,13),(-65,13),(-61,6),(-42,6)],rail)
    line('handle',[(-289,-5),(-231,-5),(-219,-11),(-110,-11),(-94,-21),(-55,-21)],seam)
    line('handle',[(-291,-10),(-228,-10),(-219,-15),(-111,-15),(-100,-22)],rail)
    line('handle',[(-277,1),(-234,1),(-226,-4),(-112,-4)],[(4,'332049',METAL),(2,'592a85',METAL)])
    line('handle',[(-285,-17),(-228,-17),(-223,-13),(-185,-13),(-191,-22)],rail)
    line('handle',[(-11,10),(8,-27),(24,-63)],rail)
    line('handle',[(-6,7),(43,7),(49,15),(74,15)],rail)
    line('handle',[(3,4),(47,4),(53,11),(76,11)],rail)
    for shape in CREST:
        line('wing',shape+[shape[0]],[(22,'d82bff',NEON),(12,'fa69ff',NEON),(6,'ffedff',WHITE)])
    for shape in TAIL:
        line('tail',shape+[shape[0]],[(18,'c525ff',NEON),(9,'f24afa',NEON),(5,'ffe4ff',WHITE)])
    line('wing',[(-63,-7),(-18,-7),(-9,4)],[(4,'f55ffe',NEON),(2,'ffbaff',WHITE)])
    line('scabbard',[(73,16),(230,16),(243,7),(408,7),(438,16),(858,16),(891,4),(967,4)],seam)
    line('scabbard',[(73,20),(230,20),(245,11),(414,11),(437,20),(861,20),(895,8),(960,8)],rail)
    line('scabbard',[(74,-8),(127,-8),(144,-16),(314,-16),(340,-6),(432,-6),(455,-16),(800,-16),(825,-7),(959,-7)],seam)
    line('scabbard',[(72,-24),(327,-24),(350,-14),(428,-14),(455,-24),(839,-24),(861,-15),(967,-15)],live)
    line('scabbard',[(81,12),(92,0),(81,0),(81,12)],[(6,'07051a',METAL),(2,'93859f',METAL)])
    return im


def uid(key):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'apexduet:raikiri/' + key))


def part(group, name):
    global obj, vertices
    vertices = {}
    obj = parts[name] = dict(type='mesh', name=name, uuid=uid(name), origin=[0,0,0],
                             rotation=[0,0,0], color=len(parts)%8, export=True, vertices={}, faces={})
    groups.setdefault(group, []).append(obj['uuid'])


def unit(v):
    assert np.linalg.norm(v) > 1e-12, (obj['name'], v)
    return v / np.linalg.norm(v)


def det(a, b, c):
    return (b[0]-a[0])*(c[1]-a[1]) - (c[0]-a[0])*(b[1]-a[1])


def face(points, material):
    p = np.array(points, float)
    if material.startswith('beam_'):
        # The very narrow end caps still need UV area. Keep the same longitudinal
        # coordinate as the large side faces for the travelling light front.
        uv = np.column_stack((24 + p[:,0]*2.1 + p[:,2]*.21, 96 - (p[:,1]-center(p[:,0]))*3.15))
        if material != 'beam_cap':
            uv[:,0] = 24 + p[:,0]*2.1
            uv[:,1] = (171 if material == 'beam_lower' else 20) + p[:,2]*.6
    elif material in TILES:
        i = list(TILES).index(material)
        # With a bevel along X the ramp runs across its width. Align the ramp
        # with the cross-section of a plate wall in the same manner.
        a = unit(p[-1]-p[0]) if len(p)==4 else unit(p[1]-p[0])
        b = unit(np.cross(np.cross(a, p[2]-p[0]), a))
        uv = np.column_stack((p @ a, p @ b))
        uv = (uv - uv.min(0))/np.ptp(uv, 0)*[108,45] + [9+i%6*135,227+i//6*68]
    else:
        uv = [project(material, x, y) for x,y,z in p]
    ids, uvs = [], {}
    for v, t in zip(p, uv):
        key = tuple(round(float(c)*.016, 7) for c in v)
        if key not in vertices:
            vertices[key] = f'{len(vertices):05x}'
            obj['vertices'][vertices[key]] = key
        ids.append(vertices[key])
        uvs[ids[-1]] = [round(float(c), 4) for c in t]
    assert len(ids) == len(uvs)
    obj['faces'][f'{len(obj["faces"]):05x}'] = dict(vertices=ids, uv=uvs, texture=0)


def mirror(points, material):
    face(points, material)
    face([(x,y,-z) for x,y,z in reversed(points)], material)


def order(rim):
    area = sum(a[0]*b[1] - a[1]*b[0] for a,b in zip(rim, rim[1:]+rim[:1]))
    return rim if area > 0 else rim[::-1]


def tris(rim):
    rest = rim[:]
    while len(rest) > 3:
        for i, b in enumerate(rest):
            a, c = rest[i-1], rest[(i+1)%len(rest)]
            if det(a,b,c) <= 1e-7:
                continue
            if any(min(det(a,b,p),det(b,c,p),det(c,a,p)) >= -1e-7 for p in rest if p not in (a,b,c)):
                continue
            yield [a,b,c]
            rest.pop(i)
            break
        else:
            raise ValueError((obj['name'],rest))
    yield rest


def plate(rim, z, front, side, bottom=0):
    # Side inserts have an open back against their carrier. Only through-pieces
    # extend to the opposite face, so there are no layered internal back caps.
    rim = order(rim)
    for tri in tris(rim):
        mirror([(x,y,z) for x,y in tri],front)
    for (x,y),(u,v) in zip(rim, rim[1:]+rim[:1]):
        material = side if isinstance(side, str) else side(x,y,u,v)
        quad = [(x,y,z),(x,y,bottom or -z),(u,v,bottom or -z),(u,v,z)]
        (mirror if bottom else face)(quad,material)


def loft(rings, materials, end, sealed=True):
    for left, right in zip(rings, rings[1:]):
        for i, material in enumerate(materials):
            j = (i+1) % len(left)
            face([left[i],left[j],right[j],right[i]],material)
    if sealed:
        for row in (rings[0][::-1], rings[-1]):
            for i in range(1,len(row)-1):
                face([row[0], row[i], row[i+1]],end)


def section(x, y, h, z, b):
    return [(x,y+dy,z0) for dy,z0 in ((h-b,z),(-h+b,z),(-h,z-b),(-h,b-z),
                                        (b-h,-z),(h-b,-z),(h,b-z),(h,z-b))]


# Coordinates rectified from frames 75, 160–167 and 325–334. The LED crest
# sits above the triangular inset. Its offset tail fins can be seen end-on.
CREST = [ [(-48,63),(-42,64),(-30,42),(-31,14),(-46,14),(-45,43),(-48,45)],
          [(-75,-7),(-48,10),(-15,10),(-24,-7),(-20,-14),(-70,-14)],
          [(-27,12),(-26,34),(-16,12)] ]
TAIL = [[(-307,-4),(-296,11),(-279,11),(-284,-4)],
        [(-310,-16),(-301,-10),(-245,-12),(-257,-25),(-265,-25),(-270,-21)]]


def build():
    part(SWORD, '01 · 弧形光刃')
    # The final 7% of the ribbon has an angular return into the raised spine.
    rings = []
    for x in (0,70,141,220,296,364,431,503,575,647,719,785,837,870,899,926,940):
        high = np.interp(x,[0,450,870,926,940],[23,22,19,15,0.45])
        low = np.interp(x,[0,450,870,926,940],[-24,-23,-21,-5,-.45])
        z = np.interp(x,[0,780,870,940],[6.5,4.8,4.6,.18])
        mid = low + (high-low)*.39
        rings.append([(x,center(x)+y,d) for y,d in [(high,z*.7),(mid,z),(low,z*.12),
                                                   (low,-z*.12),(mid,-z),(high,-z*.7)]])
    loft(rings, ['beam','beam','beam_lower','beam','beam','beam_upper'], 'beam_cap')

    part(SWORD, '02 · 石墨握柄')
    rows = [section(*row) for row in [(-286,0,19,13,4),(-277,0,22,16,5),(-225,0,21,16,5),
            (-184,0,22,17,5),(-108,0,22,17,5),(-65,0,24,18,5),(-49,0,26,20,6),(-24,0,28,22,6)]]
    loft(rows, ['handle','violet','black','edge','handle','violet','black','edge'],'black')
    part(SWORD, '03 · 柄尾阶梯装甲')
    plate([(-287,19),(-281,23),(-224,22),(-213,12),(-179,12),(-187,1),(-216,-1),
           (-227,-14),(-284,-12)],18.5,'handle','edge',11)
    plate([(-279,-13),(-228,-15),(-222,-9),(-190,-9),(-201,-23),(-272,-23)],19,'graphite','violet',10)
    part(SWORD, '04 · 双层尾翼')
    plate(TAIL[0],8,'tail','led')
    plate(TAIL[1],20.5,'tail','led',14)
    # Bridge beneath the side fins, exposed beyond the metal end cap.
    plate([(-310,-16),(-301,-10),(-285,-11),(-285,-18)],14,'plasma','line')
    part(SWORD, '05 · 斜向折角护手')
    guard = [(-61,19),(-54,27),(-51,57),(-45,65),(-26,68),(-17,61),(23,-27),
             (37,-57),(34,-65),(22,-66),(15,-60),(3,-43),(-17,-32),(-41,-27),(-60,-23)]
    plate(guard,23.5,'handle',lambda x,y,u,v: 'edge' if y>v else 'graphite')
    part(SWORD, '06 · 护手外缘与压条')
    plate([(-38,65),(-31,69),(-19,67),(-10,55),(28,-30),(40,-54),(33,-65),
           (26,-64),(19,-48),(-4,-8)],25,'violet','edge',18)
    plate([(-30,66),(-26,67),(-20,61),(18,-19),(14,-23)],25.7,'lit','edge',24.8)
    plate([(-14,23),(4,-10),(19,-31),(32,-37),(36,-36),(20,-22),(8,16),
           (-1,26),(-14,48),(-25,58)],17,'graphite','edge')
    part(SWORD, '07 · 光刃分层基座')
    plate([(-13,30),(13,22),(65,22),(57,8),(42,8),(36,-2),(8,-2)],10.5,'handle','edge')
    plate([(-13,31),(8,23),(68,23),(62,17),(30,17),(22,12),(2,12)],13,'handle','violet',9)
    part(SWORD, '08 · 三角晶核')
    plate([(-24,-12),(-1,14),(11,-13),(-18,-16)],27.5,'ink','edge',21)
    plate([(-19,-11),(-2,10),(7,-11)],28,'violet','violet',27.4)
    plate([(-16,-9),(-2,7),(4,-9)],28.6,'ink','black',27.9)
    plate([(-12,-7),(-2,4),(1,-7)],29,'led','line',28.5)
    part(SWORD, '09 · 光翼与镶边')
    plate([(-78,-7),(-54,13),(-51,62),(-42,67),(-29,48),(-14,11),(-22,-7),(-18,-16),(-71,-16)],26.4,'black','edge',15)
    for rim in CREST:
        plate(rim,29.6,'wing','line',26.3)
    sheath()


def sheath():
    part(SHEATH, '10 · 曲面鞘体与内衬')
    xs = [75,85,115,165,225,290,372,459,545,632,718,805,872,935,955]
    outer = [section(x, center(x), np.interp(x,[75,115,804,955],[35,33,31,29]),
                     np.interp(x,[75,115,804,955],[18,17,15,13]),5) for x in xs]
    loft(outer,['scabbard','edge','black','edge','scabbard','graphite','black','graphite'], 'black',False)
    # Keep one open throat and a recessed lining, with the far end closed.
    cavity = [section(x,center(x),27,9,2) for x in xs[:3]]
    loft(cavity[::-1],['ink']*8,'ink',False)
    for i in range(8):
        j = (i+1)%8
        face([outer[0][j],outer[0][i],cavity[0][i],cavity[0][j]], 'silver' if i%2 else 'graphite')
    for i in range(1,7):
        face([outer[-1][0],outer[-1][i],outer[-1][i+1]],'graphite')
    part(SHEATH, '11 · 鞘口与压片')
    plate([(75,29),(139,31),(159,16),(203,17),(217,9),(145,6),(128,13),(75,12)],19.5,'scabbard','edge',15)
    plate([(75,-11),(138,-12),(148,-17),(218,-14),(230,-19),(210,-25),(78,-29)],19.5,'scabbard','graphite',15)
    plate([(75,-29),(202,-26),(222,-20),(196,-31),(87,-35)],14,'lit','line',11)
    part(SHEATH, '12 · 鞘尾斜角装甲')
    plate([(813,81),(902,101),(949,107),(963,100),(958,71),(915,56),(882,56),
           (865,65),(833,63)],16.5,'scabbard','edge',8)
    plate([(866,45),(947,56),(955,67),(924,64),(900,59),(890,62),(875,57)],14.5,'violet','graphite',9)
    plate([(880,47),(952,58),(948,54),(904,44)],12,'plasma','line',7)


def export():
    stream = io.BytesIO()
    atlas().save(stream,format='PNG')
    src = 'data:image/png;base64,' + base64.b64encode(stream.getvalue()).decode()
    model = dict(meta=dict(format_version='4.10',model_format='free',box_uv=False), name='镭切 · EX.0',
                 resolution=dict(width=W,height=H), elements=list(parts.values()),
                 outliner=[dict(name=n,uuid=uid(n),origin=[0,0,0],rotation=[0,0,0],children=ids)
                           for n,ids in groups.items()],
                 textures=[dict(id='0',uuid=uid('raikiri.png'),name='raikiri.png',width=W,height=H,
                                uv_width=W,uv_height=H,saved=True,mode='bitmap',source=src)])
    BB.write_text(json.dumps(model,ensure_ascii=False,separators=(',',':')),encoding='utf8')


def pack():
    model = json.loads(BB.read_text(encoding='utf8'))
    png = base64.b64decode(model['textures'][0]['source'].split(',')[1])
    im = Image.open(io.BytesIO(png))
    assert im.size == (W,H) and im.mode == 'RGBA'
    images = {}
    elements = {el['uuid']:el for el in model['elements']}
    for group in model['outliner']:
        name = {SWORD:'raikiri', SHEATH:'raikiri_sheath'}[group['name']]
        stream, seen, bounds = io.BytesIO(), set(), []
        for key in group['children']:
            el = elements[key]
            assert el['type'] == 'mesh' and not any(el['rotation']) and not any(el['origin'])
            for f in el['faces'].values():
                ids = f['vertices']
                assert 3 <= len(ids) <= 4
                p = np.array([el['vertices'][k] for k in ids])/16
                normal = unit(np.cross(p[1]-p[0],p[2]-p[0]))
                key = tuple(sorted(map(tuple,p)))
                assert key not in seen, (el['name'],p)
                seen.add(key)
                bounds.extend(p)
                uv = np.array([f['uv'][k] for k in ids])/[W,H]
                assert np.isfinite(uv).all() and uv.min() >= 0 and uv.max() <= 1, (el['name'],uv)
                assert abs(det(*uv[:3])) > 1e-14, (el['name'],uv)
                for j in (0,1,2,len(ids)-1):
                    alpha = im.getpixel(tuple((uv[j]*[W,H]).astype(int)))[3]
                    assert alpha in (METAL, GLASS, NEON, WHITE), (el['name'],uv)
                    stream.write(struct.pack('>8fB',*p[j],*uv[j],*normal,int(alpha!=METAL)))
        print(name,'meshes',len(group['children']),'faces',len(seen),'vertices',len(seen)*4,
              'bounds',np.min(bounds,axis=0), np.max(bounds,axis=0))
        images[name] = struct.pack('>4sI', b'DUET', len(seen)*4) + stream.getvalue()
    assert len(images) == 2
    for name, data in images.items():
        (ROOT/f'geometry/{name}.bin').write_bytes(data)
    (ROOT/'textures/item/raikiri.png').write_bytes(png)


if __name__ == '__main__':
    if '--pack' not in sys.argv:
        build()
        export()
    pack()
