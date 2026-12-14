"""Preserve original Hooksword smear topology and source-time local bone curves."""
from pathlib import Path
import hashlib,json,math,shutil,struct,sys
import numpy as np
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'_work/serpent-native-fx'
ASSETS=ROOT/'src/main/resources/assets/apexduet'
SOURCE_MODEL=ROOT/'_work/serpent-native-vmodel/export/mdl/heirloom_hooksword_v24_maniaworld_v/heirloom_hooksword_v24_maniaworld_v_LOD0.cast'
ANIM=ROOT/'_work/serpent-native-motion/export/animseq'
TEXTURE=ROOT/'_work/serpent-native-source-review/export/mdl/heirloom_hooksword_v24_maniaworld_w/heirloom_hooksword_v24_maniaworld_w/hooksword_smear_col.png'
sys.path.insert(0,str(ROOT/'_work/dorsal-animation-source-2.33'))
import cast
from native_motion import qmul,qinv,qrot,qnorm,qmatrix
UNIT=.0235;C=np.array([0.,1.,0.,0.]);WIDTH=127
BONES=[f'def_c_blade_smear_{row}_{part}' for row in ('top','main','bottom') for part in ('start','mid1','mid2','end')]
MAPPING={'draw':['drawfirst','draw_lefthook','draw_basic_01','draw_Gui','draw_guardflip','draw_sidespin','draw_swingup','draw_sprinting_verticalSwing','draw_sprinting_unsheath'],
'inspect':['inspect_checkitout','inspect_blade','inspect_cellsplit','inspect_bounty'],
'attack':['melee_idle_upleftslash','melee_idle_uprightslash','melee_idle_sideslash','melee_crouch_uppercut','melee_crouch_handlestrike','melee_crouch_hookrake','melee_sprinting_bluntstab','melee_sprinting_downslash','melee_sliding','melee_jump','melee_door_01']}
def walk(n):
 yield n
 for child in n.childNodes:yield from walk(child)
def nodes(path):return [n for root in cast.Cast.load(str(path)).Roots() for n in walk(root)]
def matrix(p,q,s=(1,1,1)):
 m=np.eye(4);m[:3,:3]=qmatrix(q)@np.diag(s);m[:3,3]=p;return m
def slerp(a,b,u):
 a,b=qnorm(a),qnorm(b);dot=a@b
 if dot<0:b,dot=-b,-dot
 if dot>.9995:return qnorm(a+(b-a)*u)
 theta=math.acos(np.clip(dot,-1,1));return qnorm((a*math.sin((1-u)*theta)+b*math.sin(u*theta))/math.sin(theta))
def source(name):
 matches=list(ANIM.rglob(name+'_0.cast'))
 if len(matches)!=1:raise ValueError((name,len(matches)))
 return matches[0]
def model():
 ns=nodes(SOURCE_MODEL);mdl=next(n for n in ns if isinstance(n,cast.Model));bones=mdl.Skeleton().Bones();names={b.Name():i for i,b in enumerate(bones)}
 world=[]
 for b in bones:
  m=matrix(b.LocalPosition(),b.LocalRotation(),b.Scale() or [1,1,1]);world.append(world[b.ParentIndex()]@m if b.ParentIndex()>=0 else m)
 base=world[names['def_c_base']];inverse_base=np.linalg.inv(base)
 mesh=next(n for n in ns if isinstance(n,cast.Mesh) and n.Name().startswith('smear_1'))
 p=np.asarray(mesh.VertexPositionBuffer()).reshape(-1,3);p=(np.c_[p,np.ones(len(p))]@inverse_base.T)[:,:3]
 uv=np.asarray(mesh.VertexUVLayerBuffer(0)).reshape(-1,2);faces=np.asarray(mesh.FaceBuffer()).reshape(-1,3)
 wb=np.asarray(mesh.VertexWeightBoneBuffer()).reshape(-1,3);wv=np.asarray(mesh.VertexWeightValueBuffer()).reshape(-1,3)
 ids=np.zeros_like(wb)
 for i in range(len(p)):
  for j in range(3):
   if wv[i,j]>0:ids[i,j]=BONES.index(bones[wb[i,j]].Name())
 assert len(p)==33 and len(faces)==40 and np.max(abs(wv.sum(1)-1))<.0002
 inverse_bind=[np.linalg.inv(inverse_base@world[names[name]]) for name in BONES]
 parents=[-1 if bones[names[name]].ParentIndex()==names['def_c_base'] else BONES.index(bones[bones[names[name]].ParentIndex()].Name()) for name in BONES]
 pairs=[]
 for value in np.unique(uv[:,1]):
  row=np.where(abs(uv[:,1]-value)<1e-6)[0];pairs.append([int(row[np.argmin(uv[row,0])]),int(row[np.argmax(uv[row,0])])])
 bind_width=max(float(np.linalg.norm(p[a]-p[b])) for a,b in pairs)
 path=ASSETS/'geometry/serpent_sting_native_smear.bin';blob=struct.pack('>6IfI',0x53534D52,1,len(p),len(faces),len(BONES),3,bind_width,len(pairs))
 for parent,inv in zip(parents,inverse_bind):blob+=struct.pack('>i',parent)+np.asarray(inv[:3],dtype='>f4').tobytes()
 for i in range(len(p)):
  blob+=struct.pack('>5f',*p[i],*uv[i])
  for j in range(3):blob+=struct.pack('>Bf',ids[i,j],wv[i,j])
 blob+=np.asarray(faces,dtype='>u2').tobytes()+np.asarray(pairs,dtype='>u2').tobytes();path.write_bytes(blob)
 assert path.read_bytes()==blob
 return p,uv,faces,ids,wv,inverse_bind,parents,pairs,bind_width

def animation(path):
 a=next(n for n in nodes(path) if isinstance(n,cast.Animation));bones=a.Skeleton().Bones();names={b.Name():i for i,b in enumerate(bones)}
 curves=a.Curves();assert all(c.Mode()=='absolute' for c in curves)
 tracks={(c.NodeName(),c.KeyPropertyName()):(np.asarray(c.KeyFrameBuffer()),np.asarray(c.KeyValueBuffer()).reshape(-1,4) if c.KeyPropertyName()=='rq' else np.asarray(c.KeyValueBuffer())) for c in curves}
 last=max(int(max(c.KeyFrameBuffer())) for c in curves);needed=set()
 for name in ['jx_c_camera','def_c_base']+BONES:
  i=names[name]
  while i>=0:needed.add(i);i=bones[i].ParentIndex()
 rows=[];source_scale=[]
 for frame in range(last+1):
  world=[None]*len(bones);rot=[None]*len(bones);locals={}
  for i,b in enumerate(bones):
   if i not in needed:continue
   def at(prop,default):
    track=tracks.get((b.Name(),prop))
    if track is None:return default
    times,values=track;j=max(0,int(np.searchsorted(times,frame,side='right')-1))
    if len(times)==1 or j==len(times)-1 or times[j]==frame:return values[j]
    u=(frame-times[j])/(times[j+1]-times[j]);return slerp(values[j],values[j+1],u) if prop=='rq' else values[j]+(values[j+1]-values[j])*u
   p=np.array([at(v,b.LocalPosition()[j]) for j,v in enumerate(('tx','ty','tz'))]);q=qnorm(at('rq',b.LocalRotation()));bs=b.Scale() or [1,1,1];s=np.array([at(v,bs[j]) for j,v in enumerate(('sx','sy','sz'))])
   local=matrix(p,q,s);parent=b.ParentIndex();world[i]=world[parent]@local if parent>=0 else local;rot[i]=qnorm(qmul(rot[parent],q)) if parent>=0 else q
   if b.Name() in BONES:locals[b.Name()]=np.r_[p,q,s];source_scale.append(s)
   elif b.Name()!='jx_c_camera':assert np.max(abs(s-1))<1e-5,(path,b.Name(),frame,s)
  camera=names['jx_c_camera'];base=names['def_c_base'];inverse=qinv(rot[camera]);bp=qrot(C,qrot(inverse,world[base][:3,3]-world[camera][:3,3]))*UNIT;bq=qnorm(qmul(C,qmul(inverse,rot[base])))
  rows.append(np.r_[bp,bq,*[locals[name] for name in BONES]])
 rows=np.asarray(rows);assert rows.shape==(last+1,WIDTH) and np.isfinite(rows).all()
 for offset in [3]+[7+j*10+3 for j in range(12)]:
  for f in range(1,len(rows)):
   if rows[f-1,offset:offset+4]@rows[f,offset:offset+4]<0:rows[f,offset:offset+4]*=-1
 return rows,a.Framerate(),last,np.asarray(source_scale)

def deform(row,p,ids,weights,inverse_bind,parents):
 matrices=[]
 outer=matrix(row[:3],row[3:7]);outer[:3,:3]*=UNIT
 for j in range(12):
  o=7+j*10;local=matrix(row[o:o+3],row[o+3:o+7],row[o+7:o+10]);matrices.append(matrices[parents[j]]@local if parents[j]>=0 else local)
 deformed=np.zeros_like(p)
 for i in range(len(p)):
  for slot in range(3):
   if weights[i,slot]>0:deformed[i]+=(outer@matrices[ids[i,slot]]@inverse_bind[ids[i,slot]]@np.r_[p[i],1])[:3]*weights[i,slot]
 return deformed

def main():
 WORK.mkdir(parents=True,exist_ok=True);(ASSETS/'animations').mkdir(exist_ok=True)
 p,uv,faces,ids,weights,inverse_bind,parents,pairs,bind_width=model();records=[]
 for group,names in MAPPING.items():
  for variant,name in enumerate(names):
   path=source(name);rows,fps,last,scale=animation(path)
   dest=ASSETS/f'animations/serpent_fx_{group}_{variant}.bin';blob=struct.pack('>IIfI',0x53465831,1,fps,len(rows))+np.asarray(rows,dtype='>f4').tobytes();dest.write_bytes(blob)
   saved=np.frombuffer(dest.read_bytes(),dtype='>f4',offset=16).reshape(-1,WIDTH);assert np.isfinite(saved).all() and np.max(abs(saved-rows))<3.9e-6
   widths=[];areas=[];errors=[]
   for row,back in zip(rows,saved):
    a=deform(row,p,ids,weights,inverse_bind,parents);b=deform(back,p,ids,weights,inverse_bind,parents);errors.append(np.max(abs(a-b)))
    widths.append(max(np.linalg.norm(a[x]-a[y]) for x,y in pairs));areas.append(np.linalg.norm(np.cross(a[faces[:,1]]-a[faces[:,0]],a[faces[:,2]]-a[faces[:,0]]),axis=1).sum()*.5)
   widths=np.array(widths);active=widths>bind_width*UNIT*1.025;windows=[]
   for start in np.where(active&~np.r_[False,active[:-1]])[0]:
    end=start
    while end+1<len(active) and active[end+1]:end+=1
    windows.append([int(start),int(end),start/fps,end/fps])
   record={'group':group,'variant':variant,'source':str(path.relative_to(ROOT)),'source_sha256':hashlib.sha256(path.read_bytes()).hexdigest(),'fps':fps,'last':last,'duration':last/fps,'active_windows_f0_last_seconds':windows,'width_m_range':[float(widths.min()),float(widths.max())],'surface_area_range':[float(min(areas)),float(max(areas))],'source_scale_range':[scale.min(0).tolist(),scale.max(0).tolist()],'saved_deformation_error':float(max(errors))}
   records.append(record);print(group,variant,name,'active',windows,flush=True)
 shutil.copyfile(TEXTURE,ASSETS/'textures/item/serpent_sting_smear.png');assert (ASSETS/'textures/item/serpent_sting_smear.png').read_bytes()==TEXTURE.read_bytes()
 report={'geometry':'33 original vertices, 40 triangles, 12 bones, 3 original influences; no extra tail','bind_width_source':bind_width,'visibility':'Suppress source bind strip while max original U-edge separation <=1.025*bind_width; source zero scale collapses its geometry naturally','camera':'C=Y180 applied once; unit=.0235; caller supplies mirror only','record':'SFX1 v1: fps + frame count; each frame base camera-relative position/quaternion, then 12 source-local TRS','local_bone_order':BONES,'original_texture_exact':True,'source_texture_sha256':hashlib.sha256(TEXTURE.read_bytes()).hexdigest(),'records':records,'limitations':['Source smear color is grey with alpha, not pre-tinted red; render tint uses approved heat palette.','The source has mostly unit scale; visible smear is created by its local rotation/translation curves.','No game/GPU/build/install checks.']}
 (WORK/'native-fx-validation.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf8')
 print('PASS 24 original-frame FX sequences')
if __name__=='__main__':main()
