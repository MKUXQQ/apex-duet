"""Build the final prism prop from the rectified inspection turn. Use --pack after editing the bbmodel.
Requires Pillow and NumPy. Only rebuilding the original control cage requires mapbox-earcut.
The model pivot is the centre of the light ring. Frame numbers are 30 Hz from the supplied clip.
"""
import base64, io, json, struct, sys, uuid
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw

BASE=Path(__file__).resolve().parents[1]
BB=BASE/'models/blockbench/prism_kunai.bbmodel'
ROOT=BASE/'src/main/resources/assets/apexduet'
W,H=512,1024
# 899,901,903,905,907,912: asymmetric shoulders, three incisions, swept lacquer, ivory lozenge.
# One shared projection for both sides, secondary islands for the bevels and additive colours.
materials={
 'gold':('#74410c','#d39030','#fff3aa'), 'goldrim':('#9f5623','#f4b750','#fff3b3'),
 'recess':('#1d1111','#4d2810','#97551f'), 'black':('#070915','#161422','#363449'),
 'side':('#220d36','#3b1f52','#693c81'), 'amethyst':('#422254','#76468b','#b687cc'),
 'ivory':('#555564','#9b9da8','#e8e6dc'), 'snow':('#8c8a98','#c3c3c1','#fdf9f0'),
 'indigo':('#342e56','#5f6292','#a6a5bb'), 'channel':('#312d49','#777990','#b5bada'),
 'amber':('#733914','#c27922','#ffe298'), 'silk':('#47444c','#89878d','#c0c1c3')}

def rgb(h):return np.array(list(bytes.fromhex(h[1:])),float)
def ramps(y,stops):
    return np.stack([np.interp(y,[r[0] for r in stops],[rgb(r[1])[k] for r in stops]) for k in range(3)],axis=-1)
def tex():
    v,u=np.indices((H,W),dtype=float);x=(u-112)/2.15;y=(550-v)/1.92
    def fade(f):return np.clip(f,0,1)[...,None]
    def mix(a,b,f):return a+(b-a)*fade(f)
    # Broad bands from the resting and polished angles. Camera-dependent reflections run in PrismSurface.
    a=ramps(y,[(-50,'#d08b18'),(-8,'#ffdc5c'),(31,'#f8c536'),(58,'#dfab2d'),(104,'#dca037'),(161,'#d49136'),(240,'#a36553'),(277,'#8b78a4')])
    b=ramps(y,[(-50,'#965720'),(-6,'#f0af2f'),(25,'#e7a431'),(80,'#bb7018'),(155,'#c57822'),(198,'#ce8345'),(259,'#986275')])
    line=np.interp(y,[5,61,102,161,267],[-29,-10,-7,0,0]);base=mix(a,b,(x-line+.35)/1.1)
    base+=np.exp(-((x-line+1)/1.8)**2)[...,None]*[28,38,20]
    base=mix(base,rgb('#88410e'),(x-(31-(y-100)*.208)+9)/9*fade((y-59)/33)[...,0])
    base=mix(base,rgb('#fff1a0'),(-x-9)/65*fade((156-y)/92)[...,0])
    base=mix(base,rgb('#ebf0ff'),(y-170)/110*.68)
    base=mix(base,rgb('#8176db'),(y-195)/98*.2)
    base+=fade((215-y)/115)*[-3,15,9]
    # Projection 2 is the purple sweep and white tail, offset into the right half of the atlas.
    px=(u-361)/2.15;py=(554-v)/1.92
    ivory=ramps(py,[(-170,'#a4a4a9'),(-132,'#96949a'),(-80,'#d0ceca'),(-50,'#edebe1')])
    ivory+=np.clip(px[...,None]*.52,-12,13)
    ivory=mix(ivory,rgb('#eeeae0'),(-px+.26*(py+75)-3)/35*.58)
    vy=(116-v)/1.92
    violet=ramps(vy,[(-91,'#392f59'),(-61,'#553e7c'),(-43,'#483565'),(-17,'#674591'),(9,'#573f7a'),(36,'#885c9b')])
    ribbon=px-.5*(vy+40)-7
    violet+=np.exp(-(ribbon/5)**2)[...,None]*[37,29,49]
    violet-=np.exp(-((ribbon-9)/6)**2)[...,None]*[12,15,13]
    base=np.where((u>245)[...,None],np.where((v<290)[...,None],violet,ivory),base)
    im=Image.fromarray(np.uint8(np.clip(base,0,255)));d=ImageDraw.Draw(im)
    def cut(points,width):
        pts=[(round(112+2.15*xx),round(550-1.92*yy)) for xx,yy in points]
        d.line([(i+1,j+2) for i,j in pts],fill='#ffe49c',width=width+1,joint='curve')
        d.line(pts,fill='#642d0e',width=width,joint='curve')
        d.line(pts,fill='#3d220f',width=max(1,width-2),joint='curve')
    cut([(-28,88),(-10,69),(-8,73),(-6,112),(-2,148)],4)
    cut([(-2,148),(-1,153)],2)
    cut([(-28,77),(-11,60)],4)
    cut([(-28,66),(-15,54),(-25,25)],4)
    for h in (0,4,8):
        pts=[(361+int(2.15*i),116-int(1.92*j)) for i,j in [(4+h*.35,-50-h*.65),(17,-40-h*.87),(21,-66+h)]]
        d.line(pts+[pts[0]],fill='#422052',width=2)
    # Bevel tiles, with four-texel gutters. The last row is reserved for the emissive inlays.
    for i,(name,stops) in enumerate(materials.items()):
        left=232+(i%3)*92;top=296+(i//3)*44
        for j in range(40):
            c=ramps(j,[(0,stops[0]),(24,stops[1]),(39,stops[2])]);d.line((left,top+j,left+87,top+j),fill=tuple(map(int,c)))
    for i,s in enumerate([[(0,'#6357c5'),(.52,'#7f8bf4'),(.67,'#99a8ff'),(.86,'#e9f6ff'),(1,'#ffffff')],
                           [(0,'#6e69db'),(.58,'#b9c1ff'),(.88,'#ffffff'),(1,'#ffffff')],
                           [(0,'#6d6ecd'),(.36,'#bbc8ff'),(.57,'#ffffff'),(.77,'#dce7ff'),(1,'#736cd7')],
                           [(0,'#313173'),(.45,'#4748ae'),(.8,'#8898fa'),(1,'#dbe5ff')]]):
        for j in range(512):d.line((j,897+i*32,j,927+i*32),fill=tuple(map(int,ramps(j/511,s))))
    return im


parts={};groups={}
def uid(name):return str(uuid.uuid5(uuid.NAMESPACE_URL,'apexduet:prism_kunai/'+name))
def part(group,name):
    global obj,idx
    idx={};obj=parts[name]=dict(type='mesh',name=name,uuid=uid(name),origin=[0,0,0],rotation=[0,0,0],color=len(parts)%8,export=True,vertices={},faces={})
    groups.setdefault(group,[]).append(obj['uuid'])

def unit(v):
    n=np.linalg.norm(v);assert n>1e-11,(v,obj['name']);return v/n
def det(a,b,c):return (b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0])
def face(ps,m,flip=False):
    vs=np.array(ps,dtype=float)
    if flip:vs=vs[::-1]
    if m in ('face','violet','tail'):
        u={'face':112,'violet':361,'tail':361}[m];v={'face':550,'violet':116,'tail':554}[m]
        uv=vs[:,:2]*[2.15,-1.92]+[u,v]
        if m=='violet':assert uv[:,1].max()<286
    else:
        e=unit(vs[1]-vs[0]);f=unit(np.cross(np.cross(e,vs[2]-vs[0]),e))
        pv=np.array([vs@e,vs@f]).T;scale=np.ptp(pv,0)
        if type(m)==int:
            # Run white to periwinkle down the point. Other emissive channels wrap their own loops.
            uv=(pv-pv.min(0))/scale*[16,10]+[240,908+32*m]
            if m in (0,1,3):uv[:,0]=np.clip(vs[:,1]/278*503+(pv[:,0]-pv[:,0].mean())/scale[0]*.5,3,508)
            if m==2:uv[:,0]=np.array([160,160,290,290][:len(ps)]) if not flip else np.array([290,290,160,160][:len(ps)])
            if abs(det(*uv[:3]))<.001:uv[:,0]+=(pv[:,0]-pv[:,0].min())/scale[0]*1.5
        else:
            i=list(materials).index(m);uv=(pv-pv.min(0))/scale*[80,21]+[235+i%3*92,307+i//3*44]
    ids=[];uvs={}
    for p,t in zip(vs,uv):
        pos=tuple(round(float(x)*.016,7) for x in p)
        if pos not in idx:
            idx[pos]=f'{len(idx):05x}';obj['vertices'][idx[pos]]=list(pos)
        k=idx[pos];ids.append(k);uvs[k]=[round(float(x),4) for x in t]
    assert len(ids)==len(set(ids)),(ps,m)
    obj['faces'][f'{len(obj["faces"]):05x}']=dict(vertices=ids,uv=uvs,texture=0)

def pair(ps,m,flip=False):
    face(ps,m,flip);face([(x,y,-z) for x,y,z in ps],m,not flip)
def fill(rim,m,holes=()):
    import mapbox_earcut as earcut
    contours=[rim,*holes];points=sum(contours,[])
    tris=earcut.triangulate_float64(np.array(points,float)[:,:2].copy(),np.cumsum([len(c) for c in contours],dtype='u4')).reshape(-1,3)
    for t in tris:
        tri=[points[i] for i in t];pair(tri,m,det(*tri)<0)

def strip(a,b,m,rev=False,closed=False):
    assert len(a)==len(b)
    for i in range(len(a) if closed else len(a)-1):
        j=(i+1)%len(a);ps=[a[i],a[j],b[j],b[i]]
        if a[i]==b[i]:ps.pop()
        if a[j]==b[j]:ps.pop(2)
        if len(ps)<3:continue
        if len(ps)==4 and abs(np.linalg.det(np.array(ps[1:])-ps[0]))>.05:
            pair(ps[:3],m,rev);pair([ps[0],ps[2],ps[3]],m,rev)
        else:pair(ps,m,rev)
def walls(rim,m,rev=False,closed=False):
    for i in range(len(rim) if closed else len(rim)-1):
        a,b=rim[i],rim[(i+1)%len(rim)]
        face([a,b,(b[0],b[1],-b[2]),(a[0],a[1],-a[2])],m,rev)
def loop(radius,z,begin,end,n):
    return [(radius*np.cos(a),radius*np.sin(a),z) for a in np.linspace(np.deg2rad(begin),np.deg2rad(end),n+1)]
def scaled(ps,x0,y0,k,z):return [(x0+(x-x0)*k,y0+(y-y0)*k,z) for x,y,_ in ps]
def flat(ps,z):return [(a,b,z) for a,b,_ in ps]


def build():
    head='01 · 紫金刃身'
    jewel='02 · 光环与镂空'
    grip='03 · 紫晶与象牙嵌片'
    part(head,'01 · 金色折脊与三道刻线')
    # Work in the reference plane. The upper and lower inside arcs meet the same ring.
    top=(0,253,2.5);l=(-35,161,4.2);q=(-33,10,4.2);s=(-26,9,6.8)
    right=(30,96,4.3);r=(22,73,7.4);neck=(28,22,8.2)
    root=(-34,-11,8.2);joint=(-15,-29,8.2);cross=(30,17,8.2)
    inner=loop(22,8.2,221,32,32)
    contour=[top,l,q,s,root,joint]+inner+[cross,neck,r,right]
    window=[(-19,21,8.2),(-11,24.6,8.2),(-4,26.2,8.2),(3,26.7,8.2),(10,26.1,8.2),(18,24.4,8.2),(6,87,8.2)]
    # Split the blade at the raised central facet rather than triangulating the entire flat silhouette.
    ridge=[(-9,68,10.2),(-4,150,9),(0,203,6)]
    fill([top,l,q,s]+ridge,'face')
    fill([top]+ridge[::-1]+contour[3:],'face',[window])
    walls([r,neck,cross],'recess',True);walls([s,root,joint],'gold',True)
    part(head,'02 · 不对称刃面')
    shoulder=[q,l,top,right]
    bevel=[(-38,10,2.7),(-39,163,2.4),(0,264,1.3),(33,96,2.75)]
    edge=[(-40,10,.66),(-41,164,.6),(0,278,.37),(35,96,.75)]
    strip(shoulder,bevel,3);strip(bevel,edge,0);walls(edge,1)
    pair([s,q,bevel[0],edge[0]],'recess',True)
    pair([r,right,bevel[-1],edge[-1]],'gold')
    walls([s,edge[0]],'recess',True);walls([edge[-1],r],'gold',True)
    part(jewel,'03 · 三角窗凹槽')
    recess=scaled(window,3,44,.92,5.8); border=scaled(window,3,44,.85,5.5)
    channel=scaled(window,3,44,.74,4.9);lip=scaled(window,3,44,.71,3.35)
    strip(window,recess,'goldrim',closed=True);strip(recess,border,'indigo',closed=True)
    strip(border,channel,2,closed=True);strip(channel,lip,'channel',closed=True)
    walls(lip,'indigo',closed=True)
    part(jewel,'04 · 旋转指环与内圈冷光')
    profile=[(21.5,7.4),(20.9,6.6),(19.25,5.6),(18.6,3.5)]
    rows=[loop(rad,z,221,32,32) for rad,z in profile]
    for a,b,mat in zip([inner]+rows,rows,['goldrim','indigo',2,'indigo']):strip(a,b,mat,True)
    walls(rows[-1],'black',True)
    lower=loop(22,8.2,32,-139,28)
    more=[loop(rad,z,32,-139,28) for rad,z in profile]
    for a,b,mat in zip([lower]+more,more,['amethyst','indigo',2,'indigo']):strip(a,b,mat,True)
    walls(more[-1],'black',True)
    part(grip,'05 · 紫晶弧面')
    shoulder=[cross,(39,7,8.6),(33,-9,10.8),(27,-24,11.5),(24,-40,10.6),(26,-60,9.6),(29,-83,8.2)]
    join=(-1,-46,12.9);peak=(14,-28,14.6)
    border=shoulder+[join,joint]
    fill([peak,join,joint]+lower[::-1]+shoulder[:2],'violet')
    fill([peak]+shoulder[1:]+[join],'violet')
    outer=[cross,(40,6,6.5),(35,-10,8.5),(29,-25,8.9),(26,-40,7.3),(28,-61,6.8),(31,-86,5.9),(-1,-48,9.6),joint]
    strip(border,outer,'amethyst');walls(outer,'side')
    part(grip,'06 · 石墨色衬底')
    spine=[(-12,-39,6.6),(-2,-43,6.7),(21,-73,6.7),(25,-122,6.7),(0,-165,6.7),(-26,-99,6.7)]
    # A narrow dark liner is visible along the outside, the inlay covers the rest.
    walls(spine,'black',False,True)
    part(grip,'07 · 象牙白尾片与倒角')
    shell=[(-6,-46,8.5),(-22,-95,9),(.5,-158,8.3),(21,-122,9.6),(22.8,-77,9.1)]
    diamond=[(7.5,-103,9.6),(-6.5,-123,9.6),(-1,-140,9.6),(8,-126,9.6)]
    fill(shell,'tail',[diamond]);rim=[(-8,-43,7.2),(-26,-96,6.6),(.5,-164,6.6),(25,-123,6.6),(26,-77,7.3)]
    strip(shell,rim,'ivory',True,True)
    strip(rim,spine[:1]+spine[5:]+spine[4:1:-1],'black',True,True)
    pair(spine[:3],'black',True)
    part(grip,'08 · 琥珀菱形镶口')
    seat=scaled(diamond,2,-124,.84,8.3);gem=scaled(diamond,2,-124,.69,8.3)
    strip(diamond,seat,'silk',closed=True);strip(seat,gem,'black',closed=True)
    glint=(3,-124,9.05)
    for i in range(4):pair([gem[i-1],gem[i],glint],'amber' if i%2 else 'gold')
    part(grip,'09 · 尾端金边')
    rail=[(-19,-118,5),(.3,-168,5),(28,-124,5),(28,-96,5)]
    inset=[(-16,-117,5.6),(.5,-160,5.6),(23,-121,5.6),(23,-98,5.6)]
    strip(rail,inset,'goldrim');walls(rail,'gold',True)
    walls([rail[-1],inset[-1]],'recess',True);walls([inset[0],rail[0]],'gold',True)


def export():
    img=io.BytesIO();tex().save(img,format='PNG')
    source='data:image/png;base64,'+base64.b64encode(img.getvalue()).decode()
    model=dict(meta=dict(format_version='4.10',model_format='free',box_uv=False),name='紫阙金琅 3.0 苦无',resolution=dict(width=W,height=H),
        elements=list(parts.values()),outliner=[dict(name=k,uuid=uid(k),origin=[0,0,0],rotation=[0,0,0],children=v) for k,v in groups.items()],
        textures=[dict(id='0',uuid=uid('prism_kunai.png'),name='prism_kunai.png',width=W,height=H,uv_width=W,uv_height=H,saved=True,mode='bitmap',source=source)])
    BB.write_text(json.dumps(model,ensure_ascii=False,separators=(',',':')),encoding='utf8')

def pack():
    model=json.loads(BB.read_text(encoding='utf8'));atlas=model['textures'][0]
    png=base64.b64decode(atlas['source'].split(',')[1]);assert Image.open(io.BytesIO(png)).size==(W,H)
    buf=io.BytesIO();seen=set();bounds=[]
    for el in model['elements']:
        assert not any(el['rotation']) and el['type']=='mesh'
        for f in el['faces'].values():
            ids=f['vertices'];assert 3<=len(ids)<=4
            p=np.array([el['vertices'][k] for k in ids])/16
            key=tuple(sorted(map(tuple,p)));assert key not in seen,(el['name'],p);seen.add(key)
            n=unit(np.cross(p[1]-p[0],p[2]-p[0]));bounds.extend(p)
            uv=np.array([f['uv'][k] for k in ids])/[W,H]
            assert np.isfinite(uv).all() and uv.min()>=0 and uv.max()<=1,(el['name'],uv)
            assert abs(det(*uv[:3]))>1e-13,(el['name'],p,uv)
            for j in (0,1,2,len(ids)-1):buf.write(struct.pack('>8fB',*p[j],*uv[j],*n,int(uv[j,1]>=.875)))
    assert len(seen)<1100
    (ROOT/'textures/item/prism_kunai.png').write_bytes(png)
    (ROOT/'geometry/prism_kunai.bin').write_bytes(struct.pack('>4sI',b'DUET',len(seen)*4)+buf.getvalue())
    print('parts',len(model['elements']),'faces',len(seen),'vertices',len(seen)*4,'bounds',np.min(bounds,0),np.max(bounds,0))
if __name__=='__main__':
    if '--pack' not in sys.argv:build();export()
    pack()
