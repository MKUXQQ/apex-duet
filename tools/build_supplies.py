"""Author editable healing supplies in Blockbench via its native mesh, texture and animation tools.

Default: re-bake the existing .bbmodels without opening the editor.
--author: create NEW Blockbench tabs, export them, then reselect the initially active tab.
"""
import argparse
import base64
import io
import json
import math
from pathlib import Path
import struct
import sys

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[1]
MODELS = ROOT.parent / "Supply-Models"
ASSETS = ROOT / "src/main/resources/assets/apexduet"
TOOLS = Path.home() / ".codex/skills/minecraft-modeling-item/scripts"
SIZE = 128
NAMES = {"shield_cell": "Shield-Cell", "shield_battery": "Shield-Battery",
         "syringe": "Syringe", "med_kit": "Med-Kit"}
SECONDS = {"shield_cell": 2.5, "shield_battery": 5.0, "syringe": 4.0, "med_kit": 8.0}
COLOR = {
    "steel": "#999fa1", "metal": "#5d696e", "black": "#252d32", "pearl": "#e0e2d9",
    "red": "#b93b31", "redlit": "#e75c42", "wine": "#702a29", "amber": "#e5a34c",
    "copper": "#be8052", "gold": "#f4d194", "blue": "#30619a", "navy": "#253c58",
    "cyan": "#82eaf0", "ice": "#c8fcff", "mint": "#7fc8a4", "white": "#f8f5e9",
}
TILES = {"wrap": (0, 0, 128, 30), "grip": (0, 32, 30, 47), "silver": (32, 32, 64, 47),
         "tape": (66, 32, 97, 47), "meter": (99, 32, 125, 47), "case": (0, 50, 53, 79),
         "casewall": (55, 50, 86, 78), "cap": (89, 50, 119, 79),
         "drug": (0, 82, 96, 96), "inject": (98, 83, 125, 96)}
for idx, key in enumerate(COLOR):
    TILES[key] = (8*idx, 105, 8*idx+7, 112)


def atlas():
    im = Image.new("RGB", (SIZE, SIZE), COLOR["black"])
    d = ImageDraw.Draw(im)
    def rect(box, color):
        d.rectangle(box, fill=COLOR.get(color,color))
    def line(point, color, w=1):
        d.line(point, fill=COLOR.get(color,color), width=w)
    def cross(x, y, w, color):
        rect((x-w,y-3*w,x+w,y+3*w), color)
        rect((x-3*w,y-w,x+3*w,y+w), color)
    for key,value in COLOR.items():
        rect(TILES[key],value)
    rect(TILES["wrap"], "blue")
    for x in (0, 32, 64, 96):
        rect((x,0,x+1,29), "navy")
        rect((x+2,1,x+2,28), "#51759a")
        rect((x+5,2,x+25,3), "#7499bc")
        rect((x+4,25,x+27,29), "#294d71")
        line([(x+23,27),(x+26,24),(x+30,24)], "#598aa8")
        d.polygon([(x+5,6),(x+22,6),(x+24,8),(x+24,19),(x+19,22),(x+5,22)], fill="#25415a")
        d.polygon([(x+9,8),(x+15,8),(x+12,12),(x+17,12),(x+11,19),(x+12,15),(x+8,15)], fill="#c9eeeb")
        line([(x+19,9),(x+21,9)], "cyan"); line([(x+18,12),(x+21,12)], "#729caa")
        line([(x+18,14),(x+20,14)], "#729caa")
    rect(TILES["grip"], "black")
    for x in range(1, 30, 4):
        line([(x,34),(x,44)], "#465158"); line([(x+1,34),(x+1,44)], "#657175")
    rect(TILES["silver"], "pearl")
    rect((32,34,64,35), "white"); rect((32,44,64,47), "#b8bebd")
    for x in [36,55]:
        rect((x,40,x+3,41), "#a6b4b5")
    rect(TILES["tape"], "amber")
    for x in range(69,96,6): line([(x,37),(x-3,42)], "#3f4646", 2)
    rect(TILES["meter"], "#223a40")
    for x in range(102,124,5):
        rect((x,35,x+2,42), "cyan" if x<118 else "steel")
    rect(TILES["case"], "red")
    d.polygon([(0,51),(41,51),(52,61),(52,77),(0,77)],fill="#ca4839")
    d.polygon([(29,51),(42,51),(52,60),(52,67)],fill="#e5e4da")
    d.polygon([(0,69),(8,77),(14,77),(0,64)],fill="#e7e5db")
    d.ellipse((8,52,33,75),fill="#ebebde")
    cross(20,64,2,"red")
    rect((35,66,47,68),"wine"); rect((35,71,44,71),"pearl")
    for x in [2,48]:
        for y in [52,75]: rect((x,y,x+1,y+1),"metal")
    rect(TILES["casewall"],"pearl")
    rect((55,71,86,74),"steel"); rect((55,77,86,78),"metal")
    for x in range(58,85,4):
        rect((x,55,x+1,63),"metal")
    rect(TILES["cap"],"steel")
    d.ellipse((91,52,117,77),fill="#6d7779"); d.ellipse((94,55,114,74),outline="#b5bdbf",width=2)
    d.ellipse((98,58,111,71),fill="#39464a")
    for x,y in [(95,57),(112,57),(95,71),(112,71)]: rect((x,y,x+1,y+1),"black")
    rect(TILES["drug"],"pearl")
    rect((0,83,96,84),"white"); rect((0,91,96,94),"redlit")
    for x in (0,32,64):
        rect((x+2,83,x+3,95),"metal")
        rect((x+9,85,x+22,89),"red")
        cross(x+15,87,1,"white")
        for xx in (25,27,29):line([(x+xx,84),(x+xx,88 if xx==29 else 86)],"metal")
    rect(TILES["inject"],"#739c9c")
    rect((99,85,123,86),"ice"); rect((100,93,123,95),"mint")
    for x in range(103,122,4):line([(x,87),(x,90 if x%2 else 92)],"navy")
    return im.convert("RGBA")


def uvs(tile, count=4, segment=None, spans=None):
    a,b,c,d=TILES[tile]
    a,b,c,d=a+.5,b+.5,c-.5,d-.5
    if segment is not None:
        i,n=segment
        a,c=a+(c-a)*i/n, a+(c-a)*(i+1)/n
    if spans: return [[a+s*(c-a), b+t*(d-b)] for s,t in spans]
    return [[a,d],[a,b],[c,b],[c,d]][:count]


class Part:
    def __init__(self, group, name):
        self.group,self.name = group,name
        self.vertices=[]; self.faces=[]; self.uv=[]

    def vert(self,p):
        self.vertices.append([round(coord,5) for coord in p])
        return len(self.vertices)-1

    def face(self,f,uv):
        self.faces.append(f); self.uv.append(uv)


def lathe(name, group, rings, n=12, x=0, z=0, ends=(None,None)):
    """ring=(y,radius,material towards the next ring); wrap tiles run around the entire shell."""
    part=Part(group,name)
    rings_v=[[part.vert((x+r*math.cos((i+.5)*math.tau/n), y, z+r*math.sin((i+.5)*math.tau/n)))
              for i in range(n)] for y,r,_ in rings]
    for j in range(len(rings)-1):
        tile=rings[j][2]
        for i in range(n):
            k=(i+1)%n
            part.face([rings_v[j][i],rings_v[j+1][i],rings_v[j+1][k],rings_v[j][k]],
                      uvs(tile,segment=(i,n) if tile in ("wrap","drug") else None))
    for idx,material in enumerate(ends):
        if not material:continue
        j=0 if idx==0 else -1
        y,r,_=rings[j]; center=part.vert((x,y,z))
        for i in range(n):
            k=(i+1)%n
            f=[center,rings_v[j][i],rings_v[j][k]]
            if idx==1:f.reverse()
            spans=[(.5+(part.vertices[v][0]-x)/(2*r),.5+(part.vertices[v][2]-z)/(2*r)) for v in f]
            part.face(f,uvs(material,spans=spans))
    return part


def box(name,group,lo,hi,material,labels=None):
    x,y,z=lo; X,Y,Z=hi
    part=Part(group,name)
    for point in [(x,y,z),(X,y,z),(X,Y,z),(x,Y,z),(x,y,Z),(X,y,Z),(X,Y,Z),(x,Y,Z)]:
        part.vert(point)
    labels=labels or {}
    for key,vertices in [("north",[0,3,2,1]),("south",[5,6,7,4]),("east",[1,2,6,5]),
                         ("west",[4,7,3,0]),("up",[3,7,6,2]),("down",[4,0,1,5])]:
        part.face(vertices,uvs(labels.get(key,material)))
    return part


def case(name,group,x,z,bottom,top,cut,side,cap):
    p=Part(group,name)
    contour=[(-x+cut,-z),(x-cut,-z),(x,-z+cut),(x,z-cut),(x-cut,z),(-x+cut,z),(-x,z-cut),(-x,-z+cut)]
    for y in (bottom,top):
        for xx,zz in contour:p.vert((xx,y,zz))
    for i in range(8):
        k=(i+1)%8
        p.face([i,8+i,8+k,k],uvs(side))
    for start,end,material in [(0,False,side),(8,True,cap)]:
        center=p.vert((0,top if end else bottom,0))
        for i in range(8):
            k=(i+1)%8
            face=[center,start+i,start+k]
            if end:face.reverse()
            spans=[(.5+p.vertices[v][0]/(2*x),.5+p.vertices[v][2]/(2*z)) for v in face]
            p.face(face,uvs(material,spans=spans))
    return p


def supply_parts(kind):
    P=[]; B="body"; M="mechanism"; T="tool"
    if kind in ("shield_cell","shield_battery"):
        large=kind=="shield_battery"
        r=3.65 if large else 3.05; base=-6.8 if large else -4.2; top=5.15 if large else 2.6
        P.append(lathe("Insulated wrapper",B,[(base+.88,r,"wrap"),(top-1.1,r,"blue"),(top-.92,r-.19,"blue")]))
        P.append(lathe("Heel bumper",B,[(base-.4,r-.58,"black"),(base,r+.10,"grip"),(base+.55,r+.10,"steel"),(base+.88,r,"steel")],ends=("cap",None)))
        P.append(lathe("Upper collar",B,[(top-.93,r-.19,"metal"),(top-.64,r+.04,"silver"),(top+.15,r+.04,"metal"),(top+.42,r-.45,"black")],ends=(None,"cap")))
        P.append(lathe("Upper end seal",B,[(top+.43,r-.56,"black"),(top+.62,r-.56,"black")],ends=(None,"black")))
        P.append(lathe("Contact spindle",T,[(top+.64,1.12,"copper"),(top+1.25,1.12,"gold")],8,ends=(None,"gold")))
        P.append(lathe("Cap",M,[(top+.63,r-.7,"steel"),(top+.84,r-.58,"silver"),(top+1.32,r-.86,"pearl")],ends=("metal","cap")))
        for side in (-1,1):
            P.append(box("Pull lug "+str(side),M,(side*1.18-.29,top+1.29,-.3),(side*1.18+.29,top+2.20,.3),"metal"))
        P.append(box("Pull grip",M,(-1.44,top+2.17,-.32),(1.44,top+2.7,.32),"amber",{"south":"tape","north":"tape"}))
        P.append(box("Charge gauge",B,(-.83,base+1.22,r-.21),(.83,min(top-1.1,base+3.15),r+.12),"navy",{"south":"meter"}))
        if large:
            for side in (-1,1):
                P.append(box("Shock rail "+str(side),B,(side*r-.22,base+1.85,-.54),(side*r+.22,top-1.4,.62),"black",{"east":"grip","west":"grip"}))
                P.append(box("Rail shoe "+str(side),B,(side*r-.27,top-2.24,-.60),(side*r+.27,top-1.36,.68),"steel"))
    elif kind=="syringe":
        P.append(lathe("Medical barrel",B,[(-2.95,1.58,"silver"),(-2.58,1.83,"drug"),(2.55,1.83,"pearl"),(2.87,1.56,"black")],10,ends=("metal","steel")))
        P.append(lathe("Rear red collar",B,[(2.84,1.53,"redlit"),(3.32,1.86,"red"),(3.60,1.63,"red")],10,ends=(None,"wine")))
        P.append(lathe("Dose window",B,[(-1.65,.44,"inject"),(1.95,.44,"mint")],8,z=1.61,ends=("metal","metal")))
        P.append(lathe("Injection nose",B,[(-4.25,.57,"steel"),(-3.9,1.05,"red"),(-2.95,1.48,"redlit")],10,ends=("metal",None)))
        P.append(lathe("Needle",B,[(-5.59,.09,"steel"),(-5.30,.17,"pearl"),(-4.21,.17,"steel")],8,ends=("steel",None)))
        P.append(lathe("Retracting safety collar",T,[(-5.68,.48,"metal"),(-5.45,.66,"mint"),(-4.13,.66,"ice")],10,ends=("steel","metal")))
        P.append(lathe("Plunger",M,[(3.58,.65,"metal"),(5.28,.65,"steel")],8))
        P.append(lathe("Thumb pad",M,[(5.23,1.17,"red"),(5.46,1.57,"redlit"),(5.94,1.34,"wine")],10,ends=("wine","redlit")))
        for side in (-1,1):
            P.append(box("Finger flange "+str(side),B,(side*1.65-.86,2.2,-.60),(side*1.65+.86,2.72,.60),"pearl"))
    else:
        P.append(case("Lower case",B,5.15,3.1,-2.45,-.06,.83,"casewall","black"))
        P.append(case("Rubber gasket",B,5.19,3.14,-.04,.32,.83,"black","metal"))
        P.append(case("Sterile tray",B,4.68,2.67,.32,.44,.64,"metal","silver"))
        P.append(case("Hinged upper shell",M,5.16,3.12,.34,2.24,.90,"red","case"))
        for side in (-1,1):
            P.append(box("Lock clasp "+str(side),B,(side*2.8-.45,-.71,3.04),(side*2.8+.45,.45,3.36),"metal",{"south":"tape"}))
            P.append(box("Corner toe "+str(side),B,(side*4.03-.57,-2.65,-2.6),(side*4.03+.57,-2.43,2.61),"black"))
            P.append(box("Lid hinge "+str(side),B,(side*3.1-.63,-.12,-3.35),(side*3.1+.63,.83,-2.92),"steel",{"north":"grip"}))
            P.append(box("Handle riser "+str(side),B,(side*1.55-.28,-1.65,3.03),(side*1.55+.28,-1.07,4.0),"metal"))
        P.append(box("Carry handle",B,(-1.84,-1.65,3.87),(1.84,-1.07,4.23),"black",{"south":"grip"}))
        # The tender fits horizontally in its cradle; use the same rig coordinates for the handheld pen.
        pen=[lathe("Dose cartridge",T,[(-2.65,.6,"drug"),(-2.3,.85,"drug"),(1.95,.85,"silver"),(2.22,.72,"pearl")],10,ends=("metal","metal")),
             lathe("Amber release",T,[(2.22,.49,"amber"),(2.85,.49,"redlit")],8,ends=(None,"redlit")),
             lathe("Needle port",T,[(-3.16,.23,"steel"),(-2.66,.48,"red")],8,ends=("steel",None))]
        for part in pen:
            part.vertices=[[y,.98-x,z] for x,y,z in part.vertices]
        P+=pen
    return P


def preview_keys(kind):
    t=SECONDS[kind]
    def key(time, y=0, rx=0, ry=0, x=0,z=0,rz=0):
        return {"time":time,"position":[x,y,z],"rotation":[rx,ry,rz]}
    if kind.startswith("shield"):
        return {"mechanism":[key(0),key(.30),key(.52,1.1,ry=28),key(.80,2.5,ry=47),key(t-.36,2.5,ry=47),key(t-.12)],
                "tool":[key(0),key(.48),key(.78,1.7),key(t-.36,1.7),key(t-.12)]}
    if kind=="syringe":
        return {"mechanism":[key(0),key(.85),key(t-.57,-1.6),key(t-.13,-1.6)],
                "tool":[key(0),key(.63),key(.87,1.4),key(t-.53,1.4),key(t-.19)]}
    return {"mechanism":[key(0),key(.36),key(.96,rx=-100),key(t-.61,rx=-100),key(t-.13)],
            "tool":[key(0),key(.88),key(1.42,4.8,x=2.2,rz=-20),key(2,5.8,x=-2.5,rz=12),
                    key(t-1.38,5.8,x=-2.5,rz=12),key(t-.62)]}


def make_live(client, kind, png, expected):
    from bb_client import structured
    def call(tool,**args):
        return client.tool(tool,args)
    def project_id():
        return structured(call("get_project_info"))["project"]["uuid"]
    if project_id()!=expected:raise ValueError("The active Blockbench tab changed before authoring.")
    call("create_project",name=NAMES[kind],format="free")
    uid=project_id()
    def guard():
        if project_id()!=uid:raise ValueError("The active Blockbench tab changed during authoring.")
    call("create_texture",name="supply_atlas.png",width=SIZE,height=SIZE,uv_width=SIZE,uv_height=SIZE,
         data="data:image/png;base64,"+base64.b64encode(png).decode(),render_sides="front")
    parts=supply_parts(kind); all_uv=[]
    for group in ("body","mechanism","tool"):
        guard()
        pivot=(0,.34,-3.04) if kind=="med_kit" and group=="mechanism" else (0,0,0)
        call("add_group",name=group,origin=pivot)
        sub=[p for p in parts if p.group==group]
        result=structured(call("place_mesh",elements=[{"name":p.name,"vertices":p.vertices,"faces":p.faces} for p in sub],
                               texture="supply_atlas.png",group=group))
        meshes=result.get("meshes")
        if meshes is None:raise ValueError("Missing mesh keys: "+str(result)[:400])
        for p,m in zip(sub,meshes,strict=True):
            keys=m["vertex_keys"]
            faces=[{keys[k]:v for k,v in zip(face,uv,strict=True)} for face,uv in zip(p.faces,p.uv,strict=True)]
            all_uv.append([m["uuid"],dict(zip(m["face_keys"],faces,strict=True))])
    # Aggregate independent UV edits into one undo step. There is no native bulk arbitrary per-mesh UV tool.
    guard()
    code=('(()=>{if(Project.uuid!=='+json.dumps(uid)+')throw Error("Wrong project");const edits='+json.dumps(all_uv,separators=(",",":"))+
          ';const meshes=edits.map(e=>OutlinerNode.uuids[e[0]]);Undo.initEdit({elements:meshes,uv_only:true});'
          'for(let i=0;i<edits.length;i++)for(const [k,uv] of Object.entries(edits[i][1]))meshes[i].faces[k].uv=uv;'
          'Undo.finishEdit("Map supply atlas");Canvas.updateView({elements:meshes,element_aspects:{uv:true}});return {meshes:meshes.length}})()')
    call("risky_eval",code=code)
    guard()
    call("create_animation",name="use_"+kind,animation_length=SECONDS[kind],loop=False,bones=preview_keys(kind))
    guard()
    raw=structured(call("export_model",codec_id="project",options={"bitmaps":True,"absolute_paths":False},max_content_length=2000000))
    contents=raw.get("content")
    if not isinstance(contents,str):raise ValueError("Incomplete export: "+str(list(raw)))
    data=json.loads(contents)
    if not data["textures"][0].get("source","").startswith("data:"):raise ValueError("Missing embedded atlas")
    (MODELS/(NAMES[kind]+".bbmodel")).write_text(contents,encoding="utf8")
    return uid


def author():
    sys.path.insert(0,str(TOOLS))
    from bb_client import Client,structured
    MODELS.mkdir(exist_ok=True)
    mem=io.BytesIO();atlas().save(mem,"PNG")
    with Client(timeout=40) as c:
        start=structured(c.tool("get_project_info",{}))["project"]["uuid"]
        prev=start
        for kind in NAMES:
            prev=make_live(c,kind,mem.getvalue(),prev)
            print("Blockbench exported",kind,flush=True)
        c.tool("risky_eval",{"code":'(()=>{if(Project.uuid!=='+json.dumps(prev)+')return false;return ModelProject.all.find(p=>p.uuid==='+
               json.dumps(start)+').select()!==false})()'})


def bake():
    for kind,label in NAMES.items():
        model=json.loads((MODELS/(label+".bbmodel")).read_bytes())
        tex=model["textures"][0]
        atlas_png=base64.b64decode(tex["source"].split(",",1)[1])
        (ASSETS/"textures/item/supply_atlas.png").write_bytes(atlas_png)
        anim=model["animations"][0]
        tracks=bytearray()
        for group in ("mechanism","tool"):
            props=next(g for g in model["groups"] if g["name"]==group)
            keys=anim["animators"][props["uuid"]]["keyframes"]
            by_time={}
            for k in keys:
                if k["channel"] not in ("position","rotation"):continue
                values=k["data_points"][0]
                by_time.setdefault(k["time"],{})[k["channel"]]=[float(values[i]) for i in ("x","y","z")]
            tracks.extend(struct.pack(">3fI",*(u/16 for u in props["origin"]),len(by_time)))
            for time,channels in sorted(by_time.items()):
                tracks.extend(struct.pack(">7f",time,*(u/16 for u in channels["position"]),*channels["rotation"]))
        (ASSETS/f"geometry/supply_{kind}_animation.bin").write_bytes(tracks)
        groups={g["uuid"]:g["name"] for g in model["groups"]}
        elements={e["uuid"]:e for e in model["elements"]}
        counts={}
        for group in model["outliner"]:
            name=groups[group["uuid"]]; raw=bytearray()
            for ref in group["children"]:
                el=elements[ref]; points=el["vertices"]
                if any(el["origin"]) or any(el["rotation"]):raise ValueError("Unsupported mesh transform on "+el["name"])
                for face in el["faces"].values():
                    keys=face["vertices"]
                    if not 3<=len(keys)<=4:raise ValueError("Unexpected ngon")
                    a,b,c=[points[k] for k in keys[:3]]
                    u=[j-i for i,j in zip(a,b)];v=[j-i for i,j in zip(a,c)]
                    n=[u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0]]
                    length=math.hypot(*n)
                    if length<.0001:raise ValueError("Degenerate face")
                    n=[i/length for i in n]
                    for k in keys if len(keys)==4 else [*keys,keys[-1]]:
                        pos=[i/16 for i in points[k]]
                        uv=[i/SIZE for i in face["uv"][k]]
                        raw.extend(struct.pack(">8fB",*pos,*uv,*n,int(el["name"]=="Charge gauge" and n[2]>.9)))
            (ASSETS/f"geometry/supply_{kind}_{name}.bin").write_bytes(struct.pack(">II",0x44554554,len(raw)//33)+raw)
            counts[name]=len(raw)//(33*4)
        # The same geometry is used by all eight display slots and the first-person animation.
        definition={"model":{"type":"minecraft:special","base":"apexduet:item/"+kind,
                      "model":{"type":"apexduet:supply","kind":kind}}}
        rotation=[34,-27,20] if kind=="med_kit" else [15,-26,-20]
        scale={"shield_cell":1.6,"shield_battery":1.02,"med_kit":1.4,"syringe":1.28}[kind]
        display={"gui":{"rotation":rotation,"scale":[scale]*3},"ground":{"rotation":[0,0,12],"translation":[0,3,0],"scale":[.72]*3},
                 "fixed":{"rotation":[4,180,0],"scale":[1.07]*3}}
        for side in ("right","left"):
            sign=1 if side=="right" else -1
            display["firstperson_"+side+"hand"]={"rotation":[-10,12*sign,-26*sign],"translation":[0,.3,1.3],"scale":[.88]*3}
            display["thirdperson_"+side+"hand"]={"rotation":[-60,10*sign,12*sign],"translation":[0,2.6,1],"scale":[.88]*3}
        base={"textures":{"particle":"apexduet:item/supply_atlas"},"gui_light":"side","display":display}
        for obj,path in [(definition,"items/"+kind),(base,"models/item/"+kind)]:
            (ASSETS/(path+".json")).write_text(json.dumps(obj,indent=2)+"\n",encoding="ascii")
        print(f"{kind}: {len(elements)} parts, {counts} faces, {len(model['animations'])} animation")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--author",action="store_true")
    args=parser.parse_args()
    if args.author:author()
    bake()
