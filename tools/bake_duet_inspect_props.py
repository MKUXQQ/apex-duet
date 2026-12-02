"""Export only rigid, visible Veloform prop bones from the local retail bind meshes."""
import base64
import io
import json
import struct
import uuid
from pathlib import Path

import numpy as np
from PIL import Image

from bake_octane_pov import ROOT, cast_meshes, nodes, rig

SRC=ROOT/'CAR-Checks/heirloom-motion/duet210/props/mdl'
DEST=ROOT/'fabric-26.3/src/main/resources/assets/apexduet'
SCALE=.042
MODELS=(
    ('bottle_cider','duet_cider', [('def_c_bottle','duet_cider_bottle'),('def_c_cap','duet_cider_cap')]),
    ('food_ramen_01','duet_chopsticks',[('def_l_chopstick','duet_chopstick_left'),('def_r_chopstick','duet_chopstick_right')]),
    ('sushi_nigiri','duet_sushi',[('def_c_base','duet_sushi')]))
PIVOTS={'duet_cider_bottle':[-9,4,0],'duet_cider_cap':[-9,10.5,0],
        'duet_chopstick_left':[0,0,-.45],'duet_chopstick_right':[0,0,.45],'duet_sushi':[7,0,0]}


def uid(s):return str(uuid.uuid5(uuid.NAMESPACE_URL,'apexduet/retail-inspect-props/'+s))


def main():
    doc={'meta':{'format_version':'5.0','model_format':'free','box_uv':False},'name':'Veloform inspection props',
         'model_identifier':'duet_inspection_props','resolution':{'width':512,'height':512},'groups':[],
         'outliner':[],'elements':[],'textures':[],'animations':[]}
    report={}
    for tid,(model,atlas,spec) in enumerate(MODELS):
        directory=SRC/model;file=directory/(model+'_LOD0.cast')
        mats=cast_meshes(file);assert len(mats)==1
        m=mats[0];w=rig(file,False)
        bones=[node['props']['n'] for node in nodes(file) if node['tag']=='bone']
        tex=Image.open(next(directory.rglob('*_col.png'))).convert('RGB')
        # The cider alpha is material data, not cutout: the labeled glass vessel is opaque in the mesh pass.
        # Chopsticks use repeat tile v=2 and only a small region of the larger ramen atlas.
        if atlas=='duet_chopsticks':
            region=(905,408,984,1024)
            tex=tex.crop(region)
        else:
            region=(0,0,1024,1024)
            tex.thumbnail((512,512),Image.Resampling.LANCZOS)
        texpath=DEST/'textures/item'/(atlas+'.png')
        tex.save(texpath)
        raw=base64.b64encode(texpath.read_bytes()).decode('ascii')
        doc['textures'].append({'id':str(tid),'uuid':uid(atlas),'name':atlas+'.png',
                                'width':tex.width,'height':tex.height,'uv_width':512,'uv_height':512,'internal':True,
                                'render_sides':'front','render_mode':'default','source':'data:image/png;base64,'+raw})
        for bone,name in spec:
            idx=bones.index(bone)
            rigid=(m['bone_ids'][:,0]==idx)&(m['bone_weights'][:,0]>.999)
            faces=m['faces'][rigid[m['faces']].all(1)]
            assert len(faces) and np.all(rigid[m['faces']].any(1)==rigid[m['faces']].all(1))
            bind=w[bone][0];R=bind[:3,:3];T=bind[:3,3]
            xyz=(m['positions']-T)@R*SCALE;vnorm=m['normals']@R
            assert np.max(np.abs(xyz/SCALE@R.T+T-m['positions']))<.00001
            uv=m['uv'].copy()
            if atlas=='duet_chopsticks': uv[:,1]-=2
            uv=(uv*1024-region[:2])/(np.array(region[2:])-region[:2])
            assert np.min(uv[faces])>=0 and np.max(uv[faces])<=1
            vertices={};bbfaces={};out=bytearray()
            for ids in faces:
                p=xyz[ids];f_norm=np.cross(p[1]-p[0],p[2]-p[0]);d=np.linalg.norm(f_norm)
                if d<1e-11:continue
                if np.dot(f_norm,vnorm[ids].mean(0))<0:
                    ids=ids[::-1];f_norm=-f_norm
                f_norm/=d
                keys=[]
                for i in ids:
                    key='v'+format(i,'x');vertices[key]=[round(v,7) for v in xyz[i]*32];keys.append(key)
                bbfaces['f'+format(len(bbfaces),'x')]={'vertices':keys,'texture':tid,'uv':{k:list(uv[i]*512) for k,i in zip(keys,ids)}}
                for i in [*ids,ids[-1]]:
                    out.extend(struct.pack('>8fB',*xyz[i],*uv[i],*f_norm,0))
            n=len(out)//33
            outpath=DEST/'geometry'/(name+'.bin')
            outpath.write_bytes(struct.pack('>II',0x44554554,n)+out)
            readback=outpath.read_bytes();assert struct.unpack('>II',readback[:8])==(0x44554554,n) and len(readback)==8+33*n
            assert len(bbfaces)==n//4
            eid=uid(name)
            doc['outliner'].append(eid)
            doc['elements'].append({'type':'mesh','uuid':eid,'name':name,'origin':PIVOTS[name],'rotation':[0,0,0],
                                    'visibility':True,'export':True,'shading':'flat','vertices':vertices,'faces':bbfaces})
            bounds=xyz[faces].reshape(-1,3)
            report[name]={'bone':bone,'source':file.name,'triangles':n//4,'atlas':atlas,
                          'bounds':[bounds.min(0).round(6).tolist(),bounds.max(0).round(6).tolist()]}
    (ROOT/'Apex-Twin-Blades-Inspection-Props.bbmodel').write_text(json.dumps(doc,separators=(',',':')),encoding='utf8')
    (SRC.parent/'prop-bake.json').write_text(json.dumps(report,indent=2),encoding='utf8')
    print(json.dumps(report,indent=2))


if __name__=='__main__':main()
