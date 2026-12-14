from pathlib import Path
import struct,sys,json,hashlib
import numpy as np
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'_work/serpent-native-props'
sys.path.insert(0,str(ROOT/'_work/dorsal-animation-source-2.33'))
import cast
from native_motion import qmatrix,qnorm
def slerp(a,b,t):
    a,b=qnorm(a),qnorm(b); d=float(a@b)
    if d<0: b=-b; d=-d
    if d>.9995: return qnorm(a+(b-a)*t)
    z=np.arccos(np.clip(d,-1,1)); return qnorm((a*np.sin((1-t)*z)+b*np.sin(t*z))/np.sin(z))
SEQ=next((WORK/'export/animseq').rglob('*_0.cast'))
MODEL=next((WORK/'export/mdl/shieldcell_split').glob('shieldcell_split_LOD0.cast'))
OUT=ROOT/'src/main/resources/assets/apexduet/animations/serpent_prop_battery.bin'
JOINTS=('def_c_base','def_c_top01','def_c_bottom01','def_l_gap01')
MAGIC=0x53504D54
def walk(n):
    yield n
    for c in n.childNodes: yield from walk(c)
def mat(pos,q,scale=(1,1,1)):
    m=np.eye(4);m[:3,:3]=qmatrix(qnorm(q))@np.diag(scale);m[:3,3]=pos;return m
def load_anim(path=SEQ, selected=JOINTS):
    nodes=[n for r in cast.Cast.load(str(path)).Roots() for n in walk(r)]
    a=next(n for n in nodes if isinstance(n,cast.Animation));bs=a.Skeleton().Bones();names={b.Name():i for i,b in enumerate(bs)}
    curves={(c.NodeName(),c.KeyPropertyName()):(np.array(c.KeyFrameBuffer()),np.asarray(c.KeyValueBuffer()).reshape((-1,4)) if c.KeyPropertyName()=='rq' else np.asarray(c.KeyValueBuffer())) for c in a.Curves()};last=max(int(max(c.KeyFrameBuffer())) for c in a.Curves());frames=[]
    for f in range(last+1):
        ws=[]
        for b in bs:
            def at(prop,default):
                tr=curves.get((b.Name(),prop))
                if tr is None:return default
                t,v=tr;i=max(0,np.searchsorted(t,f,side='right')-1)
                if t[i]==f or i==len(t)-1:return v[i]
                u=(f-t[i])/(t[i+1]-t[i]);return slerp(v[i],v[i+1],u) if prop=='rq' else v[i]+(v[i+1]-v[i])*u
            local=mat([at(k,b.LocalPosition()[i]) for i,k in enumerate(('tx','ty','tz'))],at('rq',b.LocalRotation()),[at(k,(b.Scale() or (1,1,1))[i]) for i,k in enumerate(('sx','sy','sz'))]);p=b.ParentIndex();ws.append(ws[p]@local if p>=0 else local)
        frames.append([ws[names[j]] for j in selected])
    return a.Framerate(),frames
def load_bind():
    nodes=[n for r in cast.Cast.load(str(MODEL)).Roots() for n in walk(r)];m=next(n for n in nodes if isinstance(n,cast.Model));bs=m.Skeleton().Bones();names={b.Name():i for i,b in enumerate(bs)};ws=[]
    for b in bs:
        local=mat(b.LocalPosition(),b.LocalRotation(),b.Scale() or (1,1,1));p=b.ParentIndex();ws.append(ws[p]@local if p>=0 else local)
    return [ws[names[j]] for j in JOINTS]
def main():
    fps,frames=load_anim(selected=(*JOINTS,'jx_c_origin'))
    actor_source=next((ROOT/'_work/serpent-native-motion/export/animseq/inspect_cellsplit').rglob('inspect_cellsplit_0.cast'))
    actor_fps,actor=load_anim(actor_source,('jx_c_delta','jx_c_camera'))
    if fps!=actor_fps or len(frames)!=len(actor):raise ValueError('CellSplit actor and prop clocks differ')
    bind=load_bind();G=np.eye(4);G[:3,:3]=qmatrix(np.array([-.5,-.5,-.5,.5]))*.05;G[:3,3]=[-.160,0,0];Gi=np.linalg.inv(G);payload=bytearray(struct.pack('>II f II',MAGIC,1,float(fps),len(frames),len(JOINTS)))
    view=bytearray(payload);unit=np.diag([.0235,.0235,.0235,1]);camera_flip=np.diag([-1,1,-1,1])
    for frame,actor_frame in zip(frames,actor):
        # The prop origin omits the actor delta's source -63 eye-height translation.
        # Replace that root from the source curves before applying the source camera.
        align=actor_frame[0]@np.linalg.inv(frame[-1])
        to_view=unit@camera_flip@np.linalg.inv(actor_frame[1])@align
        for A,B in zip(frame[:len(JOINTS)],bind):
            D=G@A@np.linalg.inv(B)@Gi
            if not np.isfinite(D).all():raise ValueError('nonfinite')
            payload.extend(struct.pack('>12f',*D[:3,:].reshape(-1)))
            V=to_view@A@np.linalg.inv(B)@Gi
            if not np.isfinite(V).all():raise ValueError('nonfinite view')
            view.extend(struct.pack('>12f',*V[:3,:].reshape(-1)))
    OUT.with_name('serpent_prop_battery_view.bin').write_bytes(view)
    OUT.parent.mkdir(parents=True,exist_ok=True);OUT.write_bytes(payload);report={'source':str(SEQ),'source_sha256':hashlib.sha256(SEQ.read_bytes()).hexdigest(),'fps':fps,'frames':len(frames),'duration':(len(frames)-1)/fps,'bones':list(JOINTS),'bytes':len(payload),'status':'PASS','runtime_tested':False};(WORK/'prop-motion-validation.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf8');print(json.dumps(report))
if __name__=='__main__':main()
