"""Convert the installed Apex Hooksword V-model LOD0 without repainting.
The source CAST and shared material PNG dependencies were exported by RSX into _work.
"""
from __future__ import annotations
import base64, hashlib, io, json, math, shutil, struct, uuid
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'_work/serpent-native-source-review'
SOURCE=ROOT/'_work/serpent-native-vmodel/export/mdl/heirloom_hooksword_v24_maniaworld_v'
CAST=SOURCE/'heirloom_hooksword_v24_maniaworld_v_LOD0.cast'
SOURCE_TEXTURES=WORK/'export/mdl/heirloom_hooksword_v24_maniaworld_w/heirloom_hooksword_v24_maniaworld_w'
COLOR=SOURCE_TEXTURES/'heirloom_hooksword_v24_maniaworld_main_col.png'
ILM=SOURCE_TEXTURES/'heirloom_hooksword_v24_maniaworld_main_ilm.png'
ASSETS=ROOT/'src/main/resources/assets/apexduet'
GEOMETRY=ASSETS/'geometry';TEXTURES=ASSETS/'textures/item'
PROJECT=ROOT/'models/blockbench/serpent_sting.bbmodel'
NAMES=('blade','handle','guard');HEADER=0x44554554
AXES=np.array([[0,1,0],[0,0,1],[1,0,0]],float)
UNIFORM_SCALE=.05;OFFSET=np.array([-.160,0,0])
SOURCE_BONES=('def_c_base','def_c_sword','def_c_brace','def_c_blade','def_c_arm_lock')
SOURCE_BONE_INDICES=(7,35,32,34,9)
NS=uuid.UUID('16b5b320-91c8-4e5d-b11d-c494a6addd70')
def uid(name):return str(uuid.uuid5(NS,name))
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def transform(p):return np.asarray(p)@AXES.T*UNIFORM_SCALE+OFFSET

def read_cast(path):
    """Read CAST typed properties; no mesh conversion is delegated to an editor."""
    data=io.BytesIO(path.read_bytes())
    def take(n):
        b=data.read(n)
        if len(b)!=n:raise ValueError('Truncated CAST')
        return b
    def node():
        identifier,length,hash_value,props,children=struct.unpack('<IIQII',take(24));p={}
        for _ in range(props):
            kind,namelen,count=struct.unpack('<2sHI',take(8));name=take(namelen).decode('utf8');kind=kind.rstrip(b'\0').decode('ascii')
            if kind=='s':
                text=bytearray()
                while (b:=take(1))!=b'\0':text.extend(b)
                p[name]=text.decode('utf8')
            else:
                dtype,components={'b':('u1',1),'h':('<u2',1),'i':('<u4',1),'l':('<u8',1),'f':('<f4',1),'d':('<f8',1),'2v':('<f4',2),'3v':('<f4',3),'4v':('<f4',4)}[kind]
                p[name]=np.frombuffer(take(count*components*np.dtype(dtype).itemsize),dtype=dtype).copy()
        return {'id':identifier,'hash':hash_value,'properties':p,'children':[node() for _ in range(children)]}
    magic,version,roots,flags=struct.unpack('<4I',take(16))
    if magic!=0x74736163 or version!=1:raise ValueError('Unsupported CAST header')
    nodes=[node() for _ in range(roots)]
    if data.read():raise ValueError('Trailing CAST data')
    def walk(n):
        yield n
        for c in n['children']:yield from walk(c)
    return [n for r in nodes for n in walk(r)]

class Part:
    def __init__(self,name):self.name=name;self.vertices=[];self.source_faces=[];self.bb_vertices={};self.bb_faces={}
    def add(self,points,normals,uv,bright,ids,face):
        for j in (0,1,2,2):self.vertices.append((*points[j],*uv[j],*normals[j],int(bright[j])))
        keys=[f'v{int(i):05x}' for i in ids]
        for key,p in zip(keys,points):self.bb_vertices[key]=(p*16).tolist()
        self.bb_faces[f'f{face:05x}']={'vertices':keys,'uv':{k:(t*2048).tolist() for k,t in zip(keys,uv)},'texture':0}
        self.source_faces.append(int(face))
    def save(self,path):path.write_bytes(struct.pack('>II',HEADER,len(self.vertices))+b''.join(struct.pack('>8fB',*v) for v in self.vertices))
    def element(self):return {'type':'mesh','name':self.name,'uuid':uid('element:'+self.name),'origin':[0,0,0],'rotation':[0,0,0],'color':0,'export':True,'vertices':self.bb_vertices,'faces':self.bb_faces}

def quat_matrix(q):
    x,y,z,w=np.asarray(q,dtype=float);n=x*x+y*y+z*z+w*w
    assert n>1e-12
    x,y,z,w=np.asarray(q,dtype=float)/math.sqrt(n)
    return np.array([[1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],
                     [2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],
                     [2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])

def bind_matrices(bones):
    by_name={str(b['n']):i for i,b in enumerate(bones)}
    assert len(by_name)==len(bones)
    globals_=[None]*len(bones)
    def resolve(i,active=()):
        if globals_[i] is not None:return globals_[i]
        assert i not in active, 'CAST bone hierarchy cycle'
        b=bones[i];local=np.eye(4);local[:3,:3]=quat_matrix(b['lr']);local[:3,3]=np.asarray(b['lp'],float)
        parent=int(b['p'][0]);parent=parent if parent<2**31 else parent-2**32
        globals_[i]=local if parent<0 else resolve(parent,(*active,i))@local
        return globals_[i]
    for i in range(len(bones)):resolve(i)
    assert set(SOURCE_BONES)<=by_name.keys()
    assert tuple(by_name[n] for n in SOURCE_BONES)==SOURCE_BONE_INDICES
    base_inv=np.linalg.inv(globals_[by_name['def_c_base']])
    local=[base_inv@g for g in globals_]
    return globals_,local,by_name

def to_model_positions(source_positions,base_global):
    base=np.linalg.inv(base_global)
    local=source_positions@base[:3,:3].T+base[:3,3]
    return local@AXES.T*UNIFORM_SCALE+OFFSET

def to_model_normals(source_normals,base_global):
    base_rotation=np.linalg.inv(base_global[:3,:3])
    transformed=source_normals@base_rotation.T@AXES.T
    transformed/=np.linalg.norm(transformed,axis=1)[:,None]
    return transformed

def load_source():
    nodes=read_cast(CAST)
    bone_nodes=[n for n in nodes if n['id']==0x656E6F62]
    bones=[n['properties'] for n in bone_nodes]
    global_binds,local_binds,bone_indices=bind_matrices(bones)
    mesh_node=next(n for n in nodes if n['id']==0x6873656D and n['properties']['n'].startswith('body_0_LOD0'))
    mesh=mesh_node['properties']
    material_nodes=[n for n in nodes if n['id']==0x6c74616d and n['properties']['n']=='heirloom_hooksword_v24_maniaworld_main']
    assert len(material_nodes)==1
    assert int(mesh['m'][0])==material_nodes[0]['hash']==7835317114102383618
    p=mesh['vp'].reshape(-1,3).astype(float);normals=mesh['vn'].reshape(-1,3).astype(float);uv=mesh['u0'].reshape(-1,2).astype(float);faces=mesh['f'].reshape(-1,3).astype(int)
    assert len(p)==8326 and len(faces)==8625 and faces.min()>=0 and faces.max()<len(p)
    assert np.isfinite(p).all() and np.isfinite(normals).all() and np.isfinite(uv).all()
    assert np.max(np.abs(np.linalg.norm(normals,axis=1)-1))<.001
    return mesh,bones,p,normals,uv,faces,global_binds,local_binds,bone_indices

def build(mesh,bones,p,normals,uv,faces,texture,global_binds,bone_indices):
    base_global=global_binds[bone_indices['def_c_base']]
    parts=[Part(n) for n in NAMES];q=to_model_positions(p,base_global);n=to_model_normals(normals,base_global)
    ilm=np.asarray(Image.open(ILM).convert('RGBA'));color=np.asarray(texture)
    u=np.floor((uv[:,0]%1)*ilm.shape[1]).astype(int);v=np.floor((uv[:,1]%1)*ilm.shape[0]).astype(int)
    # ILM RGB is a grey illumination mask. A is coverage, not emission.
    # shortcut: DUET stores vertex fullbright only, not a pixel-level PBR emission map.
    bright=(ilm[v,u,1]>=180)&(color[v,u,3]>0)
    for fi,f in enumerate(faces):
        center=q[f].mean(0)
        group=0 if center[0]>.12 else (1 if center[0]<-.20 else 2)
        parts[group].add(q[f],n[f],uv[f],bright[f],f,fi)
    assert sum(len(part.source_faces) for part in parts)==len(faces)
    return parts,q,n,bright

def write_blockbench(parts):
    source='data:'+'image/png;base64,'+base64.b64encode(COLOR.read_bytes()).decode('ascii')
    project={'meta':{'format_version':'4.10','model_format':'free','box_uv':False},'name':"Apex Serpent's Sting - original Hooksword LOD0",'resolution':{'width':2048,'height':2048},
      'elements':[p.element() for p in parts],'outliner':[{'name':p.name,'uuid':uid('group:'+p.name),'origin':[0,0,0],'rotation':[0,0,0],'children':[uid('element:'+p.name)]} for p in parts],
      'textures':[{'id':'0','uuid':uid('texture:color'),'name':'serpent_sting.png','width':2048,'height':2048,'uv_width':2048,'uv_height':2048,'saved':True,'mode':'bitmap','source':source}]}
    PROJECT.parent.mkdir(parents=True,exist_ok=True);PROJECT.write_text(json.dumps(project,ensure_ascii=False,separators=(',',':')),encoding='utf8')
def render(meshes,texture,yaw=0,pitch=0,size=(1000,380),transparent=False):
    # Real UV samples and z-buffer from saved geometry, not a hand-drawn icon.
    w,h=size;out=np.zeros((h,w,4),np.uint8)
    if not transparent:out[:]=[28,33,39,255]
    depth=np.full((h,w),-np.inf);cy,sy=math.cos(yaw),math.sin(yaw);cx,sx=math.cos(pitch),math.sin(pitch)
    rot=np.array([[cy,0,sy],[sx*sy,cx,-sx*cy],[-cx*sy,sx,cx*cy]])
    rows=[np.asarray(m.vertices,float) for m in meshes]
    xyz=np.concatenate([v[:,:3]@rot.T for v in rows]);lo,hi=xyz.min(0),xyz.max(0)
    scale=min((w-32)/max(hi[0]-lo[0],.01),(h-28)/max(hi[1]-lo[1],.01));center=(lo+hi)*.5
    tex=np.asarray(texture);light=np.array([-.3,.6,.74]);light/=np.linalg.norm(light)
    for stream in rows:
        for i in range(0,len(stream),4):
            tri=stream[i:i+3];q=tri[:,:3]@rot.T;screen=(q[:,:2]-center[:2])*[scale,-scale]+[w*.5,h*.5];a,b,c=screen
            denom=(b[1]-c[1])*(a[0]-c[0])+(c[0]-b[0])*(a[1]-c[1])
            if abs(denom)<1e-6:continue
            x0=max(0,int(np.floor(screen[:,0].min())));x1=min(w-1,int(np.ceil(screen[:,0].max())))
            y0=max(0,int(np.floor(screen[:,1].min())));y1=min(h-1,int(np.ceil(screen[:,1].max())))
            if x1<x0 or y1<y0:continue
            yy,xx=np.mgrid[y0:y1+1,x0:x1+1];xx=xx+.5;yy=yy+.5
            u=((b[1]-c[1])*(xx-c[0])+(c[0]-b[0])*(yy-c[1]))/denom
            v=((c[1]-a[1])*(xx-c[0])+(a[0]-c[0])*(yy-c[1]))/denom;t=1-u-v
            zz=u*q[0,2]+v*q[1,2]+t*q[2,2];uv=u[...,None]*tri[0,3:5]+v[...,None]*tri[1,3:5]+t[...,None]*tri[2,3:5]
            tx=np.floor((uv[...,0]%1)*tex.shape[1]).astype(int);ty=np.floor((uv[...,1]%1)*tex.shape[0]).astype(int)
            color=tex[ty,tx].copy();normal=tri[0,5:8]@rot.T
            bright=1 if tri[0,8] else .63+.37*abs(float(normal@light));color[...,:3]=np.clip(color[...,:3]*bright,0,255).astype(np.uint8)
            mask=(u>=-1e-5)&(v>=-1e-5)&(t>=-1e-5)&(zz>depth[y0:y1+1,x0:x1+1])&(color[...,3]>100)
            out[y0:y1+1,x0:x1+1][mask]=color[mask];depth[y0:y1+1,x0:x1+1][mask]=zz[mask]
    return Image.fromarray(out)


def verify(parts,source,q,normals,uv,faces,bright,texture):
    checks={};max_position=0.;max_uv=0.;max_normal=0.;saved_faces=[]
    for part in parts:
        path=GEOMETRY/f'serpent_sting_{part.name}.bin';raw=path.read_bytes();magic,count=struct.unpack_from('>II',raw)
        assert magic==HEADER and count%4==0 and len(raw)==8+33*count
        rows=np.array([struct.unpack_from('>8fB',raw,8+i*33) for i in range(count)],float)
        assert len(rows)>0 and np.isfinite(rows).all() and np.array_equal(rows[2::4],rows[3::4])
        assert np.max(np.abs(np.linalg.norm(rows[:,5:8],axis=1)-1))<.001
        ids=np.asarray(part.source_faces);f=faces[ids];expected=q[f]
        actual=rows.reshape(-1,4,9)[:,:3]
        max_position=max(max_position,float(np.max(np.abs(actual[:,:,:3]-expected))))
        max_uv=max(max_uv,float(np.max(np.abs(actual[:,:,3:5]-uv[f]))))
        max_normal=max(max_normal,float(np.max(np.abs(actual[:,:,5:8]-normals[f]))))
        assert np.array_equal(actual[:,:,8],bright[f].astype(float))
        saved_faces.extend(ids.tolist())
        checks[part.name]={'triangles':count//4,'vertices':count,'bytes':len(raw),'min':rows[:,:3].min(0).tolist(),'max':rows[:,:3].max(0).tolist(),'luminous_vertices':int((rows[:,8]>0).sum())}
        part.vertices=[tuple(v) for v in rows]
    assert sorted(saved_faces)==list(range(len(faces)))
    assert max_position<6e-8 and max_uv==0 and max_normal<3e-8
    assert digest(COLOR)==digest(TEXTURES/'serpent_sting.png')
    project=json.loads(PROJECT.read_text(encoding='utf8'));embedded=base64.b64decode(project['textures'][0]['source'].split(',',1)[1])
    assert embedded==COLOR.read_bytes()
    for part,element in zip(parts,project['elements']):
        assert element['type']=='mesh' and len(element['faces'])==len(part.source_faces)
        for face in element['faces'].values():
            assert len(face['vertices'])==3 and all(v in element['vertices'] for v in face['vertices'])
    checks['preservation']={'source_triangles':len(faces),'saved_body_triangles':len(saved_faces),'all_source_faces_once':True,'max_float32_position_error':max_position,'max_uv_error':max_uv,'max_float32_normal_error':max_normal,'color_sha256':digest(COLOR),'color_bytes_exact':True,'embedded_color_bytes_exact':True,'texture_size':list(texture.size),'source_uv0_range':[uv.min(0).tolist(),uv.max(0).tolist()]}
    checks['blockbench']={'mesh_elements':len(project['elements']),'groups':len(project['outliner']),'indexed_vertices':sum(len(e['vertices']) for e in project['elements']),'faces':sum(len(e['faces']) for e in project['elements']),'gui_validation':False}
    return checks

def main():
    for folder in (WORK,GEOMETRY,TEXTURES):folder.mkdir(parents=True,exist_ok=True)
    source,bones,p,normal,uv,faces,global_binds,local_binds,bone_indices=load_source();texture=Image.open(COLOR).convert('RGBA')
    assert texture.size==(2048,2048) and np.linalg.det(AXES)==1
    parts,q,n,bright=build(source,bones,p,normal,uv,faces,texture,global_binds,bone_indices)
    shutil.copyfile(COLOR,TEXTURES/'serpent_sting.png')
    for part in parts:part.save(GEOMETRY/f'serpent_sting_{part.name}.bin')
    write_blockbench(parts)
    checks=verify(parts,source,q,n,uv,faces,bright,texture)
    render(parts,texture,.12,.10,(128,128),True).save(TEXTURES/'serpent_sting_icon.png')
    sheet=Image.new('RGBA',(1200,1350),'#1c2127')
    for i,(yaw,pitch,label) in enumerate(((0,0,'ORIGINAL LOD0 / SIDE'),(math.pi,0,'REVERSE / ORIGINAL UV0'),(.7,.25,'THREE QUARTER / ORIGINAL THICKNESS'))):
        im=render(parts,texture,yaw,pitch,(1200,450));ImageDraw.Draw(im).text((12,10),label,fill='white');sheet.paste(im,(0,i*450))
    sheet.convert('RGB').save(WORK/'saved-native-mesh-views.png')
    bone_ids=source['wb'].reshape(-1,2);weights=source['wv'].reshape(-1,2)
    checks['contract']={'source':'Installed official Apex common.rpak + common(01).rpak, Hooksword view LOD0','source_cast_sha256':digest(CAST),'position_transform':'model=(inverse(V_bind_base)*source_position).(Y,Z,X)*0.05+(-0.160,0,0)','rotation_matrix':AXES.tolist(),'scale':UNIFORM_SCALE,'determinant':float(np.linalg.det(AXES)),'grip':[-.160,0,0],'base_bind_index':bone_indices['def_c_base'],'base_bind_global':global_binds[bone_indices['def_c_base']].tolist(),'body_min':q.min(0).tolist(),'body_max':q.max(0).tolist(),'total_length_x':float(q[:,0].max()-q[:,0].min())}
    ilm=np.asarray(Image.open(ILM).convert('RGBA'))
    checks['illumination']={'channel':'primary ILM G, threshold >=180; alpha is coverage, not emission','source_rgb_channels_max_difference':int(np.max(np.ptp(ilm[:,:,:3].astype(int),axis=2))),'source_vertices_fullbright':int(bright.sum()),'source_vertex_count':len(bright),'coverage':float(bright.mean()),'limitations':'Vertex fullbright approximation only; no PBR normal/specular/illumination tint shader. Original grey base color is unchanged.'}
    checks['limitations']=['Original smear meshes are not submitted as a static body.','World LOD0 bind geometry retained; source sword/brace/blade joints are not animated by this conversion.','No Minecraft startup, game GPU, or Blockbench GUI acceptance.']
    native={'source_bind_bones':[{'name':b['n'],'parent':int(b['p'][0]) if int(b['p'][0])<2**31 else int(b['p'][0])-2**32,'local_position':b['lp'].tolist(),'local_rotation':b['lr'].tolist(),'global_bind':global_binds[i].tolist(),'base_local_bind':local_binds[i].tolist()} for i,b in enumerate(bones)],
       'selected_joint_indices':{name:bone_indices[name] for name in SOURCE_BONES},'vertex_bones':bone_ids.tolist(),'vertex_weights':weights.tolist(),'part_source_faces':{part.name:part.source_faces for part in parts}}
    (WORK/'native-source-mapping.json').write_text(json.dumps(native,separators=(',',':')),encoding='utf8')
    (WORK/'native-conversion-validation.json').write_text(json.dumps(checks,indent=2)+chr(10),encoding='utf8')
    print(json.dumps(checks,indent=2))
if __name__=='__main__':main()
