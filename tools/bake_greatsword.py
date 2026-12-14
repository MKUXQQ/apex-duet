"""Build the editable grip-local greatsword and pack its actual Blockbench topology for Mesh.
The panel coordinate system follows the rectified inspection frame from the supplied recording.
"""
from pathlib import Path
import base64, io, json, math, struct, uuid
import numpy as np
from PIL import Image, ImageDraw
ROOT = Path(__file__).resolve().parents[1]
R = ROOT/'src/main/resources/assets/apexduet'
W = ROOT/'_work/sword262'
BB = ROOT/'models/blockbench/greatsword.bbmodel'
width,height = 2048,1024
# Guard centre (1565,310); X goes up the blade and Y towards the cyan bevel.
def real(x,y,z): return [.1+(1565-x)*1.12/1550, (310-y)*.17/250, z*.00072]
def uid(s): return str(uuid.uuid5(uuid.NAMESPACE_URL,'apexduet:greatsword/'+s))
rng=np.random.default_rng(12475)
# Panel UV is a perspective-corrected sample of the video. Remove the scenery and
# finger occlusion at the edges before adding the narrow seams lost in compression.
def atlas():
    ref=Image.open(W/'rectified.png').convert('RGB')
    tex=Image.new('RGB',(width,height),(37,37,43))
    a=np.array(ref.crop((0,0,1600,500)),float)
    Y,X=np.mgrid[:500,:1600]
    edge=np.maximum(0,(489-Y)*.555+13)
    norm=np.array([39,40,46])+((Y-295)*.02)[...,None]
    safe=(X>edge+14)&(X<1530)&(Y>170)&(Y<456)&(a.max(2)<140)
    # The narrow black plate at the tip and two groove bands are visible on both sides.
    safe &= ~((Y<330)&(X<edge+40))
    safe &= ~((X>1233)&(Y<360))
    mask=np.clip((X-edge-42)/90,0,1)*np.clip((Y-220)/38,0,1)*np.clip((457-Y)/31,0,1)
    mix=(safe*mask*.74)[:,:,None]
    panel=mix*a+(1-mix)*norm
    grain=rng.normal(0,1.5,(500,1600))+rng.normal(0,.7,(500,1))
    panel+=grain[:,:,None]
    tex.paste(Image.fromarray(np.uint8(np.clip(panel,0,255))))
    d=ImageDraw.Draw(tex)
    def groove(pts,w=3,shadow='#131319',shine='#484951'):
        d.line([(x,y+2) for x,y in pts],shine,w+1,joint='curve')
        d.line(pts,shadow,w,joint='curve')
    groove([(471,335),(519,317),(748,317),(723,351),(491,351),(471,335)],3)
    groove([(509,334),(702,334)],2)
    for x in (757,784,811):groove([(x,350),(x+20,319)],4)
    groove([(843,349),(994,349)],2)
    groove([(1014,233),(1022,292),(1104,292),(1124,232)],2)
    groove([(1032,350),(1147,350),(1178,230)],4)
    groove([(1029,352),(1019,400),(1093,400),(1139,230)],3)
    groove([(1150,445),(1162,400),(1207,400),(1255,228)],4)
    groove([(1231,390),(1271,390),(1310,228)],3)
    groove([(122,402),(879,402)],3)
    for x in (191,426,622):groove([(x,405),(x+13,423)],6)
    d.polygon([(950,440),(1238,440),(1258,465),(960,465)],fill='#201f22')
    for x in range(997,1200,23):d.polygon([(x,456),(x+8,444),(x+20,444),(x+12,456)],fill='#847044')
    d.line([(1274,425),(1287,406),(1293,406),(1303,425),(1300,428),(1277,428),(1274,425)],fill='#743f34',width=4,joint='curve')
    # Longitudinal cool steel bevel ramp. Match the electric rim, not the sky behind it.
    stops=[(130,(182,251,255)),(140,(118,239,255)),(153,(76,219,249)),(162,(68,195,231)),(168,(68,133,173)),(180,(70,94,123)),(210,(69,83,100)),(245,(71,81,94)),(260,(81,87,97))]
    ramp=np.stack([np.interp(np.arange(120,266),[s[0] for s in stops],[s[1][c] for s in stops]) for c in range(3)],-1)[:,None,:]
    steel=np.array(ref.crop((0,120,1600,266)),float)
    y,x=np.mgrid[120:266,:1600]
    shade=(3*np.cos(x/159)+np.clip((x-1240)/260,0,1)**2*18+rng.normal(0,1.1,x.shape))[:,:,None]
    metal=ramp+shade
    sw=np.clip((y-180)/16,0,1)*np.clip((229-y)/16,0,1)*np.clip((x-240)/60,0,1)*np.clip((1400-x)/50,0,1)
    metal+=.21*sw[:,:,None]*(steel-metal)
    tex.paste(Image.fromarray(np.uint8(np.clip(metal,0,255))),(0,520))
    # Split reusable metal swatches into blocks. Last row belongs only to the grip.
    colors=[(39,38,44),(25,24,29),(47,47,53),(18,17,21),(72,74,82),(107,109,118),(88,100,112),(29,29,34),
            (197,154,80),(232,202,128),(151,106,53),(248,226,159),(130,91,50),(87,55,29),(178,137,71),(65,46,31),
            (160,158,151),(86,83,81),(45,43,43),(216,210,186),(90,224,252),(72,174,210),(108,136,163),(53,59,69),
            (81,49,36),(56,34,28),(101,68,46),(49,30,26),(78,47,35),(76,45,31),(62,41,33),(80,51,37)]
    for i,col in enumerate(colors):
        h=64 if i<24 else 128
        y,x=np.mgrid[:h,:256]
        micro=rng.normal(0,1,(h,256))
        scale=4 if i>=24 else 2 if 8<=i<=19 else 1
        grain=(micro+rng.normal(0,.44,(h,1)))*scale
        if i>=24:grain+=rng.normal(0,4,(h//2,128)).repeat(2,0).repeat(2,1)
        light=np.sin(x/60)*.041+np.sin(y/h*math.pi)*.064-.047
        if 8<=i<=19: light+=.043*np.cos(y/h*7)+.035*np.sin(x/19)
        block=np.clip(np.array(col)[None,None,:]*(1+light[:,:,None])+grain[:,:,None],0,255)
        tex.paste(Image.fromarray(np.uint8(block)),((i%8)*256,704+i//8*64))
    return tex

parts={}; groups={}; index={}
def part(group,name):
    global obj,index
    index={}
    obj=parts[name]=dict(type='mesh',name=name,uuid=uid(name),origin=[0,0,0],rotation=[0,0,0],color=len(parts)%8,export=True,vertices={},faces={})
    groups.setdefault(group,[]).append(obj['uuid'])
def unit(v):
    size=np.linalg.norm(v)
    assert size>1e-12,(v,obj['name'])
    return v/size

def face(pts,mat,rev=False,uv=None):
    if rev:pts=pts[::-1]
    pos=np.array([real(*p) for p in pts])
    if mat=='ref': uv=[(x,y) for x,y,z in pts]
    elif mat=='cold': uv=[(x,400+y) for x,y,z in pts]
    elif uv is None:
        # Local planar UV for all fittings, including oblique chamfers.
        e=unit(pos[1]-pos[0]); f=unit(np.cross(np.cross(e,pos[2]-pos[0]),e))
        tmp=np.array([pos@e,pos@f]).T
        sz=np.ptp(tmp,axis=0)
        uv=(tmp-tmp.min(0))/sz*np.minimum(sz*1700,[244,116 if mat>=24 else 52])+[mat%8*256+5,704+64*(mat//8)+5]
    elif rev:uv=uv[::-1]
    ids=[];uvs={}
    for p,t in zip(pos,uv):
        coord=tuple(round(float(v)*16,7) for v in p)
        if coord not in index:
            index[coord]=f'{len(index):05x}';obj['vertices'][index[coord]]=list(coord)
        key=index[coord];ids.append(key);uvs[key]=[round(float(v),4) for v in t]
    assert len(set(ids))==len(ids),(obj['name'],pts)
    obj['faces'][f'{len(obj["faces"]):05x}']=dict(vertices=ids,uv=uvs,texture=0)
def pair(pts,mat):
    face(pts,mat);face([(x,y,-z) for x,y,z in pts],mat,True)
def det(a,b,c):return (b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0])
def ccw(q):return q if sum(a[0]*b[1]-a[1]*b[0] for a,b in zip(q,q[1:]+q[:1]))>0 else q[::-1]
def triangulate(q):
    q=q[:]
    while len(q)>3:
        opts=[]
        for i,b in enumerate(q):
            a,c=q[i-1],q[(i+1)%len(q)]
            if det(a,b,c)<=1e-7:continue
            if any(min(det(a,b,v),det(b,c,v),det(c,a,v))>=-1e-6 for v in q if v not in (a,b,c)):continue
            opts.append((det(a,b,c)/max(1,math.dist(a,c)**2),i,[a,b,c]))
        if not opts:raise ValueError((obj['name'],q))
        _,i,tri=max(opts);yield tri;q.pop(i)
    assert det(*q)>1e-7,q
    yield q

def fill(q,mat):
    q=ccw(q)
    if len(q)==4 and min(det(q[i-2],q[i-1],q[i]) for i in range(4))>0:pair(q,mat)
    else:
        for tri in triangulate(q):pair(tri,mat)
def flank(a,b,z0,z1,mat):
    pair([(*a,z0),(*b,z0),(*b,z1),(*a,z1)],mat)
def slab(q,z0,z1,mat,side,skip=()):
    q=ccw(q);fill([(*p,z1) for p in q],mat)
    for i,(a,b) in enumerate(zip(q,q[1:]+q[:1])):
        if i in skip:continue
        m=side[i%len(side)] if isinstance(side,list) else side
        if not z0:face([(*a,-z1),(*b,-z1),(*b,z1),(*a,z1)],m)
        else:flank(a,b,z0,z1,m)

def bevel(q,z0,z1,inset,mat,sides):
    q=ccw(q);v=np.array(q,float)
    insetQ=[]
    for i,p in enumerate(v):
        a=unit(p-v[i-1]);b=unit(v[(i+1)%len(v)]-p)
        delta=np.array([-(a+b)[1],(a+b)[0]])/(1+a@b)
        insetQ.append(tuple(p+delta*inset))
    fill([(*p,z1) for p in insetQ],mat)
    for i,a in enumerate(q):
        j=(i+1)%len(q);b=q[j];c=insetQ[j];d=insetQ[i]
        m=sides[i%len(sides)] if isinstance(sides,list) else sides
        pair([(*a,z0),(*b,z0),(*c,z1),(*d,z1)],m)

def ring(x,y,profile,mats,n=16):
    # Profile proceeds along the outside from the substrate up to the lip, then inward.
    def pt(r,z,i):return (x+r*math.cos(i*math.tau/n),y+r*1.06*math.sin(i*math.tau/n),z)
    for (r,z),(s,h),m in zip(profile,profile[1:],mats):
        for i in range(n):
            q=[pt(r,z,i),pt(r,z,i+1),pt(s,h,i+1)]
            if s:q.append(pt(s,h,i))
            pair(q,m)

def axial(profile,mats,n=16):
    def p(x,r,t):return (x,310+1.06*r*math.cos(t),r*math.sin(t))
    for (x,r),(u,s),mat in zip(profile,profile[1:],mats):
        for i in range(n):
            a,b=(i+.5)*math.tau/n,(i+1.5)*math.tau/n
            ps=[p(x,r,a),p(x,r,b),p(u,s,b)]
            if s:ps.append(p(u,s,a))
            uv=None
            if mat==24:uv=[(4,900+i*120/n),(4,900+(i+1)*120/n),(250,900+(i+1)*120/n),(250,900+i*120/n)]
            face(ps,mat,uv=uv)

def blade():
    part('01 · Blade','01 · Cold steel / five notches')
    # Straight sections share the same plane through the notches.
    top=[(209,138)]
    for x in (1140,1203,1267,1331,1395):top.extend([(x,138),(x+4,163),(x+21,163),(x+37,138)])
    top.append((1457,138))
    seam=[(149,248)]
    for x in (274,466,650,839):seam.extend([(x-41,248),(x,220),(x+8,220),(x+5,248)])
    seam.extend([(1022,248),(1032,230),(1330,230),(1337,218),(1426,218)])
    q=top+seam[::-1]
    zs=lambda y:2.3+(y-138)*.130
    fill([(x,y,zs(y)) for x,y in q],'cold')
    for a,b in zip(top,top[1:]):
        face([(*a,-zs(a[1])),(*b,-zs(b[1])),(*b,zs(b[1])),(*a,zs(a[1]))],20 if b[1]==138 and a[1]==138 else 21)
    for a,b in [(seam[0],top[0]),(top[-1],seam[-1])]:
        face([(*a,-zs(a[1])),(*b,-zs(b[1])),(*b,zs(b[1])),(*a,zs(a[1]))],22)
    for a,b in zip(seam,seam[1:]):
        pair([(*a,zs(a[1])),(*b,zs(b[1])),(*b,19),(*a,19)],1 if a[1]!=b[1] else 4)
    part('01 · Blade','02 · Graphite centre')
    bottom=[(15,487),(812,487),(843,463),(1243,463),(1263,486),(1349,486),(1368,452),(1447,452),(1467,489),(1550,489)]
    q=seam+[(1457,138),(1550,138)]+bottom[::-1]
    fill([(*p,19) for p in q],'ref')
    for a,b in [(seam[0],bottom[0])]+list(zip(bottom,bottom[1:]))+[((1457,138),(1550,138))]:
        face([(*a,-19),(*b,-19),(*b,19),(*a,19)],2,rev=a[1]>200)
    part('01 · Blade','03 · Spine rail')
    slab([(809,487),(836,460),(1260,460),(1275,487)],0,18,8,[12,10,12,9])
    slab([(1340,487),(1363,450),(1455,450),(1472,487)],0,18,8,[12,10,12,9])
    pair([(834,482,18.1),(1255,482,18.1),(1259,487,18.1),(828,487,18.1)],10)
    pair([(1360,482,18.1),(1459,482,18.1),(1462,487,18.1),(1356,487,18.1)],10)
    part('01 · Blade','04 · Milled shoulder')
    q=[(66,397),(218,397),(245,376),(925,376),(946,392),(895,392),(883,403),(62,403)]
    bevel(q,18.95,23,2,4,[5,2,5,7,1,1,1,2])
    for x in (191,426,622):
        pair([(x-1,403,21),(x+6,403,21),(x+19,424,19.4),(x+12,424,19.4)],3)
    part('01 · Blade','05 · Stepped rear frame')
    q=[(817,486),(856,443),(894,390),(963,390),(1002,439),(1212,439),(1235,389),(1279,389),(1293,350),(1423,350),(1441,389),(1451,389),(1472,433),(1548,433),(1548,488),(1466,488),(1447,452),(1368,452),(1349,486),(1263,486),(1238,460),(847,460)]
    bevel(q,18.85,24.5,2.6,'ref',[4,2,5,4,5,2,5,2,2,4,4,2,5,1,1,1,1,1,1,1,1,1])
    # Inset line visible during the oblique inspection.
    bevel([(1251,437),(1276,463),(1325,463),(1354,393),(1431,393),(1427,375),(1341,375),(1312,442),(1281,442),(1267,427)],24.35,25.7,2.1,3,[4,4,4,4,4,2,1,1,1,2])
    part('01 · Blade','06 · Root and cheek recesses')
    slab([(1426,218),(1457,135),(1548,135),(1548,254),(1404,254)],19,25,1,[7,0,1,5,1])
    bevel([(1425,218),(1456,135),(1548,135),(1548,159),(1461,159),(1436,230)],24.8,30,2,0,[4,5,1,3,3,1])
    bevel([(1437,228),(1548,228),(1548,255),(1408,255),(1414,234)],24.8,30,2,0,[5,1,1,1,1])
    bevel([(1435,349),(1547,349),(1547,437),(1471,437)],18.9,23,3,1,3)
    bevel([(1425,346),(1549,346),(1549,360),(1440,360),(1474,431),(1549,431),(1549,491),(1466,491),(1446,449),(1443,394)],23,28,2,0,[1,2,1,1,5,1,1,5,2,1])
    for x,y in [(927,418),(1250,416),(1405,417)]:
        ring(x,y,[(11,24),(10,26),(8.5,29),(6,30),(4,28),(0,28)],[1,17,5,2,7],10)

def fittings():
    part('02 · Socket housing','07 · Brass frame and inlay')
    q=[(1282,327),(1306,254),(1546,254),(1546,347),(1283,347)]
    slab(q,18.9,30,8,[10,9,10,10,14]);bevel(q,30,33,4,9,[9,11,8,10,8])
    p=[(1288,326),(1309,260),(1490,260),(1499,271),(1499,318),(1490,330),(1293,330)]
    bevel(p,32.9,34,2,0,[10,13,13,13,10,11,10])
    bevel([(1529,270),(1544,260),(1544,334),(1529,324)],32.9,34,2,3,12)
    for x in (1358,1435):
        for s in (1,-1):
            y=255 if s<0 else 340
            q=[(x-11,y),(x-3,y+s*16),(x+4,y+s*16),(x+9,y)]
            bevel(q,20,31,2,8,[9,11,10,12])
        bevel([(x+14,287),(x+36,289),(x+36,303),(x+14,305)],33.9,38,2,8,[11,10,12,8])
    for i,x in enumerate((1358,1435)):
        part('02 · Socket housing',f'0{8+i} · Hollow socket {i+1}')
        ring(x,296,[(24.5,33.7),(24.5,38),(22,42),(18.4,43.5),(15.5,41),(14.4,38),(14.4,34.6),(0,34.6)], [13,8,9,11,12,15,3],20)
    part('03 · Crossguard','10 · Octagonal gold bar')
    # Raised flared tips, inset central enamel seam and silver fasteners.
    q=[(1531,89),(1547,60),(1584,60),(1600,89),(1600,123),(1595,142),(1595,472),(1600,490),(1600,531),(1584,560),(1547,560),(1531,531),(1531,490),(1537,472),(1537,142),(1531,123)]
    slab(q,0,36,8,[8,11,9,10,8,8,9,10,10,8,9,10,9,14,9,8])
    bevel(q,36,49,10,9,[9,11,9,8,8,8,8,8,10,8,9,9,11,11,11,11])
    pair([(1563.5,70,49.05),(1567.5,70,49.05),(1567.5,550,49.05),(1563.5,550,49.05)],15)
    for sign in (-1,1):
        def inner(x,y,z):return (x,y,z*sign)
        for u,v,k in [(36,27,9),(27,24,10),(24,22,13),(22,0,8)]:
            face([inner(1595.1,144,u),inner(1595.1,470,u),inner(1595.1,470,v),inner(1595.1,144,v)],k,sign<0)
    part('03 · Crossguard','11 · Four recessed guard bolts')
    for y in (157,234,337,412):
        ring(1565.5,y,[(15.4,48.95),(14.6,50),(13.5,51),(10.5,50),(9,49.5),(8.5,52),(6.4,54),(4.6,53.3),(0,53.3)],[13,11,8,15,18,16,17,2],12)

def handle():
    part('04 · Grip','12 · Ferrule and leather')
    axial([(1594,28),(1602,30),(1615,30),(1617,28),(1624,28),(1624,32),(1627,34),(1651,31),(1653,29),(1653,26),(1660,26),(1662,24),(1950,24),(1952,27),(1962,27),(1966,30),(1990,30),(1995,25),(2003,25),(2008,18),(2008,0)],
        [17,16,19,17,12,9,8,9,10,16,17,24,12,8,9,8,11,14,9,10],20)
    part('04 · Grip','13 · Diamond studs')
    for x in (1716,1796,1876):
        def stay(dx,j):
            u=j*math.pi/6
            return (x+dx+16*(1-math.cos(u)),310+26.9*math.sin(u),25.4*math.cos(u))
        for i in range(-3,3):
            pair([stay(-6,i),stay(6,i),stay(6,i+1),stay(-6,i+1)],8)
        bevel([(x-28,310),(x,285),(x+26,310),(x,335)],18,26.5,4,12,[11,8,9,10])
        bevel([(x-19,310),(x,293),(x+17,310),(x,327)],26.4,27.1,2,10,9)
        ring(x,310,[(12,27),(11,29),(8,31),(6,32),(0,32)],[12,9,8,14],10)

def export():
    tex=atlas(); png=io.BytesIO();tex.save(png,format='PNG')
    source='data:image/png;base64,'+base64.b64encode(png.getvalue()).decode()
    model=dict(meta=dict(format_version='4.10',model_format='free',box_uv=False),name='毁灭剑 · Greatsword',resolution=dict(width=width,height=height),
        elements=list(parts.values()),outliner=[dict(name=k,uuid=uid(k),origin=[0,0,0],rotation=[0,0,0],children=v) for k,v in groups.items()],
        textures=[dict(id='0',uuid=uid('greatsword.png'),name='greatsword.png',width=width,height=height,uv_width=width,uv_height=height,saved=True,mode='bitmap',source=source)])
    BB.write_text(json.dumps(model,ensure_ascii=False,separators=(',',':')),encoding='utf8')
    pack()

def pack():
    model=json.loads(BB.read_text(encoding='utf8'));tex=model['textures'][0]
    data=base64.b64decode(tex['source'].split(',')[1])
    assert Image.open(io.BytesIO(data)).size==(tex['uv_width'],tex['uv_height'])
    stream=io.BytesIO(); count=0; bounds=[]; unique=set()
    for el in model['elements']:
        assert not any(el['rotation']) and el['type']=='mesh'
        for f in el['faces'].values():
            ids=f['vertices'];assert 3<=len(ids)<=4
            p=np.array([el['vertices'][k] for k in ids])/16
            coords=tuple(sorted(map(tuple,p)))
            assert coords not in unique,(el['name'],p)
            unique.add(coords)
            n=unit(np.cross(p[1]-p[0],p[2]-p[0]));bounds.extend(p)
            uv=np.array([f['uv'][k] for k in ids])/[tex['uv_width'],tex['uv_height']]
            assert np.isfinite(uv).all() and uv.min()>=0 and uv.max()<=1,(el['name'],uv)
            assert abs(det(*uv[:3]))>1e-12,(el['name'],p,uv)
            for j in (0,1,2,len(ids)-1):
                stream.write(struct.pack('>8fB',*p[j],*uv[j],*n,int(uv[j,1]<.557 and uv[j,1]>.51)))
                count+=1
    assert count<14000,count
    (R/'textures/item/greatsword.png').write_bytes(data)
    (R/'geometry/greatsword.bin').write_bytes(struct.pack('>4sI',b'DUET',count)+stream.getvalue())
    print('parts',len(model['elements']),'faces',len(unique),'vertices',count,'bounds',np.min(bounds,0),np.max(bounds,0))
if __name__=='__main__':
    import sys
    if '--pack' in sys.argv:pack()
    else:blade();fittings();handle();export()
