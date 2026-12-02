"""Author a compact Blockbench mesh kit and bake its native project for first-person rendering."""
import base64
import json
import math
import struct
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/apexduet"
STAGE = ROOT / "build/bat-authoring"
PROJECT = ROOT.parent / "Grand-Slam-Inspection-Props.bbmodel"
TEX = ASSETS / "textures/item/bat_inspect.png"
W, H = 256, 128
COLORS = ["#222830", "#424b56", "#73808a", "#b0bbc1", "#e5e4dc", "#722331",
          "#b6333f", "#eb5651", "#edaa57", "#f9d38a", "#48b4ca", "#acffff",
          "#5a4266", "#bf7fee", "#f2c5ff", "#14191c"]


def atlas():
    im = Image.new("RGBA", (W, H))
    font = ImageFont.load_default(size=7)
    for i, (base, light, dark, label, number) in enumerate([
        ("#38222f", "#b44359", "#251820", "RED SHIFT", "08"),
        ("#494328", "#dac657", "#251d2b", "STRIKEOUT", "24"),
        ("#35423e", "#9f9f73", "#222b29", "OUTFIELD", "77"),
        ("#20252b", "#5d5661", "#161b20", "", "")]):
        card = Image.new("RGBA", (48, 68))
        d = ImageDraw.Draw(card)
        d.rounded_rectangle((0, 0, 47, 67), 3, fill="#dad5c5", outline="#2d2d30")
        d.rounded_rectangle((2, 2, 45, 65), 2, fill=base, outline=light)
        d.rectangle((4, 5, 43, 49), fill=base)
        for k in range(6):
            px = -20+12*k
            d.polygon([(max(4, px+4), 48), (max(4, px+11), 48),
                       (min(43, px+30), 6), (min(43, px+25), 6)], fill=dark)
        if i == 3:
            d.polygon([(24, 13), (39, 45), (33, 42), (24, 24), (15, 42), (9, 46)], fill="#be4352")
            d.polygon([(24, 31), (28, 41), (24, 39), (20, 41)], fill="#ec8591")
            d.line([(7, 57), (16, 57), (20, 60), (28, 60), (32, 57), (40, 57)], fill="#82616a")
        else:
            d.polygon([(4, 42), (30, 7), (38, 7), (9, 49), (4, 49)], fill=light)
            d.text((5, 4), number, font=font, fill="#f3e7cb", stroke_width=1, stroke_fill=dark)
            skin = ["#b5a3a1", "#a37660", "#c39874"][i]
            shade = ["#6e656b", "#80564b", "#896950"][i]
            hair = ["#2a2830", "#29212e", "#6d5e4e"][i]
            coat = ["#992f53", "#69517c", "#4a6359"][i]
            trim = ["#d68aa7", "#d6ab50", "#c3b887"][i]
            d.polygon([(7, 49),(11, 39),(21, 33),(29, 32),(39, 37),(43, 47),(43, 51),(7, 51)], fill=coat)
            d.polygon([(13, 39),(19, 34),(24, 40),(20, 47)], fill=trim)
            d.polygon([(26, 34),(33, 34),(35, 38),(28, 47),(24, 40)], fill=shade)
            d.polygon([(17, 18),(22, 13),(29, 14),(34, 20),(33, 28),(28, 35),(23, 35),(18, 28)], fill=skin)
            d.polygon([(17, 19),(20, 19),(21, 26),(24, 30),(30, 31),(27, 35),(22, 34),(18, 28)], fill=shade)
            if i == 0:
                d.polygon([(15, 21),(16, 15),(22, 10),(29, 10),(34, 15),(36, 20),(31, 19),(27, 15),(24, 20)], fill="#ae334e")
                d.line([(16, 22),(24, 20),(33, 20)], fill="#f4c7d0", width=2)
                d.rectangle((18, 22, 32, 24), fill="#424757")
                d.line([(21, 23),(31, 22)], fill="#f0a9cc")
            elif i == 1:
                d.polygon([(16, 24),(15, 17),(19, 12),(23, 11),(23, 7),(27, 7),(29, 12),(33, 13),(36, 19),(32, 20),(29, 14),(20, 19)], fill=hair)
                d.line([(19, 17),(24, 14),(31, 15)], fill=trim)
            else:
                d.polygon([(16, 21),(14, 17),(19, 13),(23, 9),(29, 10),(33, 14),(36, 14),(32, 20),(29, 17),(22, 16)], fill=hair)
                d.line([(16, 18),(22, 13),(28, 12)], fill="#b29f80", width=2)
                d.polygon([(23, 27),(27, 25),(31, 27),(32, 29),(28, 28),(25, 29)], fill="#664a39")
            if i > 0:
                d.line([(20, 22),(24, 21)], fill=dark); d.line([(28, 21),(31, 22)], fill=dark)
                d.point((23, 23), fill="#faf1cb"); d.point((29, 23), fill="#faf1cb")
            d.line([(26, 23),(25, 26),(27, 26)], fill=shade)
            d.line([(23, 30),(28, 30)], fill=hair)
            d.polygon([(35, 36),(40, 39),(41, 43),(37, 43)], fill=trim)
            d.rectangle((4, 50, 43, 62), fill=dark)
            d.text((5, 50), label, font=font, fill="#f6eacb")
            d.line((6, 60, 26, 60), fill=light); d.line((29, 60, 39, 60), fill=trim)
        im.paste(card, (i*52, 1))
    d = ImageDraw.Draw(im)
    for i, color in enumerate(COLORS):
        d.rectangle((4*i, 80, 4*i+3, 83), fill=color)
    TEX.parent.mkdir(parents=True, exist_ok=True)
    im.save(TEX)


def sub(a,b): return tuple(x-y for x,y in zip(a,b))
def cross(a,b): return (a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0])
def dot(a,b): return sum(x*y for x,y in zip(a,b))


class Part:
    def __init__(self, name, origin):
        self.name = name
        self.origin = list(origin)
        self.vertices, self.faces, self.index = {}, {}, {}

    def face(self, coords, material, uv=None):
        ids = []
        for vertex in coords:
            vertex = tuple(round(x*32, 6) for x in vertex)
            if vertex not in self.index:
                idx = f"v{len(self.index)}"
                self.vertices[idx] = vertex
                self.index[vertex] = idx
            ids.append(self.index[vertex])
        u = 4*material+2
        points = uv or [(u-.4,81.2),(u+.4,81.2),(u+.4,82.0),(u-.4,82.0)]
        self.faces[f"f{len(self.faces)}"] = {"vertices":ids,"uv":dict(zip(ids,points))}

    def ring(self, profile, n=12):
        rows = [[(r*math.cos(2*math.pi*i/n), y, r*math.sin(2*math.pi*i/n)) for i in range(n)]
                for y,r,_ in profile]
        for j in range(len(rows)-1):
            for i in range(n):
                k=(i+1)%n
                self.face([rows[j][i],rows[j+1][i],rows[j+1][k],rows[j][k]],profile[j][2])
        for i in range(n):
            k=(i+1)%n
            self.face([(0,profile[0][0],0),rows[0][i],rows[0][k]],profile[0][2])
            self.face([(0,profile[-1][0],0),rows[-1][k],rows[-1][i]],profile[-1][2])

    def solid(self, coords, faces):
        center=tuple(sum(v[i] for v in coords)/len(coords) for i in range(3))
        for face,mat in faces:
            verts=[coords[i] for i in face]
            if dot(cross(sub(verts[1],verts[0]),sub(verts[2],verts[0])),sub(verts[0],center))<0:
                verts.reverse()
            self.face(verts,mat)

    def prism(self, footprint, lo,hi, mats):
        n=len(footprint)
        vs=[(x,y,z) for y in (lo,hi) for x,z in footprint]
        faces=[(list(range(n)),mats[0]),(list(range(n,2*n)),mats[1])]
        faces.extend(([i,(i+1)%n,(i+1)%n+n,i+n],mats[2]) for i in range(n))
        self.solid(vs,faces)

    def card(self, idx, depth):
        w,h=.069,.102
        a,b,c,d=(-w,-h,depth),(w,-h,depth),(w,h,depth),(-w,h,depth)
        e,f,g,i=(-w,-h,-depth),(w,-h,-depth),(w,h,-depth),(-w,h,-depth)
        def art(j):
            l=j*52+.5
            return [(l,68.5),(l+47,68.5),(l+47,1.5),(l,1.5)]
        self.face([a,b,c,d],4,art(idx));self.face([f,e,i,g],4,art(3))
        for q,m in [([a,d,i,e],1),([b,f,g,c],3),([c,g,i,d],4),([a,e,f,b],1)]:
            self.face(q,m)

    def native(self):
        return {"name":self.name,"origin":self.origin,"vertices":self.vertices,"faces":self.faces}


def author():
    atlas()
    can=Part("canister",(-12,5,0))
    can.ring([(-.110,.029,1),(-.105,.034,3),(-.096,.039,1),(-.087,.040,5),
              (-.072,.039,6),(-.061,.038,3),(-.058,.039,1),(.040,.039,2),(.046,.040,3),
              (.051,.040,6),(.074,.040,7),(.089,.035,6),(.101,.027,5),(.107,.013,8)],12)
    cell=Part("cell",(-7,5,0))
    cell.ring([(-.075,.026,1),(-.072,.031,3),(-.066,.031,0),(-.057,.029,6),
               (-.053,.031,1),(-.045,.031,5),(-.041,.030,6),(.025,.030,5),
               (.031,.032,0),(.044,.032,2),(.048,.029,3),(.056,.029,5),
               (.061,.025,0),(.068,.025,10),(.071,.020,11)],12)
    flyer=Part("flyer",(0,5,0))
    flyer.prism([(-.090,-.017),(.13,-.010),(.17,.002),(-.084,.019)],-.012,.012,(5,7,6))
    for s in (-1,1):
        flyer.prism([(-.078,s*.009),(.069,s*.008),(-.075,s*.114),(-.116,s*.102)],-.006,.006,(0,5,7))
        flyer.prism([(-.081,s*.034),(-.008,s*.022),(-.078,s*.086)],.0062,.010,(1,8,6))
        flyer.prism([(-.094,s*.015),(-.043,s*.013),(-.103,s*.045)],.014,.028,(1,5,1))
    flyer.prism([(-.016,-.010),(.069,-.006),(.084,.002),(-.011,.013)],.012,.023,(1,10,2))
    cards=[]
    for i,n in enumerate(("card_a","card_b","card_c","deck")):
        p=Part(n,(7+i*5,5,0))
        p.card(min(i,3),.008 if i==3 else .0016)
        cards.append(p)
    STAGE.mkdir(parents=True,exist_ok=True)
    data={"texture":"data:image/png;base64,"+base64.b64encode(TEX.read_bytes()).decode(),
          "parts":[p.native() for p in [can,cell,flyer,*cards]]}
    (STAGE/"kit.json").write_text(json.dumps(data,separators=(",",":")),encoding="utf-8")


def bake():
    model=json.loads(PROJECT.read_text(encoding="utf-8"))
    for part in model["elements"]:
        if part.get("type")!="mesh":continue
        out=[]
        for face in part["faces"].values():
            ids=face["vertices"]
            vs=[tuple(v/32 for v in part["vertices"][i]) for i in ids]
            normal=cross(sub(vs[1],vs[0]),sub(vs[2],vs[0]))
            ln=math.sqrt(dot(normal,normal))
            if ln<1e-10:continue
            normal=tuple(v/ln for v in normal)
            for i in ((0,1,2,2) if len(vs)==3 else (0,1,2,3)):
                u,v=face["uv"][ids[i]]
                bright=(v>=80 and int(u//4) in (10,11))
                out.append((*vs[i],u/W,v/H,*normal,bright))
        path=ASSETS/"geometry"/f"bat_{part['name']}.bin"
        with path.open("wb") as f:
            f.write(struct.pack(">II",0x44554554,len(out)))
            for row in out:f.write(struct.pack(">8fB",*row))
    print("Baked inspection props from the editable Blockbench project.")


if __name__=="__main__":
    if "--bake" in sys.argv:bake()
    else:author()
