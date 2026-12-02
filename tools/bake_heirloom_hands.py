"""Bake the two retail POV rigs into first-person palm and grip transforms."""
from pathlib import Path
import struct
import numpy as np
from bake_octane_pov import ROOT, rig

SOURCE = ROOT / 'CAR-Checks/heirloom-motion/export/animseq/weapons/heirloom_agnostic'
TARGET = ROOT / 'fabric-26.3/src/main/resources/assets/apexduet/animations/heirloom_hands.bin'
CAM = np.array([[-1.,0,0],[0,0,1],[0,1,0]])
BAT_DRAW = ('draw_first','draw','draw_arm_roll','draw_spinpoint','draw_spin_catch','draw_yeehaw','draw_sprint_Ben','draw_sprint_doubletap','draw_sprint_RoundTheWorld','draw_sprint_charge','draw_sprint_base')
BAT_HIT = ('melee_idle_swing_right','melee_idle_swing_left','melee_idle_bunt','melee_idle_bonk','melee_idle_swing_right_GB','melee_crouch','melee_sprinting_swingrighthold','melee_sprint_swing_left_GB','melee_sprinting','melee_sliding','melee_jump','melee_door_hammer')
DUET_DRAW = ('drawfirst','draw_1_Spinout','draw_2_fingerspin','draw_4_tricktoss','draw_3_double_flip','drawsprint_1_scrape','drawsprint_3_leftcatch','drawsprint_4_spintoss','drawsprint_3_spin')
DUET_HIT = ('melee_idle_1_downrightslash','melee_idle_2_dualslash','melee_idle_3_rightslash','melee_finisher_1_dualthrust','melee_finisher_2_Sophie','melee_crouch_1_downleftstab','melee_sprinting_1_doubledownslash','melee_sprinting_2_rightreverseslash','melee_jump','melee_door')
TYPES = ((True,BAT_DRAW),(True,BAT_HIT),(True,['inspect_generic']),(False,DUET_DRAW),(False,DUET_HIT),(False,['inspect_basic','inspect_2_Ben']))

def read(bat,name):
    group='heirloom_agnostic_v25_'+('rivnation' if bat else 'veloform_v_animRig')
    return rig(SOURCE/group/(name+'.rseq')/(name+'_0.cast'))

def quaternion(m):
    # The largest squared component avoids numerical loss near half turns.
    diag=np.diag(m)
    ix=int(np.argmax([1+diag.sum(),1+2*diag[0]-diag.sum(),1+2*diag[1]-diag.sum(),1+2*diag[2]-diag.sum()]))
    if ix==0:
        r=np.array([m[2,1]-m[1,2],m[0,2]-m[2,0],m[1,0]-m[0,1],1+diag.sum()])
    else:
        i=ix-1;j=(i+1)%3;k=(i+2)%3
        r=np.zeros(4);r[i]=1+2*diag[i]-diag.sum();r[j]=m[j,i]+m[i,j];r[k]=m[k,i]+m[i,k];r[3]=m[k,j]-m[j,k]
    return r/np.linalg.norm(r)

def bake():
    with TARGET.open('wb') as out:
        out.write(struct.pack('>I',0x48505631))
        for bat,clips in TYPES:
            rest=read(bat,'draw_arm_roll' if bat else 'idle')
            out.write(struct.pack('>i',len(clips)))
            for name in clips:
                w=read(bat,name)
                camera_shift=np.array([.075 if bat else .018,.032,-.080])
                def project(points):return points@CAM.T*.042+camera_shift
                palms=[project(w['ja_'+side+'_propHand'][:,:3,3]) for side in ('r','l')]
                cols=[*palms]
                for hand in range(1 if bat else 2):
                    bone='def_c_base' if bat else ('def_c_long','def_c_short')[hand]
                    r=rest[bone][-1]; mount=w[bone]
                    side=('r','l')[hand]
                    # Use the actual grip relative to the weapon bone, including on a toss.
                    local=r[:3,:3].T@(rest['ja_'+side+'_propHand'][-1,:3,3]-r[:3,3])
                    pos=project(mount[:,:3,:3]@local+mount[:,:3,3])
                    # Both source blades point along bone +Y, while the baked mesh points along +X.
                    correction=np.eye(3) if bat else np.array([[0,-1,0],[1,0,0],[0,0,1]])
                    rot=CAM@mount[:,:3,:3]@correction
                    quat=np.array([quaternion(m) for m in rot])
                    # Retarget the closed hand to the closest point on the model grip when
                    # within reach. Genuine throws keep the unmodified palm trajectory.
                    axis=rot[:,:,1 if bat else 0]
                    diff=palms[hand]-pos
                    along=np.sum(diff*axis,axis=1).clip(-.105,.16 if bat else .105)
                    socket=pos+axis*along[:,None]
                    d=np.linalg.norm(palms[hand]-socket,axis=1)
                    t=np.clip((d-.052)/.095,0,1);t=t*t*(3-2*t)
                    cols[hand]=socket+(palms[hand]-socket)*t[:,None]
                    cols.extend((pos,quat))
                a=np.column_stack(cols)
                assert np.isfinite(a).all() and len(a)>1
                out.write(struct.pack('>i',len(a)));out.write(a.astype('>f4').tobytes())
    print(TARGET,TARGET.stat().st_size)
if __name__=='__main__':bake()
