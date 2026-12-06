"""Attach native weights to saved DUET vertices; never rewrites geometry or UVs."""
from pathlib import Path
from collections import defaultdict
from itertools import product
import argparse
import hashlib
import json
import math
import struct
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '_work/dorsal-native-model-2.33'
JOINTS = ['def_c_base', 'def_c_plate_04', 'def_c_plate_05', 'def_l_jaw',
          'def_l_teef', 'def_r_jaw', 'def_r_teef', 'def_c_plate_03',
          'def_c_plate_02', 'def_c_plate_01', 'def_c_blade_slide']
PARTS = ['dorsal_blade_core', *[f'dorsal_spine_{i}' for i in range(4)],
         *[f'dorsal_blade_panel_{i}' for i in range(7)]]


def read_cast(path):
    data = path.read_bytes()
    magic, version, roots, flags = struct.unpack_from('<4I', data)
    assert magic == 0x74736163 and version == 1
    types = {'b': ('B', 1), 'h': ('H', 2), 'i': ('I', 4), 'l': ('Q', 8),
             'f': ('f', 4), 'd': ('d', 8), '2v': ('2f', 8), '3v': ('3f', 12), '4v': ('4f', 16)}

    def node(offset):
        start = offset
        tag, size, guid, props, children = struct.unpack_from('<IIQII', data, offset)
        offset += 24
        values = {}
        for _ in range(props):
            kind, name_len, count = struct.unpack_from('<2sHI', data, offset)
            offset += 8
            name = data[offset:offset + name_len].decode('utf-8')
            offset += name_len
            kind = kind.rstrip(b'\0').decode('ascii')
            if kind == 's':
                result = []
                for __ in range(count):
                    end = data.index(0, offset)
                    result.append(data[offset:end].decode('utf-8'))
                    offset = end + 1
            else:
                fmt, width = types[kind]
                result = [r if len(r) > 1 else r[0] for r in struct.iter_unpack('<' + fmt, data[offset:offset + width * count])]
                offset += width * count
                if kind in ('f', 'd', '2v', '3v', '4v'):
                    assert all(math.isfinite(c) for r in result for c in (r if isinstance(r, tuple) else (r,)))
            values[name] = result
        nested = []
        for _ in range(children):
            child, offset = node(offset)
            nested.append(child)
        assert offset == start + size
        return {'tag': struct.pack('<I', tag).decode('ascii'), 'guid': guid, 'p': values, 'children': nested}, offset

    nodes, offset = [], 16
    for _ in range(roots):
        item, offset = node(offset)
        nodes.append(item)
    assert offset == len(data)
    return nodes


def walk(nodes):
    for node in nodes:
        yield node
        yield from walk(node['children'])


def qmul(a, b):
    return np.r_[a[3] * b[:3] + b[3] * a[:3] + np.cross(a[:3], b[:3]), a[3] * b[3] - a[:3] @ b[:3]]


def qrot(q, p):
    return p + 2 * np.cross(q[:3], np.cross(q[:3], p) + q[3] * p)


def utf(value):
    encoded = value.encode('ascii')
    return struct.pack('>H', len(encoded)) + encoded


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('--model', type=Path)
    options = args.parse_args()
    path = options.model
    if path is None:
        candidates = list((WORK / 'export').rglob('heirloom_agnostic_v26_hopscotch_v_LOD0.cast'))
        assert len(candidates) == 1, 'Specify the single original LOD0 CAST with --model'
        path = candidates[0]
    nodes = list(walk(read_cast(path)))
    assert [n['guid'] for n in nodes if n['tag'] == 'modl'] == [0xf43051dd811ef0a3]
    meshes = [n['p'] for n in nodes if n['tag'] == 'mesh']
    assert len(meshes) == 1
    mesh = meshes[0]
    bones = [n['p'] for n in nodes if n['tag'] == 'bone']
    names = {b['n'][0]: i for i, b in enumerate(bones)}
    bind = []
    for b in bones:
        pos, rot = np.array(b['lp'][0]), np.array(b['lr'][0])
        rot /= np.linalg.norm(rot)
        parent = b['p'][0]
        if parent != 0xffffffff:
            pos = bind[parent][0] + qrot(bind[parent][1], pos)
            rot = qmul(bind[parent][1], rot)
        bind.append((pos, rot))
    wp, wq = bind[names['weapon_bone']]
    native = qrot(np.r_[-wq[:3], wq[3]], np.array(mesh['vp']) - wp)
    scale = 4 * .010324662230288365
    positions = np.column_stack((native[:, 1], -native[:, 2], -native[:, 0])) * scale
    positions += np.array([7.5, -2.8, -.001953125]) * .010324662230288365
    assert mesh['mi'] == [4]
    bone_ids = np.array(mesh['wb'], dtype=np.int64).reshape((-1, 4))
    source_weights = np.array(mesh['wv']).reshape((-1, 4))
    assert np.isfinite(source_weights).all() and np.all(source_weights >= 0)
    assert np.max(abs(source_weights.sum(1) - 1)) < .01
    mapped = {names[name]: i for i, name in enumerate(JOINTS)}
    signatures = []
    for ids, weights in zip(bone_ids, source_weights):
        row = sorted((mapped[int(b)], float(w)) for b, w in zip(ids, weights) if w > 0)
        total = sum(w for _, w in row)
        assert 0 < len(row) <= 4
        signatures.append(tuple((b, float(np.float32(w / total))) for b, w in row))
    buckets = defaultdict(list)
    for i, key in enumerate(np.rint(positions * 1e6).astype(np.int64)):
        buckets[tuple(key)].append(i)
    ambiguous = [ids for ids in buckets.values() if len({signatures[i] for i in ids}) > 1]
    assert not ambiguous, 'Coincident source positions have different skin weights; disambiguate UV/triangles first'
    hashes, part_counts, vertex_sets, table, lookup = {}, [], [], [], {}
    max_error = 0.
    geometry = ROOT / 'src/main/resources/assets/apexduet/geometry'
    for name in PARTS:
        filename = geometry / f'{name}.bin'
        raw = filename.read_bytes()
        hashes[name] = hashlib.sha256(raw).hexdigest()
        magic, count = struct.unpack_from('>II', raw)
        assert magic == 0x44554554 and len(raw) == 8 + count * 33 and count % 4 == 0
        vertices = np.frombuffer(raw, offset=8, dtype=np.dtype([('v', '>f4', (8,)), ('glow', 'u1')]))['v'].astype(float)
        assert np.isfinite(vertices).all()
        assert np.array_equal(vertices.reshape(-1, 4, 8)[:, 2], vertices.reshape(-1, 4, 8)[:, 3])
        part_counts.append(count)
        start = len(vertex_sets)
        for pos in vertices[:, :3]:
            key = np.rint(pos * 1e6).astype(np.int64)
            ids = buckets.get(tuple(key), [])
            if not ids:
                ids = [i for d in product((-1, 0, 1), repeat=3) for i in buckets.get(tuple(key + d), [])]
            assert ids, (name, pos.tolist())
            errors = np.linalg.norm(positions[ids] - pos, axis=1)
            chosen = [ids[i] for i in np.flatnonzero(errors < 1e-7)]
            assert chosen and len({signatures[i] for i in chosen}) == 1, (name, pos.tolist(), 'ambiguous weights')
            max_error = max(max_error, float(errors.min()))
            signature = signatures[chosen[0]]
            if signature not in lookup:
                lookup[signature] = len(table)
                table.append(signature)
            vertex_sets.append(lookup[signature])
        rows = np.array(vertex_sets[start:]).reshape(-1, 4)
        assert np.array_equal(rows[:, 2], rows[:, 3])
    assert len(table) < 65536
    payload = bytearray(struct.pack('>6I', 0x4457534b, 1, len(JOINTS), len(PARTS), len(vertex_sets), len(table)))
    for name in JOINTS:
        payload.extend(utf(name))
    for name, count in zip(PARTS, part_counts):
        payload.extend(utf(name) + struct.pack('>I', count))
    for row in table:
        ids = [b for b, _ in row] + [0] * (4 - len(row))
        weights = [w for _, w in row] + [0.] * (4 - len(row))
        payload.extend(struct.pack('>4B4f', *ids, *weights))
    payload.extend(np.array(vertex_sets, dtype='>u2').tobytes())
    target = geometry / 'dorsal_skin_weights.bin'
    target.write_bytes(payload)
    saved = target.read_bytes()
    assert saved == payload
    offset = 24
    for expected in [*JOINTS, *PARTS]:
        size = struct.unpack_from('>H', saved, offset)[0]
        offset += 2
        assert saved[offset:offset + size].decode('ascii') == expected
        offset += size
        if expected in PARTS:
            count = struct.unpack_from('>I', saved, offset)[0]
            offset += 4
            assert count == part_counts[PARTS.index(expected)]
    saved_rows = [struct.unpack_from('>4B4f', saved, offset + i * 20) for i in range(len(table))]
    offset += len(table) * 20
    saved_sets = np.frombuffer(saved, dtype='>u2', offset=offset)
    assert np.array_equal(saved_sets, vertex_sets)
    assert all(abs(sum(r[4:]) - 1) < 1e-6 and all(math.isfinite(v) for v in r[4:]) for r in saved_rows)
    assert all(hashlib.sha256((geometry / f'{name}.bin').read_bytes()).hexdigest() == digest for name, digest in hashes.items())
    report = {'source_cast': str(path), 'source_guid': '0xf43051dd811ef0a3', 'joint_order': JOINTS,
              'parts': dict(zip(PARTS, part_counts)), 'vertex_count': len(vertex_sets), 'weight_sets': len(table),
              'bytes': len(saved), 'maximum_position_match_error': max_error, 'coincident_position_groups': len(buckets),
              'ambiguous_weight_groups': len(ambiguous), 'all_duet_files_unchanged': True,
              'saved_weights_finite_and_normalized': True, 'saved_duplicate_quad_weights_identical': True,
              'source_weight_sum_max_error_before_normalization': float(np.max(abs(source_weights.sum(1) - 1))),
              'maximum_saved_weight_sum_error': max(abs(sum(r[4:]) - 1) for r in saved_rows)}
    (WORK / 'skin-validation.json').write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
