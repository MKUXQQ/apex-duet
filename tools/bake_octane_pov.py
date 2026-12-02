"""Retarget local Respawn first-person clips. Store rigid transforms, never frame meshes."""
from pathlib import Path
import sys,struct
import numpy as np
ROOT=Path(__file__).resolve().parents[2]
OFF=ROOT/'CAR-Checks/octane/official'
sys.path.insert(0,str(OFF.parent/'deliverables'))
from generate_octane_models_v3 import parse_node,cast_meshes
DEST=ROOT/'fabric-26.3/src/main/resources/assets/apexduet/geometry'
def nodes(path):
    def visit(n):
        yield n
        for ch in n['children']:yield from visit(ch)
    return list(visit(parse_node(path.read_bytes(),16)[0]))
def matrices(t,q):
    q=np.array(q,dtype=float).reshape(-1,4);q/=np.linalg.norm(q,axis=1)[:,None]
    x,y,z,w=q.T
    a=np.empty((len(q),4,4));a[:]=np.eye(4)
    a[:,0,:3]=np.stack([1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],axis=1)
    a[:,1,:3]=np.stack([2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],axis=1)
    a[:,2,:3]=np.stack([2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)],axis=1)
    a[:,:3,3]=np.asarray(t).reshape(-1,3);return a
def rig(path,anim=True):
    n=nodes(path); bones=[i['props'] for i in n if i['tag']=='bone'];w={};parents=[]
    curves={(i['props']['nn'],i['props']['kp']):i['props'] for i in n if i['tag']=='curv'}
    for bone in bones:
        name=bone['n'];idx=bone['p']
        if anim:
            def vals(k):
                c=curves[name,k];assert c['m']=='absolute';return np.atleast_1d(c['kv'])
            local=matrices(np.stack([vals('t'+a) for a in 'xyz'],axis=1),vals('rq'))
        else:local=matrices(bone['lp'],bone['lr'])
        w[name]=parents[idx]@local if idx<len(parents) else local;parents.append(w[name])
    return w
def poseinfo():
    for model in ['draw_thumbroll','inspect_balansiong','sprint','melee_idle_01','draw','raise','idle','stim_surge_draw','holster_spin']:
        base=OFF/'revision/knife' if model in ['draw_thumbroll','inspect_balansiong','sprint','melee_idle_01'] else OFF/'rsx_epipen'
        path=next(base.rglob(model+'_0.cast')); w=rig(path); print(model,len(w['weapon_bone']))
        for i in [0,-1] if model in ['draw_thumbroll','draw','idle','stim_surge_draw'] else [-1]:
            print({k:np.round(w[k][i,:3,3],1).tolist() for k in ['jx_c_pov','jx_c_camera','def_l_wrist','def_r_wrist','def_c_base']});print('cam',w['jx_c_camera'][i,:3,:3].round(1))
def grip_palm(camera, w, side, handle_transforms, pivot, boost):
    """Retarget finger contact to the end of the player's single-piece hand.

    Test contact on the unscaled original. During a throw or hand change each
    palm keeps its own motion until the fingers actually meet a handle.
    """
    def position(bone):
        return (camera @ w['def_'+side+'_'+bone])[:,:3,3]
    natural=.72*position('wrist')+.28*position('finMidA')
    probe=.45*position('finMidA')+.55*position('finMidB')
    contacts=[]
    for matrix,side_sign in zip(handle_transforms,(1,-1)):
        start=matrix @ np.array([-.20,side_sign*.034,0.,1.])
        end=matrix @ np.array([.25,side_sign*.034,0.,1.])
        start,delta=start[:,:3],(end-start)[:,:3]
        along=(np.sum((probe-start)*delta,axis=1)/np.sum(delta*delta,axis=1)).clip(0,1)
        contacts.append(start+delta*along[:,None])
    contacts=np.stack(contacts,axis=1)
    distance=np.linalg.norm(probe[:,None,:]-contacts,axis=2)
    # Avoid jumping between handles when they are touching or crossing.
    preference=np.exp(-(distance-distance.min(1)[:,None])/.013)
    preference/=preference.sum(1)[:,None]
    target=np.sum(contacts*preference[:,:,None],axis=1)
    target=pivot+(target-pivot)*boost
    # ArmFrame positions the centre of the block hand slightly past its input.
    target-=np.array([.024 if side=='r' else -.024,-.019,.014])
    # A Minecraft palm is a solid box. Seat the handle against the inside thumb
    # face rather than burying the metal and blade under the centre of the box.
    target+=np.array([.055 if side=='r' else -.055,-.052,-.065])
    amount=((.185-distance.min(1))/.095).clip(0,1)
    amount*=amount*(3-2*amount)
    return natural+(target-natural)*amount[:,None]

def bake():
    p=next((OFF/'rsx_heirloom/mdl').rglob('*LOD0.cast')); wb=rig(p,False)
    keys=list(wb)[3:]; mesh,=cast_meshes(p)
    dom=mesh['bone_ids'][np.arange(len(mesh['positions'])),mesh['bone_weights'].argmax(1)]
    facebone=np.array([np.bincount(x).argmax() for x in dom[mesh['faces']]])
    old=(OFF.parent/'deliverables/candidates/octane-grip-final/runtime/assets/apexduet/geometry/octane_butterfly_knife.bin').read_bytes()
    faces=np.frombuffer(old[8:],dtype='u1').reshape(-1,132);assert len(faces)==len(facebone)
    (DEST/'octane_butterfly_knife.bin').write_bytes(old[:8]+faces[np.argsort(facebone,kind='stable')].tobytes())
    counts=[4*np.sum(facebone==i) for i in range(3,12)];assert sum(counts)==len(faces)*4
    camera=np.eye(4);camera[:3,:3]=np.asarray([[-1,0,0],[0,0,1],[0,1,0]])*.042
    camera[:3,3]=[0,-.015,-.10]
    stim=rig(next((OFF/'rsx_epipen/mdl/w_octane_epipen').rglob('*LOD0.cast')),False)
    invK=np.eye(4); k=.98/(5.839+4.665);invK[:3,:3]=np.array([[0,1,0],[0,0,1],[1,0,0]])/k;invK[2,3]=-2.10
    invS=np.eye(4);k=.575/(3.2197+3.307);invS[:3,:3]=np.array([[1,0,0],[0,0,1],[0,-1,0]])/k;invS[2,3]=-.066/k
    clips=['draw','draw_thumbroll','inspect_balansiong','inspect_showcase','sprint','melee_idle_01','draw','idle','holster_spin','stim_surge_draw','stim_surge_idle','stim_surge_throw']
    with (DEST/'octane_pov.bin').open('wb') as out:
        out.write(struct.pack('>II9I',0x4F505632,len(clips),*counts))
        for idx,name in enumerate(clips):
            knife=idx<6
            p=next(((OFF/'revision/knife') if knife else (OFF/'rsx_epipen')).rglob(name+'_0.cast'))
            w=rig(p);fr=next(n['props']['fr'] for n in nodes(p) if n['tag']=='anim')
            camera[0,3]=.035 if knife else -.12
            camera[1,3]=.015 if knife else -.055
            palm=lambda h: (camera@(w['def_'+h+'_wrist']*.72+w['def_'+h+'_finMidA']*.28))[:,:3,3]
            tr=[camera@w[b]@np.linalg.inv((wb if knife else stim)[b])@(invK if knife else invS) for b in (keys if knife else ['def_c_drumstick_01'])]
            center=(camera@w['def_c_obj_01' if knife else 'def_c_drumstick_01'])[:,:3,3]
            boost=1.44 if knife else 1.55
            if knife:
                palms=[grip_palm(camera,w,h,tr[1:3],center,boost) for h in ('r','l')]
            else:
                palms=[palm('r'),palm('l')]
            for a in tr:
                a[:,:3,:3]*=boost
                a[:,:3,3]=center+(a[:,:3,3]-center)*boost
            frames=len(tr[0]);out.write(struct.pack('>IIf',frames,len(tr),fr))
            rows=np.concatenate(palms+[a[:,:3,:].reshape(frames,12) for a in tr],axis=1)
            assert np.isfinite(rows).all();out.write(rows.astype('>f4').tobytes());print(idx,name,frames,fr)
if __name__=='__main__':bake()
