"""Validate APHA headers, source provenance, root axes, and CPU skinned pose bounds."""
from __future__ import annotations

import hashlib
import json
import math
import struct
import sys
from pathlib import Path

import bake_hero_animations as bake


MOVING_ACTIONS = ("walk", "walk_left", "walk_right", "run", "run_left", "run_right",
                  "sprint", "sprint_left", "sprint_right", "jump", "land", "slide", "melee")
# A 75-unit model is drawn at 1.8 blocks tall. A normal player's horizontal
# half-width of 0.3 blocks leaves room for animated hip sway and lunges.
PLAYER_RADIUS = 0.3 * 75.0 / 1.8


def matmul(a, b):
    return [sum(a[r * 4 + k] * b[k * 4 + c] for k in range(4))
            for r in range(4) for c in range(4)]


def trs_matrix(position, rotation, scale):
    x, y, z, w = bake.qnorm(rotation)
    sx, sy, sz = scale
    return [
        (1 - 2 * (y*y + z*z))*sx, (2 * (x*y - z*w))*sy, (2 * (x*z + y*w))*sz, position[0],
        (2 * (x*y + z*w))*sx, (1 - 2 * (x*x + z*z))*sy, (2 * (y*z - x*w))*sz, position[1],
        (2 * (x*z - y*w))*sx, (2 * (y*z + x*w))*sy, (1 - 2 * (x*x + y*y))*sz, position[2],
        0.0, 0.0, 0.0, 1.0,
    ]


def invert4(m):
    a = [[float(m[r*4+c]) for c in range(4)] + [float(r == c) for c in range(4)]
         for r in range(4)]
    for col in range(4):
        pivot = max(range(col, 4), key=lambda r: abs(a[r][col]))
        if abs(a[pivot][col]) < 1e-12:
            raise ValueError("Singular bind transform")
        a[col], a[pivot] = a[pivot], a[col]
        divisor = a[col][col]
        a[col] = [x / divisor for x in a[col]]
        for row in range(4):
            if row == col:
                continue
            factor = a[row][col]
            a[row] = [a[row][i] - factor * a[col][i] for i in range(8)]
    return [a[r][c+4] for r in range(4) for c in range(4)]


def transform(m, point):
    x, y, z = point
    return (m[0]*x + m[1]*y + m[2]*z + m[3],
            m[4]*x + m[5]*y + m[6]*z + m[7],
            m[8]*x + m[9]*y + m[10]*z + m[11])


def parse_clip(path):
    data = path.read_bytes()
    if data[:4] != b"APHA" or struct.unpack_from(">I", data, 4)[0] != 1:
        raise ValueError(f"Invalid APHA v1 header: {path}")
    offset = 8

    def read_text():
        nonlocal offset
        n = struct.unpack_from(">H", data, offset)[0]
        offset += 2
        value = data[offset:offset+n].decode("utf-8")
        offset += n
        return value

    hero, action, sequence = read_text(), read_text(), read_text()
    fps, last, loop, mode, interpolation, bone_count, track_count = struct.unpack_from(">fIBBBxHH", data, offset)
    offset += struct.calcsize(">fIBBBxHH")
    tracks = {}
    for _ in range(track_count):
        bone, mask = struct.unpack_from(">HB", data, offset)
        offset += 3
        track = {}
        for bit, name, width in ((1, "position", 3), (2, "rotation", 4), (4, "scale", 3)):
            if not mask & bit:
                continue
            count = struct.unpack_from(">I", data, offset)[0]
            offset += 4
            values = []
            for _ in range(count):
                item = struct.unpack_from(">I" + "f"*width, data, offset)
                offset += 4 * (width + 1)
                values.append((item[0], tuple(item[1:])))
            track[name] = values
        tracks[bone] = track
    if offset != len(data):
        raise ValueError(f"Trailing APHA data: {path}")
    return {"hero": hero, "action": action, "sequence": sequence, "fps": fps, "last": last,
            "loop": bool(loop), "mode": mode, "bone_count": bone_count, "tracks": tracks,
            "sha256": hashlib.sha256(data).hexdigest()}


def sample(keys, frame, default):
    if not keys:
        return default
    if frame <= keys[0][0]:
        return keys[0][1]
    if frame >= keys[-1][0]:
        return keys[-1][1]
    for (fa, a), (fb, b) in zip(keys, keys[1:]):
        if frame <= fb:
            t = (frame - fa) / (fb - fa)
            if len(a) == 4:
                dot = sum(a[i]*b[i] for i in range(4))
                if dot < 0:
                    b, dot = tuple(-x for x in b), -dot
                if dot > 0.9995:
                    return bake.qnorm(tuple(a[i] + (b[i]-a[i])*t for i in range(4)))
                theta = math.acos(max(-1.0, min(1.0, dot)))
                sine = math.sin(theta)
                return bake.qnorm(tuple((a[i]*math.sin((1-t)*theta) + b[i]*math.sin(t*theta))/sine
                                        for i in range(4)))
            return tuple(a[i] + (b[i]-a[i])*t for i in range(len(a)))
    return keys[-1][1]


def rotate_vector(rotation, vector):
    value = (*vector, 0.0)
    rotated = bake.qmul(bake.qmul(rotation, value), bake.qinv(rotation))
    return rotated[:3]


def source_lateral_displacement(hero, action, bind_by_name):
    source_root, sequence = bake.HERO_ACTIONS[hero][action]
    source_path = bake.find_animation(source_root, sequence, bake.DIRECTIONAL_BLEND[action])
    animation = bake.read_animation(source_path)
    root_name, idle_axis = bake.idle_root_rotation(
        hero, bind_by_name, bake.read_animation(bake.find_animation(*bake.HERO_ACTIONS[hero]["idle"])))
    source_bones = {bone.Name(): bone for bone in animation.Skeleton().Bones()}
    root = source_bones[root_name]
    default = tuple(root.LocalPosition() or (0, 0, 0))
    curves, _ignored, _modes = bake.curve_rows(animation)
    end_frame = max(frame for frames, _ in curves.values() for frame in frames)
    track = bake.component_track(curves, root_name, ("tx", "ty", "tz"), default, end_frame)
    if not track:
        raise ValueError(f"No root displacement in {hero}/{action}: {source_path}")
    displacement = tuple(track[-1][1][i] - track[0][1][i] for i in range(3))
    return rotate_vector(bake.qinv(idle_axis), displacement), source_path.name


def pose_matrices(model, baked, frame):
    skeleton = model.Skeleton().Bones()
    bind_world, pose_world = [], []
    for i, bone in enumerate(skeleton):
        bind_p = tuple(bone.LocalPosition() or (0, 0, 0))
        bind_q = bake.qnorm(bone.LocalRotation() or (0, 0, 0, 1))
        bind_s = tuple(bone.Scale() or (1, 1, 1))
        track = baked["tracks"].get(i, {})
        delta_p = sample(track.get("position", ()), frame, (0, 0, 0))
        delta_q = sample(track.get("rotation", ()), frame, (0, 0, 0, 1))
        delta_s = sample(track.get("scale", ()), frame, (1, 1, 1))
        pose_p = tuple(bind_p[k] + delta_p[k] for k in range(3))
        pose_q = bake.qnorm(bake.qmul(bind_q, delta_q))
        pose_s = tuple(bind_s[k] * delta_s[k] for k in range(3))
        bind_local, pose_local = trs_matrix(bind_p, bind_q, bind_s), trs_matrix(pose_p, pose_q, pose_s)
        parent = int(bone.ParentIndex())
        bind_world.append(matmul(bind_world[parent], bind_local) if parent >= 0 else bind_local)
        pose_world.append(matmul(pose_world[parent], pose_local) if parent >= 0 else pose_local)
    return bind_world, pose_world


def pose_bounds(model, baked, frame):
    bind_world, pose_world = pose_matrices(model, baked, frame)
    skin_mats = [matmul(posed, invert4(bind)) for posed, bind in zip(pose_world, bind_world)]
    mins, maxs, vertex_count = [math.inf]*3, [-math.inf]*3, 0
    for mesh in model.Meshes():
        positions, bones, weights = mesh.VertexPositionBuffer(), mesh.VertexWeightBoneBuffer(), mesh.VertexWeightValueBuffer()
        influences = mesh.MaximumWeightInfluence()
        for vertex in range(mesh.VertexCount()):
            p = positions[vertex*3:vertex*3+3]
            out = [0.0, 0.0, 0.0]
            weight_sum = 0.0
            for j in range(influences):
                slot = vertex*influences+j
                weight = float(weights[slot])
                if weight <= 0:
                    continue
                idx = int(bones[slot])
                moved = transform(skin_mats[idx], p)
                for k in range(3):
                    out[k] += moved[k]*weight
                weight_sum += weight
            if weight_sum <= 0:
                out = list(p)
            elif abs(weight_sum - 1.0) > 1e-5:
                out = [v/weight_sum for v in out]
            for k in range(3):
                mins[k] = min(mins[k], out[k])
                maxs[k] = max(maxs[k], out[k])
            vertex_count += 1
    return {"vertices": vertex_count, "min": mins, "max": maxs,
            "span": [maxs[i]-mins[i] for i in range(3)]}


def measure_ability(model, clip, idle):
    indices = {bone.Name(): i for i, bone in enumerate(model.Skeleton().Bones())}
    wrists = ["def_l_wrist", "def_r_wrist"]
    feet = ["def_l_ankle", "def_r_ankle"]

    def point(world, name):
        return transform(world[indices[name]], (0, 0, 0))

    def height(world):
        return point(world, "def_c_head")[1] - min(point(world, foot)[1] for foot in feet)

    minimum_height_ratio, max_hand_displacement = math.inf, 0.0
    for frame in range(clip["last"] + 1):
        _, world = pose_matrices(model, clip, frame)
        _, base = pose_matrices(model, idle, frame * idle["fps"] / clip["fps"])
        minimum_height_ratio = min(minimum_height_ratio, height(world) / height(base))
        for name in ["def_c_hip", *feet]:
            assert math.dist(point(world, name), point(base, name)) < 0.05, (clip["hero"], clip["action"], frame, name)
        max_hand_displacement = max(max_hand_displacement, *(math.dist(point(world, wrist), point(base, wrist))
                                                           for wrist in wrists))
    assert minimum_height_ratio > 0.75, (clip["hero"], clip["action"], minimum_height_ratio)
    assert max_hand_displacement > 3.0, (clip["hero"], clip["action"], max_hand_displacement)
    return {"minimum_head_to_foot_height_fraction": minimum_height_ratio,
            "maximum_wrist_distance_from_idle": max_hand_displacement}


def main():
    manifest_path = bake.ANIMATION_ASSETS / "hero_animation_manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    assert len(manifest["heroes"]) == len(bake.HERO_ACTIONS)
    assert {report["hero"] for report in manifest["heroes"]} == set(bake.HERO_ACTIONS)
    summaries = []
    for report in manifest["heroes"]:
        hero = report["hero"]
        expected = bake.HERO_ACTIONS[hero]
        carry_actions = {f"carry_{kind}_{action}" for kind in ("dual", "bat", "knife")
                         for action in ("idle", "walk", "run", "sprint", "crouch")}
        assert len(report["clips"]) == len(expected) + len(carry_actions)
        assert {c["action"] for c in report["clips"]} == set(expected) | carry_actions
        assert not report.get("pending_native_actions")
        model_path, _bones, _bind = bake.read_model_bind(hero)
        model_nodes = [n for r in bake.cast.Cast.load(str(model_path)).Roots() for n in bake.walk(r)]
        model = next(n for n in model_nodes if isinstance(n, bake.cast.Model))
        bones = model.Skeleton().Bones()
        assert len(bones) == report["model_bones"]
        root_index, = [i for i, bone in enumerate(bones) if bone.ParentIndex() < 0]
        assert bones[root_index].Name() == report["root_bone"]
        hip_index, = [i for i, bone in enumerate(bones) if bone.Name() == "def_c_hip"]
        assert hashlib.sha256(model_path.read_bytes()).hexdigest() == report["model_sha256"]
        hero_results = []
        for clip_meta in report["clips"]:
            clip_path = bake.ASSETS / clip_meta["asset"]
            clip = parse_clip(clip_path)
            if clip["action"] in carry_actions:
                source_path = (bake.ROOT / clip_meta["source_path"]).resolve()
                assert source_path.is_relative_to(bake.ROOT.resolve())
                assert source_path.is_relative_to((bake.ROOT / "models/source/heirloom-carry-original").resolve()) or source_path.is_relative_to(bake.MEDIUM_ANIMS.resolve())
                source_sequence = clip_meta["source_sequence"]
                assert source_path.name.startswith(source_sequence + "_")
            else:
                source_root, source_sequence = expected[clip["action"]]
                source_path = bake.find_animation(source_root, source_sequence,
                                                  bake.DIRECTIONAL_BLEND.get(clip["action"]))
                if clip["action"] == "jump" or clip["action"] == "land" and source_sequence.endswith("_F"):
                    assert source_path.name == source_sequence + "_1.cast", (hero, clip["action"], "forward clip was replaced by a side jump")
            assert clip["hero"] == hero and clip["action"] == clip_meta["action"]
            assert clip["sequence"] == source_sequence == clip_meta["source_sequence"]
            assert hashlib.sha256(source_path.read_bytes()).hexdigest() == clip_meta["source_sha256"]
            assert clip["sha256"] == clip_meta["sha256"]
            assert clip["bone_count"] == report["model_bones"]
            assert clip["last"] == clip_meta["last_frame"]
            assert clip_meta["root_bone"] == report["root_bone"]
            root_track = clip["tracks"].get(root_index, {})
            assert "position" not in root_track, (hero, clip["action"], "root contains world displacement")
            if clip["action"] == "idle":
                for frame in (0, clip["last"] // 2, clip["last"]):
                    qdelta = sample(root_track.get("rotation", ()), frame, (0, 0, 0, 1))
                    assert abs(abs(qdelta[3]) - 1.0) < 0.015, (hero, clip["action"], frame, qdelta)
            hero_results.append({"action": clip["action"], "sequence": clip["sequence"],
                                 "frames": clip["last"]+1, "sha256": clip["sha256"]})
        bounds, abilities, hip_offsets = [], {}, {}
        lateral_displacements = {}
        for action, expected_sign in (("walk_left", 1), ("walk_right", -1),
                                      ("run_left", 1), ("run_right", -1)):
            displacement, source_file = source_lateral_displacement(hero, action, _bind)
            lateral_displacements[action] = {"source_file": source_file,
                                             "runtime_axes": [round(value, 4) for value in displacement]}
            assert displacement[0] * expected_sign > 1.0, (hero, action, source_file, displacement)
            assert abs(displacement[0]) > 4 * max(abs(displacement[1]), abs(displacement[2])), (
                hero, action, source_file, displacement)
        idle = parse_clip(bake.ANIMATION_ASSETS / f"hero_{hero}_idle.bin")
        for action in ("idle", *MOVING_ACTIONS, "ability", "ultimate"):
            clip = parse_clip(bake.ANIMATION_ASSETS / f"hero_{hero}_{action}.bin")
            frames = [clip["last"] // 2]
            if action in MOVING_ACTIONS:
                hip_offsets[action] = []
                for frame in (0, clip["last"] // 2, clip["last"]):
                    _, world = pose_matrices(model, clip, frame)
                    x, _, z = transform(world[hip_index], (0, 0, 0))
                    offset = math.hypot(x, z)
                    assert offset < PLAYER_RADIUS, (hero, action, frame, "hip offset", offset)
                    hip_offsets[action].append(offset)
            if action in {"ability", "ultimate"}:
                abilities[action] = measure_ability(model, clip, idle)
                frames = [0, clip["last"] // 2, clip["last"]]
            for frame in frames:
                bound = pose_bounds(model, clip, frame)
                if action in MOVING_ACTIONS:
                    center = [(bound["min"][i] + bound["max"][i]) / 2 for i in (0, 2)]
                    assert math.hypot(*center) < PLAYER_RADIUS, (hero, action, frame, "mesh center", center)
                if action in {"idle", "walk", "ability", "ultimate"}:
                    idle_height = bounds[0]["span"][1] if bounds else bound["span"][1]
                    assert bound["span"][1] > idle_height * 0.75, (hero, action, frame, bound)
                    assert bound["span"][1] > bound["span"][2], (hero, action, frame, bound)
                bounds.append({"action": action, "frame": frame, **bound})
        summaries.append({"hero": hero, "bone_count": report["model_bones"], "clip_count": len(hero_results),
                          "bounds_samples": bounds, "hip_horizontal_offsets": hip_offsets,
                          "lateral_source_displacements": lateral_displacements,
                          "abilities": abilities, "clips": hero_results})
    print(json.dumps({"status": "PASS", "manifest": str(manifest_path.relative_to(bake.ROOT)),
                      "hero_count": len(summaries), "clip_count": sum(x["clip_count"] for x in summaries),
                      "heroes": summaries}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
