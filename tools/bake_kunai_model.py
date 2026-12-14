"""Bake the classic Wraith Kunai CAST into DUET geometry, motion and Blockbench assets."""
from pathlib import Path
import base64, json, math, struct, sys, uuid
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '_work/kunai-2.48-worker2'
SOURCE = WORK / 'source-export'
ASSETS = ROOT / 'src/main/resources/assets/apexduet'
sys.path.insert(0, str(ROOT / 'tools'))
from bake_dorsal_native_skin import read_cast, walk
from bake_raptor_claw import triangles, animation, matrices

FPS = 30.0
TRACKS = [
    'idle','sprint','crouch','sprintslide','idle_air','idle_airsprint',
    'idle_to_sprint','sprint_to_idle','sprint_to_crouch','crouch_to_sprint',
    'regrip_to_crouch','regrip_to_idle',
    'drawfirst','draw','draw_asl','draw_braceScrape','draw_pinkySpin','draw_slamDown',
    'draw_sprinting','drawsprint_twirl','drawsprint_voidwalker',
    'inspect_generic','inspect_fly','inspect_portal','inspect_sweaty','inspect_file','inspect_insignia',
    'melee_idle','melee_idle_swipe','melee_crouch','melee_jump','melee_jump_airsprint',
    'melee_sliding','melee_sprinting','melee_doorKick','holster','holster_sprinting',
]
FOLDER_SOURCE = ROOT / '_work/kunai-prop-source-main/export'
FOLDER_BONES = ['jx_c_origin','jx_c_base','def_r_fold','def_l_fold','def_l_postit']

def utf(s):
    b=s.encode('ascii'); return struct.pack('>H',len(b))+b

def pack_mesh(path, positions, faces, uv, normals, glow):
    order=[0,1,2,2]
    rows=np.concatenate([positions[faces[:,order]],uv[:,order],normals[faces[:,order]]],axis=2).reshape(-1,8)
    assert np.isfinite(rows).all() and len(rows)%4==0
    lum=np.repeat(glow[:,None],4,axis=1).reshape(-1)
    buf=np.zeros(len(rows),dtype=[('v','>f4',(8,)),('g','u1')]);buf['v']=rows;buf['g']=lum
    path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(struct.pack('>II',0x44554554,len(rows))+buf.tobytes())

def bb_uid(s): return str(uuid.uuid5(uuid.NAMESPACE_URL,'apexduet/kunai/'+s))

def opaque_color_map(color):
    """Fill transparent COL texels for the opaque 3D blade material.

    The native COL alpha channel is not a cutout mask. Its zero-alpha texels
    have zero RGB too, which turns into visible black holes if sampled directly.
    Keep the original RGBA atlas for particles and Blockbench, and create a
    separately repaired, fully opaque map for the model shader.
    """
    rgba=np.asarray(color.convert('RGBA'),dtype=np.uint8).copy()
    rgb=rgba[:,:,:3]
    # Black RGB padding in the extracted COL should not be used to refill a
    # transparent hole; use neighboring painted metal texels as donors.
    known=(rgba[:,:,3]>0)&(rgb.max(axis=2)>8)

    def fill_lines(pixels,valid):
        width=pixels.shape[1]
        x=np.arange(width)
        for row in range(pixels.shape[0]):
            source=np.flatnonzero(valid[row])
            if not len(source):
                continue
            slot=np.searchsorted(source,x)
            left=source[np.clip(slot-1,0,len(source)-1)]
            right=source[np.clip(slot,0,len(source)-1)]
            nearest=np.where(x-left<=right-x,left,right)
            missing=~valid[row]
            pixels[row,missing]=pixels[row,nearest[missing]]
            valid[row,:]=True

    # Horizontal nearest-color fill preserves adjacent metal tone across small
    # alpha holes. The vertical pass also fills a fully transparent atlas row.
    fill_lines(rgb,known)
    fill_lines(rgb.transpose(1,0,2),known.T)
    rgba[:,:,:3]=rgb
    rgba[:,:,3]=255
    return Image.fromarray(rgba)

def bake_geometry():
    path=next(SOURCE.rglob('heirloom_wraith_v18_kunai_v_LOD0.cast'))
    nodes=list(walk(read_cast(path)))
    mesh=next(n['p'] for n in nodes if n['tag']=='mesh'
              and n['p']['n'][0]=='projectile_0_LOD0_throwing_knife')
    faces,uv=triangles(mesh)
    raw=np.asarray(mesh['vp'],float)
    normals=np.asarray(mesh['vn'],float)
    # The viewmodel is authored against def_magazine, the same bone used at runtime.
    # Keep the complete bind matrix (including scale) for positions and normals.
    bones=[n['p'] for n in nodes if n['tag']=='bone']; names=[b['n'][0] for b in bones]
    wi=names.index('def_magazine')
    indices=np.asarray(mesh['wb']).reshape(len(raw),-1)
    weights=np.asarray(mesh['wv']).reshape(indices.shape)
    assert np.all(indices[weights>0]==wi) and np.allclose(weights.sum(axis=1),1)
    bind=matrices(bones)['def_magazine'][0]
    local=(np.column_stack((raw,np.ones(len(raw))))@np.linalg.inv(bind).T)[:,:3]*.0254
    nlocal=normals@bind[:3,:3]
    nlocal/=np.maximum(np.linalg.norm(nlocal,axis=1,keepdims=True),1e-12)
    texdir=path.with_suffix('').with_name('heirloom_wraith_v18_kunai_v')
    color_path=texdir/'throwing_knife_col.png'
    color=Image.open(color_path).convert('RGBA')
    ilm=Image.open(texdir/'throwing_knife_ilm.png').convert('RGBA')
    colout=ASSETS/'textures/item/kunai.png'
    colout.parent.mkdir(parents=True,exist_ok=True);colout.write_bytes(color_path.read_bytes())
    opaque_color_map(color).save(ASSETS/'textures/item/kunai_material.png')
    # Keep the Voidwalker violet emissive map reproducible from the native ILM.
    emission=np.zeros((*ilm.size[::-1],4),dtype=np.uint8)
    emission_mask=np.asarray(ilm.convert('L'),dtype=np.float32)
    emission[:,:,:3]=np.rint(emission_mask[:,:,None]*np.array([.776387,.646888,1.0])).clip(0,255).astype(np.uint8)
    emission[:,:,3]=emission_mask.astype(np.uint8)
    Image.fromarray(emission).save(ASSETS/'textures/item/kunai_emissive.png')
    # Preserve the native BC5 normal XY plus gloss/AO in one texture. The second
    # material texture retains the original colored metal specular response.
    nml=np.asarray(Image.open(texdir/'throwing_knife_nml.png').convert('RGBA'))
    gls=np.asarray(Image.open(texdir/'throwing_knife_gls.png').convert('L'))
    ao=np.asarray(Image.open(texdir/'throwing_knife_ao.png').convert('L'))
    surface=np.dstack((nml[:,:,:2],gls,ao)).astype(np.uint8)
    Image.fromarray(surface).save(ASSETS/'textures/item/kunai_surface.png')
    specular=np.asarray(Image.open(texdir/'throwing_knife_spc.png').convert('RGBA')).copy()
    specular[:,:,3]=np.asarray(ilm.convert('L'))
    Image.fromarray(specular).save(ASSETS/'textures/item/kunai_specular.png')
    iu=np.clip((uv[:,:,0]*color.width).round().astype(int),0,color.width-1);iv=np.clip((uv[:,:,1]*color.height).round().astype(int),0,color.height-1)
    mask=np.asarray(ilm.convert('L')); luminous=(mask[iv,iu].mean(axis=1)>8)
    pack_mesh(ASSETS/'geometry/kunai_main.bin',local,faces,uv,nlocal,luminous)
    # Lightweight GUI preview from the real source texture, preserving the source pixels.
    # Reuse the separately rendered transparent model icon; never shrink the UV atlas.
    icon_source=ROOT/'_work/kunai-icon-main/kunai_icon.png'
    if not icon_source.is_file(): raise FileNotFoundError(icon_source)
    (ASSETS/'textures/item/kunai_icon.png').write_bytes(icon_source.read_bytes())
    ids={i:format(i,'05x') for i in sorted(set(faces.flat))}
    elements=[{'type':'mesh','name':'classic_kunai','uuid':bb_uid('mesh'),'origin':[0,0,0],'rotation':[0,0,0],
      'color':0,'export':True,'vertices':{k:(local[i]*16).round(7).tolist() for i,k in ids.items()},
      'faces':{format(i,'05x'):{'vertices':[ids[j] for j in tri], 'uv':{ids[j]:(tex*np.array([color.width,color.height])).round(5).tolist() for j,tex in zip(tri,coords)},'texture':0}
                         for i,(tri,coords) in enumerate(zip(faces,uv))}}]
    groups=[{'name':'classic_kunai','uuid':bb_uid('group'),'origin':[0,0,0],'rotation':[0,0,0],'children':[bb_uid('mesh')]}]
    project={'meta':{'format_version':'4.10','model_format':'free','box_uv':False},'name':'Classic Wraith Kunai','resolution':{'width':color.width,'height':color.height},
      'elements':elements,'outliner':groups,'textures':[{'id':'0','uuid':bb_uid('texture'),'name':'kunai.png','width':color.width,'height':color.height,'uv_width':color.width,'uv_height':color.height,'saved':True,'mode':'bitmap','source':'data:image/png;base64,'+base64.b64encode(colout.read_bytes()).decode()}]}
    (ROOT/'models/blockbench').mkdir(parents=True,exist_ok=True);(ROOT/'models/blockbench/wraith_kunai.bbmodel').write_text(json.dumps(project,ensure_ascii=False),encoding='utf-8')
    return path,local,faces,uv

def bake_motion():
    out=ASSETS/'animations/kunai_motion.bin';out.parent.mkdir(parents=True,exist_ok=True)
    clips=[]; reports=[]
    for name in TRACKS:
        paths=list((SOURCE/'animseq').rglob(name+'_0.cast'))
        if not paths: raise FileNotFoundError(name)
        p=paths[0];anim,world,frames=animation(p);fps=float(anim['fr'][0]);loop=bool(anim.get('lo',[0])[0])
        # world matrices are camera-relative; retain weapon + hand points for runtime arm rendering.
        def point(b): return world[b][:,:3,3]*.0254
        def mat(b):
            m=world[b][:,:3,:].copy();m[:,:,3]*=.0254;return m.reshape(-1,12)
        def hand(side):
            return np.column_stack([point(f'def_{side}_finIndexB'),point(f'def_{side}_finIndexC'),point(f'def_{side}_wrist'),point(f'def_{side}_elbow'),point(f'def_{side}_finPinkyA')])
        rows=np.column_stack([mat('weapon_bone'),mat('def_magazine'),hand('r'),hand('l')]).astype('>f4')
        assert rows.shape==(frames,54) and np.isfinite(rows).all()
        clips.append((name,frames,fps,loop,rows));reports.append({'name':name,'frames':frames,'fps':fps,'duration':(frames-1)/fps,'loop':loop})
    # Keep the two native regrip legs as separate source clips. Runtime selects their order.
    with out.open('wb') as f:
        f.write(struct.pack('>II',0x4b4e5532,len(clips)))
        for name,frames,fps,loop,rows in clips:
            f.write(utf(name)+struct.pack('>If?I',frames,fps,loop,54));f.write(rows.tobytes())
    (WORK/'motion-validation.json').write_text(json.dumps({'format':'KNU2','channels':54,'clips':reports,'spin_legs':[{'name':'regrip_to_crouch','duration':28/30},{'name':'regrip_to_idle','duration':28/30}],'runtime_alias':'idle → regrip_to_crouch → regrip_to_idle → idle; each native leg is retained separately'},ensure_ascii=False,indent=2)+'\n',encoding='utf-8')

def bake_folder():
    model=next(FOLDER_SOURCE.rglob('folder_v22_w_LOD0.cast'))
    nodes=list(walk(read_cast(model)))
    mesh=next(n['p'] for n in nodes if n['tag']=='mesh')
    bones=[n['p'] for n in nodes if n['tag']=='bone']
    names=[b['n'][0] for b in bones]
    assert all(name in names for name in FOLDER_BONES)
    faces,uv=triangles(mesh)
    positions=np.asarray(mesh['vp'],dtype=np.float32).reshape(-1,3)
    normals=np.asarray(mesh['vn'],dtype=np.float32).reshape(-1,3)
    source_indices=np.asarray(mesh['wb'],dtype=np.uint8).reshape(len(positions),-1)
    source_weights=np.asarray(mesh['wv'],dtype=np.float32).reshape(len(positions),-1)
    assert source_indices.shape==source_weights.shape and 1<=source_indices.shape[1]<=4
    indices=np.zeros((len(positions),4),dtype=np.uint8)
    weights=np.zeros((len(positions),4),dtype=np.float32)
    indices[:,:source_indices.shape[1]]=source_indices
    weights[:,:source_weights.shape[1]]=source_weights
    assert np.isfinite(weights).all() and np.all(weights>=0)
    weights/=np.maximum(weights.sum(axis=1,keepdims=True),1e-8)
    source_bone_names=[names[int(i)] for i in indices.reshape(-1)]
    mapped=np.asarray([FOLDER_BONES.index(name) for name in source_bone_names],dtype=np.uint8).reshape(-1,4)
    assert np.max(abs(weights.sum(axis=1)-1))<1e-6 and int(mapped.max())<len(FOLDER_BONES)
    bind=matrices(bones)
    folder_dir=model.with_suffix('').with_name('folder_v22_w')
    color_path=folder_dir/'file_folder_01_col.png'
    color=Image.open(color_path).convert('RGBA')
    target=ASSETS/'textures/item/kunai_folder.png'
    target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(color_path.read_bytes())
    payload=bytearray(struct.pack('>4I',0x4b465031,len(positions),len(faces),len(FOLDER_BONES)))
    for name in FOLDER_BONES: payload.extend(utf(name))
    for name in FOLDER_BONES:
        payload.extend(np.asarray(bind[name][0,:,:],dtype='>f4').tobytes())
    row=np.column_stack([positions,uv[:,0] if False else np.zeros(len(positions)),np.zeros(len(positions)),normals])
    # CAST stores one UV per source vertex; triangles() returns per-corner UVs, so retain source UVs directly.
    source_uv=np.asarray(mesh['u0'],dtype=np.float32).reshape(-1,2)
    row=np.column_stack([positions,source_uv,normals]).astype('>f4')
    assert row.shape==(len(positions),8) and np.isfinite(row).all()
    for i in range(len(positions)):
        payload.extend(row[i].tobytes()+mapped[i].tobytes()+weights[i].astype('>f4').tobytes())
    payload.extend(faces.astype('>u2').tobytes())
    (ASSETS/'geometry').mkdir(parents=True,exist_ok=True)
    expected = (16 + sum(2 + len(name.encode('ascii')) for name in FOLDER_BONES) + len(FOLDER_BONES) * 64 + len(positions) * 52 + len(faces) * 3 * 2)
    assert len(payload) == expected, (len(payload), expected)
    (ASSETS/'geometry/kunai_folder.bin').write_bytes(payload)

    seq=next(FOLDER_SOURCE.rglob('folder_kunai_inspect_file_0.cast'))
    anim_nodes=list(walk(read_cast(seq)))
    anim=next(n['p'] for n in anim_nodes if n['tag']=='anim')
    anim_bones=[n['p'] for n in anim_nodes if n['tag']=='bone']
    tracks={(n['p']['nn'][0],n['p']['kp'][0]):(n['p']['kb'],n['p']['kv']) for n in anim_nodes if n['tag']=='curv'}
    frames=max(max(keys) for keys,_ in tracks.values())+1
    folder_world=matrices(anim_bones,tracks,frames)
    # Attach the independent folder rig to the matching first-person inspect_file camera.
    fp_seq=next(SOURCE.rglob('inspect_file_0.cast'))
    fp_nodes=list(walk(read_cast(fp_seq)))
    fp_anim=next(n['p'] for n in fp_nodes if n['tag']=='anim')
    fp_bones=[n['p'] for n in fp_nodes if n['tag']=='bone']
    fp_tracks={(n['p']['nn'][0],n['p']['kp'][0]):(n['p']['kb'],n['p']['kv']) for n in fp_nodes if n['tag']=='curv'}
    fp_frames=max(max(keys) for keys,_ in fp_tracks.values())+1
    assert fp_frames==frames and float(fp_anim['fr'][0])==float(anim['fr'][0])
    fp_world=matrices(fp_bones,fp_tracks,frames)
    camera=fp_world['jx_c_camera']
    camera_axes=camera[:,:3,:3]
    camera_axes=camera_axes/np.linalg.norm(camera_axes,axis=1,keepdims=True)
    view_fp=np.broadcast_to(np.eye(4),(frames,4,4)).copy()
    view_fp[:,:3,:3]=np.diag([-1.,1.,-1.])@camera_axes.transpose(0,2,1)
    view_fp[:,:3,3]=-(view_fp[:,:3,:3]@camera[:,:3,3,None])[:,:,0]
    delta=np.broadcast_to(np.eye(4),(frames,4,4)).copy()
    delta[:,2,3]=-63.0
    folder_world={name:view_fp@delta@data for name,data in folder_world.items()}
    folder_motion=ASSETS/'animations/kunai_folder_file.bin'
    with folder_motion.open('wb') as stream:
        stream.write(struct.pack('>IIIf',0x4b464d31,frames,len(FOLDER_BONES),float(anim['fr'][0])))
        for name in FOLDER_BONES: stream.write(utf(name))
        for frame in range(frames):
            for name in FOLDER_BONES: stream.write(np.asarray(folder_world[name][frame,:3,:],dtype='>f4').tobytes())

def write_item_json():
    item=ASSETS/'items/wraith_kunai.json';model=ASSETS/'models/item/wraith_kunai.json'
    icon=ASSETS/'models/item/wraith_kunai_icon.json'
    item.parent.mkdir(parents=True,exist_ok=True);model.parent.mkdir(parents=True,exist_ok=True)
    item.write_text(json.dumps({'model':{'type':'minecraft:select','property':'minecraft:display_context','cases':[
        {'when':'gui','model':{'type':'minecraft:model','model':'apexduet:item/wraith_kunai_icon'}}],
        'fallback':{'type':'minecraft:special','base':'apexduet:item/wraith_kunai','model':{'type':'apexduet:wraith_kunai'}}},
        'hand_animation_on_swap':False},ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    model.write_text(json.dumps({'textures':{'particle':'apexduet:item/kunai'},'display':{
        'ground':{'rotation':[90,0,-20],'translation':[0,3,0],'scale':[.85,.85,.85]},
        'fixed':{'rotation':[0,180,-12],'scale':[1.15,1.15,1.15]},
        'thirdperson_righthand':{'rotation':[0,90,25],'translation':[0,0,-2],'scale':[.85,.85,.85]},
        'thirdperson_lefthand':{'rotation':[0,90,25],'translation':[0,0,-2],'scale':[.85,.85,.85]},
        'firstperson_righthand':{'rotation':[0,25,20],'translation':[0,1,-2]},
        'firstperson_lefthand':{'rotation':[0,25,20],'translation':[0,1,-2]}},
        'gui_light':'front'},ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    icon.write_text(json.dumps({'parent':'minecraft:item/generated','textures':{'layer0':'apexduet:item/kunai_icon'}},indent=2)+'\n',encoding='utf-8')

def main(): bake_geometry();bake_motion();bake_folder();write_item_json()
if __name__=='__main__': main()
