"""Retain the original Voidwalker right arm and separately animated towel geometry."""
from pathlib import Path
import struct
import numpy as np
from PIL import Image
from bake_dorsal_native_skin import read_cast, walk
from bake_raptor_claw import matrices, animation

ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/'_work/kunai-repair-2026-12-08/native-export'
FP=ROOT/'_work/kunai-2.48-worker2/source-export'
ASSETS=ROOT/'src/main/resources/assets/apexduet'
def utf(s):
    s=s.encode('ascii'); return struct.pack('>H',len(s))+s
def nodes(path): return list(walk(read_cast(path)))
def seq(path):
    ns=nodes(path); bones=[n['p'] for n in ns if n['tag']=='bone']
    tracks={(n['p']['nn'][0],n['p']['kp'][0]):(n['p']['kb'],n['p']['kv']) for n in ns if n['tag']=='curv'}
    count=max(max(k) for k,_ in tracks.values())+1
    return next(n['p']['fr'][0] for n in ns if n['tag']=='anim'),matrices(bones,tracks,count),count

def bake(name,model,mesh_name,clip,texture,right=False,towel=False):
    ns=nodes(model); mesh=next(n['p'] for n in ns if n['tag']=='mesh' and n['p']['n'][0].endswith(mesh_name))
    bones=[n['p'] for n in ns if n['tag']=='bone']; names=[b['n'][0] for b in bones]
    pos=np.asarray(mesh['vp'],dtype=np.float32); normal=np.asarray(mesh['vn'],dtype=np.float32)
    ids=np.asarray(mesh['wb']).reshape(len(pos),-1); weights=np.asarray(mesh['wv'],dtype=np.float32).reshape(ids.shape)
    faces=np.asarray(mesh['f']).reshape(-1,3); uv=np.asarray(mesh['u0'],dtype=np.float32)
    if right:
        right_bones=np.array([n.startswith('def_r_') or n.startswith('ja_r_') for n in names])
        membership=(weights*right_bones[ids]).sum(1)>.5
        faces=faces[np.all(membership[faces],axis=1)]
    used=np.unique(faces); remap=np.full(len(pos),-1,dtype=int); remap[used]=np.arange(len(used))
    faces=remap[faces]; pos=pos[used]; normal=normal[used]; uv=uv[used]; ids=ids[used]; weights=weights[used]
    uv[:,0]-=np.floor(uv[:,0])
    cross=np.cross(pos[faces[:,1]]-pos[faces[:,0]],pos[faces[:,2]]-pos[faces[:,0]])
    faces=faces[np.linalg.norm(cross,axis=1)>1e-10]
    cross=np.cross(pos[faces[:,1]]-pos[faces[:,0]],pos[faces[:,2]]-pos[faces[:,0]])
    reverse=(cross*normal[faces].mean(1)).sum(1)<0; faces[reverse]=faces[reverse][:,[0,2,1]]
    joint_ids=sorted(set(ids[weights>0].flatten().tolist())); joint_names=[names[j] for j in joint_ids]
    lookup={j:i for i,j in enumerate(joint_ids)}
    mapped=np.array([[lookup.get(int(j),0) for j in row] for row in ids],dtype=np.uint8)
    weights/=weights.sum(1,keepdims=True)
    bind=matrices(bones)
    header=bytearray(struct.pack('>5I',0x4b465032,len(pos),len(faces),len(joint_names),ids.shape[1]))
    for j in joint_names: header.extend(utf(j))
    for j in joint_names: header.extend(np.asarray(bind[j][0],dtype='>f4').tobytes())
    rows=np.column_stack([pos,uv,normal]).astype('>f4')
    for i in range(len(pos)): header.extend(rows[i].tobytes()+mapped[i].tobytes()+weights[i].astype('>f4').tobytes())
    header.extend(faces.astype('>u2').tobytes())
    (ASSETS/f'geometry/{name}.bin').write_bytes(header)
    if towel:
        fps,world,count=seq(clip)
        fp=next(FP.rglob('inspect_sweaty_0.cast')); fp_fps,fw,fp_count=seq(fp)
        assert count==fp_count and fps==fp_fps
        camera=fw['jx_c_camera']; axes=camera[:,:3,:3]; axes/=np.linalg.norm(axes,axis=1,keepdims=True)
        view=np.broadcast_to(np.eye(4),(count,4,4)).copy(); view[:,:3,:3]=np.diag([-1.,1.,-1.])@axes.transpose(0,2,1)
        view[:,:3,3]=-(view[:,:3,:3]@camera[:,:3,3,None])[:,:,0]
        # Original POV prop rigs are authored on the -63 inch camera-root offset.
        attach=np.eye(4); attach[2,3]=-63.
        world={j:view@attach@w for j,w in world.items()}
        # Model origin is replaced by the animation's authored towel base.
        world['jx_c_origin']=world['def_c_base']
    else:
        anim,world,count=animation(clip); fps=float(anim['fr'][0])
    assert all(j in world for j in joint_names),set(joint_names)-set(world)
    assert np.isfinite(rows).all() and np.allclose(weights.sum(1),1) and len(pos)<65536 and len(joint_names)<256
    with (ASSETS/f'animations/{name}.bin').open('wb') as stream:
        stream.write(struct.pack('>IIIf',0x4b464d31,count,len(joint_names),fps))
        for j in joint_names: stream.write(utf(j))
        for f in range(count):
            for j in joint_names: stream.write(np.asarray(world[j][f,:3,:],dtype='>f4').tobytes())
    color=Image.open(texture).convert('RGBA'); color.putalpha(255); color.save(ASSETS/f'textures/item/{name}.png')
    print(name,len(pos),'vertices',len(faces),'triangles',len(joint_names),'bones',count,'frames',fps,'fps')

def main():
    arm=next(SOURCE.rglob('pov_pilot_light_wraith_cyber_ninja_LOD0.cast'))
    bake('kunai_voidwalker_hand',arm,'_wraith_lgnd_v19_voidwalker_v_arms',next(FP.rglob('drawsprint_voidwalker_0.cast')),next(SOURCE.rglob('wraith_lgnd_v19_voidwalker_v_arms_col.png')),right=True)
    towel=next(SOURCE.rglob('towel_01_LOD0.cast'))
    bake('kunai_towel',towel,'_towel_01',next(SOURCE.rglob('ptpov_kunai_inspect_sweaty_towel_0.cast')),next(SOURCE.rglob('towel_01_col.png')),towel=True)
if __name__=='__main__': main()
