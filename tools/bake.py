"""Bake the editable mesh into grip-local space and create the inspection props."""
import json, math, struct, shutil
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont

root=Path(__file__).resolve().parents[1]
assets=root/'src/main/resources/assets/apexduet'
models=assets/'geometry'
textures=assets/'textures/item'
models.mkdir(exist_ok=True); textures.mkdir(parents=True,exist_ok=True)
model=json.loads((root.parent/'Apex-Twin-Blades.bbmodel').read_bytes())
finish_source = root.parent/'Twin-Blades-Finishes.png'
if finish_source.exists():
    shutil.copyfile(finish_source,textures/'finish.png')
vertices=[]

def face(points,uv,glow=0):
    normal=np.cross(np.subtract(points[1],points[0]),np.subtract(points[2],points[0]))
    length=np.linalg.norm(normal)
    if length<1e-9:return
    normal=normal/length
    for i in ([0,1,2,2] if len(points)==3 else [0,1,2,3]):
        vertices.append((*points[i],*uv[i],*normal,glow))

def save(name):
    with (models/(name+'.bin')).open('wb') as out:
        out.write(struct.pack('>II',0x44554554,len(vertices)))
        for v in vertices:out.write(struct.pack('>8fB',*v))
    vertices.clear()

# Local +X runs from the grip toward the crystal tip.
axis=np.array([-.91,-.415]);axis/=np.linalg.norm(axis)
for elem in model['elements']:
    if not elem['name'].startswith('R '):continue
    vs={}
    for key,pt in elem['vertices'].items():
        x,y,z=np.array(pt)+elem['origin']-np.array([(980-588)*.045,(481-485)*.045,0])
        vs[key]=[(x*axis[0]+y*axis[1])/48,(-x*axis[1]+y*axis[0])/48,z/48]
    for f in elem['faces'].values():
        ids=f['vertices'];uv=np.array([f['uv'][k] for k in ids])/1024
        u,v=uv.mean(0);glow=int((u>.46 and v<.16) or (v>.84 and u<.54))
        face([vs[k] for k in ids],uv,glow)
save('blade')

palette=['#25372c','#37563e','#a8853c','#dabb72','#e3ca83','#714b2f','#e59b78','#f3d7a0',
         '#e9e2ce','#a65036','#35271e','#dfaf59','#c0dcf4','#eeeeee','#ec98ff','#fff2e4']
sheet=Image.new('RGB',(256,256));d=ImageDraw.Draw(sheet)
for i,col in enumerate(palette):
    x,y=(i%4)*64,(i//4)*64
    d.rectangle((x,y,x+63,y+63),fill=col)
    if i in [6,7,8]:
        for k in range(-43,93,12):
            d.line((x+max(0,k),y+max(0,-k),x+min(62,k+63),y+min(62,62-k)),fill='#efc7a9',width=2)
d.rectangle((0,192,63,255),fill='#e0bf72');d.rectangle((2,194,61,253),outline='#8d6332',width=2)
d.polygon([(27,211),(32,199),(37,211),(32,208)],fill='#7e2d31')
d.text((7,216),'DUET',fill='#3a332b',font=ImageFont.load_default(size=18))
d.text((9,236),'RESERVE',fill='#62482f',font=ImageFont.load_default(size=10))
sheet.save(textures/'props.png')

def tile(i):
    x,y=(i%4)*.25,(i//4)*.25
    return [(x+.01,y+.24),(x+.24,y+.24),(x+.24,y+.01),(x+.01,y+.01)]

def turn(profile,n=20,label=False):
    for (y,r,mat),(yy,rr,_) in zip(profile,profile[1:]):
        for i in range(n):
            def point(j,height,rad):
                a=math.tau*j/n;return [rad*math.cos(a),height,rad*math.sin(a)]
            pts=[point(i+1,y,r),point(i,y,r),point(i,yy,rr),point(i+1,yy,rr)]
            uv=tile(mat)
            if label and mat==4 and 2<=i<8:
                u=(i-2)/6;v=(i-1)/6
                uv=[(.249-v*.248,.997),(.249-u*.248,.997),(.249-u*.248,.752),(.249-v*.248,.752)]
            face(pts,uv)
turn([(-.25,.001,0),(-.249,.083,0),(-.23,.095,1),(-.15,.097,4),(.025,.097,1),
      (.09,.091,1),(.16,.063,1),(.21,.034,2),(.32,.028,3),(.345,.034,2),(.35,.001,2)],label=True)
save('bottle')
turn([(0,.001,5),(.001,.026,5),(.055,.03,5),(.074,.031,5),(.075,.001,5)],12);save('cork')
def oval(rx,ry,rz,y,mat):
    for a in range(1,4):
        for b in range(10):
            def v(i,j):
                t=.015+(math.pi-.03)*i/5;p=j*math.tau/12
                return [rx*math.sin(t)*math.cos(p),y+ry*math.cos(t),rz*math.sin(t)*math.sin(p)]
            face([v(a-1,b),v(a,b),v(a,b+1),v(a-1,b+1)][::-1],tile(mat))
oval(.070,.027,.036,0,8);oval(.079,.022,.040,.022,6);save('sushi')
for sign in (-1,1):
    def rod(j,h,r):
        angle=math.tau*j/6
        t=(h+.17)/.54
        return [h,sign*(.012+.005*t)+r*math.cos(angle),sign*(.041-.008*t)+r*math.sin(angle)]
    for i in range(6):
        for x0,x1,r0,r1,mat in [(-.17,-.12,.008,.008,11),(-.12,.37,.008,.0027,10)]:
            face([rod(i,x0,r0),rod(i+1,x0,r0),rod(i+1,x1,r1),rod(i,x1,r1)],tile(mat))
        for h,r,flip in [(-.17,.008,True),(.37,.0027,False)]:
            cap=[rod(i,h,r),rod(i+1,h,r),rod(0,h,0)]
            face(cap[::-1] if flip else cap,tile(11 if flip else 10))
save('sticks')
