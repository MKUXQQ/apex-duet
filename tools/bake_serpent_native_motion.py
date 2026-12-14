"""Retarget selected official HookSword CAST tracks at their original frame times.

Only the weapon's fixed source bind is transformed. No resting pose fit, video
landmark fitting, source hand meshes, key removal or time stretching is used.
"""
from pathlib import Path
import csv
import hashlib
import json
import math
import struct
import sys

import numpy as np

REPO = Path(__file__).resolve().parents[1]
WORK = REPO / '_work/serpent-native-motion'
sys.path.insert(0, str(REPO / '_work/dorsal-animation-source-2.33'))
import cast
from native_motion import qmul, qinv, qrot, qnorm, qmatrix

MAPPING = {
    'draw': ['drawfirst', 'draw_lefthook', 'draw_basic_01', 'draw_Gui',
             'draw_guardflip', 'draw_sidespin', 'draw_swingup',
             'draw_sprinting_verticalSwing', 'draw_sprinting_unsheath'],
    'inspect': ['inspect_checkitout', 'inspect_blade', 'inspect_cellsplit', 'inspect_bounty'],
    'attack': ['melee_idle_upleftslash', 'melee_idle_uprightslash', 'melee_idle_sideslash',
               'melee_crouch_uppercut', 'melee_crouch_handlestrike', 'melee_crouch_hookrake',
               'melee_sprinting_bluntstab', 'melee_sprinting_downslash', 'melee_sliding',
               'melee_jump', 'melee_door_01'],
    'spin': ['regrip_to_idle', 'regrip_to_crouch'],
    'carry': ['idle', 'crouch', 'sprint'],
    'sheathe': ['holster_01'],
}
# Native model source -> product bind: (Y,Z,X)*.05 + (-.160,0,0).
# submitHeld removes -.160 and applies .47, so source positions use .05*.47.
UNIT = .05 * .47
CAMERA_TO_MC = np.array([0., 1., 0., 0.])
MODEL_FROM_SOURCE = np.array([-.5, -.5, -.5, .5])
SKIN_BONES = ['def_c_base', 'def_c_sword', 'def_c_brace', 'def_c_blade', 'def_c_arm_lock']
AUDIT_BONES = SKIN_BONES[1:]
BODY_BONES = ['jx_c_camera', 'ja_r_propHand', 'ja_l_propHand', 'weapon_bone', 'def_c_base']
SKIN_STRIDE = 13
WIDTH = 21 + len(SKIN_BONES)*SKIN_STRIDE
MODEL_BIND = REPO/'_work/serpent-native-vmodel/export/mdl/heirloom_hooksword_v24_maniaworld_v/heirloom_hooksword_v24_maniaworld_v_LOD0.cast'
G = np.eye(4)
G[:3, :3] = qmatrix(MODEL_FROM_SOURCE)*.05
G[:3, 3] = [-.160, 0, 0]
INV_G = np.linalg.inv(G)


def walk(node):
    yield node
    for child in node.childNodes:
        yield from walk(child)


def source(name):
    found = list((WORK/'export/animseq').rglob(name+'_0.cast'))
    if len(found) != 1:
        raise ValueError(f'Expected one bound HookSword source: {name}: {found}')
    return found[0]


def slerp(a, b, t):
    a, b = qnorm(a), qnorm(b)
    dot = a@b
    if dot < 0:
        b, dot = -b, -dot
    if dot > .9995:
        return qnorm(a+(b-a)*t)
    theta = math.acos(np.clip(dot, -1, 1))
    return qnorm((a*math.sin((1-t)*theta)+b*math.sin(t*theta))/math.sin(theta))


def load(path):
    nodes = [n for root in cast.Cast.load(str(path)).Roots() for n in walk(root)]
    animation = next(n for n in nodes if isinstance(n, cast.Animation))
    bones = animation.Skeleton().Bones()
    names = {b.Name(): i for i, b in enumerate(bones)}
    curves = animation.Curves()
    if any(c.Mode() != 'absolute' for c in curves):
        raise ValueError(f'Expected absolute native curves: {path}')
    tracks = {(c.NodeName(), c.KeyPropertyName()):
              (np.array(c.KeyFrameBuffer()),
               np.asarray(c.KeyValueBuffer()).reshape((-1, 4)) if c.KeyPropertyName() == 'rq'
               else np.asarray(c.KeyValueBuffer())) for c in curves}
    last = max(int(max(c.KeyFrameBuffer())) for c in curves)
    rigid_needed = set()
    for name in BODY_BONES:
        index = names[name]
        while index >= 0:
            rigid_needed.add(index)
            index = bones[index].ParentIndex()
    needed = set(rigid_needed)
    for name in SKIN_BONES:
        index = names[name]
        while index >= 0:
            needed.add(index)
            index = bones[index].ParentIndex()
    frames = []
    frame_matrices = []
    camera_scales = []
    for frame in range(last+1):
        poses = [None]*len(bones)
        matrices = [None]*len(bones)
        for i, b in enumerate(bones):
            if i not in needed:
                continue
            def at(prop, default):
                track = tracks.get((b.Name(), prop))
                if track is None:
                    return default
                times, values = track
                j = max(0, np.searchsorted(times, frame, side='right')-1)
                if times[j] == frame or len(times) == 1 or j == len(times)-1:
                    return values[j]
                u = (frame-times[j])/(times[j+1]-times[j])
                return slerp(values[j], values[j+1], u) if prop == 'rq' else values[j]+(values[j+1]-values[j])*u
            position = np.array([at(axis, b.LocalPosition()[j]) for j, axis in enumerate(('tx', 'ty', 'tz'))])
            rotation = qnorm(at('rq', b.LocalRotation()))
            bind_scale = b.Scale() or (1., 1., 1.)
            scale = np.array([at(axis, bind_scale[j]) for j, axis in enumerate(('sx', 'sy', 'sz'))])
            if b.Name() == 'jx_c_camera':
                camera_scales.append(scale)
            elif i in rigid_needed:
                if np.max(np.abs(scale-1)) >= 1e-5:
                    raise ValueError(f'Nonrigid body ancestor: {path.name} {b.Name()} f{frame}: {scale}')
            local = np.eye(4)
            local[:3, :3] = qmatrix(rotation)@np.diag(scale)
            local[:3, 3] = position
            parent = b.ParentIndex()
            world = matrices[parent]@local if parent >= 0 else local
            if parent >= 0:
                rotation = qnorm(qmul(poses[parent][1], rotation))
            poses[i] = (world[:3, 3], rotation)
            matrices[i] = world
        cp, cq = poses[names['jx_c_camera']]
        inverse = qinv(cq)
        inverse_camera = matrix(qrot(inverse, -cp), inverse)
        frames.append({name: (qrot(inverse, poses[names[name]][0]-cp),
                              qnorm(qmul(inverse, poses[names[name]][1])))
                       for name in BODY_BONES+AUDIT_BONES})
        frame_matrices.append({name: inverse_camera@matrices[names[name]] for name in SKIN_BONES})
    return dict(fps=animation.Framerate(), last=last, loop=animation.Looping(),
                frames=frames, matrices=frame_matrices, bones=bones, names=names,
                camera_scale_range=np.r_[np.min(camera_scales, axis=0), np.max(camera_scales, axis=0)].tolist(),
                notifications=[{'properties': {k: v.values for k, v in n.properties.items()}}
                               for n in animation.Notifications()])


def euler(z, y, x):
    return qmul(qmul([0, 0, math.sin(z/2), math.cos(z/2)],
                     [0, math.sin(y/2), 0, math.cos(y/2)]),
                [math.sin(x/2), 0, 0, math.cos(x/2)])


def twist(position, rotation, right):
    shoulder = np.array([.64, -.88, -.28] if right else [-.58, -.90, -.28])
    axis = position-shoulder
    axis /= np.linalg.norm(axis)
    base = np.array([-1., 0., 0.])
    base -= axis*(base@axis)
    base /= np.linalg.norm(base)
    radial = qrot(qmul(CAMERA_TO_MC, rotation), [0, 0, 1])
    radial -= axis*(radial@axis)
    if np.linalg.norm(radial) < 1e-7:
        raise ValueError('Ambiguous native wrist projection')
    radial /= np.linalg.norm(radial)
    return math.atan2(axis@np.cross(base, radial), base@radial)


def angle(a, b):
    return float(np.rad2deg(2*np.arccos(np.clip(abs(qnorm(a)@qnorm(b)), 0, 1))))


def matrix(position, rotation):
    result = np.eye(4)
    result[:3, :3] = qmatrix(rotation)
    result[:3, 3] = position
    return result


def rotation_quaternion(r):
    trace = float(np.trace(r))
    if trace > 0:
        t = math.sqrt(trace+1)*2
        q = np.array([(r[2,1]-r[1,2])/t, (r[0,2]-r[2,0])/t, (r[1,0]-r[0,1])/t, t/4])
    else:
        i = int(np.argmax(np.diag(r)))
        j, k = (i+1)%3, (i+2)%3
        t = math.sqrt(1+r[i,i]-r[j,j]-r[k,k])*2
        q = np.empty(4)
        q[i], q[j], q[k], q[3] = t/4, (r[j,i]+r[i,j])/t, (r[k,i]+r[i,k])/t, (r[k,j]-r[j,k])/t
    return qnorm(q)


def skin_record(delta):
    u, values, vt = np.linalg.svd(delta[:3, :3])
    # Preserve source affine data, including reflections and zero-scale keys.
    # Put any reflection into the symmetric stretch on the least-energetic axis
    # so the quaternion remains a proper rotation.
    signs = np.ones(3)
    if np.linalg.det(u@vt) < 0:
        signs[np.argmin(values)] = -1
    rotation = (u*signs)@vt
    if np.linalg.det(rotation) <= 0:
        raise ValueError('Could not form a proper native skin rotation')
    stretch = vt.T@np.diag(values*signs)@vt
    q = rotation_quaternion(rotation)
    record = np.r_[delta[:3, 3], q, stretch[0,0], stretch[1,1], stretch[2,2],
                   stretch[0,1], stretch[0,2], stretch[1,2]]
    restored = matrix(record[:3], q)
    restored[:3, :3] @= stretch
    return record, restored


def official_bind():
    nodes = [n for root in cast.Cast.load(str(MODEL_BIND)).Roots() for n in walk(root)]
    model = next(n for n in nodes if isinstance(n, cast.Model))
    bones = model.Skeleton().Bones()
    names = {b.Name(): i for i, b in enumerate(bones)}
    matrices = []
    for b in bones:
        local = matrix(b.LocalPosition(), b.LocalRotation())
        local[:3, :3] @= np.diag(b.Scale() or (1., 1., 1.))
        parent = b.ParentIndex()
        matrices.append(matrices[parent]@local if parent >= 0 else local)
    base_inverse = np.linalg.inv(matrices[names['def_c_base']])
    # Strip the V model's world-space armature placement before inversion;
    # otherwise the exporter's large bind offset leaks into every held pose.
    return [base_inverse@matrices[names[name]] for name in SKIN_BONES]


def retarget(data, twist0, inverse_bind):
    rows = []
    rolls = [[], []]
    errors = dict(skin_matrix_formula_max_error=0., outer_skin_factorization_max_error=0., base_skin_identity_max_error=0.)
    for f, frame in enumerate(data['frames']):
        rp, rq = frame['ja_r_propHand']
        wp, wq = frame['def_c_base']
        lp, lq = frame['ja_l_propHand']
        positions = [qrot(CAMERA_TO_MC, p)*UNIT for p in (rp, wp, lp)]
        rolls[0].append(twist(positions[0], rq, True)-twist0[0])
        rolls[1].append(twist(positions[2], lq, False)-twist0[1])
        rotations = [euler(0, 0, rolls[0][-1]),
                     qnorm(qmul(qmul(CAMERA_TO_MC, wq), qinv(MODEL_FROM_SOURCE))),
                     euler(0, 0, rolls[1][-1])]
        values = [np.r_[p, q] for p, q in zip(positions, rotations)]
        base = data['matrices'][f]['def_c_base']
        if np.max(np.abs(base-matrix(wp, wq))) >= 1e-9:
            raise ValueError('Native weapon base is not rigid')
        inverse_base = np.linalg.inv(base)
        outer = matrix(positions[1], rotations[1])
        outer[:3, :3] *= .47
        outer = outer@matrix([.160, 0, 0], [0, 0, 0, 1])
        direct = matrix(positions[1], qmul(CAMERA_TO_MC, wq))
        direct[:3, :3] *= UNIT
        for j, name in enumerate(SKIN_BONES):
            a = inverse_base@data['matrices'][f][name]
            expected = G@a@inverse_bind[j]@INV_G
            record, restored = skin_record(expected)
            values.append(record)
            errors['skin_matrix_formula_max_error'] = max(errors['skin_matrix_formula_max_error'], float(np.max(np.abs(expected-restored))))
            errors['outer_skin_factorization_max_error'] = max(errors['outer_skin_factorization_max_error'], float(np.max(np.abs(outer@restored-direct@a@inverse_bind[j]@INV_G))))
            if j == 0:
                errors['base_skin_identity_max_error'] = max(errors['base_skin_identity_max_error'], float(np.max(np.abs(restored-np.eye(4)))))
        rows.append(np.concatenate(values))
    rows = np.asarray(rows)
    if rows.shape != (data['last']+1, WIDTH) or not np.isfinite(rows).all():
        raise ValueError('Nonfinite native motion')
    for offset in [3, 10, 17]+[21+j*SKIN_STRIDE+3 for j in range(len(SKIN_BONES))]:
        if np.max(np.abs(np.linalg.norm(rows[:, offset:offset+4], axis=1)-1)) >= 1e-10:
            raise ValueError('Nonunit native rotation')
        for frame in range(1, len(rows)):
            if rows[frame-1, offset:offset+4]@rows[frame, offset:offset+4] < 0:
                rows[frame, offset:offset+4] *= -1
    if max(errors.values()) >= 1e-9:
        raise ValueError(f'Native bind factorization failed: {errors}')
    return rows, rolls, errors


def endpoint(a, b):
    return dict(position=float(np.linalg.norm(a[7:10]-b[7:10])), rotation_deg=angle(a[10:14], b[10:14]))


def main():
    output = REPO/'src/main/resources/assets/apexduet/animations'
    output.mkdir(parents=True, exist_ok=True)
    bind = official_bind()
    inverse_bind = [np.linalg.inv(b) for b in bind]
    idle = load(source('idle'))
    twist0 = []
    for name, right in [('ja_r_propHand', True), ('ja_l_propHand', False)]:
        p, q = idle['frames'][0][name]
        twist0.append(twist(qrot(CAMERA_TO_MC, p)*UNIT, q, right))
    records = []
    converted = {}
    for group, names in MAPPING.items():
        for variant, name in enumerate(names):
            path = source(name)
            data = idle if name == 'idle' else load(path)
            rows, rolls, errors = retarget(data, twist0, inverse_bind)
            converted[name] = rows
            target = f'serpent_native_{name}.bin' if group == 'carry' else f'serpent_native_{group}_{variant}.bin'
            payload = struct.pack('>IIfI', 0x534E4154, 3, data['fps'], len(rows))
            payload += np.asarray(rows, dtype='>f4').tobytes()
            dest = output/target
            dest.write_bytes(payload)
            restored = np.frombuffer(dest.read_bytes(), dtype='>f4', offset=16).reshape((-1, WIDTH))
            if not np.isfinite(restored).all() or np.max(np.abs(rows-restored)) >= 1e-6:
                raise ValueError('Saved motion differs from source retarget')
            internal = {}
            for bone in AUDIT_BONES:
                local = []
                for frame in data['frames']:
                    base_p, base_q = frame['def_c_base']
                    p, q = frame[bone]
                    local.append((qrot(qinv(base_q), p-base_p), qnorm(qmul(qinv(base_q), q))))
                internal[bone] = dict(max_translation_change_source_units=max(float(np.linalg.norm(p-local[0][0])) for p, q in local),
                                      max_rotation_change_degrees=max(angle(q, local[0][1]) for p, q in local))
            record = dict(group=group, variant=variant, name=name, source=str(path.relative_to(REPO)),
                          source_sha256=hashlib.sha256(path.read_bytes()).hexdigest(), resource=target,
                          fps=data['fps'], sample_count=len(rows), last_frame=data['last'],
                          duration=data['last']/data['fps'], sample_period=(data['last']+1)/data['fps'],
                          source_looping=data['loop'], notifications=data['notifications'],
                          camera_scale_range=data['camera_scale_range'],
                          source_to_product_internal_bone_changes=internal,
                          **errors,
                          start_to_end_weapon=endpoint(rows[0], rows[-1]),
                          native_palm_weapon_min_separation=float(np.min(np.linalg.norm(rows[:, :3]-rows[:, 7:10], axis=1))),
                          native_palm_weapon_max_separation=float(np.max(np.linalg.norm(rows[:, :3]-rows[:, 7:10], axis=1))),
                          saved_float_error=float(np.max(np.abs(rows-restored))),
                          wrist_roll_range_degrees=[np.rad2deg(np.unwrap(values)).min().item() for values in rolls]+
                                                   [np.rad2deg(np.unwrap(values)).max().item() for values in rolls])
            records.append(record)
            print(f'BAKED {group}[{variant}] {name}: {data["fps"]:g}fps f0..{data["last"]} {record["duration"]:.9f}s', flush=True)
    for record in records:
        rows = converted[record['name']]
        record['end_to_carry'] = {name: endpoint(rows[-1], converted[name][0]) for name in MAPPING['carry']}
    report = dict(format='SNAT v3, 16-byte big endian header, per-frame 3*(float3 + quaternion xyzw) + 5*13 affine skin floats',
                  floats_per_frame=WIDTH, skin_order=SKIN_BONES,
                  skin_record='translation xyz; polar quaternion xyzw; symmetric stretch xx yy zz xy xz yz',
                  skin_formula='G*inverse(A_base)*A_j*inverse(B_j)*inverse(G)',
                  model_G=G.tolist(), official_bind=[dict(name=name, matrix=b.tolist()) for name, b in zip(SKIN_BONES, bind)],
                  unit=UNIT, model_bind='p_model=(source.Y,source.Z,source.X)*.05+(-.160,0,0); held scale .47 removes -.160',
                  camera_to_mc_quaternion=CAMERA_TO_MC.tolist(), model_from_source_quaternion=MODEL_FROM_SOURCE.tolist(),
                  source_weapon_pose_bone='def_c_base', wrist_neutral_angles_radians=twist0, records=records,
                  limitations=['No imported source hand geometry; vanilla arms follow native palm points and projected wrist twist.',
                               'No idle-pose or video-landmark correction applied; model uses the exact fixed source bind.',
                               'Five official V-model weapon bones preserve original local affine deformation, including nonuniform scale, shear, reflection and singular keys.',
                               'CAST notifications are reported verbatim; missing notifications do not prove no native rseq events existed.',
                               'No GPU, game client, project build, install or subjective animation playback was performed.'])
    (WORK/'native-validation.json').write_text(json.dumps(report, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    with (WORK/'mapping.csv').open('w', newline='', encoding='utf-8-sig') as stream:
        writer = csv.DictWriter(stream, fieldnames=['group','variant','name','resource','fps','last_frame','sample_count','duration','sample_period'])
        writer.writeheader()
        writer.writerows({key: record[key] for key in writer.fieldnames} for record in records)
    print(f'PASS: saved {len(records)} complete original-frame official motion tracks')


if __name__ == '__main__':
    main()
