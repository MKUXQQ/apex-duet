"""Offline perspective projection of packaged POV transforms, mesh UVs and Minecraft's ArmFrame."""
import sys,struct,math,io
from pathlib import Path
import numpy as np
from PIL import Image,ImageDraw,ImageFont
from bake_octane_pov import ROOT,DEST
sys.path.insert(0,str(ROOT/'CAR-Checks/octane/deliverables/candidates/octane-gui-final'))
from render_icons import load
import zipfile
jar=Path.home()/'.gradle/caches/fabric-loom/26.3/minecraft-client.jar'
with zipfile.ZipFile(jar) as z: skin=np.asarray(Image.open(io.BytesIO(z.read('assets/minecraft/textures/entity/player/wide/steve.png'))).convert('RGBA'))
assets=DEST.parent
K=load(assets,'octane_butterfly_knife','octane_heirloom')
S=load(assets,'octane_epipen_body','octane_epipen')
U=load(assets,'octane_epipen_surge','octane_epipen')
G=load(assets,'octane_epipen_glass','octane_epipen')
f=io.BytesIO((DEST/'octane_pov.bin').read_bytes())
_,count,*ranges=struct.unpack('>II9I',f.read(44))
clips=[]
for _ in range(count):
 n,j,fps=struct.unpack('>IIf',f.read(12));clips.append((np.frombuffer(f.read(n*(6+12*j)*4),'>f4').reshape(n,-1),fps))
W,H=416,224
def raster(img,depth,pts,tex,uv,lit):
 z=-pts[:,:,2];xy=pts[:,:,:2]*[1,-1]/np.maximum(.02,z[:,:,None])*H/(2*math.tan(math.radians(70/2)))+[W/2,H/2]
 for k,tri in enumerate(xy):
    if min(z[k])<.046:
        if max(z[k])<=.046:continue
        poly=[]
        for j in range(3):
            a,b=pts[k,j-1],pts[k,j];ua,ub=uv[k,j-1],uv[k,j]
            insideA=a[2]<=-.046;insideB=b[2]<=-.046
            if insideA!=insideB:
                f=(-.0460001-a[2])/(b[2]-a[2]);poly.append((a+f*(b-a),ua+f*(ub-ua)))
            if insideB:poly.append((b,ub))
        for j in range(1,len(poly)-1):
            chunk=[poly[0],poly[j],poly[j+1]]
            raster(img,depth,np.array([[p for p,u in chunk]]),tex,np.array([[u for p,u in chunk]]),[lit[k]])
        continue
    a=np.maximum(0,np.floor(tri.min(0)).astype(int));b=np.minimum([W,H],np.ceil(tri.max(0)).astype(int)+1)
    if np.any(b<=a):continue
    x=np.arange(a[0],b[0])[None,:]+.5;y=np.arange(a[1],b[1])[:,None]+.5
    (p,q),(r,s),(t,u)=tri;den=(s-u)*(p-t)+(t-r)*(q-u)
    if abs(den)<1e-8:continue
    v1=((s-u)*(x-t)+(t-r)*(y-u))/den;v2=((u-q)*(x-t)+(p-t)*(y-u))/den;v3=1-v1-v2
    zz=((v1/z[k,0])+(v2/z[k,1])+(v3/z[k,2]));dp=depth[a[1]:b[1],a[0]:b[0]]
    use=(v1>=0)&(v2>=0)&(v3>=0)&(zz>dp)
    if not use.any():continue
    weights=np.stack([v1[use],v2[use],v3[use]],axis=1)/z[k]/zz[use,None];st=weights@uv[k]
    px=(st[:,0]*tex.shape[1]).astype(int).clip(0,tex.shape[1]-1);py=(st[:,1]*tex.shape[0]).astype(int).clip(0,tex.shape[0]-1)
    colors=tex[py,px];ok=colors[:,3]>63;yy,xx=np.nonzero(use);yy,xx=yy[ok],xx[ok]
    normal=np.cross(pts[k,1]-pts[k,0],pts[k,2]-pts[k,0]);normal/=max(np.linalg.norm(normal),1e-10)
    brightness=1 if lit[k] else .79+.21*abs(normal@np.array([-.3,.55,.77]))
    img[a[1]:b[1],a[0]:b[0]][yy,xx]=np.uint8(colors[ok,:3]*brightness);dp[yy,xx]=zz[yy,xx]
def arm(img,dep,v,side):
    hand=v+np.array([side*.024,-.019,.014]);yaxis=hand-np.array([side*.61,-.66,.11]);yaxis/=np.linalg.norm(yaxis)
    xaxis=np.array([-1.,0,0])+yaxis*yaxis[0];xaxis/=np.linalg.norm(xaxis);zaxis=np.cross(xaxis,yaxis)
    a=side*.24;basis=np.stack([xaxis*np.cos(a)-zaxis*np.sin(a),yaxis,zaxis*np.cos(a)+xaxis*np.sin(a)],axis=1)
    cube=np.array([[x,y,z] for x in (-(2+side),2-side) for y in (-2,10) for z in (-2,2)],dtype=float)
    cube=(cube+[side,-8.8,0])/16*[.72,1.04,.72];cube=cube@basis.T+hand
    ids=[[0,2,3,1],[4,5,7,6],[0,4,6,2],[1,3,7,5],[2,6,7,3],[0,1,5,4]]
    for i,face in enumerate(ids):
        pts=cube[np.array(face)[[0,1,2,0,2,3]]].reshape(2,3,3)
        u,v=(40,16) if side==1 else (32,48)
        sx,sy,sw,sh=[(0,4,4,12),(8,4,4,12),(4,4,4,12),(12,4,4,12),(8,0,4,4),(4,0,4,4)][i]
        # Match UV orientation to the local Y axis so the sleeve remains at the shoulder.
        if i<4:
            points=np.array(face)
            a=np.array([(j//2)%2 for j in points]);b=np.array([j%2 if i<2 else j//4 for j in points])
            st=np.stack([u+sx+b*(sw-.01),v+sy+a*(sh-.01)],axis=1)/64
        else:st=np.array([[u+sx,v+sy],[u+sx,v+sy+sh],[u+sx+sw,v+sy+sh],[u+sx+sw,v+sy]])/64
        raster(img,dep,pts,skin,st[[0,1,2,0,2,3]].reshape(2,3,2),[False]*2)
def render(id,frame):
    arr,fps=clips[id];row=arr[min(frame,len(arr)-1)];mat=row[6:].reshape(-1,3,4)
    img=np.array(Image.new('RGB',(W,H),(49,62,66)));dep=np.zeros((H,W));img[H//2:]=[59,69,67]
    img[H//2-3:H//2+4,W//2]=[121,145,141];img[H//2,W//2-3:W//2+4]=[121,145,141]
    if id<6:arm(img,dep,row[:3],1)
    arm(img,dep,row[3:6],-1)
    def piece(model,a,b,j):
        data,lit,tex=model;t=data[a:b];pts=t[:,:,:3]@mat[j,:,:3].T+mat[j,:,3];raster(img,dep,pts,tex,t[:,:,3:5],lit[a:b])
    if id<6:
        start=0
        for j,ct in enumerate(ranges):piece(K,start,start+ct//4,j);start+=ct//4
    else:
        for model in ([S] if id<9 else [U,G]):piece(model,0,len(model[0]),0)
    return Image.fromarray(img)
if __name__=='__main__':
    font=ImageFont.truetype('msyh.ttc',15)
    board=Image.new('RGB',(W*3,(H+29)*3),'#182124');d=ImageDraw.Draw(board)
    for i,(c,t,l) in enumerate([(1,12,'亮刀'),(2,41,'检视'),(2,112,'检视'),(4,26,'冲刺'),(5,11,'挥击'),(6,3,'普通针：抬手'),(7,12,'普通针：持续'),(9,7,'超载：换针'),(10,30,'超载：持续')]):
        x=i%3*W;y=i//3*(H+29);board.paste(render(c,t),(x,y));d.text((x+11,y+H+3),l+'    '+('%.2f s'%(t/clips[c][1])),font=font,fill='#e1ead8')
    board.save(ROOT/'Octane-First-Person-2.7.png')
