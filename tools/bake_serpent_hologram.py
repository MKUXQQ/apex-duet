from __future__ import annotations
import base64,hashlib,json,struct,sys
from pathlib import Path
import numpy as np
ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/apexduet'; GEOMETRY=ASSETS/'geometry'; ANIMS=ASSETS/'animations'; WORK=ROOT/'_work/serpent-hologram-assets'
MODEL=ROOT/'_work/serpent-native-vmodel/export/mdl/heirloom_hooksword_v24_maniaworld_v/heirloom_hooksword_v24_maniaworld_v_LOD0.cast'; ANIM_ROOT=ROOT/'_work/serpent-native-motion/export/animseq'
sys.path.insert(0,str(ROOT/'_work/dorsal-animation-source-2.33'))
import cast
from native_motion import qmatrix,qnorm
import math
def slerp(a,b,t):
 a=qnorm(a);b=qnorm(b);dot=float(a@b)
 if dot<0:b=-b;dot=-dot
 if dot>.9995:return qnorm(a+(b-a)*t)
 theta=math.acos(max(-1.,min(1.,dot)));return qnorm((a*math.sin((1-t)*theta)+b*math.sin(t*theta))/math.sin(theta))
GROUPS=[f'def_c_hologram_{i}' for i in range(1,8)]; CLIPS=['inspect_bounty']
G=np.eye(4); G[:3,:3]=np.array([[0.,1.,0.],[0.,0.,1.],[1.,0.,0.]])*.05; G[:3,3]=[-.160,0.,0.]
def walk(n):
 yield n
 for c in n.childNodes: yield from walk(c)
def nodes(path): return [n for r in cast.Cast.load(str(path)).Roots() for n in walk(r)]
def mat(p,q,s=(1.,1.,1.)):
 m=np.eye(4);m[:3,:3]=qmatrix(q)@np.diag(s);m[:3,3]=p;return m
def model_data():
 ns=nodes(MODEL); mdl=next(n for n in ns if isinstance(n,cast.Model)); bones=mdl.Skeleton().Bones(); names={b.Name():i for i,b in enumerate(bones)}; worlds=[]
 for b in bones:
  m=mat(b.LocalPosition(),b.LocalRotation(),b.Scale() or (1.,1.,1.));worlds.append(worlds[b.ParentIndex()]@m if b.ParentIndex()>=0 else m)
 base_inv=np.linalg.inv(worlds[names['def_c_base']]);mesh=next(n for n in ns if isinstance(n,cast.Mesh) and 'hologram' in n.Name().lower());p=np.asarray(mesh.VertexPositionBuffer(),float).reshape(-1,3);normal=np.asarray(mesh.VertexNormalBuffer(),float).reshape(-1,3);uv=np.asarray(mesh.VertexUVLayerBuffer(0),float).reshape(-1,2);faces=np.asarray(mesh.FaceBuffer(),int).reshape(-1,3);bid=np.asarray(mesh.VertexWeightBoneBuffer(),int).reshape(-1);weights=np.asarray(mesh.VertexWeightValueBuffer(),float).reshape(-1);vn=[bones[int(i)].Name() for i in bid]
 if set(vn)!=set(GROUPS) or np.max(np.abs(weights-1))>1e-6: raise ValueError('hologram must be seven single-weight groups')
 q=(np.c_[p,np.ones(len(p))]@base_inv.T@G.T)[:,:3];nt=G[:3,:3]@base_inv[:3,:3];qn=normal@nt.T;qn/=np.maximum(np.linalg.norm(qn,axis=1,keepdims=True),1e-9);gid=np.asarray([GROUPS.index(n) for n in vn],dtype=np.uint8)
 return bones,names,worlds,q,uv,qn,gid,faces
def export_geometry(data):
 bones,names,worlds,q,uv,qn,gid,faces=data;out=bytearray(struct.pack('>4I',0x53484f47,1,len(q),len(faces)*4))
 for i in range(len(q)):out.extend(struct.pack('>8fB',*q[i],*uv[i],*qn[i],int(gid[i])))
 for f in faces:out.extend(struct.pack('>4H',int(f[0]),int(f[1]),int(f[2]),int(f[2])))
 path=GEOMETRY/'serpent_hologram_skin.bin';path.write_bytes(out);return {'path':str(path.relative_to(ROOT)),'vertices':len(q),'triangles':len(faces),'bounds':[q.min(0).tolist(),q.max(0).tolist()],'groups':GROUPS,'sha256':hashlib.sha256(out).hexdigest()}
def clip_rows(name,model):
 bones,names,worlds,*_=model;bind_inv={g:np.linalg.inv(worlds[names[g]]) for g in GROUPS};src=next(ANIM_ROOT.rglob(name+'_0.cast'));anim=next(n for n in nodes(src) if isinstance(n,cast.Animation));skel=anim.Skeleton().Bones();snames={b.Name():i for i,b in enumerate(skel)};curves={(c.NodeName(),c.KeyPropertyName()):(np.asarray(c.KeyFrameBuffer(),float),np.asarray(c.KeyValueBuffer(),float).reshape(-1,4) if c.KeyPropertyName()=='rq' else np.asarray(c.KeyValueBuffer(),float)) for c in anim.Curves()};last=max(int(max(c.KeyFrameBuffer())) for c in anim.Curves());needed=set()
 for name_bone in ['def_c_base',*GROUPS]:
  i=snames[name_bone]
  while i>=0:needed.add(i);i=skel[i].ParentIndex()
 def at(b,f,prop,default):
  t=curves.get((b.Name(),prop))
  if t is None:return default
  ts,vs=t;j=max(0,int(np.searchsorted(ts,f,side='right')-1))
  if len(ts)==1 or j==len(ts)-1 or ts[j]==f:return vs[j]
  u=(f-ts[j])/(ts[j+1]-ts[j]);return slerp(qnorm(vs[j]),qnorm(vs[j+1]),u) if prop=='rq' else vs[j]+(vs[j+1]-vs[j])*u
 rows=[]
 for sample in range(last*4+1):
  f=sample/4
  wm=[None]*len(skel)
  for i,b in enumerate(skel):
   if i not in needed:continue
   p=np.array([at(b,f,k,b.LocalPosition()[j]) for j,k in enumerate(('tx','ty','tz'))]);r=qnorm(at(b,f,'rq',b.LocalRotation()));bs=b.Scale() or (1.,1.,1.);s=np.array([at(b,f,k,bs[j]) for j,k in enumerate(('sx','sy','sz'))]);local=mat(p,r,s);par=b.ParentIndex();wm[i]=wm[par]@local if par>=0 else local
  base=wm[snames['def_c_base']];row=[]
  for g in GROUPS:
   delta=G@np.linalg.inv(base)@wm[snames[g]]@bind_inv[g]@worlds[names['def_c_base']]@np.linalg.inv(G)
   if not np.isfinite(delta).all():raise ValueError(f'nonfinite {name} frame {f}')
   row.extend(delta[:3,:].reshape(-1).tolist())
  rows.append(row)
 rows=np.asarray(rows,np.float32);dest=ANIMS/f'serpent_hologram_{name}.bin';blob=struct.pack('>IIfII',0x53484f41,1,float(anim.Framerate())*4,len(rows),len(GROUPS))+rows.astype('>f4').tobytes();dest.write_bytes(blob);saved=np.frombuffer(dest.read_bytes(),dtype='>f4',offset=20).reshape(rows.shape)
 if np.max(np.abs(saved-rows))>2e-6:raise ValueError(f'saved mismatch {name}')
 return {'name':name,'source':str(src.relative_to(ROOT)),'fps':float(anim.Framerate())*4,'source_fps':float(anim.Framerate()),'last_frame':last,'duration':last/float(anim.Framerate()),'frames':len(rows),'shape':list(rows.shape),'max_saved_error':float(np.max(np.abs(saved-rows))),'sha256':hashlib.sha256(dest.read_bytes()).hexdigest()}
def save_editable_textures():
 path=ROOT/'models/blockbench/serpent_sting.bbmodel'
 project=json.loads(path.read_text(encoding='utf-8'))
 for texture in project['textures']:
  image=ASSETS/'textures/item'/texture['name']
  if not image.is_file():raise ValueError(f'Missing editable texture {image}')
  texture['source']='data:image/png;base64,'+base64.b64encode(image.read_bytes()).decode('ascii')
  texture['path']=str(image)
  texture['relative_path']='../../src/main/resources/assets/apexduet/textures/item/'+image.name
 path.write_text(json.dumps(project,separators=(',',':'),ensure_ascii=False)+'\n',encoding='utf-8')

def main():
 WORK.mkdir(parents=True,exist_ok=True);GEOMETRY.mkdir(parents=True,exist_ok=True);ANIMS.mkdir(parents=True,exist_ok=True);model=model_data();report={'status':'PASS','geometry':export_geometry(model),'clips':[clip_rows(c,model) for c in CLIPS],'format':{'geometry':'SHOG v1: pos3 uv2 normal3 bone8 index16 quad','animation':'SHOA v1: fps frame_count bone_count; seven affine 3x4 deltas per frame'},'source':'official CAST absolute tracks, no retiming','limitations':['No Java/GPU/game validation; main call-site integration remains with host.']};(WORK/'hologram-skin-validation.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8');print(json.dumps(report,ensure_ascii=False,indent=2))
if __name__=='__main__':
 main()
 save_editable_textures()
