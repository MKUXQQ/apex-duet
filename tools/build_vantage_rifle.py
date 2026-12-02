"""Build Vantage's fictional game prop and the identical rigid mesh used by Fabric."""
import base64
from collections import defaultdict
import io
import json
import math
from pathlib import Path
import struct
import uuid

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[1]
ART = ROOT / "src/main/resources/assets/apexduet"
SIZE, W, H = 256, 64, 32
FACE = struct.Struct(">8fB")
NS = uuid.UUID("e6132ad5-8eaf-41ec-a685-0ddedbde6bee")
PARTS = []
GROUPS = defaultdict(list)
LUMINOUS = {"lamp", "window"}

# Every rectangle is painted here; no reference image is loaded by this tool.
PALETTES = {
    "basalt": ("#2e3436", "#424a49", "#232626", "#79827c"),
    "alloy": ("#596369", "#7d8789", "#363f43", "#acb1aa"),
    "brushed": ("#92938c", "#afb3ac", "#696d68", "#d4d4c7"),
    "cheek": ("#575951", "#6a6b61", "#393e3a", "#858678"),
    "rubber": ("#393b37", "#4b4c45", "#292e2b", "#65655b"),
    "stock": ("#7b7e71", "#96978a", "#565c54", "#b5b6a4"),
    "stock_plate": ("#7f8277", "#a4a69a", "#545a53", "#c1c1ae"),
    "body": ("#938a65", "#b2a881", "#67664c", "#d6c9a2"),
    "rail": ("#444b49", "#656a61", "#252b29", "#8b8d82"),
    "smoke": ("#4b4940", "#68675b", "#343933", "#8d8979"),
    "case": ("#a39b76", "#c1b999", "#6d6d56", "#ded0a9"),
    "scope": ("#5d5d50", "#7c7966", "#44463e", "#a19a82"),
    "dial": ("#474840", "#6a6c5e", "#292f2a", "#b3b3a0"),
    "amber": ("#bc8140", "#e6ac60", "#866039", "#f0c580"),
    "red": ("#8a402e", "#b2583a", "#633a31", "#db8c5d"),
    "copper": ("#8d7957", "#ae936a", "#605b4c", "#d0b58a"),
    "cloth": ("#c0c0ac", "#d7d6bf", "#909485", "#e9e5cf"),
    "cloth_lit": ("#d5d3bb", "#e7e2c9", "#aeaf9c", "#f1eacf"),
    "cloth_shade": ("#acae9e", "#c5c6b3", "#848b7e", "#d4d3bf"),
    "seam": ("#a49b80", "#cfbea0", "#797766", "#e3d4b4"),
    "wood": ("#936625", "#be8837", "#554822", "#dfaf61"),
    "tusk": ("#bd8639", "#d6a75c", "#875e30", "#e9c788"),
    "glass": ("#30454a", "#507071", "#1b262a", "#8aa59b"),
    "reticle": ("#654d40", "#89654c", "#44352e", "#ae8a63"),
    "ribbed": ("#353f42", "#4c5958", "#222a2b", "#687470"),
    "muzzle": ("#554a38", "#7c6b50", "#37352e", "#ad9774"),
    "lamp": ("#d8ad61", "#f4d59a", "#ab783c", "#f4e7be"),
    "window": ("#a0472e", "#d8904f", "#663427", "#f1bd78"),
    "sleeve": ("#aaa894", "#c9c6ad", "#838779", "#d8d3b8"),
    "strap": ("#70664d", "#938567", "#514e3d", "#b8a482"),
    "darkedge": ("#222b2b", "#3a433e", "#191f20", "#677064"),
    "trim": ("#b7ac91", "#cec2a7", "#8a876f", "#e2d4b6"),
}


def texture():
    img = Image.new("RGB", (SIZE, SIZE))
    for j, (name, (base, highlight, shadow, rim)) in enumerate(PALETTES.items()):
        tile = Image.new("RGB", (W, H), base)
        d = ImageDraw.Draw(tile)
        if name.startswith("cloth") or name in {"seam", "sleeve", "strap"}:
            # Fold lines run obliquely; weave and small broken stitches follow the cloth.
            for x in range(-35, 80, 15):
                d.polygon(((x, 31), (x+8, 22), (x+13, 8), (x+20, -2),
                           (x+18, 0), (x+9, 14), (x+5, 24)), fill=shadow)
                d.line(((x+2, 29), (x+8, 21), (x+13, 10)), fill=highlight)
                d.line(((x+5, 29), (x+8, 25)), fill=highlight)
            for row, segments in ((5, (4, 21, 46)), (12, (11, 29, 55)), (21, (8, 40)), (27, (19, 52))):
                for x in segments:
                    d.line((x, row, x+4, row-1), fill=highlight)
            if name == "seam":
                for x in range(0, W, 5):
                    d.line((x, 15, x+2, 16), fill=rim)
        elif name in {"wood", "tusk"}:
            for y in (4, 8, 18, 26):
                d.line(((0,y), (9,y+1), (15,y-1), (31,y-2), (47,y), (63,y-3)), fill=highlight)
                d.line(((5,y+2), (14,y+2), (24,y), (39,y), (54,y-1)), fill=shadow)
            if name == "wood":
                for x, dep in ((3, 10), (14, 20), (28, 15), (39, 19), (52, 12)):
                    d.polygon(((x,1), (x+5,2), (x+6,dep/2), (x+13,dep+2), (x+5,dep-1)), fill=shadow)
                    d.line(((x+6,4), (x+7,dep/2), (x+13,dep)), fill=rim)
            else:
                d.polygon(((2,25),(16,18),(35,17),(47,13),(62,12),(53,17),(29,21)), fill=rim)
        elif name in {"ribbed", "dial", "rubber", "rail"}:
            for x in range(-5, W, 5 if name != "rail" else 8):
                d.polygon(((x,2),(x+2,3),(x+3,27),(x+1,29)), fill=shadow)
                d.line((x+3,4,x+4,25), fill=highlight)
            d.line((1,2,62,2), fill=highlight)
            d.line((0,29,62,29), fill=shadow)
        elif name == "glass" or name == "reticle":
            for r, color in ((15,shadow), (13,base), (11,highlight), (9,base), (6,shadow)):
                d.ellipse((31-r*1.8, 15-r, 31+r*1.8, 15+r), fill=color)
            d.line(((14,10),(19,8),(26,7)), fill=rim, width=2)
            d.line(((37,24),(41,23),(45,21)), fill=highlight)
            if name == "reticle":
                d.line((29,15,33,15),fill="#d56c40")
                d.point((31,14),fill="#e7b17c")
        elif name == "window":
            d.rectangle((7,4,57,27), fill=shadow)
            for x, h in ((14,3),(20,7),(26,10),(32,13),(38,16)):
                d.rectangle((x,24-h,x+2,24), fill=highlight)
            d.line((44,8,51,8),fill=rim)
        else:
            d.polygon(((0,0),(63,0),(63,2),(27,4),(9,4),(0,3)), fill=highlight)
            d.polygon(((0,29),(12,30),(46,27),(62,28),(63,31),(0,31)), fill=shadow)
            for x,y,length in ((4,6,8),(37,9,6),(25,20,5),(49,23,10),(10,26,4)):
                d.line(((x,y),(x+length//2,y),(x+length,y-1)),fill=highlight)
            if name in {"case","body","stock_plate","scope"}:
                d.line(((2,25),(7,23),(41,23),(47,19),(61,19)), fill=shadow)
                d.line(((5,26),(9,24),(42,24),(47,21)), fill=highlight)
                for x,y in ((7,7),(56,8),(54,26)):
                    d.ellipse((x-1,y-1,x+2,y+2),fill=shadow)
                    d.line((x,y-1,x+1,y-1),fill=rim)
            if name=="body":
                for x in range(9, 26, 3):
                    d.line((x,15,x+2,12),fill=shadow)
                for x in (36,39,42,47):
                    d.rectangle((x,8,x,11),fill=rim)
        img.paste(tile, (j % 4 * W, j // 4 * H))
    return img


def sub(a, b):
    return tuple(x-y for x, y in zip(a, b))


def cross(a, b):
    return a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]


def dot(a, b):
    return sum(x*y for x, y in zip(a, b))


def key(name):
    return str(uuid.uuid5(NS, name))


def atlas(material, uv):
    index = list(PALETTES).index(material)
    return [round(index % 4*W+1.0+u*(W-2.0), 5) for u in uv[:1]] + [
        round(index//4*H+1.0+uv[1]*(H-2.0), 5)]


class Part:
    def __init__(self, name, group):
        self.name, self.verts, self.faces = name, {}, []
        PARTS.append(self)
        GROUPS[group].append(key(name))

    def face(self, coords, mat, outward, uv=None):
        if uv is None:
            span = math.dist(coords[0], coords[1])
            height = math.dist(coords[1], coords[2])
            u, v = min(1, max(.10, span*.125)), min(1, max(.10, height*.36))
            uv = [(0.04,.08),(min(1.,u+.04),.08),(min(1.,u+.04),min(1.,v+.08)),(.04,min(1.,v+.08))][:len(coords)]
        coords, uv = list(coords), list(uv)
        if dot(cross(sub(coords[1],coords[0]),sub(coords[2],coords[0])), outward) < 0:
            coords.reverse()
            uv.reverse()
        ids = []
        for vertex in coords:
            p = tuple(round(component, 5) for component in vertex)
            ids.append(self.verts.setdefault(p, f"v{len(self.verts):03x}"))
        self.faces.append((ids, mat, [atlas(mat, t) for t in uv]))


def prism(name, group, profile, zlo, zhi, mat, edge=None):
    """Planar side panels use convex profile patches so no triangles can cross a concavity."""
    p = Part(name, group)
    center = (sum(v[0] for v in profile)/len(profile), sum(v[1] for v in profile)/len(profile))
    xs, ys = zip(*profile)
    uv = [((x-min(xs))/(max(xs)-min(xs)), (max(ys)-y)/(max(ys)-min(ys))) for x,y in profile]
    # Ear clipping in model XY also handles the swept stock and curved grip as single parts.
    area = sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(profile,profile[1:]+profile[:1]))
    idx = list(range(len(profile))) if area > 0 else list(reversed(range(len(profile))))
    def turn(a,b,c):
        return (b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0])
    tris = []
    while len(idx)>3:
        for k,b in enumerate(idx):
            a,c=idx[k-1],idx[(k+1)%len(idx)]
            pa,pb,pc=profile[a],profile[b],profile[c]
            if turn(pa,pb,pc)<=1e-8:
                continue
            if any(min(turn(pa,pb,profile[i]),turn(pb,pc,profile[i]),turn(pc,pa,profile[i]))>=-1e-8 for i in idx if i not in (a,b,c)):
                continue
            tris.append((a,b,c))
            idx.pop(k)
            break
        else:
            raise ValueError("Cannot triangulate "+name)
    tris.append(idx)
    for i in range(len(profile)):
        a,b=profile[i],profile[(i+1)%len(profile)]
        n=(b[1]-a[1],a[0]-b[0],0)
        if area < 0:
            n=tuple(-j for j in n)
        p.face([(*a,zlo),(*b,zlo),(*b,zhi),(*a,zhi)],edge or mat,n)
    for z, sign in [(zlo,-1),(zhi,1)]:
        for tri in tris:
            p.face([(*profile[i],z) for i in tri],mat,(0,0,sign),[uv[i] for i in tri])
    return p


def contour(n):
    if n == 8.5:
        return [(1,.67),(.74,1),(-.68,1),(-1,.60),(-1,-.60),(-.68,-1),(.74,-1),(1,-.67)]
    return [(math.cos(math.tau*i/n), math.sin(math.tau*i/n)) for i in range(n)]


def loft(name, group, stations, mat, n=12, slope=0, caps=(True,True), ends=(None,None)):
    # Each station is (x, y, z, vertical half-height, half-width).
    p=Part(name,group)
    shape=contour(n)
    rings=[[(x+slope*dy, y+dy*ry, z+dz*rz) for dy,dz in shape] for x,y,z,ry,rz in stations]
    for s in range(len(stations)-1):
        r0,r1 = rings[s],rings[s+1]
        for j,(dy,dz) in enumerate(shape):
            k=(j+1)%len(shape)
            color=mat[s] if isinstance(mat,list) else mat
            u0=(stations[s][0]-stations[0][0])/(stations[-1][0]-stations[0][0])
            u1=(stations[s+1][0]-stations[0][0])/(stations[-1][0]-stations[0][0])
            v0,v1=j/len(shape),(j+1)/len(shape)
            p.face((r0[j],r1[j],r1[k],r0[k]),color,(0,dy+shape[k][0],dz+shape[k][1]),[(u0,v0),(u1,v0),(u1,v1),(u0,v1)])
    for j, (use, end) in enumerate(zip(caps, ends)):
        if not use: continue
        end_color=end or (mat[0 if j==0 else -1] if isinstance(mat,list) else mat)
        r=rings[0 if j==0 else -1]
        center=stations[0 if j==0 else -1][:3]
        for i,a in enumerate(shape):
            k=(i+1)%len(shape)
            b=shape[k]
            p.face((center,r[i],r[k]),end_color,(-1 if j==0 else 1,0,0),
                   [(.5,.5),(.5+.49*a[1],.5-.49*a[0]),(.5+.49*b[1],.5-.49*b[0])])
    return p


def axle(name,g,x0,x1,y,z,ry,rz,mat,n=12,ends=(None,None),caps=(True,True)):
    return loft(name,g,[(x0,y,z,ry,rz),(x1,y,z,ry,rz)],mat,n,caps=caps,ends=ends)


def turned(name,g,levels,center,axis,mat,cap=None):
    p=Part(name,g)
    a,b,c = center
    shape=contour(12)
    def point(h,u,v):
        return (a+u,b+h,c+v) if axis=="y" else (a+u,b+v,c+h)
    rings=[ [point(h,r*x,r*z) for x,z in shape] for h,r in levels ]
    for j in range(len(rings)-1):
        for k,(x,z) in enumerate(shape):
            kn=(k+1)%len(shape)
            out=(x,0,z) if axis=="y" else (x,z,0)
            p.face((rings[j][k],rings[j][kn],rings[j+1][kn],rings[j+1][k]),
                   mat[j] if isinstance(mat,list) else mat,out)
    s=1 if levels[-1][0]>levels[0][0] else -1
    for k,(x,z) in enumerate(shape):
        q=(k+1)%len(shape)
        u,v=shape[q]
        p.face((point(levels[-1][0],0,0),rings[-1][k],rings[-1][q]),cap or (mat[-1] if isinstance(mat,list) else mat),
               (0,s,0) if axis=="y" else (0,0,s),[(.5,.5),(.5+.48*x,.5-.48*z),(.5+.48*u,.5-.48*v)])
    return p


def profile(name,g,pts,w,mat,edge=None):
    return prism(name,g,pts,-w,w,mat,edge)


def shape():
    st="01 | Hollow stock"
    profile("Stepped heel pad",st,[(-7.72,.53),(-7.55,1.67),(-7.23,1.81),(-6.72,1.38),(-6.85,-1.07),(-7.24,-1.50),(-7.66,-1.39)],.62,"rubber","darkedge")
    profile("Swept outer stock",st,[(-7.39,1.62),(-6.85,1.82),(-3.0,1.64),(-1.01,1.30),(-.62,.63),(-1.25,.08),(-2.34,.37),(-5.95,.62),(-6.35,-.21),(-6.93,-.70),(-7.42,-.37)],.62,"stock","smoke")
    profile("Raised charcoal cheek rest",st,[(-6.85,1.49),(-6.29,1.97),(-3.77,2.07),(-2.30,1.87),(-2.05,1.58),(-3.07,1.37),(-6.32,1.33)],.69,"cheek","rubber")
    profile("Stock open lower bow",st,[(-7.12,-.80),(-6.52,-1.29),(-5.92,-1.25),(-2.20,-.56),(-1.19,-.02),(-1.33,.21),(-2.49,-.20),(-6.01,-.76),(-6.37,-.56)],.35,"stock","smoke")
    profile("Rear cross brace",st,[(-6.32,-.66),(-5.86,-.62),(-5.12,.58),(-5.48,.78),(-5.76,.57)],.46,"stock")
    for sign,ls in ((1,"R"),(-1,"L")):
        z=sign*.625
        prism("Stock insert "+ls,st,[(-7.08,1.07),(-6.65,1.32),(-4.18,1.21),(-2.73,.93),(-2.65,.72),(-5.32,.75),(-6.58,.32),(-7.02,.41)],min(z,z+sign*.045),max(z,z+sign*.045),"stock_plate","stock")
    gr="02 | Grip and receiver"
    profile("Shaped dark handle",gr,[(-1.10,.91),(-.25,1.03),(.45,.45),(.67,.12),(.29,-.18),(-.04,-.93),(.16,-1.38),(-.14,-1.57),(-.98,-1.48),(-1.20,-1.17),(-.97,-.50),(-.70,.02),(-1.02,.21)],.48,"rubber","basalt")
    profile("Thumb ridge",gr,[(-1.34,.50),(-.95,.87),(-.61,.70),(-.65,.40),(-1.00,.21),(-1.28,.25)],.52,"cheek")
    profile("Open hand bow",gr,[(.14,-.68),(.61,-.59),(1.41,-.14),(1.69,.56),(1.90,.57),(1.76,-.17),(.89,-.82),(.31,-.94)],.18,"basalt","smoke")
    profile("Small interior tang",gr,[(.82,.70),(1.08,.68),(.93,.23),(.60,.04),(.55,.15),(.78,.36)],.10,"smoke")
    loft("Cast shoulder assembly",gr,[(-2.31,1.12,0,.46,.44),(-1.59,1.32,0,.61,.57),(-.52,1.39,0,.65,.59),(.55,1.45,0,.63,.55)],"stock",8.5,caps=(True,False))
    loft("Octagonal receiver case",gr,[(-.49,1.46,0,.63,.58),(.08,1.54,0,.72,.72),(2.85,1.54,0,.72,.72),(3.59,1.57,0,.61,.62),(4.09,1.67,0,.53,.61)],"body",8.5,caps=(False,False))
    for sign, ls in ((1,"R"),(-1,"L")):
        z=sign*.721
        prism("Inlaid tan receiver panel "+ls,gr,[(.43,1.62),(.77,1.92),(2.87,1.91),(3.15,1.64),(2.71,.99),(1.17,.95),(.53,1.16)],min(z,z+.034*sign),max(z,z+.034*sign),"body","copper")
        prism("Slotted rear inlay "+ls,gr,[(-2.07,1.47),(-1.47,1.77),(-.95,1.74),(-.77,1.43),(-1.46,1.19),(-2.10,1.25)],
              -.59 if sign<0 else .555,-.555 if sign<0 else .59,"rail","alloy")
    profile("Forward knuckle casing",gr,[(1.68,.79),(3.76,.96),(5.21,1.11),(5.52,.70),(4.82,.34),(2.33,.22),(1.72,.39)],.54,"smoke","basalt")
    loft("Upper breech bridge",gr,[(-1.91,2.07,0,.26,.31),(-1.55,2.14,0,.32,.41),(3.98,2.14,0,.32,.41),(4.32,2.17,0,.25,.33)],"alloy",8.5)
    profile("Black optic base rail",gr,[(-1.03,2.39),(2.91,2.42),(3.13,2.54),(3.05,2.68),(-.89,2.63),(-1.15,2.55)],.32,"rail")
    axle("Offset side bar",gr,-1.51,.89,1.97,.70,.105,.12,"brushed",8)
    turned("Side latch wheel",gr,[(.0,.26),(.12,.28),(.19,.20)],(-.70,1.64,.64),"z",["basalt","alloy"],"smoke")
    optic="03 | Marking optic"
    for x,tag in ((-.35,"Rear"),(2.58,"Front")):
        profile(tag+" raised scope saddle",optic,[(x-.36,2.59),(x+.35,2.60),(x+.29,2.83),(x+.17,2.91),(x+.24,3.55),(x-.20,3.59),(x-.32,3.34),(x-.18,2.85)],.34,"alloy","basalt")
    loft("Segmented optical tube",optic,[(-2.46,4.08,0,.52,.51),(-2.26,4.08,0,.66,.65),(-1.69,4.08,0,.64,.63),(-1.43,4.08,0,.46,.46),
          (.62,4.08,0,.45,.45),(1.20,4.08,0,.58,.61),(2.62,4.08,0,.58,.60),(3.35,4.08,0,.53,.54),(3.91,4.08,0,.77,.77),(4.35,4.08,0,.78,.78)],
         ["basalt","dial","alloy","scope","basalt","case","scope","alloy","smoke"],20,ends=("reticle","glass"))
    axle("Recessed ocular rim",optic,-2.54,-2.36,4.08,0,.575,.575,"basalt",20,ends=("reticle",None),caps=(True,False))
    axle("Dark front bell lip",optic,4.23,4.52,4.08,0,.81,.81,"dial",20,caps=(False,True),ends=(None,"glass"))
    axle("Black ocular compression ring",optic,-2.01,-1.81,4.08,0,.665,.655,"rubber",16,caps=(False,False))
    axle("Small vermilion index band",optic,-1.68,-1.54,4.08,0,.593,.59,"red",16,caps=(False,False))
    axle("Amber objective stripe",optic,3.95,4.12,4.08,0,.785,.78,"amber",20,caps=(False,False))
    for x,tag in ((-.42,"Rear"),(2.55,"Front")):
        axle(tag+" strap around optic",optic,x-.105,x+.105,4.08,0, .55 if x<0 else .643,.55 if x<0 else .646, "copper",16)
    turned("Side adjustment bezel",optic,[(0,.30),(.11,.36),(.28,.36),(.30,.30)],(.60,4.06,.49),"z",["smoke","dial","alloy"],"red")
    turned("Far adjustment bezel",optic,[(0,.24),(-.17,.25),(-.24,.19)],(.60,4.06,-.48),"z",["scope","dial"],"smoke")
    turned("Engraved top dial",optic,[(0,.27),(.17,.32),(.32,.34),(.40,.31)],(.64,4.48,0),"y",["basalt","dial","brushed"],"scope")
    profile("Auxiliary sight cradle",optic,[(1.01,4.55),(1.31,4.88),(1.93,4.88),(2.31,4.62),(2.15,4.51)],.29,"case","alloy")
    axle("Offset range finder",optic,1.35,2.17,4.81,-.35,.21,.205,"scope",10,ends=("darkedge","glass"))
    for s,tag in ((1,"R"),(-1,"L")):
        z=s*.611
        prism("Range unit side insert "+tag,optic,[(1.24,4.14),(1.37,4.42),(2.02,4.42),(2.18,4.21),(2.08,3.99),(1.37,3.99)],
              min(z,z+s*.03), max(z,z+s*.03), "case" if s<0 else "window","copper")
    fore="04 | Wrapped forward casing"
    loft("Continuous tapered forend",fore,[(3.37,1.53,0,.68,.56),(3.96,1.56,0,.9,.86),(5.28,1.58,0,1.01,.95),(7.84,1.64,0,.91,.87),(9.23,1.73,0,.72,.65),(9.61,1.78,0,.62,.57)],
         ["smoke","sleeve","cloth_shade","sleeve","alloy"],8.5)
    for index,(x,y,h,w,t,lean,material) in enumerate((
            (4.27,1.55,.90,.84,.61,-.18,"cloth_shade"),(4.92,1.58,1.0,.95,.83,-.52,"cloth"),
            (5.74,1.58,1.04,.99,.91,.54,"cloth_lit"),(6.58,1.61,1.01,.96,.87,-.59,"cloth"),
            (7.26,1.65,.966,.919,.69,.42,"cloth_lit"),(7.97,1.68,.90,.844,.68,-.34,"cloth_shade"),
            (8.48,1.69,.84,.777,.61,-.61,"cloth"),(8.92,1.73,.748,.692,.39,.32,"cloth_lit"))):
        loft(f"Crossed fabric ply {index+1:02}",fore,[(x-t*.52,y,0,h-.025,w-.023),(x-t*.31,y,0,h+.033,w+.028),
             (x+t*.36,y,0,h+.046,w+.037),(x+t*.51,y,0,h-.031,w-.032)],
             [material,material,"seam" if index in (1,4) else "cloth_shade"],8.5,slope=lean,caps=(False,False))
    for s,ls in ((1,"R"),(-1,"L")):
        z=s*.99
        prism("Folded strip tail "+ls,fore,[(5.10,1.90),(5.28,2.03),(6.12,1.47),(6.06,1.25),(5.70,1.43)],
              min(z,z+s*.031),max(z,z+s*.031),"cloth_lit","cloth")
    fwd="05 | Forward shroud and carved talon"
    loft("Stepped dark barrel housing",fwd,[(8.96,1.79,0,.56,.58),(9.30,1.79,0,.68,.61),(9.82,1.79,0,.62,.58),
          (10.42,1.79,0,.47,.48),(13.25,1.79,0,.43,.405),(13.80,1.79,0,.46,.415),(15.52,1.79,0,.41,.40),(16.72,1.79,0,.46,.44)],
         ["alloy","smoke","brushed","basalt","alloy","smoke","muzzle"],12,caps=(False,False))
    for x, r, tag in ((9.45,.689,"casing"),(10.31,.51,"first"),(12.89,.468,"middle"),(14.35,.452,"forward")):
        axle(tag+" barrel band",fwd,x-.105,x+.095,1.79,0,r,r*.96,"alloy" if x<12 else "copper",12)
    loft("Brown flared muzzle hood",fwd,[(15.52,1.80,0,.43,.40),(15.75,1.83,0,.58,.48),(16.50,1.82,0,.63,.51),(17.01,1.80,0,.51,.51)],
         ["basalt","muzzle","muzzle"],12,caps=(False,True),ends=(None,"darkedge"))
    axle("Muzzle recessed face",fwd,17.009,17.037,1.80,0,.32,.32,"basalt",16,caps=(False,True),ends=(None,"darkedge"))
    profile("Long open sight shoulder",fwd,[(9.0,2.37),(9.60,2.83),(10.32,2.96),(13.52,2.86),(14.24,2.73),(14.56,2.57),(14.02,2.52),(10.15,2.57),(9.44,2.39)],.22,"smoke","basalt")
    axle("Long short-radius under rod",fwd,9.65,15.95,1.06,0,.165,.21,"alloy",10)
    loft("Carved amber belly insert",fwd,[(10.06,1.02,0,.26,.32),(10.58,.91,0,.38,.41),(12.40,.99,0,.39,.41),(13.52,1.05,0,.32,.36),(14.38,1.14,0,.22,.29)],
         ["copper","wood","wood","copper"],10)
    loft("Bronze terminal clamp",fwd,[(15.21,1.10,0,.27,.31),(15.49,1.00,0,.33,.34),(15.95,.98,0,.29,.33),(16.11,1.06,0,.22,.31)],"muzzle",8.5)
    profile("Tapered orange talon",fwd,[(15.88,1.15),(16.28,1.07),(16.95,1.30),(16.79,.91),(16.46,.49),(15.90,.27),(15.38,.37),(15.58,.50),(15.80,.72)],.205,"tusk","amber")
    aux="06 | Glove-side fittings"
    turned("Stock pivot inset",aux,[(0,.21),(.09,.237),(.14,.171)],(-2.05,1.16,.57),"z",["alloy","smoke"],"stock_plate")
    turned("Rear cheek rivet",aux,[(0,.12),(.036,.13)],(-6.52,1.08,-.665),"z","smoke","alloy")
    for s,tag in ((1,"R"),(-1,"L")):
        z=s*.675
        prism("Heel binding "+tag,aux,[(-7.21,1.41),(-7.0,1.45),(-6.99,.06),(-7.18,-.12)],min(z,z+s*.025),max(z,z+s*.025),"strap","smoke")


DISPLAY = {
    "gui":{"rotation":[11,102,-19],"translation":[0,0,0],"scale":[.66,.66,.66]},
    "ground":{"rotation":[0,0,88],"translation":[0,1.8,0],"scale":[.54,.54,.54]},
    "fixed":{"rotation":[0,90,0],"scale":[.66,.66,.66]},
    "head":{"rotation":[0,90,0],"translation":[0,14,1],"scale":[.70,.70,.70]},
    "firstperson_righthand":{"rotation":[3,4,-3],"translation":[0,-.65,-1.6],"scale":[.86,.86,.86]},
    "firstperson_lefthand":{"rotation":[3,-4,3],"translation":[0,-.65,-1.6],"scale":[.86,.86,.86]},
    "thirdperson_righthand":{"rotation":[-8,0,0],"translation":[0,2.6,-3.8],"scale":[.86,.86,.86]},
    "thirdperson_lefthand":{"rotation":[-8,0,0],"translation":[0,2.6,-3.8],"scale":[.86,.86,.86]},
}


def write_json(path,data):
    path.write_text(json.dumps(data,ensure_ascii=True,separators=(",",":"))+"\n",encoding="utf-8")


def runtime(v):
    return (v[2]/16, v[1]/16, -v[0]/16)


def export():
    shape()
    counts, arrays, binary = [], [], bytearray()
    sheet=texture()
    png=io.BytesIO()
    sheet.save(png,"PNG",optimize=True)
    data=png.getvalue()
    (ART/"textures/item/vantage_rifle.png").write_bytes(data)
    for p in PARTS:
        lookup={v:k for k,v in p.verts.items()}
        xyz=list(p.verts)
        origin=[round((max(c)+min(c))*.5,5) for c in zip(*xyz)]
        verts={k:[round(n-o,5) for n,o in zip(v,origin)] for v,k in p.verts.items()}
        faces={}
        for i,(ids,mat,uv) in enumerate(p.faces):
            faces[f"f{i:03x}"]={"vertices":ids,"uv":dict(zip(ids,uv)),"texture":0}
            world=[runtime(lookup[k]) for k in ids]
            normal=cross(sub(world[1],world[0]),sub(world[2],world[0]))
            length=math.sqrt(dot(normal,normal))
            if length<1e-9: raise ValueError(f"Degenerate face {p.name} {i}")
            norm=[v/length for v in normal]
            for n in range(4):
                k=min(n,len(ids)-1)
                binary+=FACE.pack(*world[k],uv[k][0]/SIZE,uv[k][1]/SIZE,*norm,int(mat in LUMINOUS))
        arrays.append(dict(type="mesh",name=p.name,uuid=key(p.name),origin=origin,rotation=[0,0,0],color=3,
                           export=True,visibility=True,shading="flat",vertices=verts,faces=faces))
        counts.append(len(faces))
    bb={"meta":{"format_version":"5.0","model_format":"free","box_uv":False},"name":"Vantage - A-13 Sentry",
        "model_identifier":"vantage_rifle","visible_box":[3,1,0],"resolution":{"width":SIZE,"height":SIZE},
        "elements":arrays,"groups":[],"outliner":[],
        "textures":[{"id":"0","name":"vantage_rifle.png","uuid":key("atlas"),"width":SIZE,"height":SIZE,
                     "uv_width":SIZE,"uv_height":SIZE,"render_mode":"default","render_sides":"front","internal":True,
                     "source":"data:image/png;base64,"+base64.b64encode(data).decode("ascii")}],"animations":[]}
    for name,children in GROUPS.items():
        bb["groups"].append(dict(name=name,uuid=key(name),origin=[0,0,0],rotation=[0,0,0],color=3,children=[],visibility=True,export=True))
        bb["outliner"].append(dict(uuid=key(name),isOpen=False,children=children))
    write_json(ROOT.parent/"Vantage-Snipers-Mark.bbmodel",bb)
    (ART/"geometry/vantage_rifle.bin").write_bytes(struct.pack(">II",0x44554554,len(binary)//FACE.size)+binary)
    write_json(ART/"models/item/vantage_rifle.json",{"textures":{"particle":"apexduet:item/vantage_rifle"},"display":DISPLAY})
    write_json(ART/"items/vantage_rifle.json",{"model":{"type":"minecraft:special","base":"apexduet:item/vantage_rifle",
               "model":{"type":"apexduet:vantage_rifle"}},"hand_animation_on_swap":False})
    print(f"{len(PARTS)} original editable meshes, {sum(counts)} faces, {len(GROUPS)} assemblies, {SIZE}x{SIZE} opaque atlas, one static batch")


if __name__=="__main__":
    export()
