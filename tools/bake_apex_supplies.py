"""Convert installed Apex supply LOD0 meshes and untouched material PNGs.

Source CAST/PNG: _work/apex-supplies-2.47/textured. Preserves native surfaces
and repeat UV sampling, with the existing Minecraft use durations and rig.
"""
from __future__ import annotations
import base64,hashlib,json,shutil,struct,sys,uuid
from pathlib import Path
import numpy as np
from PIL import Image
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'_work/apex-supplies-2.47'
SOURCE=WORK/'textured/mdl'
ASSETS=ROOT/'src/main/resources/assets/apexduet'
GEOMETRY=ASSETS/'geometry';TEXTURES=ASSETS/'textures/item'
PROJECTS=ROOT/'models/blockbench'
sys.path.insert(0,str(ROOT/'_work/dorsal-animation-source-2.33'))
import cast
from native_motion import qmatrix
NAMESPACE=uuid.UUID('31f62b25-8263-4e97-a77c-6f27eac06ba9')
KINDS={'shield_cell':2.5,'shield_battery':5.,'syringe':4.,'med_kit':8.}
LABELS={'shield_cell':'Apex Shield Cell','shield_battery':'Apex Shield Battery','syringe':'Apex Syringe','med_kit':'Apex Med Kit'}
TEXTURE_REPORT={}

def uid(n):return str(uuid.uuid5(NAMESPACE,n))
def sha(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def walk(n):
 yield n
 for c in n.childNodes:yield from walk(c)
def source_model(folder):
 src=SOURCE/folder/(folder+'_LOD0.cast')
 mdl=next(n for r in cast.Cast.load(str(src)).Roots() for n in walk(r) if isinstance(n,cast.Model))
 bones=mdl.Skeleton().Bones();world=[]
 for b in bones:
  local=np.eye(4);local[:3,:3]=qmatrix(b.LocalRotation());local[:3,3]=b.LocalPosition()
  world.append(world[b.ParentIndex()]@local if b.ParentIndex()>=0 else local)
 base=next(i for i,b in enumerate(bones) if b.Name()=='def_c_base')
 return src,mdl,bones,np.linalg.inv(world[base])

def texture(folder,material):
 src=SOURCE/folder/folder/(material+'_col.png')
 if not src.is_file():raise ValueError(f'Missing original color texture {src}')
 atlas='supply_native_'+material
 dest=TEXTURES/(atlas+'.png');shutil.copyfile(src,dest)
 if sha(src)!=sha(dest):raise ValueError('Native color bytes changed')
 with Image.open(dest) as im:w,h=im.size
 TEXTURE_REPORT[atlas]={'source':str(src.relative_to(ROOT)),'source_sha256':sha(src),'product':str(dest.relative_to(ROOT)),'product_sha256':sha(dest),'size':[w,h],'byte_identical':True}
 return atlas,w,h

def components(points,faces):
 _,ids=np.unique(np.round(points,3),axis=0,return_inverse=True);parent=np.arange(ids.max()+1)
 def find(a):
  while parent[a]!=a:parent[a]=parent[parent[a]];a=parent[a]
  return a
 for f in ids[faces]:
  a=find(f[0]);parent[find(f[1])]=a;parent[find(f[2])]=a
 groups={}
 for i,f in enumerate(faces):groups.setdefault(find(ids[f[0]]),[]).append(i)
 return list(groups.values())

def repeat_uv(points,normals,uv,faces):
 # Clamp samplers require whole-tile shifts, splitting only triangles crossing a tile edge.
 rows=[];shifted=split=0;maximum_area_error=0.
 def clip(poly,axis,bound,positive):
  result=[]
  for a,b in zip(poly,np.roll(poly,-1,axis=0)):
   da=(a[3+axis]-bound)*positive;db=(b[3+axis]-bound)*positive
   ina=da>=-1e-10;inb=db>=-1e-10
   if ina:result.append(a)
   if ina!=inb:result.append(a+(b-a)*(da/(da-db)))
  return np.asarray(result)
 for f in faces:
  original=np.c_[points[f],uv[f],normals[f]];base=np.floor(uv[f].min(0)+1e-6)
  repeated=uv[f]-base;pieces=[]
  if repeated.min()>=-1e-6 and repeated.max()<=1+1e-6:
   tri=original.copy();tri[:,3:5]=np.clip(repeated,0,1);pieces.append(tri)
   shifted+=int(np.any(base))
  else:
   split+=1
   first=np.floor(uv[f].min(0)+1e-7).astype(int)
   last=np.maximum(first,np.floor(uv[f].max(0)-1e-7).astype(int))
   for u in range(first[0],last[0]+1):
    for v in range(first[1],last[1]+1):
     polygon=original.copy()
     for axis,bound,positive in ((0,u,1),(0,u+1,-1),(1,v,1),(1,v+1,-1)):
      polygon=clip(polygon,axis,bound,positive)
      if len(polygon)<3:break
     if len(polygon)<3:continue
     for i in range(1,len(polygon)-1):
      tri=polygon[[0,i,i+1]].copy()
      if np.linalg.norm(np.cross(tri[1,:3]-tri[0,:3],tri[2,:3]-tri[0,:3]))<1e-16:continue
      tri[:,3:5]=np.clip(tri[:,3:5]-[u,v],0,1);pieces.append(tri)
  if not pieces:raise ValueError('Repeat UV conversion lost a source triangle')
  expected=np.cross(original[1,:3]-original[0,:3],original[2,:3]-original[0,:3])
  actual=sum((np.cross(t[1,:3]-t[0,:3],t[2,:3]-t[0,:3]) for t in pieces),np.zeros(3))
  maximum_area_error=max(maximum_area_error,float(np.linalg.norm(expected-actual)))
  for tri in pieces:
   tri[:,5:]/=np.linalg.norm(tri[:,5:],axis=1,keepdims=True);rows.extend(tri)
 data=np.asarray(rows);indices=np.arange(len(data)).reshape(-1,3)
 if maximum_area_error>1e-10:raise ValueError('UV seam split changed the native surface')
 return data[:,:3],data[:,5:],data[:,3:5],indices,{'source_triangles':len(faces),'whole_tile_shift_triangles':shifted,
  'crossing_source_triangles':split,'runtime_triangles':len(indices),'maximum_area_vector_error':maximum_area_error}

def extract(kind,folder,axes,scale,center=None,force_group=None,post=None,start=0):
 src,mdl,bones,base=source_model(folder);entries=[];source_faces=0;max_error=0.
 meshes=[m for m in mdl.Meshes() if m.Name().startswith('body_0') or (folder=='ptpov_health_injector' and m.Name().startswith('display_0'))]
 local=[]
 for m in meshes:
  p=np.asarray(m.VertexPositionBuffer(),float).reshape(-1,3);local.append((np.c_[p,np.ones(len(p))]@base.T)[:,:3])
 if center is None:
  allp=np.concatenate(local);center=(allp.min(0)+allp.max(0))*.5
 center=np.asarray(center,float);axes=np.asarray(axes,float)
 if np.linalg.det(axes)<.99:raise ValueError('Supply axes must preserve handedness')
 for mi,(m,p) in enumerate(zip(meshes,local)):
  faces=np.asarray(m.FaceBuffer(),int).reshape(-1,3);uv=np.asarray(m.VertexUVLayerBuffer(0),float).reshape(-1,2)
  normal=np.asarray(m.VertexNormalBuffer(),float).reshape(-1,3)@base[:3,:3].T@axes.T
  normal/=np.linalg.norm(normal,axis=1,keepdims=True)
  q=(p-center)@axes.T*scale
  if post is not None:q=q@post[:3,:3].T+post[:3,3];normal=normal@post[:3,:3].T
  normal/=np.linalg.norm(normal,axis=1,keepdims=True)
  if not all(np.isfinite(a).all() for a in (q,normal,uv)):raise ValueError('Nonfinite source conversion')
  if m.MaximumWeightInfluence()!=1:raise ValueError('Supply has non-rigid multi-weight vertices')
  weights=np.asarray(m.VertexWeightValueBuffer(),float)
  if np.max(np.abs(weights-1))>1e-6:raise ValueError('Unexpected supply weights')
  bone=np.asarray(m.VertexWeightBoneBuffer(),int);material=m.Material().Name();atlas,w,h=texture(folder,material)
  group=np.zeros(len(faces),int)
  if force_group is not None:group[:]=force_group
  elif kind.startswith('shield_'):
   for fi,f in enumerate(faces):
    names={bones[i].Name() for i in bone[f]}
    if len(names)!=1:raise ValueError('Triangle crosses native rigid supply parts')
    group[fi]=1 if next(iter(names))=='def_c_top' else 0
  elif kind=='syringe':
   for fi,f in enumerate(faces):
    names={bones[i].Name() for i in bone[f]}
    if len(names)!=1:raise ValueError('Injector triangle crosses rigid parts')
    b=next(iter(names));group[fi]=2 if b=='def_c_ammo' else (1 if b in ('def_c_front_injector','def_l_safety') else 0)
  elif kind=='med_kit':
   # Native lid is the separate welded 570-triangle component.
   for fi in components(p,faces):
    pts=p[faces[fi].flatten()]
    if pts[:,1].min()>4.0:group[fi]=1
  for gi in sorted(set(group.tolist())):
   fs=faces[group==gi];name=f'supply_{kind}_native_{start+len(entries):02d}'
   qp,npn,up,fs,seams=repeat_uv(q,normal,uv,fs)
   stream=np.zeros((len(fs)*4,8),np.float32);order=fs[:,[0,1,2,2]].reshape(-1)
   stream[:,:3]=qp[order];stream[:,3:5]=up[order];stream[:,5:]=npn[order]
   emission='energy' in material
   blob=bytearray(struct.pack('>II',0x44554554,len(stream)))
   for row in stream:blob.extend(struct.pack('>8fB',*row,int(emission)))
   path=GEOMETRY/(name+'.bin');path.write_bytes(blob)
   data=path.read_bytes();saved=np.asarray([struct.unpack_from('>8fB',data,8+i*33)[:8] for i in range(len(stream))])
   error=float(np.max(np.abs(saved-stream)));max_error=max(max_error,error)
   if not np.isfinite(saved).all() or np.max(np.abs(np.linalg.norm(saved[:,5:],axis=1)-1))>2e-6:raise ValueError('Saved normals invalid')
   if not np.array_equal(saved.reshape(-1,4,8)[:,2],saved.reshape(-1,4,8)[:,3]):raise ValueError('Triangle closure failed')
   entries.append({'name':name,'group':gi,'atlas':atlas,'translucent':'glass' in material,'tint':0xff7c9dff if emission else 0xffffffff,
     'source':str(src.relative_to(ROOT)),'source_sha256':sha(src),'source_mesh':m.Name(),'material':material,'material_guid':f'{m.Material().Hash():016x}',
     'triangles':len(fs),'vertices':len(stream),'positions':qp,'normal':npn,'uv':up,'faces':fs,'width':w,'height':h,'stream':stream,'repeat_uv':seams,
     'sha256':sha(path),'saved_error':error})
  source_faces+=len(faces)
 return entries,{'path':str(src.relative_to(ROOT)),'sha256':sha(src),'source_triangles':source_faces,'source_meshes':[m.Name() for m in meshes],
                 'center':center.tolist(),'scale':scale,'axes':axes.tolist(),'max_saved_float_error':max_error}

def keys(kind):
 end=KINDS[kind];identity=[0,0,0,0,0,0]
 if kind.startswith('shield_'):
  return [(np.zeros(3),[(0,identity),(.30,identity),(.80,[0,.15625,0,0,47,0]),(end-.36,[0,.15625,0,0,47,0]),(end-.12,identity),(end,identity)]),(np.zeros(3),[(0,identity),(end,identity)])]
 if kind=='syringe':
  return [(np.zeros(3),[(0,identity),(.38,identity),(.85,[0,-.1,0,0,0,0]),(end-.53,[0,-.1,0,0,0,0]),(end-.19,identity),(end,identity)]),
          (np.zeros(3),[(0,identity),(.85,identity),(end-.57,[0,.0875,0,0,0,0]),(end-.19,identity),(end,identity)])]
 return [(np.array([0,.1064,-.2066]),[(0,identity),(.36,identity),(.96,[0,0,0,-100,0,0]),(end-.7,[0,0,0,-100,0,0]),(end-.22,identity),(end,identity)]),
         (np.zeros(3),[(0,identity),(.88,identity),(1.42,[.1375,.30,0,0,0,-20]),(2.,[-.15625,.3625,0,0,0,12]),(end-1.35,[-.15625,.3625,0,0,0,12]),(end-.60,identity),(end,identity)])]

def closest_surface(parts,group,point):
 tri=np.concatenate([p['stream'].reshape(-1,4,8)[:,:3,:3] for p in parts if p['group']==group])
 point=np.asarray(point,float);a,b,c=tri[:,0],tri[:,1],tri[:,2]
 ab=b-a;ac=c-a;normal=np.cross(ab,ac);n2=np.einsum('ij,ij->i',normal,normal)
 projected=point-np.einsum('ij,ij->i',point-a,normal)[:,None]*normal/np.maximum(n2[:,None],1e-20)
 v=projected-a;aa=np.einsum('ij,ij->i',ab,ab);bb=np.einsum('ij,ij->i',ab,ac);cc=np.einsum('ij,ij->i',ac,ac)
 d=np.einsum('ij,ij->i',v,ab);e=np.einsum('ij,ij->i',v,ac);den=aa*cc-bb*bb
 u=(cc*d-bb*e)/np.maximum(den,1e-20);w=(aa*e-bb*d)/np.maximum(den,1e-20)
 inside=(u>=0)&(w>=0)&(u+w<=1)&(n2>1e-18)
 candidates=[projected[inside]]
 for x,y in [(a,b),(b,c),(c,a)]:
  edge=y-x;f=np.clip(np.einsum('ij,ij->i',point-x,edge)/np.maximum(np.einsum('ij,ij->i',edge,edge),1e-20),0,1)
  candidates.append(x+edge*f[:,None])
 candidates=np.concatenate(candidates);return candidates[np.argmin(np.linalg.norm(candidates-point,axis=1))]

def contacts(kind,parts):
 allp=np.concatenate([p['stream'][:,:3] for p in parts]);lo,hi=allp.min(0),allp.max(0)
 out=np.zeros((6,3),float)
 if kind.startswith('shield_'):
  out[0]=closest_surface(parts,0,[.065,lo[1]*.50,hi[2]-.004]);out[1]=closest_surface(parts,1,[0,hi[1]-.012,.010])
  return out,float(hi[1]-.045),.14
 if kind=='syringe':
  out[0]=closest_surface(parts,0,[.105,-.06,.046]);out[2]=closest_surface(parts,1,[.122,float(lo[1]+.009),0])
  return out,0.,0.
 out[1]=closest_surface(parts,0,[-.29,-.026,.16]);out[3]=closest_surface(parts,1,[.20,.136,.17])
 out[4]=closest_surface(parts,2,[.04,-.025,.018]);out[5]=closest_surface(parts,2,[-.147,-.01,0])
 return out,0.,0.

def utf(s):
 b=s.encode('ascii');return struct.pack('>H',len(b))+b
def manifest(kind,parts,sockets,arc_y,arc_r):
 allp=np.concatenate([p['stream'][:,:3] for p in parts]);lo=allp.min(0);hi=allp.max(0)
 data=bytearray(struct.pack('>II6f18f2fI',0x5355504e,1,*lo,*hi,*sockets.reshape(-1),arc_y,arc_r,len(parts)))
 for p in parts:data.extend(struct.pack('>BBI',p['group'],int(p['translucent']),p['tint'])+utf(p['name'])+utf(p['atlas']))
 path=GEOMETRY/f'supply_{kind}_native.bin';path.write_bytes(data)
 track=bytearray()
 for pivot,ks in keys(kind):
  track.extend(struct.pack('>3fI',*pivot,len(ks)))
  for t,k in ks:track.extend(struct.pack('>7f',t,*k))
 (GEOMETRY/f'supply_{kind}_animation.bin').write_bytes(track)
 return {'bounds':[lo.tolist(),hi.tolist()],'contacts':sockets.tolist(),'arc':[arc_y,arc_r],'manifest_sha256':sha(path),'duration':KINDS[kind]}

def blockbench(kind,parts):
 atlases=list(dict.fromkeys(p['atlas'] for p in parts));textures=[]
 for i,atlas in enumerate(atlases):
  path=TEXTURES/(atlas+'.png');w,h=Image.open(path).size
  textures.append({'id':str(i),'uuid':uid(atlas),'name':path.name,'width':w,'height':h,'uv_width':w,'uv_height':h,'saved':True,'mode':'bitmap',
    'source':'data:image/png;base64,'+base64.b64encode(path.read_bytes()).decode('ascii'),'path':str(path),'relative_path':'../../src/main/resources/assets/apexduet/textures/item/'+path.name})
 elements=[]
 for p in parts:
  used=np.unique(p['faces']);vertices={f'v{i:x}':(p['positions'][i]*16).tolist() for i in used};faces={}
  for j,f in enumerate(p['faces']):
   vs=[f'v{i:x}' for i in f];faces[f'f{j:x}']={'vertices':vs,'uv':{k:(p['uv'][i]*[p['width'],p['height']]).tolist() for k,i in zip(vs,f)},'texture':atlases.index(p['atlas'])}
  elements.append({'type':'mesh','name':p['name'],'uuid':uid(p['name']),'origin':[0,0,0],'rotation':[0,0,0],'export':True,'vertices':vertices,'faces':faces})
 outliner=[];groups=[];animators={}
 for gi,name in enumerate(('body','mechanism','tool')):
  pivot=np.zeros(3) if gi==0 else keys(kind)[gi-1][0]
  g={'name':name,'uuid':uid(kind+name),'origin':(pivot*16).tolist(),'rotation':[0,0,0],'children':[uid(p['name']) for p in parts if p['group']==gi]}
  outliner.append(g);groups.append({k:v for k,v in g.items() if k!='children'})
  if gi:
   kfs=[]
   for t,vals in keys(kind)[gi-1][1]:
    for ch,values in [('position',np.asarray(vals[:3])*16),('rotation',vals[3:])]:
     kfs.append({'channel':ch,'uuid':uid(f'{kind}:{name}:{t}:{ch}'),'time':t,'interpolation':'catmullrom','data_points':[dict(zip(('x','y','z'),map(float,values)))]})
   animators[g['uuid']]={'type':'bone','name':name,'keyframes':kfs}
 project={'meta':{'format_version':'4.10','model_format':'free','box_uv':False},'name':LABELS[kind]+' - native LOD0',
  'resolution':{'width':2048,'height':2048},'elements':elements,'outliner':outliner,'groups':groups,'textures':textures,
  'animations':[{'name':'use_'+kind,'uuid':uid('animation:'+kind),'loop':'once','length':KINDS[kind],'animators':animators}]}
 path=PROJECTS/('supply_'+kind+'.bbmodel');path.write_text(json.dumps(project,separators=(',',':'),ensure_ascii=False)+'\n',encoding='utf8')
 saved=json.loads(path.read_text(encoding='utf8'))
 if sum(len(e['faces']) for e in saved['elements'])!=sum(p['triangles'] for p in parts):raise ValueError('Editable model lost faces')
 return {'path':str(path.relative_to(ROOT)),'sha256':sha(path),'mesh_count':len(elements),'textures':len(textures),'triangles':sum(p['triangles'] for p in parts)}

def item_json(kind,atlas):
 item={'model':{'type':'minecraft:special','base':'apexduet:item/'+kind,'model':{'type':'apexduet:supply','kind':kind}}}
 path=ASSETS/'items'/f'{kind}.json';path.write_text(json.dumps(item,indent=2)+'\n',encoding='utf8')
 path=ASSETS/'models/item'/f'{kind}.json';base=json.loads(path.read_text(encoding='utf8'));base['textures']['particle']='apexduet:item/'+atlas
 path.write_text(json.dumps(base,indent=2)+'\n',encoding='utf8')

def main():
 for p in (WORK,GEOMETRY,TEXTURES,PROJECTS):p.mkdir(parents=True,exist_ok=True)
 report={'status':'PASS','supplies':{},'limitations':['Native surfaces/diffuse/repeat sampling preserved; UV tile crossings are split for clamp sampling. Minecraft lighting does not reproduce Apex full PBR/normal shader.',
 'Native med kit lid component is articulated by the existing use rig; its held injector uses the original Apex injector mesh. Use motions are retained Minecraft integrations, not native animation extraction.',
 'No Minecraft runtime validation or deployment performed by this exporter.']}
 eye=np.eye(3);injector_axes=np.array([[0,1,0],[0,0,-1],[-1,0,0]],float)
 for kind in KINDS:
  if kind.startswith('shield_'):
   folder='ptpov_shield_battery_small_held' if kind=='shield_cell' else 'ptpov_shield_battery_held'
   parts,source=extract(kind,folder,eye,.0425);sources=[source]
  elif kind=='syringe':parts,source=extract(kind,'ptpov_health_injector',injector_axes,.08);sources=[source]
  else:
   parts,source=extract(kind,'health_pack_large',eye,.024);sources=[source]
   post=np.eye(4);post[:3,:3]=np.array([[0,1,0],[-1,0,0],[0,0,1]]);post[:3,3]=[0,-.012,0]
   tool,source=extract(kind,'ptpov_health_injector',injector_axes,.035,force_group=2,post=post,start=len(parts));sources.append(source);parts.extend(tool)
  parts.sort(key=lambda p:p['translucent'])
  sockets,y,r=contacts(kind,parts);runtime=manifest(kind,parts,sockets,y,r);editable=blockbench(kind,parts);item_json(kind,parts[0]['atlas'])
  report['supplies'][kind]={'sources':sources,'runtime':runtime,'editable':editable,'triangles':sum(p['triangles'] for p in parts),
    'parts':[{k:v for k,v in p.items() if k not in ('positions','normal','uv','faces','stream')} for p in parts]}
 report['textures']=TEXTURE_REPORT
 (WORK/'native-supplies-validation.json').write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n',encoding='utf8')
 print(json.dumps({k:{'triangles':v['triangles'],'bounds':v['runtime']['bounds'],'bbmodel':v['editable']['path']} for k,v in report['supplies'].items()},indent=2))

if __name__=='__main__':main()
