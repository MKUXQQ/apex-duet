"""Author the Echo call prop; --bake re-exports an edited static Blockbench source."""
import argparse
import base64
import io
import json
import math
import struct
import uuid
from pathlib import Path

from PIL import Image, ImageDraw
from build_vantage_echo import add, cross, dot, mix, minus, norm, sweep


ROOT = Path(__file__).resolve().parents[1]
ART = ROOT / "src/main/resources/assets/apexduet"
BB = ROOT.parent / "Vantage-Echo-Whistle.bbmodel"
TILES = {"maple": (0, 0, 31, 10), "walnut": (0, 11, 31, 21), "endgrain": (0, 22, 9, 31),
         "bore": (10, 22, 13, 31), "leather": (14, 22, 22, 31), "cord": (23, 22, 27, 31),
         "turquoise": (28, 22, 31, 31)}
RING = [(math.cos((i+.5)*math.tau/8)/math.cos(math.pi/8),
         math.sin((i+.5)*math.tau/8)/math.cos(math.pi/8)) for i in range(8)]
PARTS = []


def uid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "apexduet:echo_whistle/" + name))


def paint():
    im = Image.new("RGB", (32, 32))
    d = ImageDraw.Draw(im)
    for mat, palette in (("maple", ("#bb8552", "#cc9b62", "#97673e", "#e2b47b")),
                         ("walnut", ("#8c5e43", "#a87550", "#694835", "#c39061"))):
        _, off, _, _ = TILES[mat]
        base, light, dark, accent = palette
        d.rectangle(TILES[mat], fill=base)
        for y, col, path in [(1, light, (0,7,13,25)), (4, dark, (0,9,14,23)),
                             (7, light, (3,12,19,30)), (9, dark, (7,16,21,31))]:
            a,b,c,e = path
            d.line([(a, off+y), (b,off+y), (c,off+y-1), (e,off+y-1)], fill=col)
        d.line([(20,off+4),(22,off+3),(26,off+3),(28,off+4),(26,off+5),(23,off+5)], fill=dark)
        d.line((23,off+4,25,off+4),fill=accent)
        d.line((4,off+5,8,off+5),fill=light)
    for name, color in (("endgrain","#ce9e6a"),("bore","#493327"),("leather","#764832"),
                        ("cord","#c0a17c"),("turquoise","#467d78")):
        d.rectangle(TILES[name], fill=color)
    for box, col in [((0,22,9,31),"#966044"),((2,24,7,29),"#b48354"),((3,25,6,28),"#d5ab74")]:
        d.ellipse(box, outline=col)
    d.line((11,23,12,23),fill="#624735")
    for x in (15,18,21):
        d.line([(x,23),(x+1,25),(x+1,29)],fill="#ac7952")
        d.point((x+1,24),fill="#c69a6a")
    for y in (24,27,30):
        d.line((23,y,26,y-2),fill="#f0c99a")
    d.line((28,22,31,22),fill="#95b8a2"); d.line((29,26,31,24),fill="#76a294")
    return im


class Part:
    def __init__(self,name):
        self.name, self.vertices, self.faces = name, {}, {}
        PARTS.append(self)

    def face(self, points, mat, hint, st=None):
        n = cross(minus(points[1],points[0]), minus(points[2],points[0]))
        if math.hypot(*n) < 1e-8:
            raise ValueError(self.name)
        points = list(points)
        st = list(st) if st else [(0,0),(1,0),(1,1),(0,1)][:len(points)]
        if dot(n,hint) < 0:
            points.reverse(); st.reverse()
        ids = [self.vertices.setdefault(tuple(round(v,6) for v in p), format(len(self.vertices),"x")) for p in points]
        a,b,c,d = TILES[mat]
        uv = {k:[round(a+.5+(c-a)*u,4),round(b+.5+(d-b)*v,4)] for k,(u,v) in zip(ids,st)}
        self.faces[format(len(self.faces),"x")] = {"vertices":ids, "uv":uv, "texture":0}

    def edit(self):
        return {"type":"mesh","name":self.name,"uuid":uid(self.name),"origin":[0,0,0],"rotation":[0,0,0],
                "shading":"flat","visibility":True,"export":True,"vertices":{v:k for k,v in self.vertices.items()},
                "faces":self.faces}


def ring(z,x,y,rx,ry):
    return [(x+rx*a, y+ry*b, z) for a,b in RING]


def radial(part, outer, inner, hint, mat):
    for i in range(8):
        k = (i+1)%8
        part.face([outer[i],outer[k],inner[k],inner[i]],mat,hint)


def cavity(part, rim, center, depth, sx,sy):
    sign = -1 if depth > 0 else 1
    x,y,z = center
    entry = [(x+(p[0]-x)*sx, y+(p[1]-y)*sy,z) for p in rim]
    inside = [(p[0],p[1],z+depth) for p in entry]
    radial(part,rim,entry,(0,0,sign),"endgrain")
    for i in range(8):
        k = (i+1)%8
        part.face([entry[i],entry[k],inside[k],inside[i]],"bore",(x-entry[i][0],y-entry[i][1],0))
        part.face([(x,y,z+depth),inside[i],inside[k]],"bore",(0,0,sign))


def shell(part, stations, mat, window=None):
    rows = [ring(z,x,y,rx,ry) for z,x,y,rx,ry in stations]
    for s in range(len(stations)-1):
        for i,(x,y) in enumerate(RING):
            k = (i+1)%8
            a,b = rows[s],rows[s+1]
            hint = (x+RING[k][0],y+RING[k][1],0)
            if s == window and i == 1:
                # Replace the top facet with the carved windway and its bevel, not a painted black rectangle.
                q0,q1,q2,q3 = a[i],a[k],b[k],b[i]
                l0,l1,l2,l3 = (add(q,(0,-1,0),v) for q,v in zip((q0,q1,q2,q3),(.052,.052,.115,.115)))
                part.face([q0,q1,l1,l0],"endgrain",(0,0,1))
                part.face([q3,l3,l2,q2],"endgrain",(0,0,-1))
                part.face([q0,l0,l3,q3],"walnut",(-1,0,0))
                part.face([q1,q2,l2,l1],"walnut",(1,0,0))
                part.face([l0,l1,l2,l3],"bore",(0,1,0))
                continue
            z0,z1 = stations[0][0],stations[-1][0]
            u,v = (stations[s][0]-z0)/(z1-z0),(stations[s+1][0]-z0)/(z1-z0)
            part.face([a[i],a[k],b[k],b[i]],mat,hint,[(u,i/8),(u,(i+1)/8),(v,(i+1)/8),(v,i/8)])
    return rows


def pipe(name, side, nose, r, mat):
    part = Part(name)
    stations = [(nose,side*1.08,-.02,r*.84,r*.84), (nose+.13,side*1.07,-.014,r,r),
                (-.55,side*1.01,0,r*.995,r),(-.30,side,0,r*.98,r),(.18,side*.98,0,r*.94,r*.94),
                (.28,side*.96,0,r*.85,r*.85)]
    rows = shell(part,stations,mat,2)
    cavity(part,rows[0],(stations[0][1],stations[0][2],nose),.18,.63,.63)
    # The other end is joined inside the mouthpiece; it has no visible cap.


def band(z0,z1,mat,name):
    p = Part(name)
    rings = []
    for z,rx,ry in [(z0,.54,.286),(z0+.021,.557,.309),(z1-.018,.554,.307),(z1,.538,.282)]:
        rings.append([(x*rx,y*ry,z + .047*x) for x,y in RING])
    for i in range(8):
        k=(i+1)%8
        for a,b in zip(rings,rings[1:]):
            p.face([a[i],a[k],b[k],b[i]],mat,(RING[i][0]+RING[k][0],RING[i][1]+RING[k][1],0))


def author():
    pipe("Low voice - long maple pipe",-.28,-1.86,.278,"maple")
    pipe("High voice - short walnut pipe",.252,-1.34,.250,"walnut")
    mouth = Part("Flattened carved double windcap")
    stations = [(.12,-.015,.012,.54,.282),(.42,-.012,.014,.535,.275),
                (.65,-.008,.030,.45,.232),(.86,-.004,.043,.326,.155),(1.04,0,.048,.285,.114)]
    mouthrows=shell(mouth,stations,"maple")
    cavity(mouth,mouthrows[-1],(0,.048,1.04),-.115,.72,.34)
    band(-.211,-.078,"leather","Saddle leather binding")
    band(-.031,.082,"cord","Twisted sinew keeper")
    # The folded lanyard has a negative-space opening; its two roots are tucked under the keeper.
    loop=Part("Side cord eyelet")
    sweep(loop,[(.49,.035,-.084),(.64,.053,-.065),(.78,.04,.025),(.84,-.005,.146),
                (.78,-.08,.234),(.64,-.108,.203),(.57,-.073,.113),(.51,-.045,.035)],
          [.054,.049,.045,.045,.048,.048,.049,.056],"cord",5,False)
    keeper=Part("Patinated keeper bead")
    sweep(keeper,[(.553,-.067,.103),(.582,-.076,.13),(.603,-.089,.166)],
          [.064,.076,.064],"turquoise",6)
    buf = io.BytesIO(); paint().save(buf,"PNG",optimize=True)
    model = {"meta":{"format_version":"5.0","model_format":"free","box_uv":False},"name":"Vantage - Echo whistle",
             "model_identifier":"vantage_whistle","resolution":{"width":32,"height":32},
             "groups":[],"outliner":[uid(p.name) for p in PARTS],"elements":[p.edit() for p in PARTS],
             "textures":[{"id":"0","name":"vantage_whistle.png","uuid":uid("atlas"),"width":32,"height":32,
                         "uv_width":32,"uv_height":32,"internal":True,"render_sides":"front","render_mode":"default",
                         "source":"data:image/png;base64,"+base64.b64encode(buf.getvalue()).decode("ascii")}],"animations":[]}
    BB.write_text(json.dumps(model,separators=(",",":")),encoding="utf-8")


def bake():
    model = json.loads(BB.read_bytes())
    tex = model["textures"][0]
    (ART/"textures/item/vantage_whistle.png").write_bytes(base64.b64decode(tex["source"].split(",",1)[1]))
    pack = struct.Struct(">8fB")
    data = bytearray()
    for e in model["elements"]:
        if any(e.get("rotation",())): raise ValueError("Apply mesh rotation before baking: "+e["name"])
        if e.get("export") is False: continue
        for f in e["faces"].values():
            ids = f["vertices"]
            if len(ids) not in (3,4): raise ValueError(e["name"])
            world = [add(e["vertices"][k],e.get("origin",[0,0,0])) for k in ids]
            normal = norm(cross(minus(world[1],world[0]),minus(world[2],world[0])))
            for i in (0,1,2,len(ids)-1):
                u,v=f["uv"][ids[i]]
                data.extend(pack.pack(*(t/16 for t in world[i]),u/tex["uv_width"],v/tex["uv_height"],*normal,0))
    count = len(data)//pack.size
    (ART/"geometry/vantage_whistle.bin").write_bytes(struct.pack(">II",0x44554554,count)+data)
    print(f"Echo whistle: {len(model['elements'])} meshes, {count//4} quads, one opaque 32x32 atlas")


if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--bake",action="store_true",help="use the existing edited Blockbench file")
    if not parser.parse_args().bake:
        if BB.exists(): raise SystemExit("Source already exists; use --bake to retain your edits.")
        author()
    bake()
