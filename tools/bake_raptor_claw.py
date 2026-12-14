"""Convert the locally exported Raptor's Claw CAST meshes and animation sequences."""
import argparse
import base64
import json
import math
import struct
import subprocess
import uuid
from pathlib import Path

import numpy as np
from PIL import Image
from bake_dorsal_native_skin import read_cast, walk

REPO = Path(__file__).resolve().parents[1]
ASSETS = REPO / 'src/main/resources/assets/apexduet'
SOURCE_NAME = 'heirloom_karambit_v24_cosmicmerc'
METRES = .0254
CAMERA = np.diag([-1., 1., -1.])
MODELS = ('def_knife_handle', 'def_knife_holder', 'def_knife_blade')
ROOT = 'def_c_base'
TRACKS = [
    'idle', 'idle_01', 'idle_02', 'sprint', 'crouch', 'sprintslide', 'idle_air', 'idle_airsprint',
    'idle_to_sprint', 'sprint_to_idle', 'idle_to_crouch', 'crouch_to_idle',
    'zipline_mount', 'holster', 'holster_sprinting', 'idle_onehanded',
    'drawfirst', 'draw', 'draw_sharp', 'draw_spin', 'draw_open_spin',
    'draw_fingerspin', 'draw_backhand_spin', 'draw_brspinflick', 'draw_allan',
    'draw_sprinting', 'draw_sprinting_flick', 'draw_sprinting_flickforward',
    'draw_sprint_toss', 'drawsprint_thumbswitch', 'draw_airsprint',
    'inspect_generic', 'inspect_cellspin', 'inspect_brepicspin', 'inspect_holo',
    'inspect_oops', 'inspect_oopsSIKE', 'melee_idle', 'melee_idle_swipe',
    'melee_brinandout', 'melee_crouch_stab', 'melee_crouch_friendly', 'melee_idle_friendly',
    'melee_sliding', 'melee_door_stab',
    'melee_jump', 'melee_jump_airsprint', 'melee_jump_kick', 'melee_sprinting',
    'melee_sprinting02', 'melee_fingergun', 'melee_kill_controlvar',
]
SOUND_SUFFIXES = {
    'drawfirst':'draw_first_2ch', 'draw':'draw_2ch', 'draw_sharp':'draw_sharp_2ch',
    'draw_spin':'draw_spin_2ch','draw_open_spin':'draw_open_spin_2ch',
    'draw_fingerspin':'draw_fingerspin_2ch','draw_backhand_spin':'draw_backhand_spin_2ch',
    'draw_brspinflick':'draw_double_2ch','draw_allan':'draw_simple_2ch',
    'draw_sprinting':'drawsprint_simple_2ch','draw_sprinting_flick':'drawsprint_flickopen_2ch',
    'draw_sprinting_flickforward':'drawsprint_flickforward_2ch','draw_sprint_toss':'drawsprint_toss_2ch',
    'drawsprint_thumbswitch':'drawsprint_thumbswitch_2ch','draw_airsprint':'drawsprint_simple_2ch',
    'inspect_generic':'inspect_generic_2ch','inspect_cellspin':'inspect_cellspin_2ch',
    'inspect_brepicspin':'inspect_brepicspin_2ch','inspect_holo':'inspect_holo_2ch',
    'inspect_oops':'inspect_oops_2ch','inspect_oopsSIKE':'inspect_oopssike_2ch',
    'melee_idle':'melee0_01_2ch', 'melee_idle_swipe':'melee1_01_2ch', 'melee_brinandout':'melee2_01_2ch',
    'melee_crouch_stab':'melee3_01_2ch', 'melee_sliding':'melee4_01_2ch',
    'melee_door_stab':'melee_door_stab_01_2ch', 'melee_jump':'melee3_01_2ch',
    'melee_jump_airsprint':'melee3_02_2ch', 'melee_sprinting':'melee1_02_2ch',
    'melee_sprinting02':'melee2_02_2ch', 'melee_fingergun':'melee_fingergun_2ch',
    'holster':'holster_01_2ch', 'holster_sprinting':'holster_03_2ch',
    'idle_to_sprint':'idle_to_sprint_01_2ch', 'idle_to_crouch':'idle_to_crouch_01_2ch',
    'crouch_to_idle':'crouch_to_idle_01_2ch',
}


def rotation(q):
    q = np.asarray(q, dtype=float)
    x, y, z, w = np.moveaxis(q / np.linalg.norm(q, axis=-1, keepdims=True), -1, 0)
    return np.stack([1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w),
                     2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w),
                     2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)], axis=-1).reshape(q.shape[:-1]+(3, 3))


def nodes(path, tag):
    return [n['p'] for n in walk(read_cast(path)) if n['tag'] == tag]


def matrices(bones, tracks=None, frames=1):
    result = {}
    parents = []
    frame = np.arange(frames)
    for bone in bones:
        name = bone['n'][0]
        def values(channel, default):
            track = None if tracks is None else tracks.get((name, channel))
            if track is None:
                return np.broadcast_to(default, (frames,) + np.shape(default))
            keys, data = track
            if channel == 'rq':
                data = np.array(data)
                for i in range(1, len(data)):
                    if data[i-1] @ data[i] < 0:
                        data[i] *= -1
                return np.column_stack([np.interp(frame, keys, c) for c in data.T])
            return np.interp(frame, keys, data)
        t = [values('t'+axis, v) for axis,v in zip('xyz', bone['lp'][0])]
        s = [values('s'+axis, 1.) for axis in 'xyz']
        matrix = np.broadcast_to(np.eye(4), (frames, 4, 4)).copy()
        matrix[:, :3, :3] = rotation(values('rq', bone['lr'][0])) * np.asarray(s).T[:, None, :]
        matrix[:, :3, 3] = np.asarray(t).T
        parent = bone['p'][0]
        world = parents[parent] @ matrix if parent < len(parents) else matrix
        result[name] = world
        parents.append(world)
    return result


def triangles(mesh, material='main'):
    faces = np.asarray(mesh['f']).reshape(-1, 3)
    positions = np.asarray(mesh['vp'])
    normal = np.asarray(mesh['vn'])
    geometric = np.cross(positions[faces[:,1]] - positions[faces[:,0]], positions[faces[:,2]] - positions[faces[:,0]])
    faces = faces[np.linalg.norm(geometric, axis=1) > 1e-10]
    geometric = np.cross(positions[faces[:,1]] - positions[faces[:,0]], positions[faces[:,2]] - positions[faces[:,0]])
    # Match the exported vertex normals, independently of winding conventions in CAST.
    reverse = np.einsum('ij,ij->i', geometric, normal[faces].mean(axis=1)) < 0
    faces[reverse] = faces[reverse][:, [0, 2, 1]]
    uv = np.asarray(mesh['u0'])[faces].copy()
    # Main texture is repeated once on U; move complete UV islands back to the base tile.
    tiled = np.floor(uv[:,:,0].min(axis=1))
    uv[:,:,0] -= tiled[:,None]
    assert (uv >= -.00001).all() and (uv <= 1.00001).all(), material
    return faces, uv


def pack_mesh(path, positions, normals, faces, uv):
    order = [0,1,2,2]
    rows = np.concatenate([positions[faces[:,order]], uv[:,order], normals[faces[:,order]]], axis=2)
    rows = rows.reshape(-1, 8)
    assert np.isfinite(rows).all()
    buffer = np.zeros(len(rows), dtype=[('data', '>f4', 8), ('light', 'u1')])
    buffer['data'] = rows
    path.write_bytes(struct.pack('>II', 0x44554554, len(rows)) + buffer.tobytes())


def uid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'apexduet/raptor_claw/' + name))


def bb_mesh(name, positions, faces, uv, size):
    ids = {i: format(i, '05x') for i in sorted(set(faces.flat))}
    return {
        'type': 'mesh', 'name': name, 'uuid': uid(name), 'origin': [0,0,0],
        'rotation': [0,0,0], 'color': 0, 'export': True,
        'vertices': {key: (positions[i] * 16).round(7).tolist() for i,key in ids.items()},
        'faces': {format(i,'05x'): {'vertices': [ids[k] for k in tri],
                  'uv': {ids[k]: (tex * size).round(5).tolist() for k,tex in zip(tri,coords)}, 'texture': 0}
                  for i,(tri,coords) in enumerate(zip(faces,uv))},
    }


def icon(path, texture, positions, faces, uv):
    image = np.asarray(texture.convert('RGB'))
    size = 256
    result = np.zeros((size, size, 4), dtype=np.uint8)
    depth = np.full((size, size), -np.inf)
    turn = rotation([-.04,.15,.11,.98])
    transformed = positions @ turn.T
    xy = transformed[:, :2] * [1,-1]
    xy = (xy - (xy.max(0) + xy.min(0))/2) * (226/np.ptp(xy, axis=0).max()) + 128
    for triangle, coords in zip(faces, uv):
        p = xy[triangle]
        lo = np.maximum(0, p.min(0).astype(int))
        hi = np.minimum(size, np.ceil(p.max(0)).astype(int)+1)
        x,y = np.meshgrid(np.arange(lo[0],hi[0]), np.arange(lo[1],hi[1]))
        edge_a, edge_b = p[1]-p[0], p[2]-p[0]
        determinant = edge_a[0]*edge_b[1] - edge_a[1]*edge_b[0]
        if abs(determinant) < .001:
            continue
        a = ((x+.5-p[0,0])*edge_b[1] - (y+.5-p[0,1])*edge_b[0]) / determinant
        b = ((y+.5-p[0,1])*edge_a[0] - (x+.5-p[0,0])*edge_a[1]) / determinant
        weights = np.stack([1-a-b,a,b], axis=-1)
        z = weights @ transformed[triangle,2]
        use = (weights.min(axis=-1)>=0) & (z>depth[y,x])
        xx,yy = x[use], y[use]
        depth[yy,xx] = z[use]
        tc = np.clip((weights[use] @ coords) * image.shape[0], 0, image.shape[0]-1).astype(int)
        result[yy,xx,:3] = np.minimum(255, image[tc[:,1],tc[:,0]].astype(float)*1.28 + 8)
        result[yy,xx,3] = 255
    Image.fromarray(result).resize((128,128),Image.Resampling.LANCZOS).save(path)


def models(source, project):
    path = next(source.rglob(SOURCE_NAME + '_v_LOD0.cast'))
    mesh = next(m for m in nodes(path,'mesh') if m['n'][0].endswith('_main'))
    bones = nodes(path, 'bone')
    bind = {name: data[0] for name,data in matrices(bones).items()}
    origin = bind[ROOT][:3,3]
    names = np.asarray([b['n'][0] for b in bones])
    weights = names[mesh['wb']]
    faces, uv = triangles(mesh)
    raw = np.asarray(mesh['vp'])
    normals = np.asarray(mesh['vn'])
    texture_dir = path.with_suffix('').with_name(SOURCE_NAME + '_v')
    color = texture_dir / (SOURCE_NAME + '_main_col.png')
    image = Image.open(color).convert('RGBA')
    mask = np.asarray(Image.open(texture_dir / (SOURCE_NAME + '_main_ilm.png')).convert('L'))
    texture_dir_out = ASSETS / 'textures/item'
    image.save(texture_dir_out / 'raptor_claw.png')
    rgb = np.asarray(image)[:,:,:3].astype(float)/255
    glow = np.zeros(rgb.shape[:2]+(4,), np.uint8)
    glow[:,:,:3] = np.stack([np.ones_like(rgb[:,:,0]), .20+.70*rgb[:,:,1], .37+.56*rgb[:,:,2]], axis=2)*255
    glow[:,:,3] = mask
    Image.fromarray(glow).save(texture_dir_out / 'raptor_claw_emissive.png')
    assembled = (raw-origin)*METRES
    pack_mesh(ASSETS/'geometry/raptor_display.bin', assembled*2.6, normals, faces, uv)
    groups, elements = [], []
    for part in MODELS:
        wanted = weights[faces] == part
        assert not np.any(wanted.any(axis=1) & ~wanted.all(axis=1)), part
        selection = wanted.all(axis=1)
        inv = np.linalg.inv(bind[part])
        local = (raw @ inv[:3,:3].T + inv[:3,3])*METRES
        direction = normals @ inv[:3,:3].T
        pack_mesh(ASSETS/'geometry'/('raptor_'+part[4:]+'.bin'), local, direction, faces[selection], uv[selection])
        elements.append(bb_mesh(part, assembled, faces[selection], uv[selection], image.width))
        groups.append({'name':part, 'uuid':uid('group:'+part), 'origin':((bind[part][:3,3]-origin)*16*METRES).tolist(),
                       'rotation':[0,0,0], 'children':[uid(part)]})
    project.write_text(json.dumps({
        'meta':{'format_version':'4.10','model_format':'free','box_uv':False},
        'name':"Raptor's Claw", 'resolution':{'width':image.width,'height':image.height},
        'elements':elements,'outliner':groups,
        'textures':[{'id':'0','uuid':uid('color'),'name':'raptor_claw.png','width':image.width,
                     'height':image.height,'uv_width':image.width,'uv_height':image.height,
                     'saved':True,'mode':'bitmap','source':'data:image/png;base64,'+base64.b64encode(color.read_bytes()).decode()}],
    },ensure_ascii=False),encoding='utf-8')
    icon(texture_dir_out/'raptor_claw_icon.png', image, assembled, faces, uv)
    print('main source triangles:',len(faces),'bounds in metres:',assembled.min(0),assembled.max(0))
    holo = next(m for m in nodes(path,'mesh') if m['n'][0].endswith('_holo'))
    holo_faces, holo_uv = triangles(holo, 'holo')
    holo_bones = names[holo['wb']]
    hologram = tuple(sorted(set(holo_bones)))
    holo_texture = np.asarray(Image.open(texture_dir / (SOURCE_NAME + '_holo_ilm.png')).convert('RGB'))
    holo_alpha = np.asarray(Image.open(texture_dir / (SOURCE_NAME + '_holo_msk.png')).convert('L'))
    holo_color = np.zeros(holo_alpha.shape+(4,), np.uint8)
    holo_color[:,:,:3] = holo_texture
    holo_color[:,:,3] = np.minimum(holo_alpha,np.max(holo_texture,axis=2))
    Image.fromarray(holo_color).save(texture_dir_out / 'raptor_claw_holo.png')
    holo_pos, holo_normal = np.asarray(holo['vp']), np.asarray(holo['vn'])
    for i,part in enumerate(hologram):
        selection = (holo_bones[holo_faces] == part).all(axis=1)
        inv = np.linalg.inv(bind[part])
        local = (holo_pos @ inv[:3,:3].T + inv[:3,3])*METRES
        pack_mesh(ASSETS/'geometry'/f'raptor_holo_{i}.bin', local, holo_normal @ inv[:3,:3].T,
                  holo_faces[selection], holo_uv[selection])
    return hologram


def utf(text):
    data = text.encode('ascii')
    return struct.pack('>H',len(data))+data


def animation(path):
    all_nodes = list(walk(read_cast(path)))
    bones = [n['p'] for n in all_nodes if n['tag']=='bone']
    anim = next(n['p'] for n in all_nodes if n['tag']=='anim')
    tracks = {(p['nn'][0],p['kp'][0]):(p['kb'],p['kv']) for n in all_nodes if n['tag']=='curv' for p in [n['p']]}
    assert all(n['p']['m'][0]=='absolute' for n in all_nodes if n['tag']=='curv'), path
    frames = max(max(t[0]) for t in tracks.values())+1
    world = matrices(bones, tracks, frames)
    camera = world['jx_c_camera']
    # Preserve the camera's rigid axes even if a clip uses a camera-scale channel.
    camera_axes = camera[:,:3,:3]
    camera_axes = camera_axes / np.linalg.norm(camera_axes,axis=1,keepdims=True)
    view = np.broadcast_to(np.eye(4),(frames,4,4)).copy()
    view[:,:3,:3] = CAMERA @ camera_axes.transpose(0,2,1)
    view[:,:3,3] = -(view[:,:3,:3] @ camera[:,:3,3,None])[:,:,0]
    world = {name:view @ data for name,data in world.items()}
    return anim,world,frames


def matrix_track(world, key):
    data = world[key][:,:3,:].copy()
    data[:,:,3] *= METRES
    return data.reshape(-1,12)


def smear_mesh(source):
    path = next(source.rglob(SOURCE_NAME + '_v_LOD0.cast'))
    mesh = next(m for m in nodes(path, 'mesh') if m['n'][0].endswith('_smear'))
    bones = nodes(path, 'bone')
    faces, uv = triangles(mesh, 'smear')
    positions = np.column_stack((mesh['vp'], np.ones(len(mesh['vp']))))
    weights = np.asarray(mesh['wv']).reshape(len(positions), -1)
    weights /= weights.sum(axis=1, keepdims=True)
    ids = np.asarray([b['n'][0] for b in bones])[np.asarray(mesh['wb']).reshape(weights.shape)]
    bind = matrices(bones)
    skin = []
    for bone in np.unique(ids[weights > 0]):
        weight = ((ids == bone) * weights).sum(axis=1)
        selected = weight > 0
        local = positions[selected] @ np.linalg.inv(bind[bone][0]).T
        skin.append((bone, selected, local * weight[selected, None]))
    # UV and the fixed topology are shared by every clip and animation frame.
    topology = struct.pack('>II', 0x52505331, len(faces))
    topology += faces.astype('>u2').tobytes() + uv.astype('>f4').tobytes()
    (ASSETS/'geometry/raptor_smear.bin').write_bytes(topology)
    texture_dir = path.with_suffix('').with_name(SOURCE_NAME + '_v')
    texture = lambda suffix: Image.open(texture_dir / (SOURCE_NAME + '_smear_' + suffix + '.png'))
    mask = texture('msk').convert('L')
    color = np.asarray(texture('col').convert('RGB').resize(mask.size)).astype(float) / 255
    glow = np.asarray(texture('ilm').convert('RGB').resize(mask.size)).astype(float) / 255
    rgb = np.maximum(color, glow)
    rgba = Image.fromarray(np.uint8(np.clip(rgb * 255, 0, 255))).convert('RGBA')
    rgba.putalpha(mask)
    rgba.save(ASSETS/'textures/item/raptor_claw_smear.png')
    return positions, faces, skin


def smear_track(world, frames, mesh):
    source, faces, skin = mesh
    positions = np.zeros((frames, len(source), 3))
    for bone, selected, local in skin:
        positions[:, selected] += np.einsum('fij,vj->fvi', world[bone][:, :3, :], local) * METRES
    triangles = positions[:, faces]
    area = .5 * np.linalg.norm(np.cross(triangles[:,:,1]-triangles[:,:,0],
                                        triangles[:,:,2]-triangles[:,:,0]), axis=-1).sum(axis=1)
    fade = np.clip((area - .0030) / .0038, 0, 1)
    if fade.max() < .02:
        return None
    rows = np.column_stack((fade, positions.reshape(frames, -1)))
    assert np.isfinite(rows).all()
    return rows.astype('>f4')


def motions(source, hologram, out):
    all_paths = sorted(source.rglob('*.cast'))
    paths = {}
    for name in TRACKS:
        found = [p for p in all_paths if p.name == name + '_0.cast']
        assert len(found)==1, (name,found)
        paths[name] = found[0]
    smear = smear_mesh(source)
    with out.open('wb') as f:
        f.write(struct.pack('>IIII',0x52504332,len(paths)+1,len(hologram),len(smear[0])))
        for name,path in paths.items():
            anim,world,frames = animation(path)
            data = [matrix_track(world, bone) for bone in MODELS]
            for side in 'rl':
                # Base and distal index are retained separately; don't hard-lock a tossed knife.
                for bone in ('finIndexB', 'finIndexC', 'wrist', 'elbow', 'finPinkyA'):
                    data.append(world['def_'+side+'_'+bone][:,:3,3]*METRES)
            rows=np.column_stack(data)
            assert rows.shape==(frames,66) and np.isfinite(rows).all(), (name,rows.shape)
            show_holo = name == 'inspect_holo'
            smear_rows = smear_track(world, frames, smear)
            f.write(utf(name)+struct.pack('>If???',frames,anim['fr'][0],bool(anim.get('lo',[0])[0]),
                                         show_holo,smear_rows is not None))
            f.write(rows.astype('>f4').tobytes())
            if show_holo:
                holo_rows = np.column_stack([matrix_track(world, bone) for bone in hologram])
                assert np.isfinite(holo_rows).all()
                f.write(holo_rows.astype('>f4').tobytes())
            if smear_rows is not None:
                f.write(smear_rows.tobytes())
            if name == 'inspect_brepicspin':
                # Best closed grip cycle in the source inspect. Remove only the
                # small whole-hand travel across the endpoints of this excerpt.
                cycle_start, cycle_end = 86, 93
                cycle = rows[cycle_start:cycle_end+1].copy()
                offsets = np.linspace(0,1,len(cycle))[:,None]*(cycle[-1,36:39]-cycle[0,36:39])
                offsets += cycle[0,36:39]-np.array([.15,-.090,-.415])
                for start in (0,12,24):
                    cycle[:,[start+3,start+7,start+11]] -= offsets
                for start in range(36,66,3):
                    cycle[:,start:start+3] -= offsets
                cycle[-1] = cycle[0]
                spin_smear = smear_rows[cycle_start:cycle_end+1].astype(float)
                spin_smear[:,1:] -= np.tile(offsets,(1,len(smear[0])))
                spin_smear[-1] = spin_smear[0]
                f.write(utf('raptor_spin')+struct.pack('>If???',len(cycle),anim['fr'][0],True,False,True))
                f.write(cycle.astype('>f4').tobytes())
                f.write(spin_smear.astype('>f4').tobytes())
            if name in ('idle','sprint','inspect_generic','drawfirst','draw_fingerspin'):
                print(name,frames,'@',anim['fr'][0], 'handle range',rows[:,[3,7,11]].min(0),rows[:,[3,7,11]].max(0))


def audio(source, ffmpeg):
    wavs = {p.stem.lower():p for p in source.rglob('*.wav')}
    directory = ASSETS/'sounds/raptor_claw'
    directory.mkdir(exist_ok=True)
    sounds_path = ASSETS/'sounds.json'
    original = sounds_path.read_text(encoding='utf-8')
    existing = json.loads(original)
    events = {}
    for clip,suffix in SOUND_SUFFIXES.items():
        recording = wavs['karambit_mvmt_'+suffix.lower()]
        name = clip.lower()
        dest = directory/(name+'.ogg')
        subprocess.run([str(ffmpeg),'-hide_banner','-loglevel','error','-y','-i',str(recording),
                        '-ac','1','-ar','48000','-c:a','libvorbis','-q:a','5',str(dest)],check=True)
        events['raptor.'+name]={'sounds':['apexduet:raptor_claw/'+name]}
    # Reuse the original finger-spin mechanism sound for the dedicated key.
    events['raptor.raptor_spin']={'sounds':['apexduet:raptor_claw/draw_fingerspin']}
    if any(key.startswith('raptor.') for key in existing):
        existing = {key:value for key,value in existing.items() if not key.startswith('raptor.')}
        original = json.dumps(existing, ensure_ascii=False, indent=2)
    # Preserve the existing layout on the first import.
    prefix = original.rstrip()[:-1].rstrip()
    added = json.dumps(events,ensure_ascii=False,indent=2)
    sounds_path.write_text(prefix+',\n'+added.split('\n',1)[1]+'\n',encoding='utf-8')


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source',type=Path)
    parser.add_argument('--project',type=Path,default=REPO.parent/'Apex-Raptors-Claw.bbmodel')
    parser.add_argument('--audio',type=Path)
    parser.add_argument('--ffmpeg',type=Path)
    opts=parser.parse_args()
    hologram=models(opts.source,opts.project)
    motions(opts.source,hologram,ASSETS/'animations/raptor_claw.bin')
    if opts.audio:
        if not opts.ffmpeg:
            parser.error('--audio requires --ffmpeg')
        audio(opts.audio,opts.ffmpeg)


if __name__=='__main__':
    main()
