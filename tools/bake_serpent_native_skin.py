"""Save original V-model Hooksword geometry with its five native skin joints."""
from pathlib import Path
import argparse
import hashlib
import json
import math
import struct
import numpy as np
from bake_serpent_sting import (AXES, CAST, GEOMETRY, ROOT, SOURCE_BONES, SOURCE_BONE_INDICES,
                                WORK, bind_matrices, digest, load_source, to_model_normals,
                                to_model_positions)

TARGET = GEOMETRY / 'serpent_sting_skin.bin'
JOINTS = ('def_c_base', 'def_c_sword', 'def_c_brace', 'def_c_blade', 'def_c_arm_lock')
MAGIC = 0x53534B4E  # SSKN
VERSION = 2


def utf(value):
    encoded = value.encode('ascii')
    return struct.pack('>H', len(encoded)) + encoded


def skin(rest, ids, weights, matrices):
    result = np.zeros((len(rest), 6))
    for k in range(len(JOINTS)):
        m = matrices[k]
        normal = np.linalg.inv(m[:3, :3]).T
        influence = ((ids == k) * weights).sum(1)
        result[:, :3] += (rest[:, :3] @ m[:3, :3].T + m[:3, 3]) * influence[:, None]
        result[:, 3:] += (rest[:, 5:8] @ normal.T) * influence[:, None]
    result[:, 3:] /= np.linalg.norm(result[:, 3:], axis=1)[:, None]
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model', type=Path, default=CAST)
    args = parser.parse_args()
    assert args.model.resolve() == CAST.resolve(), 'The frozen source path must remain the V-model CAST.'
    mesh, bones, p, source_normals, uv, faces, global_binds, local_binds, bone_indices = load_source()
    assert tuple(bone_indices[name] for name in JOINTS) == SOURCE_BONE_INDICES
    base_global = global_binds[bone_indices['def_c_base']]
    positions = to_model_positions(p, base_global)
    normals = to_model_normals(source_normals, base_global)
    rest = np.column_stack((positions, uv, normals))
    influences = int(mesh['mi'][0])
    source_ids = np.asarray(mesh['wb']).reshape((-1, influences))
    source_weights = np.asarray(mesh['wv']).reshape((-1, influences))
    assert len(rest) == 8326 and np.isfinite(rest).all()
    assert np.isfinite(source_weights).all() and (source_weights >= 0).all()
    assert np.max(abs(source_weights.sum(1) - 1)) < .001
    remap = {bone_indices[name]: index for index, name in enumerate(JOINTS)}
    ids = np.zeros((len(rest), 4), dtype=np.uint8)
    weights = np.zeros((len(rest), 4), dtype=np.float32)
    arm_lock_vertices = set()
    positive_source_joints = set()
    for vertex in range(len(rest)):
        combined = {}
        for bone, weight in zip(source_ids[vertex], source_weights[vertex]):
            if weight > 0:
                source_joint = int(bone)
                positive_source_joints.add(source_joint)
                assert source_joint in remap, f'Unexpected weighted source joint {source_joint}'
                joint = remap[source_joint]
                combined[joint] = combined.get(joint, 0.) + float(weight)
        assert 0 < len(combined) <= 4
        if remap[bone_indices['def_c_arm_lock']] in combined:
            arm_lock_vertices.add(vertex)
        total = sum(combined.values())
        for slot, (joint, weight) in enumerate(sorted(combined.items())):
            ids[vertex, slot] = joint
            weights[vertex, slot] = weight / total
    assert positive_source_joints == set(SOURCE_BONE_INDICES)
    assert len(arm_lock_vertices) == 98
    assert np.max(abs(weights.sum(1) - 1)) < 1e-6
    quad_indices = faces[:, (0, 1, 2, 2)].astype('>u2').reshape(-1)
    assert len(faces) == 8625 and faces.min() >= 0 and faces.max() < len(rest)

    # Store each deform joint's bind relative to the base bone in the same order as the vertex weights.
    joint_bind_local = [local_binds[bone_indices[name]] for name in JOINTS]
    payload = bytearray(struct.pack('>5I', MAGIC, VERSION, len(JOINTS), len(rest), len(quad_indices)))
    for name in JOINTS:
        payload.extend(utf(name))
    for vertex in range(len(rest)):
        payload.extend(struct.pack('>8f4B4f', *rest[vertex], *ids[vertex], *weights[vertex]))
    payload.extend(quad_indices.tobytes())
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_bytes(payload)

    # Re-read the actual file and run identity plus mixed-joint deformation checks.
    saved = TARGET.read_bytes()
    assert struct.unpack_from('>5I', saved) == (MAGIC, VERSION, len(JOINTS), len(rest), len(quad_indices))
    offset = 20
    saved_names = []
    for name in JOINTS:
        size = struct.unpack_from('>H', saved, offset)[0]
        offset += 2
        saved_name = saved[offset:offset + size].decode('ascii')
        offset += size
        saved_names.append(saved_name)
        assert saved_name == name
    dtype = np.dtype([('rest', '>f4', (8,)), ('ids', 'u1', (4,)), ('weights', '>f4', (4,))])
    rows = np.frombuffer(saved, dtype=dtype, count=len(rest), offset=offset)
    offset += len(rest) * dtype.itemsize
    saved_indices = np.frombuffer(saved, dtype='>u2', offset=offset)
    assert len(saved_indices) == len(quad_indices) and len(saved) == offset + len(quad_indices) * 2
    assert np.array_equal(saved_indices, quad_indices)
    assert np.array_equal(saved_indices.reshape((-1, 4))[:, 2], saved_indices.reshape((-1, 4))[:, 3])
    saved_rest = rows['rest'].astype(float)
    saved_weights = rows['weights'].astype(float)
    assert np.isfinite(saved_rest).all() and np.isfinite(saved_weights).all()
    assert np.max(abs(saved_weights.sum(1) - 1)) < 1e-6
    assert np.array_equal(saved_rest[:, 3:5], uv.astype(np.float32).astype(float))
    identity = skin(saved_rest, rows['ids'], saved_weights, np.repeat(np.eye(4)[None], len(JOINTS), axis=0))
    identity_error = float(abs(identity[:, :3] - positions).max())
    assert identity_error < 2e-7

    transforms = np.repeat(np.eye(4)[None], len(JOINTS), axis=0)
    for joint, angle in enumerate((0., .55, -.4, .8, -.63)):
        c, s = math.cos(angle), math.sin(angle)
        transforms[joint, :3, :3] = np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]]) @ np.diag((1 + joint * .1, 1 - joint * .07, 1 + joint * .05))
        transforms[joint, :3, 3] = (joint * .03, -joint * .02, joint * .01)
    deformed = skin(saved_rest, rows['ids'], saved_weights, transforms)
    assert np.isfinite(deformed).all()
    assert np.max(abs(np.linalg.norm(deformed[:, 3:], axis=1) - 1)) < 1e-10
    mixed = np.flatnonzero(np.count_nonzero(saved_weights > 0, axis=1) > 1)
    mixed_error = 0.
    for vertex in mixed:
        expected = sum(w * (transforms[int(j)] @ np.r_[saved_rest[vertex, :3], 1])[:3]
                       for j, w in zip(rows['ids'][vertex], saved_weights[vertex]))
        mixed_error = max(mixed_error, float(abs(expected - deformed[vertex, :3]).max()))
    assert mixed_error < 1e-12
    source_triangles = faces[:, :3]
    mirrored = deformed[:, :3] * (-1, 1, 1)
    reverse = saved_indices.reshape((-1, 4))[:, ::-1]
    mirrored_tri = mirrored[reverse[:, (0, 2, 3)]]
    original_tri = deformed[source_triangles, :3]
    cross = np.cross(original_tri[:, 1] - original_tri[:, 0], original_tri[:, 2] - original_tri[:, 0])
    mirror_cross = np.cross(mirrored_tri[:, 1] - mirrored_tri[:, 0], mirrored_tri[:, 2] - mirrored_tri[:, 0])
    assert np.max(abs(mirror_cross - cross * (-1, 1, 1))) < 1e-12

    report = {'source': str(args.model), 'source_sha256': hashlib.sha256(args.model.read_bytes()).hexdigest(),
              'target_sha256': hashlib.sha256(saved).hexdigest(), 'bytes': len(saved), 'format': 'SSKN v2',
              'joint_order': list(JOINTS), 'source_joint_indices': [bone_indices[name] for name in JOINTS],
              'joint_bind_local_matrices': [matrix.tolist() for matrix in joint_bind_local],
              'rest_vertices': len(rest), 'triangles': len(faces), 'quad_vertices': len(quad_indices),
              'positive_source_joints': sorted(positive_source_joints), 'arm_lock_weighted_vertices': len(arm_lock_vertices),
              'mixed_weight_vertices': len(mixed), 'identity_position_max_error': identity_error,
              'mixed_weight_max_error': mixed_error,
              'unit_normal_max_error': float(abs(np.linalg.norm(deformed[:, 3:], axis=1) - 1).max()),
              'uv0_unchanged_float32': True, 'quad_duplicate_indices_identical': True,
              'mirrored_winding': 'PASS', 'saved_finite': True, 'normalized_weights': True, 'status': 'PASS'}
    (WORK / 'skin-validation.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
