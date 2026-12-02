"""Author Echo's independent Blockbench rig, paint its atlas and bake its rigid flight batches."""
import base64
import io
import json
import math
import struct
import uuid
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/apexduet"
SOURCE = ROOT.parent / "Vantage-Echo.bbmodel"
SIZE, REST_Y = 128, 8
BONES = {
    "body": (None, (0, 0, 0)), "head": ("body", (0, .58, 1.05)), "tail": ("body", (0, -.14, -2.10)),
    "wing_l": ("body", (-.88, .12, 0)), "wrist_l": ("wing_l", (-5.30, .62, 0)),
    "wing_r": ("body", (.88, .12, 0)), "wrist_r": ("wing_r", (5.30, .62, 0)),
}
TILES = {"fur": (1, 1, 30, 26), "cream": (33, 1, 62, 26), "cheek": (65, 1, 93, 26),
         "iris": (96, 1, 126, 30), "pinna": (1, 30, 31, 74), "nose": (34, 30, 61, 49),
         "skin": (65, 30, 83, 49), "bone": (86, 33, 101, 48), "tip": (104, 33, 119, 49),
         "mouth": (33, 52, 46, 62), "tooth": (49, 52, 61, 62), "white": (65, 52, 83, 62),
         "wing_top": (1, 77, 125, 100), "wing_under": (1, 103, 125, 126)}
PARTS = []
VERTEX = struct.Struct(">8fB")


def uid(s):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "apexduet:vantage/echo/" + s))


def mix(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def minus(a, b):
    return tuple(x-y for x, y in zip(a, b))


def dot(a, b):
    return sum(x*y for x, y in zip(a, b))


def cross(a, b):
    return (a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])


def norm(a):
    d = math.hypot(*a)
    return tuple(x/d for x in a)


def add(a, b, k=1):
    return tuple(x + k*y for x, y in zip(a, b))


def mm(p):
    return [round(p[0], 5), round(p[1] + REST_Y, 5), round(p[2], 5)]


def uv(tile, xy):
    a, b, x, y = TILES[tile]
    return [round(a+.5+(x-a)*max(0, min(1, xy[0])), 4), round(b+.5+(y-b)*max(0, min(1, xy[1])), 4)]


def atlas():
    im = Image.new("RGB", (SIZE, SIZE), "#c4a7a5")

    def paint(tile, upper, lower):
        x, y, X, Y = TILES[tile]
        colors = tuple(tuple(bytes.fromhex(s)) for s in (upper, lower))
        for v in range(y-1, Y+2):
            t = min(1, max(0, (v-y)/(Y-y)))
            c = tuple(round(n) for n in mix(*colors, t))
            ImageDraw.Draw(im).line((x-1, v, X+1, v), fill=c)
        return x, y, X, Y

    for tile, top, base, shade, shine in (
            ("fur", "fffdf0", "c7c7c3", "#bbbcb9", "#fffff4"),
            ("cream", "eeeadc", "b8aba5", "#b9ada5", "#f5efe2"),
            ("cheek", "fffaed", "e0d9cf", "#ddd8ce", "#fffff4")):
        x, y, X, Y = paint(tile, top, base)
        d = ImageDraw.Draw(im)
        for row in range(3):
            for col in range(4):
                a, b = x+col*7+((row*3+col*2)%4), y+row*7+((row+col*3)%4)+1
                if a+4 <= X and b+4 <= Y:
                    d.line((a, b, a+2, b+3), fill=shade)
                    d.line((a+2, b, a+4, b+2), fill=shine)

    x, y, X, Y = paint("pinna", "9e626f", "ac7180")
    for v in range(y, Y+1):
        for u in range(x, X+1):
            s, t = (u-x)/(X-x), (v-y)/(Y-y)
            center = 1-abs(s*2-1)
            c = tuple(round(n) for n in mix((220, 162, 161), (135, 77, 93), .25+.62*center+.10*(1-t)))
            im.putpixel((u, v), c)
    d = ImageDraw.Draw(im)
    for y0 in [35, 41, 48, 56, 64, 71]:
        d.line([(3, y0-3), (7, y0-2), (11, y0+1), (15, y0+2)], fill="#efbdaf")
        d.line([(13, y0+2), (19, y0), (24, y0-3), (28, y0-4)], fill="#ce9699")
        d.line([(5, y0), (11, y0+2), (14, y0+3)], fill="#8e5868")
    x, y, X, Y = paint("iris", "243739", "314237")
    for v in range(y, Y+1):
        for u in range(x, X+1):
            a, b = (u-(x+X)/2)/((X-x)*.48), (v-(y+Y)/2)/((Y-y)*.48)
            r = math.hypot(a, b)
            if r < .92:
                if r < .46:
                    c = (25, 38, 36)
                elif r < .56:
                    c = (123, 157, 106)
                else:
                    spokes = .5 + .5*math.sin(math.atan2(b, a)*19)
                    c = tuple(round(n) for n in mix((58, 116, 91), (174, 211, 145),
                                                .34+.35*b+.12*spokes+.15*(.85-r)))
                im.putpixel((u, v), c)
    d = ImageDraw.Draw(im)
    d.ellipse((102, 5, 108, 11), fill="#ffffef")
    d.rectangle((116, 20, 117, 21), fill="#bfd9b3")
    x, y, X, Y = paint("nose", "eba6a3", "bb7982")
    for xx in [x+7, X-7]:
        d.ellipse((xx-3, y+6, xx+3, y+13), fill="#9b5d66")
        d.ellipse((xx-2, y+7, xx+2, y+11), fill="#513943")
        d.line((xx-2, y+5, xx+1, y+5), fill="#f3c1b5")
    d.line((47, 42, 47, 48), fill="#aa6775")
    paint("skin", "f8c9b9", "c68a91")
    paint("bone", "f1dbd0", "d2a5a5")
    paint("tip", "d2c2b9", "927f85")
    paint("mouth", "76585f", "9d7075")
    paint("tooth", "fff9df", "d4c4ab")
    paint("white", "fffdf3", "ece5d9")
    for tile, pink, cream, vein in (("wing_top", (201, 140, 142), (246, 215, 197), (180, 119, 126)),
                                    ("wing_under", (180, 122, 129), (232, 185, 174), (161, 108, 120))):
        x, y, X, Y = TILES[tile]
        for v in range(y-1, Y+2):
            for u in range(x-1, X+2):
                s, t = (u-x)/(X-x), (v-y)/(Y-y)
                c = mix(pink, cream, max(0, min(1, .58-.38*t+.11*s+.10*math.sin(22*s+3*t))))
                im.putpixel((u, v), tuple(round(n) for n in c))
        for a, b in [(12, 25), (30, 35), (51, 55), (68, 77), (84, 96), (100, 114)]:
            d.line([(x+a, y+3), (x+(a+b)//2, y+11), (x+b, Y-1)], fill=tuple(round(n) for n in mix(vein, cream, .4)))
            d.line((x+(a+b)//2, y+11, x+b+4, y+16), fill=tuple(round(n) for n in mix(vein, cream, .53)))
    return im


class Part:
    def __init__(self, group, name):
        self.group, self.name = group, name
        self.v, self.f, self.lookup = [], [], {}
        PARTS.append(self)

    def vert(self, p):
        k = tuple(round(v, 5) for v in p)
        if k not in self.lookup:
            self.lookup[k] = len(self.v)
            self.v.append(k)
        return self.lookup[k]

    def face(self, pts, tile, hint, st=None):
        n = cross(minus(pts[1], pts[0]), minus(pts[2], pts[0]))
        if math.hypot(*n) < .000001:
            raise ValueError((self.name, pts))
        if st is None:
            st = [(0, 1), (1, 1), (1, 0), (0, 0)][:len(pts)]
        if dot(n, hint) < 0:
            pts, st = list(reversed(pts)), list(reversed(st))
        self.f.append(([self.vert(p) for p in pts], [uv(tile, p) for p in st]))

    def bb(self):
        return {"type": "mesh", "name": self.name, "uuid": uid(self.name), "origin": [0, 0, 0],
                "vertices": {str(i): mm(p) for i, p in enumerate(self.v)}, "faces": {
                    str(i): {"vertices": list(map(str, idx)), "uv": {str(v): u for v, u in zip(idx, uvs)}, "texture": 0}
                    for i, (idx, uvs) in enumerate(self.f)}, "visibility": True, "export": True}


def loft_z(part, stations, sides, tiles):
    rows = []
    for x, y, z, rx, ry in stations:
        rows.append([(x+rx*math.cos((i+.5)*math.tau/sides),
                      y+ry*math.sin((i+.5)*math.tau/sides), z) for i in range(sides)])
    for j in range(len(rows)-1):
        origin = mix(stations[j][:3], stations[j+1][:3], .5)
        for i in range(sides):
            k = (i+1) % sides
            pts = [rows[j][i], rows[j][k], rows[j+1][k], rows[j+1][i]]
            mid = mix(pts[0], pts[2], .5)
            tex = tiles(mid, i, j) if callable(tiles) else tiles
            part.face(pts, tex, (mid[0]-origin[0], mid[1]-origin[1], 0),
                      [(i/sides, 1-j/(len(rows)-1)), ((i+1)/sides, 1-j/(len(rows)-1)),
                       ((i+1)/sides, 1-(j+1)/(len(rows)-1)), (i/sides, 1-(j+1)/(len(rows)-1))])
    for j, s in [(0, -1), (-1, 1)]:
        p = stations[j][:3]
        for i, pt in enumerate(rows[j]):
            after = rows[j][(i+1) % sides]
            tile = tiles(p, i, j) if callable(tiles) else tiles
            part.face([p, pt, after], tile, (0, 0, s))


def sweep(part, path, radii, tiles, n=6, caps=True):
    rows = []
    for i, p in enumerate(path):
        direction = norm(minus(path[min(i+1, len(path)-1)], path[max(0, i-1)]))
        seed = (0, 1, 0) if abs(direction[1]) < .88 else (0, 0, 1)
        # Reuse the previous section's tangent frame to keep curved claws and tufts untwisted.
        if i:
            seed = normal
        normal = norm(add(seed, direction, -dot(seed, direction)))
        tangent = cross(direction, normal)
        r = radii[i]
        rows.append([add(add(p, normal, r*math.cos(k*math.tau/n)), tangent, r*math.sin(k*math.tau/n)) for k in range(n)])
    for i in range(len(rows)-1):
        for j in range(n):
            k = (j+1) % n
            pts = [rows[i][j], rows[i+1][j], rows[i+1][k], rows[i][k]]
            part.face(pts, tiles[i] if isinstance(tiles, list) else tiles,
                      minus(mix(pts[0], pts[2], .5), mix(path[i], path[i+1], .5)))
    if caps:
        for j in [0, -1]:
            hint = minus(path[j], path[1 if j == 0 else -2])
            tile = tiles[j] if isinstance(tiles, list) else tiles
            for k in range(n):
                part.face([path[j], rows[j][k], rows[j][(k+1)%n]], tile, hint)


def tuft(part, root, mid, tip, width, tile="cheek", cross_width=None):
    axis = norm(minus(tip, root))
    direction = norm(cross(axis, (0, 0, 1) if abs(axis[2]) < .9 else (0, 1, 0)))
    other = cross(axis, direction)
    ring = [add(add(mid, direction, width*math.cos(i*math.pi/2)), other,
                (cross_width if cross_width is not None else width*.59)*math.sin(i*math.pi/2)) for i in range(4)]
    for i in range(4):
        j = (i+1)%4
        hint = minus(mix(ring[i], ring[j], .5), mid)
        part.face([root, ring[i], ring[j]], tile, hint)
        part.face([ring[j], ring[i], tip], tile, hint)


def make_face():
    head = Part("head", "Crown and rounded cheeks")
    loft_z(head, [(0,.56,.96,.7,.67), (0,.77,1.42,1.25,1.12), (0,.78,2.12,1.58,1.32),
                 (0,.68,2.82,1.54,1.15), (0,.55,3.28,1.30,.89), (0,.46,3.70,.81,.53),
                 (0,.42,3.81,.35,.28)], 12, lambda pos,i,j:"cheek" if j >= 3 or pos[1] < .3 else "fur")
    beard = Part("head", "Temple wisps and forehead guard hairs")
    for sign in [-1, 1]:
        for i, (root,tip) in enumerate([((1.11,.85,2.05),(1.86,.98,1.45)), ((1.21,.6,1.98),(1.83,.43,1.34)),
                         ((1.12,.28,2.02),(1.62,.02,1.53)), ((.51,1.72,1.75),(.61,2.34,1.20))]):
            r,t = [(a*sign,b,c) for a,b,c in (root,tip)]
            tuft(beard,r,mix(r,t,.45),t,.22 if i<3 else .16)
        eye = Part("head", ("Left" if sign < 0 else "Right") + " jade eye and dark limbal rim")
        center=(.92*sign,.83,3.455)
        normal=norm((.41*sign,.12,.90))
        east=norm((normal[2],0,-normal[0]))
        north=cross(normal,east)
        rows=[]
        for radius,rise in [(1,-.07),(.91,.11),(.53,.20)]:
            ring=[]
            for i in range(12):
                a=i*math.tau/12
                xf,yf=math.cos(a)*radius,math.sin(a)*radius
                pt=add(add(add(center,east,.60*xf),north,.57*yf+.05*xf*sign),normal,rise)
                ring.append((pt,(.5+.5*xf,.5-.5*yf)))
            rows.append(ring)
        for a,b in zip(rows,rows[1:]):
            for i in range(12):
                k=(i+1)%12
                ps=[a[i],a[k],b[k],b[i]]
                eye.face([p[0] for p in ps],"iris",normal,[p[1] for p in ps])
        for i in range(12):
            a,b=rows[-1][i],rows[-1][(i+1)%12]
            eye.face([a[0],b[0],add(center,normal,.218)],"iris",normal,[a[1],b[1],(.5,.5)])
    nose=Part("head","Broad rose nose with paired nostrils")
    rim=[(-.60,.82),(-.59,1.05),(-.34,1.17),(-.10,1.07),(.10,1.07),(.34,1.17),
         (.59,1.05),(.60,.82),(.35,.66),(0,.60),(-.35,.66)]
    ring=[(x,y,3.86+.09*(1-abs(x)/.65)) for x,y in rim]
    for i,pt in enumerate(ring):
        end=ring[(i+1)%len(ring)]
        tip=(0,.86,4.17)
        UV=lambda p: (.5+p[0]/1.24,1-(p[1]-.60)/.58)
        nose.face([pt,end,tip],"nose",(0,.1,1),[UV(pt),UV(end),UV(tip)])
        run=[pt,end,(end[0]*.91,end[1],end[2]-.35),(pt[0]*.91,pt[1],pt[2]-.35)]
        nose.face(run,"skin",(pt[0],pt[1]-.86,0))
    mouth=Part("head","Muzzle, smile and tiny canines")
    for sign in [-1,1]:
        crease=[(0,.49,3.817),(.27*sign,.40,3.797),(.53*sign,.41,3.724),(.77*sign,.54,3.62)]
        sweep(mouth,crease,[.030,.055,.043,.017],"mouth",4,False)
        tuft(mouth,(.46*sign,.43,3.695),(.46*sign,.375,3.71),(.46*sign,.22,3.72),.058,"tooth")


def make_ear(sign):
    side="L" if sign<0 else "R"
    ear=Part("head", "Long ribbed pinna "+side)
    axis=(.86*sign,-.50,0)
    base=[(.83,1.43,2.19,.28),(1.13,2.00,2.10,.51),(1.57,2.78,1.93,.55),
          (1.96,3.58,1.74,.46),(2.21,4.25,1.58,.28),(2.36,4.72,1.47,.115),(2.40,4.98,1.39,.024)]
    sections=[]
    for x,y,z,w in base:
        center=(sign*x,y,z)
        sections.append([add(add(center,axis,s*w),(0,0,1),d*w) for s,d in
                         [(-1,0),(-.78,.45),(0,-.16),(.78,.45),(1,0),(0,-.55)]])
    span=[0,.08,.50,.92,1]
    for j in range(len(sections)-1):
        a,b=sections[j],sections[j+1]
        for i in range(6):
            k=(i+1)%6
            ps=[a[i],a[k],b[k],b[i]]
            front=i<4
            tile="pinna" if i in [1,2] else "white" if i in [0,3] else "fur"
            st=None
            if i in [1,2]:
                st=[(span[i],1-j/6),(span[k],1-j/6),(span[k],1-(j+1)/6),(span[i],1-(j+1)/6)]
            ear.face(ps,tile,(0,0,1 if front else -1),st)
    for root,tip,thick in [((2.25,4.44,1.56),(2.51,5.16,1.28),.13),
                           ((2.13,4.32,1.49),(2.13,4.94,1.16),.095)]:
        r,t=[(x*sign,y,z) for x,y,z in (root,tip)]
        tuft(ear,r,mix(r,t,.36),t,thick,"white")


def wing(sign):
    side="l" if sign < 0 else "r"
    root,wrist="wing_"+side, "wrist_"+side
    s,e,w=(.88,.12,1.15),(2.75,.33,1.45),(5.30,.62,2.34)
    a,b,c,d=(6.92,.66,2.39),(9.11,.39,1.84),(10.72,.01,.90),(11.72,-.35,-.38)
    t1,h1,k1=(9.82,-.12,-.44),(9.09,-.22,-.93),(8.62,-.52,-2.10)
    h2,k2=(7.54,-.29,-1.49),(6.55,-.56,-2.59)
    seam, e2, k3,h3,foot=(5.30,.62,-1.43),(4.27,.23,-1.44),(3.31,-.28,-2.57),(2.32,-.14,-1.73),(.88,.12,-2.04)
    reflect=lambda v:(sign*v[0],v[1],v[2])

    def membrane(group,label,edge,crease):
        part=Part(group,label+" "+side.upper())
        def uvwing(p):return (abs(p[0])/11.85,(2.55-p[2])/5.25)
        for top,mat in [(1,"wing_top"),(-1,"wing_under")]:
            def point(p):
                # Both sets of hinge vertices share exactly the same line before either wingtip turns.
                thick=0 if abs(p[0]-5.30)<.00001 else .028
                return reflect((p[0],p[1]+top*thick,p[2]))
            center=point(w)
            mid=[]
            for i,v in enumerate(edge):
                q=mix(w,v,.515)
                mid.append(point((q[0],q[1]+crease[i],q[2])))
            for i in range(len(edge)-1):
                v,u=point(edge[i]),point(edge[i+1])
                for poly in ([center,mid[i],mid[i+1]],[mid[i],v,u,mid[i+1]]):
                    part.face(poly,mat,(0,top,0),[uvwing(p) for p in poly])
        return part

    membrane(root,"Scalloped inner wing membrane",[e,s,foot,h3,k3,e2,seam],[.045,.14,.27,.25,.15,.15,0])
    membrane(wrist,"Tapered finger wing membrane",[a,b,c,d,t1,h1,k1,h2,k2,seam],
             [.035,.085,.12,.04,.18,.18,.055,.15,.06,0])
    front=Part(root,"Furred arm and tapered wrist "+side.upper())
    sweep(front,list(map(reflect,[s,e,(3.82,.48,1.94),w])),[.34,.27,.20,.135],["fur","fur","bone"],7,False)
    hand=Part(wrist,"Leading edge, wing fingers and hooked thumb "+side.upper())
    sweep(hand,list(map(reflect,[w,a,b,c,d])),[.17,.127,.10,.059,.013],"bone",5,False)
    for end,rad in [(k1,.124),(k2,.13)]:
        m=mix(w,end,.60)
        sweep(hand,list(map(reflect,[w,(m[0],m[1]+.11,m[2]),end])),[rad,rad*.66,.019],"bone",5,False)
    m=mix(w,k3,.53)
    sweep(front,list(map(reflect,[w,(m[0],m[1]+.11,m[2]),k3])),[.15,.10,.024],"bone",5,False)
    # Leave the exact hinge free of overlapping tube end caps.
    for delta,zdelta in [(.0,0),(.20,-.17)]:
        sweep(hand,list(map(reflect,[(5.18+delta,.59,2.12+zdelta),(5.30+delta,.68,2.57+zdelta),
                        (5.43+delta,.51,2.79+zdelta),(5.49+delta,.32,2.76+zdelta)])),
                        [.10,.095,.055,.012],["skin","bone","tip"],5,False)


def build():
    torso=Part("body","Soft white mantle and belly")
    loft_z(torso, [(0,-.17,-2.5,.42,.5),(0,-.17,-2.08,.94,.84),(0,-.03,-1.20,1.16,1.05),
            (0,.06,-.08,1.30,1.10),(0,.23,.76,1.17,1.15),(0,.54,1.50,.89,.79)],10,
           lambda pos,i,j: "cream" if pos[1]<.03 else "fur")
    tail=Part("tail","Pale tail and long curved brush")
    path=[(0,-.14,-2.09),(.11,-.39,-2.89),(.28,-.65,-3.74),(.14,-.71,-4.49),
          (-.27,-.62,-5.15),(-.68,-.23,-5.65),(-1.02,.24,-6.04),(-1.14,.64,-6.33)]
    sweep(tail,path,[.22,.16,.125,.115,.105,.095,.09,.085],"cream",7,False)
    sweep(tail,[path[-2],path[-1],(-.98,1.04,-6.68),(-.55,1.44,-6.94),(-.29,1.68,-7.04)],
          [.095,.24,.34,.23,.025],["cream","fur","fur","white"],7)
    for i in range(3):
        r=(-1.10+(i-1)*.11,.81+(i%2)*.13,-6.4)
        t=(-.48+(i-1)*.20,1.61+(i%2)*.1,-7.07+i*.07)
        tuft(tail,r,mix(r,t,.62),t,.112,"white")
    make_face()
    for sign in [-1,1]:
        make_ear(sign)
        wing(sign)
        feet=Part("body","Tucked hind foot and claws "+("L" if sign<0 else "R"))
        mirror=lambda p:(sign*p[0],p[1],p[2])
        sweep(feet,list(map(mirror,[(.68,-.40,-1.50),(.96,-.82,-1.82),(1.09,-1.20,-1.66),
              (1.09,-1.50,-2.17)])),[.34,.33,.24,.16],["cream","fur","skin"],7,False)
        for i in [-1,0,1]:
            sweep(feet,list(map(mirror,[(1.08+i*.095,-1.43,-2.07),(1.10+i*.145,-1.64,-2.28),
                    (1.11+i*.185,-1.68,-2.54),(1.12+i*.16,-1.54,-2.63)])),
                    [.08,.072,.051,.009],["skin","skin","tip"],5,False)


CLIPS=[("Hover",10,(47,-21,-11,.34)),("Fly",12,(36,-15,3,.17)),("Recall",8,(50,-24,8,.19))]
SAMPLES=16


def pose(group,u,style):
    theta=math.tau*u
    amp, fold, pitch, bob = style
    stroke=math.sin(theta+.19*math.sin(theta-.35))
    response=math.sin(theta-.74+.16*math.sin(theta-.80))
    if group=="body":
        return (0,-bob*math.sin(theta-.9),0,pitch+2.3*math.sin(theta-.55),0,0)
    if group=="head":
        return (0,0,0,-pitch*.71-2.1*math.sin(theta-.67),0,0)
    if group=="tail":
        return (0,0,0,7*math.sin(theta-1.32),4*math.cos(theta-.80),0)
    sign=-1 if group.endswith("_l") else 1
    if group.startswith("wing"):
        return (0,0,0,0,0,sign*(amp*stroke+8))
    return (0,0,0,0,0,sign*(fold*response-8))


def author():
    build()
    image=io.BytesIO()
    atlas().save(image,"PNG")
    texture={"name":"vantage_echo.png","id":"0","uuid":uid("atlas"),"width":SIZE,"height":SIZE,
             "uv_width":SIZE,"uv_height":SIZE,"render_mode":"default","render_sides":"front",
             "internal":True,"source":"data:image/png;base64,"+base64.b64encode(image.getvalue()).decode()}
    def children(group):
        return [{"uuid":uid(k),"isOpen":False,"children":children(k)} for k,(parent,_) in BONES.items() if parent==group
                ]+[uid(p.name) for p in PARTS if p.group==group]
    groups=[{"name":k,"uuid":uid(k),"origin":mm(v[1]),"rotation":[0,0,0],"visibility":True,"export":True,
             "color":i,"children":[]} for i,(k,v) in enumerate(BONES.items())]
    anims=[]
    for name,ticks,style in CLIPS:
        tracks={}
        for group in BONES:
            frames=[]
            for channel,start in [("position",0),("rotation",3)]:
                values=[tuple(round(x,5) for x in pose(group,(j%SAMPLES)/SAMPLES,style)[start:start+3])
                        for j in range(SAMPLES+1)]
                if not any(any(v) for v in values):
                    continue
                for j,v in enumerate(values):
                    frames.append({"channel":channel,"data_points":[dict(zip("xyz",map(str,v)))],
                                   "uuid":uid(f"{name}/{group}/{channel}/{j}"),
                                   "time":round(j*ticks/(SAMPLES*20),7),"color":-1,"interpolation":"linear"})
            tracks[uid(group)]={"type":"bone","name":group,"keyframes":frames}
        anims.append({"name":name,"uuid":uid(name),"loop":"loop","length":ticks/20,"snapping":160,"animators":tracks})
    model={"meta":{"format_version":"5.0","model_format":"free","box_uv":False},"name":"Vantage - Echo",
           "model_identifier":"vantage_echo","resolution":{"width":SIZE,"height":SIZE},"textures":[texture],
           "groups":groups,"elements":[p.bb() for p in PARTS],"outliner":children(None),"animations":anims}
    SOURCE.write_text(json.dumps(model,separators=(",",":")),encoding="utf-8")


def bake():
    model=json.loads(SOURCE.read_bytes())
    tex=model["textures"][0]
    width,height=tex["uv_width"],tex["uv_height"]
    (ASSETS/"textures/item/vantage_echo.png").write_bytes(base64.b64decode(tex["source"].split(",",1)[1]))
    bones={g["uuid"]:g for g in model["groups"]}
    elems={e["uuid"]:e for e in model["elements"]}
    bind=[]; index={}
    geometry=ASSETS/"geometry"

    def visit(node,parent):
        g=bones[node["uuid"]]
        name=g["name"]; idx=len(bind)
        if name not in BONES or parent>=idx: raise ValueError(name)
        bind.append((g,parent)); index[g["uuid"]]=idx
        data=bytearray()
        for child in node["children"]:
            if not isinstance(child,str): continue
            el=elems[child]
            if any(el["rotation"] if "rotation" in el else (0,0,0)) or any(el["origin"]): raise ValueError(el["name"])
            for face in el["faces"].values():
                keys=face["vertices"]
                if len(keys) not in (3,4) or face["texture"]!=0:raise ValueError(el["name"])
                a,b,c=[el["vertices"][k] for k in keys[:3]]
                n=norm(cross(minus(b,a),minus(c,a)))
                for k in keys if len(keys)==4 else [*keys,keys[-1]]:
                    x,y,z=el["vertices"][k];u,v=face["uv"][k]
                    data.extend(VERTEX.pack(x/16,(y-REST_Y)/16,z/16,u/width,v/height,*n,0))
        count=len(data)//VERTEX.size
        if not count:raise ValueError("No visible geometry in "+name)
        (geometry/("echo_"+name+".bin")).write_bytes(struct.pack(">II",0x44554554,count)+data)
        for child in node["children"]:
            if not isinstance(child,str):visit(child,idx)

    visit(model["outliner"][0],-1)
    rig=bytearray(struct.pack(">II",0x4543484f,len(bind)))
    for group,parent in bind:
        x,y,z=group["origin"]
        name=group["name"].encode("ascii")
        rig+=struct.pack(">i3fH",parent,x/16,(y-REST_Y)/16,z/16,len(name))+name
    rig.extend(struct.pack(">I",len(model["animations"])))
    for anim in model["animations"]:
        rig.extend(struct.pack(">fI",anim["length"]*20,SAMPLES))
        for frame in range(SAMPLES+1):
            for group,parent in bind:
                data=[0.]*6
                for key in anim["animators"][group["uuid"]]["keyframes"]:
                    if round(key["time"]*SAMPLES/anim["length"])!=frame:continue
                    off=0 if key["channel"]=="position" else 3
                    data[off:off+3]=[float(key["data_points"][0][k])/(16 if off==0 else 1) for k in "xyz"]
                rig.extend(struct.pack(">6f",*data))
    (geometry/"echo_flight.bin").write_bytes(rig)
    print(f"Echo: {len(elems)} editable meshes, {sum(len(el['faces']) for el in elems.values())} faces, "
          f"{len(bind)} rigid batches, {len(model['animations'])} unbaked clips, {width}x{height} atlas")


if __name__=="__main__":
    import argparse
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--author",action="store_true",help="regenerate the editable authored source before export")
    if cli.parse_args().author:
        author()
    bake()
