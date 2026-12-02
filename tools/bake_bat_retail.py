"""Sample the installed Grand Slam POV at the source frame rate (positions and quaternions only)."""
import json
import struct
import numpy as np
from bake_octane_pov import ROOT, nodes, rig
from bake_heirloom_hands import CAM, BAT_DRAW, BAT_HIT, quaternion

WORK=ROOT/'CAR-Checks/heirloom-motion/bat29'
TARGET=ROOT/'fabric-26.3/src/main/resources/assets/apexduet/animations/bat_retail.bin'
INSPECT=('inspect_generic','inspect_juggle','inspect_drone','inspect_battery','inspect_tcg','inspect_drone_heavy')
LOCOMOTION=('idle','sprint','crouch','idle_air','idle_airsprint','crouch_air','crouch_airsprint','holster')
def source(name):
    return WORK/'animseq'/name/(name+'.rseq')/(name+'_0.cast')
def project(pos):
    return pos@CAM.T*.042+np.array([.075,.032,-.080])
def spin(rot):
    a=np.array([quaternion(m) for m in rot])
    for i in range(1,len(a)):
        if a[i-1]@a[i]<0:a[i]*=-1
    return a
def bake():
    rest=rig(source('draw_arm_roll'))
    bind=rest['def_c_base'][-1]
    local=bind[:3,:3].T@(rest['ja_r_propHand'][-1,:3,3]-bind[:3,3])
    report={}
    with TARGET.open('wb') as out:
        out.write(struct.pack('>I',0x42525431))
        for group in (BAT_DRAW,BAT_HIT,INSPECT,LOCOMOTION):
            out.write(struct.pack('>I',len(group)))
            for name in group:
                path=source(name);w=rig(path)
                anim=next(n['props'] for n in nodes(path) if n['tag']=='anim')
                palms=[project(w['ja_'+h+'_propHand'][:,:3,3]) for h in 'rl']
                bone=w['def_c_base'];rot=CAM@bone[:,:3,:3]
                pos=project(bone[:,:3,:3]@local+bone[:,:3,3])
                along=((palms[0]-pos)*rot[:,:,1]).sum(1).clip(-.105,.16)
                socket=pos+rot[:,:,1]*along[:,None]
                d=np.linalg.norm(palms[0]-socket,axis=1)
                t=((d-.052)/.095).clip(0,1);t=t*t*(3-2*t)
                palms[0]=socket+(palms[0]-socket)*t[:,None]
                cols=[*palms,pos,spin(rot)]
                if name=='inspect_battery':
                    part=w['def_battery']
                    base_cell=rest['def_battery'][-1]
                    socket_local=bind[:3,:3].T@(base_cell[:3,3]-bind[:3,3])
                    socket=project(bone[:,:3,:3]@socket_local+bone[:,:3,3])
                    raw=project(part[:,:3,3])
                    offset=np.linalg.norm(raw-socket,axis=1)
                    attached=(1-(offset/.25).clip(0,1));attached=attached**2*(3-2*attached)
                    model_socket=pos+rot[:,:,1]*((41.28-5)/48*1.90)
                    center=raw+(model_socket-socket)*attached[:,None]
                    orient=CAM@part[:,:3,:3]@base_cell[:3,:3].T@bind[:3,:3]
                    cols.extend([center,spin(orient)])
                rows=np.column_stack(cols);n,s=rows.shape;fps=anim['fr']
                assert n>1 and np.isfinite(rows).all() and s in (13,20)
                out.write(struct.pack('>IfI',n,fps,s));out.write(rows.astype('>f4').tobytes())
                report[name]={'source':str(path.relative_to(ROOT)),'frames':n,'fps':fps,'seconds':(n-1)/fps,'loop':bool(anim['lo']),
                    'grip_loop_seam':float(np.linalg.norm(pos[-1]-pos[0]))}
    (WORK/'bat_tracks.json').write_text(json.dumps(report,indent=2),encoding='utf8')
    print(TARGET.name,len(report),'clips',TARGET.stat().st_size,'bytes')

def bake_props():
    cards=['prop_card_%02d_ptpov_rivnation_bat_inspect_tcg'%i for i in (1,2,3)]
    names=['prop_thermite_inspect_juggle','prop_lootdrone_bat_inspect','prop_lootdrone_bat_inspect_part_2',*cards]
    rest=rig(source('inspect_tcg'))['jx_c_start'][0,:3,3]
    with TARGET.with_name('bat_props_retail.bin').open('wb') as out:
        out.write(struct.pack('>II',0x42505231,len(names)))
        for i,name in enumerate(names):
            path=source(name);w=rig(path)
            b=w['def_c_magazine' if i==0 else 'def_c_base'];rot=CAM@b[:,:3,:3]
            if i==0:
                axis=(w['def_c_top'][:,:3,3]-w['def_c_bot'][:,:3,3])[0];axis=b[0,:3,:3].T@axis;axis/=np.linalg.norm(axis)
                z=np.cross([1,0,0] if abs(axis[0])<.8 else [0,1,0],axis);z/=np.linalg.norm(z)
                rot=rot@np.stack([np.cross(axis,z),axis,z],axis=1)
            elif i>=3:
                # The original card normal, long edge and short edge come from the bind mesh.
                rot=rot@CARD_AXES
            fps=next(n['props']['fr'] for n in nodes(path) if n['tag']=='anim')
            rows=np.column_stack([project(b[:,:3,3]+rest),spin(rot)])
            assert np.isfinite(rows).all()
            out.write(struct.pack('>If',len(b),fps));out.write(rows.astype('>f4').tobytes())

CARD_AXES=np.array([[0,0,-1],[0,1,0],[1,0,0]])
if __name__=='__main__':bake();bake_props()
