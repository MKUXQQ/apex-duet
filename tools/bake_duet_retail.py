"""Retarget every first-person Veloform inspect from common.rpak at its native rate."""
import csv
import json
import struct
from pathlib import Path
import numpy as np
from bake_octane_pov import ROOT, rig, nodes
from bake_heirloom_hands import CAM, read, quaternion

WORK = ROOT/'CAR-Checks/heirloom-motion/duet210'
OUT = ROOT/'fabric-26.3/src/main/resources/assets/apexduet/animations/duet_inspect_retail.bin'
CLIPS = ['inspect_basic','inspect_2_Ben','inspect_bottle','inspect_bottle_on_kill',
         *['inspect_3_crouch_sushi_angle%02d'%i for i in (1,2,3)],
         *['inspect_3_crouch_sushi_variant_'+i for i in ('ash','pathfinder','revenant')]]

def path(name):
    return WORK/'animseq'/name/(name+'.rseq')/(name+'_0.cast')

def project(x):
    return x@CAM.T*.042+[.018,.032,-.080]

def quats(rot):
    q=np.array([quaternion(m) for m in rot])
    for i in range(1,len(q)):
        if q[i-1]@q[i]<0:q[i]*=-1
    return q

def main():
    with (WORK/'common.csv').open(encoding='utf-8-sig') as f:
        catalog={Path(r[3]).stem for r in csv.reader(f) if r[0]=='aseq' and 'veloform_v_animrig' in r[3].lower() and Path(r[3]).name.startswith('inspect_')}
    assert catalog==set(CLIPS),(catalog,set(CLIPS))
    ref=read(False,'idle')
    axes=np.array([[0,-1,0],[1,0,0],[0,0,1]])
    report=[]
    with OUT.open('wb') as f:
        f.write(struct.pack('>II',0x44495231,len(CLIPS)))
        for variant,name in enumerate(CLIPS):
            p=path(name);w=rig(p)
            fps=next(n['props']['fr'] for n in nodes(p) if n['tag']=='anim')
            palms=[project(w['ja_'+h+'_propHand'][:,:3,3]) for h in 'rl']
            n=len(palms[0]);cols=[*palms]
            for h,b in zip('rl',['def_c_long','def_c_short']):
                mount=w[b];bind=ref[b][-1]
                local=bind[:3,:3].T@(ref['ja_'+h+'_propHand'][-1,:3,3]-bind[:3,3])
                cols.extend([project(mount[:,:3,:3]@local+mount[:,:3,3]),quats(CAM@mount[:,:3,:3]@axes)])
            def part(seq,bone):
                m=seq[bone];assert len(m)==n
                return np.column_stack((project(m[:,:3,3]+w['jx_c_start'][:,:3,3]),quats(CAM@m[:,:3,:3])))
            hidden=np.tile([0,-8,0,0,0,0,1],(n,1));props=[hidden]*5
            if variant in (2,3):
                s=rig(path('bottle_cider_dual_katana_inspect_crouch'))
                props[:2]=[part(s,b) for b in ('def_c_bottle','def_c_cap')]
            if variant>=4:
                a='angle%02d'%(variant-3) if variant<=6 else 'variant_mask'
                b='angle_%02d'%(variant-3) if variant<=6 else 'masked'
                s=rig(path('prop_veloform_inspect_sushi_'+a))
                props[2:]=[part(s,k) for k in ('def_l_chopstick','def_r_chopstick')]+[part(rig(path('prop_veloform_inspect_3_sushi_'+b)),'def_c_base')]
            rows=np.column_stack(cols+props)
            assert rows.shape==(n,55) and np.isfinite(rows).all() and fps>0
            f.write(struct.pack('>IfI',n,fps,55));f.write(rows.astype('>f4').tobytes())
            report.append({'variant':variant,'sequence':name,'frames':n,'fps':fps,'seconds':(n-1)/fps})
    (WORK/'retail_tracks.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(len(report),'clips;',sum(x['frames'] for x in report),'source frames;',OUT.stat().st_size,'bytes')
if __name__=='__main__':main()
