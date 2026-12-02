"""Build the Kogitsune reference sculpt, its editable Blockbench pair and grip-local game meshes.

Coordinates in the sculpt use the upper knife of the inventory reference (x right, y down),
with z added from the oblique first-person views. No source image is baked into the asset.
"""
import base64
import io
import json
import math
import struct
import uuid
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/apexduet'
CHECKS = ROOT.parent / 'CAR-Checks/valorant-fox/model'
BB = ROOT.parent / 'Valorant-Kogitsune.bbmodel'
ATLAS = 256
PARTS = []


def uid(s):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'apexduet/kogitsune/' + s))


def palette():
    tex = np.zeros((256, 256, 3), np.uint8)
    # Each strip runs guard to tip. The Level 2 stills show a graphite spine,
    # tapering lacquer islands, a garnet bevel and a fine incandescent edge.
    u = np.linspace(0, 1, 256)
    for y in range(100):
        t = y / 99
        for x, a in enumerate(u):
            keys=[0,.035,.085,.14,.21,.31,.49,.62,.72,.825,.90,.946,.974,1.]
            rgb=np.array([[93,93,101],[174,163,161],[72,72,80],[43,43,51],[74,70,79],
                          [74,63,72],[63,27,40],[87,13,34],[137,11,37],[208,18,43],
                          [249,47,61],[255,111,104],[255,197,157],[255,240,204]])
            col=np.array([np.interp(t,keys,rgb[:,i]) for i in range(3)])
            # Two asymmetric lacquer tongues, each with a light reflected plane
            # near its spine. Their tips fade into the steel rather than tiling.
            for root,end,base,rise in ((-.09,.41,.33,.21),(.29,.91,.30,.26)):
                q=(a-root)/(end-root)
                if 0<q<1:
                    mid=base+rise*math.sin(math.pi*q)*(.72+.28*q)
                    width=.115*(math.sin(math.pi*q)**1.35)*(1.2-.5*q)
                    signed=abs(t-mid)-width
                    coverage=.5-.5*math.tanh(170*signed)
                    dark=np.array([24,16,27])+np.array([25,3,8])*q
                    col=col*(1-coverage)+dark*coverage
                    col+=np.array([20,14,18])*math.exp(-((t-mid+width+.014)/.015)**2)*math.sin(math.pi*q)
            tip=max(0,(a-.65)/.35)**1.55
            col+=tip*np.array([8,58,43])*max(0,(t-.60)/.40)
            tex[y,x]=np.clip(col,0,255)
    # Grip leather/black lacquer has one deliberate swept stripe and a fine secondary line.
    for y in range(108,170):
        v=(y-108)/61
        for x, a in enumerate(u):
            ribbon=.29+.11*math.sin(2.4*math.pi*a+.25)+.08*math.sin(5.2*math.pi*a)
            band=(v-ribbon)
            edge=np.clip((.10-abs(band))*36,0,1)
            rim=np.clip((.065-abs(band+.055))*17,0,1)
            col=np.array([26,28,36])+ edge*np.array([42,42,48])+rim*np.array([17,17,18])
            col+=np.array([15,12,11])*(1-v)**2
            if .73<v<.77 and .28<a<.67: col+=np.array([28,6,8])
            tex[y,x]=np.clip(col,0,255)
    # Swatches include the highlight on each shallow bevel and the metal's darker underside.
    colors={'shadow':(27,25,32),'iron':(55,53,59),'smoke':(79,78,85),
            'bronze':(116,100,97),'nickel':(169,155,148),'polish':(219,204,184),
            'grap':(56,57,63),'silver':(132,130,129),'edge':(255,204,178)}
    sw={}
    for j,(name,c) in enumerate(colors.items()):
        x=(j%8)*32;y=176+(j//8)*32
        # Bake only the transverse bevel; an end-to-end gradient repeated
        # on every polygon made the guard and pommel look segmented.
        textile=np.array(c)[None,None,:]*np.array([.88+.16*math.exp(-((i-10)/8.)**2) for i in range(32)])[:,None,None]
        tex[y:y+32,x:x+32]=np.clip(textile,0,255)
        sw[name]=(x+16,y+16)
    return Image.fromarray(tex),sw


TEX,SW=palette()


def dormant_steel():
    # The first unsheathe exposes a smoked steel bevel. Keep the spine
    # reflections and lacquer islands, but remove the hot red cutting edge.
    lit=np.asarray(TEX).astype(float)
    src=lit[:100]
    t=np.linspace(0,1,100)[:,None]
    r,g,b=src.transpose(2,0,1)
    gray=(r*.20+g*.54+b*.26)
    gray=(1-t*.72)*gray+t*(13+19*t)+11*np.exp(-((t-.98)/.016)**2)
    steel=np.zeros_like(lit,dtype=np.uint8)
    steel[:100]=np.clip(gray[:,:,None]*[.93,.97,1.0],0,255)
    return Image.fromarray(steel)


class Mesh:
    def __init__(self,group,name):
        self.group,self.name=group,name
        self.faces=[]
        PARTS.append(self)

    def face(self,pts,mat,hint=None,uv=None,glow=False):
        pts=np.asarray(pts,dtype=float)
        if len(pts)==4 and np.linalg.norm(pts[-1]-pts[-2]) < 1e-5:
            pts=pts[:-1]
        n=np.cross(pts[1]-pts[0],pts[2]-pts[0])
        if np.linalg.norm(n)<1e-6:
            raise ValueError((self.name,pts))
        if uv is None:
            a,b=SW[mat]
            uv=[(a-14,b-13),(a+14,b-13),(a+14,b+13),(a-14,b+13)][:len(pts)]
        if hint is not None and np.dot(n,hint)<0:
            pts=pts[::-1];uv=uv[::-1]
        self.faces.append((pts,np.asarray(uv,dtype=float),int(glow)))


def blade():
    steel=Mesh('Level 2 cutting steel','Swept steel / hamon / luminous cutting bevel')
    # (x, back, edge, half-thickness); the slow sweep into the point differs on each side.
    rows=[(385,94,145,8.2),(416,88.8,144.5,8.7),(441,86,144,8.9),(520,84.8,143.5,8.9),
          (615,82.9,141.8,8.55),(700,78.2,137.7,8.1),(766,74.4,132.1,7.5),
          (815,70.2,126,6.8),(852,67,118.6,6.1),(875,65.2,111.7,5.5),(895,63.8,102.8,4.8),
          (913,62.5,91.8,4.1),(928,61.2,78.2,2.65)]
    rail=[(0,0),(.067,.80),(.18,1),(.43,.87),(.63,.74),(.82,.47),(.94,.17),(1,0)]

    def point(row,idx,side):
        x,back,edge,d=row;f,h=rail[idx]
        tip_activation=max(0,(x-720)/225)
        # A monotone mapping lets the lit bevel open up smoothly at the point
        # without any rail crossing the spine or folding through another face.
        frac=f**(1+3.45*tip_activation**1.65)
        return (x,back+(edge-back)*frac,d*h*side)

    def uv(x,j):
        return (.5+(x-385)/(945-385)*255, .5+rail[j][0]*99)

    for side in (1,-1):
        for a,b in zip(rows,rows[1:]):
            for j in range(len(rail)-1):
                p=[point(a,j,side),point(b,j,side),point(b,j+1,side),point(a,j+1,side)]
                uvp=[uv(a[0],j),uv(b[0],j),uv(b[0],j+1),uv(a[0],j+1)]
                steel.face(p,None,(0,0,side),uvp,glow=j>=3)
        a=rows[-1]
        for j in range(len(rail)-1):
            p=[point(a,j,side),(945,60,0),point(a,j+1,side)]
            steel.face(p,None,(0,0,side),[uv(a[0],j),(255.5,.5+(rail[j][0]+rail[j+1][0])*.5*99),uv(a[0],j+1)],j>=3)
    a=rows[0]; ring=[point(a,j,1) for j in range(len(rail))]+[point(a,j,-1) for j in reversed(range(1,len(rail)-1))]
    for j in range(len(ring)):
        steel.face([(a[0],(a[1]+a[2])*.5,0),ring[j],ring[(j+1)%len(ring)]],'shadow',(-1,0,0))


def xloft(part,rows,kind):
    # Each cross-section is an eight-sided flattened oval, with a real thickness to its sides.
    outline=[(0,.58),(.13,1),(.84,1),(1,.57),(1,-.57),(.84,-1),(.13,-1),(0,-.58)]
    def ring(row):
        x,top,bot,half=row
        return [(x,top+(bot-top)*f,half*k) for f,k in outline]
    for a,b in zip(rows,rows[1:]):
        ra,rb=ring(a),ring(b)
        for j in range(8):
            k=(j+1)%8
            pts=[ra[j],rb[j],rb[k],ra[k]]
            hint=(0,(outline[j][0]+outline[k][0])-1,outline[j][1]+outline[k][1])
            if kind=='grip' and j in (1,5):
                uv=[(.5+254*(x-68)/302,108.5+60*outline[i][0]) for x,i in [(a[0],j),(b[0],j),(b[0],k),(a[0],k)]]
                part.face(pts,None,hint,uv)
            else:
                mats={'grip':['grap','iron','iron','shadow','iron','iron','grap','smoke'],
                      'metal':['nickel','bronze','iron','shadow','iron','bronze','nickel','polish'],
                      'mount':['silver','smoke','iron','shadow','iron','smoke','silver','nickel']}[kind]
                part.face(pts,mats[j],hint)
    for row,sg in [(rows[0],-1),(rows[-1],1)]:
        rr=ring(row);c=np.mean(rr,axis=0)
        for j in range(8):part.face([c,rr[j],rr[(j+1)%8]],'iron',(sg,0,0))


def sweep(part,points,widths,depths,mats,side_plane='xy'):
    # Beveled ribbons have selectable inner walls; no exterior "sticker" outlines.
    p=np.array(points,float)
    outlines=[(-1,-.53),(-.73,-1),(.72,-1),(1,-.53),(1,.53),(.72,1),(-.73,1),(-1,.53)]
    # xy: z faces stand proud of grip; yz: x is the depth of the tsuba.
    front=np.array((0,0,1) if side_plane=='xy' else (1,0,0),float)
    rows=[]
    for i,c in enumerate(p):
        t=p[min(i+1,len(p)-1)]-p[max(0,i-1)]
        tangent=t-front*np.dot(t,front);tangent/=np.linalg.norm(tangent)
        n=np.cross(front,tangent)
        rows.append([c+n*(w*widths[i])+front*(h*depths[i]) for w,h in outlines])
    for i,(a,b) in enumerate(zip(rows,rows[1:])):
        c=(p[i]+p[i+1])*.5
        for j in range(8):
            k=(j+1)%8;poly=[a[j],b[j],b[k],a[k]]
            part.face(poly,mats[j],np.mean(poly,axis=0)-c)
    for row,c,hint in [(rows[0],p[0],p[0]-p[1]),(rows[-1],p[-1],p[-1]-p[-2])]:
        for j in range(8):part.face([c,row[j],row[(j+1)%8]],mats[j],hint)


def hilt():
    grip=Mesh('Black lacquer grip','Faceted lacquer core')
    xloft(grip,[(69,94,135,11),(82,87,140,16),(98,85,146,17),(151,86,146,17),
                (165,86,134,16.8),(264,87,136,16.3),(282,87,138,16.3),
                (310,87,145,17),(334,88,138,18),(362,88,143,17),(370,91,142,16)],'grip')
    pom=Mesh('Black lacquer grip','Open arrow pommel')
    darkmet=['iron','bronze','nickel','polish','nickel','polish','bronze','iron']
    # Two beams surround the open triangular tail. Their roots disappear into the lacquer.
    for z in (0,):
        sweep(pom,[(21,79,z),(33,85,z),(55,89,z),(76,89,z),(99,89,z)],
              [1.5,3.6,4.2,4.8,5.5],[2.1,8.5,11,12,12],darkmet)
        sweep(pom,[(21.5,80,z),(33,93,z),(47,110,z),(61,128,z),(71,135,z),(86,136,z)],
              [1.2,2.6,3.0,3.7,4.6,5],[2,7,8.3,9.3,12,12],darkmet)
    for s in (1,-1):
        sp=Mesh('Black lacquer grip',('Near' if s>0 else 'Far')+' / stepped handle frame')
        m=darkmet if s==1 else ['bronze','polish','nickel','iron','iron','bronze','iron','nickel']
        sweep(sp,[(64,110,12*s),(73,114,17.2*s),(89,120,18.3*s),(112,123,18.6*s),
                  (145,124,18.6*s),(162,112,18.5*s),(211,112,18.2*s),(260,113,18.3*s),
                  (269,114,18.4*s),(286,123,18.5*s),(309,141,19*s),(325,134,19*s),
                  (346,120,19*s),(355,107,18.8*s),(357,91,17.2*s)],
              [1.4,2.7,2.8,2.4,2.2,2.3,2.1,2.1,2.2,2.8,3.4,3.6,4.0,4.1,4.4],
              [1.4,1.6,1.7,1.8,1.8,1.7,1.6,1.6,1.6,1.8,2.0,2.1,2.1,2.1,2],m)
        sweep(sp,[(64,110,12*s),(73,106,18*s),(83,96,19*s),(91,85,12*s),(96,83,4*s)],
              [1.2,3.0,3.8,4.3,3.8],[1.5,1.9,2,2.5,2.7],m)
    collar=Mesh('Tsuba and habaki','Front and rear ferrules')
    xloft(collar,[(357,89,143,18),(363,87,146,19),(369,87,148,16.5),(375,88,146,17)],'metal')
    xloft(collar,[(392,86,148,20),(399,86,148,20),(407,87,145,18)],'mount')
    # Blade collar: the shaped tip on the spine side projects visibly past the thick blade root.
    hab=Mesh('Tsuba and habaki','Sloped blade collar')
    sections=[(396,397,87,144,13),(406,411,87,144,12),(432,418,87,131,10),(450,427,87,120,7.2)]
    ring=[]
    for x0,x1,t,b,d in sections:
        ring.append([(x0,t,d*.56),(x0-1,t+3,d),(x1,b-3,d),(x1,b,d*.58),
                     (x1,b,-d*.58),(x1,b-3,-d),(x0-1,t+3,-d),(x0,t,-d*.56)])
    for a,b in zip(ring,ring[1:]):
        for j in range(8):
            k=(j+1)%8
            poly=[a[j],b[j],b[k],a[k]]
            mats=['nickel','smoke','iron','iron','iron','smoke','nickel','silver']
            hab.face(poly,mats[j],np.mean(poly,axis=0)-np.mean(a+b,axis=0))
    for row,sg in [(ring[0],-1),(ring[-1],1)]:
        c=np.mean(row,axis=0)
        for j in range(8):hab.face([c,row[j],row[(j+1)%8]],'iron',(sg,0,0))
    hub=Mesh('Tsuba and habaki','Central guard boss')
    xloft(hub,[(373,76,151,20),(376,74,154,24),(389,74,154,24),(393,78,151,22)],'metal')
    for sg in (1,-1):
        # The two curling guard bars are separated in depth, as seen from the pommel in the idle clip.
        qu=Mesh('Tsuba and habaki',('Near' if sg>0 else 'Far')+' / open crest guard')
        section=[(7,6,1.9,4),(15,11,4.7,5.8),(27,16,7.0,6.1),(38,23,8.3,6.4),
                 (47,29,7.8,6.4),(56,31,6.5,6.3),(66,26,6.2,6.2),(77,21,8,6.5),
                 (90,20,10,6.4),(105,20,11,6.4),(121,20,10.5,6.4),(136,21,8.9,6.4),
                 (145,26,7.1,6.3),(153,31,6.6,6.3),(162,30,7.1,6.2),(173,23,8,6.0),
                 (184,15,6.2,5.8),(192,9,3.8,5.3),(196,4,1.4,4.0)]
        # The lobes flare forward, taper back through the waist, then
        # hook aft at the tip. Seen along the grip both openings stay clear.
        crest=[(383+float(np.interp(y,[7,29,56,90,123,153,177,196],
                                          [8,4,-4,-1,2,-4,0,8])),y,z*sg)
               for y,z,w,d in section]
        sweep(qu,crest,
              [w for y,z,w,d in section],[d for y,z,w,d in section],
              ['iron','bronze','nickel','smoke','bronze','nickel','polish','iron'],'yz')


def authored_points(pts):
    return (pts-np.array([200.,114.,0]))*np.array([1.,-1.,1.])


def normals(p):
    n=np.cross(p[1]-p[0],p[2]-p[0]);return n/np.linalg.norm(n)


def write_bins():
    for side in ('right','left'):
        out=bytearray()
        for part in PARTS:
            for pts,uv,luminous in part.faces:
                p=authored_points(pts)/1000
                p=p[::-1];uv=uv[::-1]  # undo the handedness change in reference coordinates
                if side=='left':
                    p=p[::-1]*[1,1,-1];uv=uv[::-1]
                n=normals(p)
                for ix in ([0,1,2,2] if len(pts)==3 else [0,1,2,3]):
                    out.extend(struct.pack('>8fB',*p[ix],*(uv[ix]/ATLAS),*n,luminous))
        (ASSETS/'geometry'/('fox_blades_'+side+'.bin')).write_bytes(struct.pack('>II',0x44554554,len(out)//33)+out)
    TEX.save(ASSETS/'textures/item/fox_blades.png')
    dormant_steel().save(ASSETS/'textures/item/fox_blades_steel.png')


def project_file():
    data=io.BytesIO();TEX.save(data,'PNG')
    texture={'id':'0','uuid':uid('lacquer-atlas'),'name':'fox_blades.png','width':ATLAS,'height':ATLAS,
             'uv_width':ATLAS,'uv_height':ATLAS,'internal':True,'render_sides':'front','render_mode':'default',
             'source':'data:image/png;base64,'+base64.b64encode(data.getvalue()).decode()}
    doc={'meta':{'format_version':'5.0','model_format':'free','box_uv':False},'name':'Kogitsune / Ayakashi / Level 2',
         'model_identifier':'fox_blades','visible_box':[5,3,1],'resolution':{'width':ATLAS,'height':ATLAS},
         'groups':[],'outliner':[],'elements':[],'textures':[texture],'animations':[]}
    def group(key,name,pivot,parent):
        g={'uuid':uid(key),'name':name,'origin':pivot,'rotation':[0,0,0],'export':True,'visibility':True,'isOpen':False}
        doc['groups'].append(g); node={'uuid':g['uuid'],'children':[],'isOpen':False};parent.append(node);return node['children']
    for left in (False,True):
        tag='Left' if left else 'Right'
        origin=[8 if left else -8, -3.3 if left else 3.3,0]
        hand=group(tag,tag+' hand / grip pivot',origin,doc['outliner']);groups={}
        for mesh in PARTS:
            if mesh.group not in groups:groups[mesh.group]=group(tag+mesh.group,mesh.group,origin,hand)
            vid={};fs={}
            for j,(q,uv,luminous) in enumerate(mesh.faces):
                p=authored_points(q)*.032
                # Editor arrangement only: top knife faces right; bottom knife rotated 180 around Z.
                if left:p=p[::-1]*[-1,-1,-1];uv=uv[::-1]
                p=p[::-1];uv=uv[::-1]
                # BB mesh vertices are relative to the mesh origin; group pivots do not translate children.
                ids=[vid.setdefault(tuple(round(v,6) for v in pt),'v'+format(len(vid),'x')) for pt in p]
                fs['f'+format(j,'x')]={'vertices':ids,'uv':{k:[round(v,3) for v in val] for k,val in zip(ids,uv)},'texture':0}
            eid=uid(tag+mesh.name)
            doc['elements'].append({'type':'mesh','uuid':eid,'name':mesh.name,'origin':origin,'rotation':[0,0,0],
                                    'visibility':True,'export':True,'shading':'flat','vertices':{i:k for k,i in vid.items()},'faces':fs})
            groups[mesh.group].append(eid)
    BB.write_text(json.dumps(doc,ensure_ascii=False,separators=(',',':')),encoding='utf8')


if __name__=='__main__':
    blade();hilt();write_bins();project_file()
    print(f'{len(PARTS)} named meshes, {sum(len(m.faces) for m in PARTS)} polygons per hand')
