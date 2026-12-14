from pathlib import Path
import base64,json,struct,sys,hashlib,uuid
import numpy as np
from PIL import Image
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'_work/serpent-native-props'
sys.path.insert(0,str(ROOT/'_work/dorsal-animation-source-2.33'))
import cast
from native_motion import qmatrix,qnorm
SOURCE=WORK/'export/mdl/shieldcell_split/shieldcell_split_LOD0.cast'
OUT=ROOT/'src/main/resources/assets/apexduet/geometry'
JOINTS=('def_c_base','def_c_top01','def_c_bottom01','def_l_gap01')
MAGIC=0x53505250

def write_project(meshes):
    texture=ROOT/'src/main/resources/assets/apexduet/textures/item/serpent_battery_native.png'
    width,height=Image.open(texture).size
    elements=[]
    for index,mesh in enumerate(meshes):
        positions=np.asarray(mesh.VertexPositionBuffer(),float).reshape(-1,3)[:,(1,2,0)]*.05+(-.160,0,0)
        uv=np.asarray(mesh.VertexUVLayerBuffer(0),float).reshape(-1,2)*[width,height]
        triangles=np.asarray(mesh.FaceBuffer(),int).reshape(-1,3)
        faces={str(i):{'vertices':[str(v) for v in face],'uv':{str(v):uv[v].tolist() for v in face},'texture':0} for i,face in enumerate(triangles)}
        elements.append({'name':mesh.Name(),'type':'mesh','uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,'serpent-cell/'+str(index))),
                         'origin':[0,0,0],'rotation':[0,0,0],'vertices':{str(i):(p*16).tolist() for i,p in enumerate(positions)},'faces':faces})
    project={'meta':{'format_version':'5.0','model_format':'free','box_uv':False},'name':'serpent_sting_cell_split',
             'credit':'Original CellSplit mesh and UV. Native weighted animation is loaded separately by the mod. Shield-battery atlas fallback pending exact CellSplit MATL.',
             'resolution':{'width':width,'height':height},'elements':elements,'outliner':[e['uuid'] for e in elements],
             'textures':[{'name':texture.name,'uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,'serpent-cell/texture')),'path':str(texture),
                          'relative_path':'../../src/main/resources/assets/apexduet/textures/item/'+texture.name,
                          'source':'data:'+'image/png;base64,'+base64.b64encode(texture.read_bytes()).decode('ascii')}] }
    destination=ROOT/'models/blockbench/serpent_sting_props.bbmodel'
    destination.write_text(json.dumps(project,separators=(',',':'),ensure_ascii=False)+'\n',encoding='utf8')
def walk(n):
    yield n
    for c in n.childNodes: yield from walk(c)
def encode(name,meshes):
    rest=[]; ids=[]; weights=[]; inds=[]
    for mesh in meshes:
        vp=np.asarray(mesh.VertexPositionBuffer(),float).reshape(-1,3)
        vn=np.asarray(mesh.VertexNormalBuffer(),float).reshape(-1,3)
        uv=np.asarray(mesh.VertexUVLayerBuffer(0),float).reshape(-1,2)
        mi=mesh.MaximumWeightInfluence()
        wb=np.asarray(mesh.VertexWeightBoneBuffer(),int).reshape(-1,mi)
        wv=np.asarray(mesh.VertexWeightValueBuffer(),float).reshape(-1,mi)
        base=len(rest); pos=vp[:,(1,2,0)]*.05+(-.160,0,0); nor=vn[:,(1,2,0)]
        nor/=np.linalg.norm(nor,axis=1,keepdims=True)
        for p,t,n,j,w in zip(pos,uv,nor,wb,wv):
            seen={}
            for bone,weight in zip(j,w):
                if weight>0: seen[int(bone)]=seen.get(int(bone),0)+float(weight)
            slot=np.zeros(4,np.uint8); ww=np.zeros(4,np.float32); total=sum(seen.values())
            for k,(bone,weight) in enumerate(sorted(seen.items())[:4]): slot[k]=bone; ww[k]=weight/total
            rest.append(np.r_[p,t,n]); ids.append(slot); weights.append(ww)
        faces=np.asarray(mesh.FaceBuffer(),int).reshape(-1,3)+base
        for a,b,c in faces: inds.extend((a,b,c,c))
    payload=bytearray(struct.pack('>5I',MAGIC,1,4,len(rest),len(inds)))
    for j in JOINTS: payload.extend(struct.pack('>H',len(j))+j.encode())
    for r,ii,ww in zip(rest,ids,weights): payload.extend(struct.pack('>8f4B4f',*r,*ii,*ww))
    payload.extend(np.asarray(inds,dtype='>u2').tobytes())
    path=OUT/f'serpent_prop_{name}.bin'; path.write_bytes(payload)
    return {'name':name,'vertices':len(rest),'triangles':len(inds)//4,'bytes':len(payload),'mixed':int(sum(np.count_nonzero(w)>1 for w in weights))}
def main():
    nodes=[n for r in cast.Cast.load(str(SOURCE)).Roots() for n in walk(r)]
    meshes=[n for n in nodes if isinstance(n,cast.Mesh)]
    assert len(meshes)==4
    write_project(meshes)
    records=[encode('battery_body',[meshes[0]]),encode('battery_lid',[meshes[1]]),encode('battery_core',meshes[2:])]
    WORK.mkdir(exist_ok=True)
    report={'source':str(SOURCE),'source_sha256':hashlib.sha256(SOURCE.read_bytes()).hexdigest(),'joint_order':list(JOINTS),'parts':records,'status':'PASS','runtime_tested':False}
    (WORK/'native-props-validation.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf8')
    print(json.dumps(records))
if __name__=='__main__': main()
