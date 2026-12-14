"""Bake selected native Apex full-body CAST animations into APHA v1 assets.

The source CASTs must be exported from the local Apex asset containers first.
Tracks retain every source key and frame index. Absolute curves are encoded as
local TRS deltas from the target APHM model bind pose; no frame decimation or
retiming is performed.
"""
from __future__ import annotations

import hashlib
import json
import math
import re
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APEX_WORK = ROOT / "_work" / "apex-model-source-2026-12-10"
CAST_ROOT = ROOT / "_work" / "dorsal-animation-source-2.33"
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "apexduet"
ANIMATION_ASSETS = ASSETS / "animations"
sys.path.insert(0, str(CAST_ROOT))
import cast  # noqa: E402


HERO_MODELS = {
    "pathfinder": ("pathfinder-original", "pilot_heavy_pathfinder_LOD0.cast"),
    "mad_maggie": ("madmaggie-original", "madmaggie_base_w_LOD0.cast"),
    "vantage": ("vantage-original", "vantage_base_w_LOD0.cast"),
    "octane": ("octane-original", "pilot_medium_stim_LOD0.cast"),
}

PATHFINDER_ANIMS = (
    APEX_WORK / "pathfinder-animations" / "animseq" / "humans" / "class" / "heavy" / "pilot_heavy_pathfinder"
)
MEDIUM_ANIMS = (
    APEX_WORK / "heroes-cast-2026-12-10" / "animseq" / "humans" / "class" / "medium" / "pilot_medium_stim"
)
MAGGIE_ANIMS = APEX_WORK / "hero-animation-cast" / "animseq" / "humans" / "class" / "medium" / "pilot_medium_madmaggie"
VANTAGE_ANIMS = APEX_WORK / "hero-animation-cast" / "animseq" / "humans" / "class" / "medium" / "pilot_medium_vantage"
MEDIUM_CORE_ANIMS = APEX_WORK / "hero-animation-cast" / "animseq" / "humans" / "class" / "medium" / "mp_pilot_medium_core"

# Use the hero's own rig and its unarmed clips where available. The common
# medium rig supplies the shared unarmed clips not present on the hero's rig.
HERO_ACTIONS = {
    "pathfinder": {
        "idle": (PATHFINDER_ANIMS, "pathfinder_idle_UA"),
        "walk": (PATHFINDER_ANIMS, "pathfinder_walk_UA_F"),
        "walk_left": (PATHFINDER_ANIMS, "pathfinder_walk_UA_F"),
        "walk_right": (PATHFINDER_ANIMS, "pathfinder_walk_UA_F"),
        "run": (PATHFINDER_ANIMS, "pathfinder_run_UA_F"),
        "run_left": (PATHFINDER_ANIMS, "pathfinder_run_UA_F"),
        "run_right": (PATHFINDER_ANIMS, "pathfinder_run_UA_F"),
        "sprint": (PATHFINDER_ANIMS, "pathfinder_sprint_UA"),
        "sprint_left": (PATHFINDER_ANIMS, "pathfinder_sprint_UA"),
        "sprint_right": (PATHFINDER_ANIMS, "pathfinder_sprint_UA"),
        "jump": (PATHFINDER_ANIMS, "pathfinder_jump_gloves_F"),
        "land": (PATHFINDER_ANIMS, "pathfinder_land_gloves_F"),
        "crouch": (PATHFINDER_ANIMS, "pathfinder_crouch_UA"),
        "slide": (PATHFINDER_ANIMS, "pathfinder_slide_gloves_F"),
        "melee": (PATHFINDER_ANIMS, "pathfinder_meleeStand_gloves_01"),
        "ability": (PATHFINDER_ANIMS, "pathfinder_fire_grappleTAC"),
        "grapple_idle": (PATHFINDER_ANIMS, "pathfinder_animated_pose_grapple_idle"),
        "ultimate": (PATHFINDER_ANIMS, "pathfinder_fire_ziplineULT"),
        # Native rider pose clips.  The vertical variants are selected at runtime
        # when the cable's current velocity is mostly vertical.
        "zipline_mount": (PATHFINDER_ANIMS, "pathfinder_ziplineMount_gloves"),
        "zipline_idle": (PATHFINDER_ANIMS, "pathfinder_ziplineIdle_gloves"),
        "zipline_mount_vertical": (PATHFINDER_ANIMS, "pathfinder_ziplineMount_gloves_vertical"),
        "zipline_idle_vertical": (PATHFINDER_ANIMS, "pathfinder_ziplineIdle_gloves_vertical"),
    },
    "mad_maggie": {
        "idle": (MAGGIE_ANIMS, "madmaggie_idle_UA"),
        "walk": (MAGGIE_ANIMS, "madmaggie_walk_UA_F"),
        "walk_left": (MAGGIE_ANIMS, "madmaggie_walk_UA_F"),
        "walk_right": (MAGGIE_ANIMS, "madmaggie_walk_UA_F"),
        "run": (MAGGIE_ANIMS, "madmaggie_run_UA_F"),
        "run_left": (MAGGIE_ANIMS, "madmaggie_run_UA_F"),
        "run_right": (MAGGIE_ANIMS, "madmaggie_run_UA_F"),
        "sprint": (MAGGIE_ANIMS, "madmaggie_sprint_UA"),
        "sprint_left": (MAGGIE_ANIMS, "madmaggie_sprint_UA"),
        "sprint_right": (MAGGIE_ANIMS, "madmaggie_sprint_UA"),
        "jump": (MEDIUM_CORE_ANIMS, "medium_jump_UA_F"),
        "land": (MEDIUM_CORE_ANIMS, "medium_land_UA_F"),
        "crouch": (MAGGIE_ANIMS, "bangalore_crouch_UA"),
        "slide": (MEDIUM_CORE_ANIMS, "medium_slide_UA"),
        "melee": (MEDIUM_CORE_ANIMS, "medium_meleeStand_UA"),
        "ability": (MAGGIE_ANIMS, "madmaggie_tactical_toss"),
        "ultimate": (MAGGIE_ANIMS, "madmaggie_ultimate_toss"),
    },
    "vantage": {
        "idle": (VANTAGE_ANIMS, "vantage_idle_UA"),
        "walk": (VANTAGE_ANIMS, "vantage_walk_UA_F"),
        "walk_left": (VANTAGE_ANIMS, "vantage_walk_UA_F"),
        "walk_right": (VANTAGE_ANIMS, "vantage_walk_UA_F"),
        "run": (VANTAGE_ANIMS, "vantage_run_UA_F"),
        "run_left": (VANTAGE_ANIMS, "vantage_run_UA_F"),
        "run_right": (VANTAGE_ANIMS, "vantage_run_UA_F"),
        "sprint": (VANTAGE_ANIMS, "vantage_sprint_UA"),
        "sprint_left": (VANTAGE_ANIMS, "vantage_sprint_UA"),
        "sprint_right": (VANTAGE_ANIMS, "vantage_sprint_UA"),
        "jump": (VANTAGE_ANIMS, "vantage_jump_UA_F"),
        "land": (VANTAGE_ANIMS, "vantage_land_UA_F"),
        "crouch": (VANTAGE_ANIMS, "vantage_crouch_UA"),
        "slide": (VANTAGE_ANIMS, "vantage_slide_UA"),
        "melee": (MEDIUM_CORE_ANIMS, "medium_meleeStand_UA"),
        "ability": (VANTAGE_ANIMS, "vantage_tactical_launch"),
        "ultimate": (VANTAGE_ANIMS, "vantage_ultimate_draw"),
    },
    "octane": {
        "idle": (MEDIUM_ANIMS, "octane_idle_UA"),
        "walk": (MEDIUM_ANIMS, "octane_walk_UA_F"),
        "walk_left": (MEDIUM_ANIMS, "octane_walk_UA_F"),
        "walk_right": (MEDIUM_ANIMS, "octane_walk_UA_F"),
        "run": (MEDIUM_ANIMS, "octane_run_UA_F"),
        "run_left": (MEDIUM_ANIMS, "octane_run_UA_F"),
        "run_right": (MEDIUM_ANIMS, "octane_run_UA_F"),
        "sprint": (MEDIUM_ANIMS, "octane_sprint_UA"),
        "sprint_left": (MEDIUM_ANIMS, "octane_sprint_UA"),
        "sprint_right": (MEDIUM_ANIMS, "octane_sprint_UA"),
        "jump": (MEDIUM_ANIMS, "octane_jump_knife_F"),
        "land": (MEDIUM_ANIMS, "octane_land_knife"),
        "crouch": (MEDIUM_ANIMS, "octane_crouch_UA"),
        "slide": (MEDIUM_ANIMS, "octane_slide_knife"),
        "melee": (MEDIUM_ANIMS, "octane_meleeStand_knife_01"),
        "ability": (MEDIUM_ANIMS, "octane_stim_surge_activate"),
        "ultimate": (MEDIUM_ANIMS, "octane_fire_padULT"),
    },
}

# In the source rig, 0 moves along local -X (right), 1 is forward, and 2 is
# local +X (left). Map those source clips to the player's anatomical sides.
DIRECTIONAL_BLEND = {"walk_left": 2, "walk_right": 0, "run_left": 2, "run_right": 0,
                     "sprint_left": 2, "sprint_right": 0}

TRAVERSAL_ANIMS = ROOT / "models/source/pathfinder-traversal/animseq/humans/class/medium/mp_pilot_medium_core"
for _hero in ("mad_maggie", "vantage", "octane"):
    for _action, _sequence in {
        "zipline_mount": "medium_ziplineMount_UA",
        "zipline_idle": "medium_ziplineIdle_UA",
        "zipline_mount_vertical": "medium_ziplineMount_UA_vertical",
        "zipline_idle_vertical": "medium_ziplineIdle_UA_vertical",
    }.items():
        HERO_ACTIONS[_hero][_action] = (TRAVERSAL_ANIMS, _sequence)
HERO_ACTIONS["octane"]["zipline_mount"] = (MEDIUM_ANIMS, "octane_ziplineMount_knife")
HERO_ACTIONS["octane"]["zipline_idle"] = (MEDIUM_ANIMS, "octane_ziplineIdle_knife")

SOURCE_MODE = {"absolute": 0, "additive": 1}
INTERPOLATION = 1  # linear position/scale and shortest-path quaternion slerp


def walk(node):
    yield node
    for child in getattr(node, "childNodes", ()):
        yield from walk(child)


def finite_float(value: float, where: str) -> float:
    value = float(value)
    if not math.isfinite(value):
        raise ValueError(f"Nonfinite float in {where}")
    return value


def text(value: str) -> bytes:
    encoded = value.encode("utf-8")
    if len(encoded) > 65535:
        raise ValueError(f"String too long for APHA: {value!r}")
    return struct.pack(">H", len(encoded)) + encoded


def qnorm(q):
    size = math.sqrt(sum(float(x) * float(x) for x in q))
    if size < 1e-10:
        raise ValueError("Zero-length quaternion")
    return tuple(float(x) / size for x in q)


def qinv(q):
    x, y, z, w = q
    den = x * x + y * y + z * z + w * w
    if den < 1e-20:
        raise ValueError("Cannot invert zero-length quaternion")
    return (-x / den, -y / den, -z / den, w / den)


def qmul(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (
        aw * bx + bw * ax + ay * bz - az * by,
        aw * by + bw * ay + az * bx - ax * bz,
        aw * bz + bw * az + ax * by - ay * bx,
        aw * bw - ax * bx - ay * by - az * bz,
    )


def read_animation(source_path):
    nodes = [n for root in cast.Cast.load(str(source_path)).Roots() for n in walk(root)]
    animations = [n for n in nodes if isinstance(n, cast.Animation)]
    if len(animations) != 1:
        raise ValueError(f"Expected one animation in {source_path}, found {len(animations)}")
    return animations[0]


def idle_root_rotation(hero_id: str, bind_by_name: dict, idle):
    roots = {bone.Name() for bone in idle.Skeleton().Bones() if bone.ParentIndex() < 0}
    model_roots = {name for name, bone in bind_by_name.items() if bone["parent"] < 0}
    shared_roots = roots & model_roots
    if len(shared_roots) != 1:
        raise ValueError(f"Expected one matching idle root for {hero_id}, got {sorted(shared_roots)}")
    root_name = next(iter(shared_roots))
    root_curve = next((curve for curve in idle.Curves()
                       if curve.NodeName() == root_name and curve.KeyPropertyName() == "rq"), None)
    if root_curve is None:
        raise ValueError(f"Idle animation has no root rotation for {hero_id}/{root_name}")
    raw = root_curve.KeyValueBuffer()
    q = qnorm(raw[:4])
    for offset in range(4, len(raw), 4):
        current = qnorm(raw[offset:offset + 4])
        if abs(abs(sum(q[i] * current[i] for i in range(4))) - 1.0) > 1e-4:
            raise ValueError(f"Idle root contains changing orientation; cannot infer fixed axis conversion for {hero_id}")
    return root_name, q


def find_model(hero_id: str) -> Path:
    folder, filename = HERO_MODELS[hero_id]
    matches = sorted((ROOT / "models" / "source" / folder).rglob(filename))
    if len(matches) != 1:
        raise FileNotFoundError(f"Expected one source model {filename} for {hero_id}, found {matches}")
    return matches[0]


def find_animation(source_root: Path, sequence: str, blend: int | None = None) -> Path:
    # Apex move_yaw clips are right, forward, left in source index order 0, 1, 2.
    if blend is None:
        blend = 1 if sequence.endswith(("_walk_UA_F", "_run_UA_F", "_sprint_UA")) or re.search(r"_(jump|land)_.+_F$", sequence) else 0
    matches = sorted(source_root.rglob(f"{sequence}_{blend}.cast"))
    # A rig export and an animseq export may both contain the same clip. Prefer
    # the animseq tree because that is the runtime sequence source.
    matches = [p for p in matches if "animseq" in p.parts]
    if len(matches) != 1:
        raise FileNotFoundError(f"Expected one animseq CAST for {sequence}, found {matches}")
    return matches[0]


def read_model_bind(hero_id: str):
    path = find_model(hero_id)
    nodes = [n for root in cast.Cast.load(str(path)).Roots() for n in walk(root)]
    models = [n for n in nodes if isinstance(n, cast.Model)]
    if len(models) != 1:
        raise ValueError(f"Expected one model in {path}, found {len(models)}")
    bones = models[0].Skeleton().Bones()
    by_name = {}
    for index, bone in enumerate(bones):
        name = bone.Name()
        if not name or name in by_name:
            raise ValueError(f"Missing or duplicate model bone name {name!r} at index {index} in {path}")
        position = tuple(finite_float(v, f"{hero_id}.{name}.bind-position") for v in (bone.LocalPosition() or (0, 0, 0)))
        rotation = qnorm(bone.LocalRotation() or (0, 0, 0, 1))
        scale = tuple(finite_float(v, f"{hero_id}.{name}.bind-scale") for v in (bone.Scale() or (1, 1, 1)))
        by_name[name] = {"index": index, "parent": int(bone.ParentIndex()), "position": position,
                         "rotation": rotation, "scale": scale}
    return path, bones, by_name


def curve_rows(animation):
    rows = {}
    ignored = []
    modes = set()
    for curve in animation.Curves():
        bone_name = curve.NodeName()
        prop = curve.KeyPropertyName()
        if prop not in {"tx", "ty", "tz", "rq", "sx", "sy", "sz"}:
            ignored.append({"bone": bone_name, "property": prop, "reason": "unsupported_property"})
            continue
        frames = tuple(int(v) for v in (curve.KeyFrameBuffer() or ()))
        raw = tuple(curve.KeyValueBuffer() or ())
        width = 4 if prop == "rq" else 1
        if not frames or len(raw) != len(frames) * width:
            raise ValueError(f"Bad CAST curve buffers: {bone_name}.{prop}")
        if any(frame < 0 for frame in frames) or any(a >= b for a, b in zip(frames, frames[1:])):
            raise ValueError(f"Unordered or negative CAST keyframes: {bone_name}.{prop}")
        values = []
        if width == 4:
            values = [qnorm(tuple(finite_float(x, f"{bone_name}.{prop}") for x in raw[i:i + 4]))
                      for i in range(0, len(raw), 4)]
        else:
            values = [finite_float(x, f"{bone_name}.{prop}") for x in raw]
        key = (bone_name, prop)
        if key in rows:
            raise ValueError(f"Duplicate CAST curve {bone_name}.{prop}")
        rows[key] = (frames, values)
        modes.add(curve.Mode() or "absolute")
    if not rows:
        raise ValueError("Animation contains no supported transform curves")
    return rows, ignored, modes


def sample_curve(track, frame: int, quaternion=False):
    frames, values = track
    if frame <= frames[0]:
        return values[0]
    if frame >= frames[-1]:
        return values[-1]
    hi = 1
    while frames[hi] < frame:
        hi += 1
    if frames[hi] == frame:
        return values[hi]
    lo = hi - 1
    t = (frame - frames[lo]) / (frames[hi] - frames[lo])
    a, b = values[lo], values[hi]
    if quaternion:
        a, b = qnorm(a), qnorm(b)
        dot = sum(a[i] * b[i] for i in range(4))
        if dot < 0:
            b = tuple(-x for x in b)
            dot = -dot
        dot = max(-1.0, min(1.0, dot))
        if dot > 0.9995:
            return qnorm(tuple(a[i] + (b[i] - a[i]) * t for i in range(4)))
        theta = math.acos(dot)
        sin_theta = math.sin(theta)
        return qnorm(tuple((a[i] * math.sin((1 - t) * theta) + b[i] * math.sin(t * theta)) / sin_theta
                           for i in range(4)))
    return a + (b - a) * t


def component_track(curves, bone_name: str, axes, default, end_frame: int):
    axis_tracks = [curves.get((bone_name, axis)) for axis in axes]
    if not any(axis_tracks):
        return None
    frames = sorted({frame for track in axis_tracks if track for frame in track[0]})
    if not frames:
        return None
    out = []
    for frame in frames:
        values = [sample_curve(track, frame) if track else default[i] for i, track in enumerate(axis_tracks)]
        out.append((frame, tuple(values)))
    return out


def close_rotation(a, b, epsilon=1e-5):
    return 1.0 - abs(sum(x * y for x, y in zip(qnorm(a), qnorm(b)))) <= epsilon


def layer_ability(hero_id, sequence, animation, curves, idle, idle_curves, root_name, fps, end_frame):
    """Fill channels RSX exported from the action bind with the hero's own idle.

    RSX's absolute CAST exporter writes bind transforms for every channel absent
    from the compressed source animation. Those aren't meaningful action keys:
    layering them on a player makes the unused half of the rig snap to bind pose.
    """
    source_bones = {bone.Name(): bone for bone in animation.Skeleton().Bones()}
    idle_fps = finite_float(idle.Framerate() or 0.0, f"{hero_id}.idle.fps")
    if idle_fps <= 0:
        raise ValueError(f"Invalid idle FPS for {hero_id}")
    overlay = {}
    for key, track in list(curves.items()):
        bone_name, prop = key
        bone = source_bones.get(bone_name)
        if bone is None:
            continue
        bind = {
            "tx": (bone.LocalPosition() or (0, 0, 0))[0],
            "ty": (bone.LocalPosition() or (0, 0, 0))[1],
            "tz": (bone.LocalPosition() or (0, 0, 0))[2],
            "rq": qnorm(bone.LocalRotation() or (0, 0, 0, 1)),
            "sx": (bone.Scale() or (1, 1, 1))[0],
            "sy": (bone.Scale() or (1, 1, 1))[1],
            "sz": (bone.Scale() or (1, 1, 1))[2],
        }[prop]
        _frames, values = track
        is_bind = (all(close_rotation(value, bind) for value in values) if prop == "rq"
                   else all(abs(value - bind) <= 1e-5 for value in values))
        # Skill casts use a different constant orientation on the root, caused
        # by the game exporter coordinate conversion. Always use the hero idle root.
        if bone_name == root_name or is_bind:
            idle_track = idle_curves.get(key)
            if idle_track is None:
                if bone_name == root_name:
                    raise ValueError(f"Idle root is missing {prop} for {hero_id}")
                continue
            frames = list(range(end_frame + 1))
            values = [sample_curve(idle_track, frame * idle_fps / fps, prop == "rq")
                      for frame in frames]
            curves[key] = (tuple(frames), values)
            overlay.setdefault(bone_name, []).append(prop)
    return curves, {
        "method": "source_bind_channels_replaced_with_same_hero_idle",
        "idle_sequence": HERO_ACTIONS[hero_id]["idle"][1],
        "replaced_channels": {name: sorted(props) for name, props in sorted(overlay.items())},
        "replaced_channel_count": sum(len(props) for props in overlay.values()),
    }


def encode_clip(hero_id: str, action_id: str, source_root: Path, sequence: str, bind_by_name: dict,
                model_bone_count: int, root_name: str, idle_root_axis, idle, idle_curves,
                blend: int | None = None):
    source_path = find_animation(source_root, sequence, blend)
    animation = read_animation(source_path)
    fps = finite_float(animation.Framerate() or 0.0, f"{sequence}.fps")
    if fps <= 0:
        raise ValueError(f"Invalid source FPS for {sequence}: {fps}")
    source_bones = animation.Skeleton().Bones()
    source_names = {bone.Name() for bone in source_bones}
    curves, ignored, modes = curve_rows(animation)
    if len(modes) != 1:
        raise ValueError(f"Mixed CAST curve modes are not supported in {sequence}: {sorted(modes)}")
    mode = next(iter(modes))
    if mode not in SOURCE_MODE:
        raise ValueError(f"Unknown CAST curve mode in {sequence}: {mode}")
    end_frame = max(frame for frames, _ in curves.values() for frame in frames)
    overlay = None
    if action_id in {"ability", "ultimate"}:
        if mode != "absolute":
            raise ValueError(f"Expected an absolute ability layer for {sequence}")
        curves, overlay = layer_ability(hero_id, sequence, animation, curves, idle, idle_curves,
                                        root_name, fps, end_frame)
    tracks = []
    source_root_displacement = 0.0
    unmapped_curve_bones = sorted({bone for (bone, _), _track in curves.items() if bone not in bind_by_name})
    for bone_name, model_bone in bind_by_name.items():
        pos_default = model_bone["position"] if mode == "absolute" else (0.0, 0.0, 0.0)
        scale_default = model_bone["scale"] if mode == "absolute" else (1.0, 1.0, 1.0)
        pos_tracks = component_track(curves, bone_name, ("tx", "ty", "tz"), pos_default, end_frame)
        if bone_name == root_name and pos_tracks:
            # jx_c_delta moves the entity in Apex. Minecraft already applies the player's world movement.
            source_root_displacement = max(math.dist(value, pos_default) for _, value in pos_tracks)
            pos_tracks = []
        rot = curves.get((bone_name, "rq"))
        scale_tracks = component_track(curves, bone_name, ("sx", "sy", "sz"), scale_default, end_frame)
        mask = (1 if pos_tracks else 0) | (2 if rot else 0) | (4 if scale_tracks else 0)
        if not mask:
            continue
        track = {"index": model_bone["index"], "name": bone_name, "mask": mask}
        if pos_tracks:
            if mode == "absolute":
                bind_position = model_bone["position"]
                pos_tracks = [(f, tuple(v[i] - bind_position[i] for i in range(3))) for f, v in pos_tracks]
            track["position"] = pos_tracks
        if rot:
            frames, values = rot
            bind_inverse = qinv(model_bone["rotation"])
            if mode == "absolute":
                if bone_name == root_name:
                    axis_inverse = qinv(idle_root_axis)
                    values = [qnorm(qmul(bind_inverse, qmul(q, axis_inverse))) for q in values]
                else:
                    values = [qnorm(qmul(bind_inverse, q)) for q in values]
            track["rotation"] = list(zip(frames, values))
        if scale_tracks:
            if mode == "absolute":
                bind_scale = model_bone["scale"]
                for i, component in enumerate(bind_scale):
                    if abs(component) < 1e-8:
                        raise ValueError(f"Zero bind scale for {hero_id}.{bone_name}")
                scale_tracks = [(f, tuple(v[i] / bind_scale[i] for i in range(3))) for f, v in scale_tracks]
            track["scale"] = scale_tracks
        tracks.append(track)
    tracks.sort(key=lambda t: t["index"])
    if not tracks:
        raise ValueError(f"No source curves map to model skeleton for {hero_id}/{action_id} ({sequence})")

    source_mode = SOURCE_MODE[mode]
    loop = bool(animation.Looping())
    out = bytearray(b"APHA")
    out.extend(struct.pack(">I", 1))
    out.extend(text(hero_id))
    out.extend(text(action_id))
    out.extend(text(sequence))
    out.extend(struct.pack(">fIBBBxHH", fps, end_frame, int(loop), source_mode, INTERPOLATION,
                           model_bone_count, len(tracks)))
    for track in tracks:
        out.extend(struct.pack(">HB", track["index"], track["mask"]))
        for bit, key in ((1, "position"), (2, "rotation"), (4, "scale")):
            if not track["mask"] & bit:
                continue
            keys = track[key]
            out.extend(struct.pack(">I", len(keys)))
            for frame, values in keys:
                expected = 4 if key == "rotation" else 3
                if len(values) != expected:
                    raise ValueError(f"Bad {key} value width for {hero_id}.{track['name']}")
                values = tuple(finite_float(v, f"{hero_id}.{action_id}.{track['name']}.{key}") for v in values)
                if key == "rotation":
                    values = qnorm(values)
                out.extend(struct.pack(">I" + "f" * expected, int(frame), *values))

    destination = ANIMATION_ASSETS / f"hero_{hero_id}_{action_id}.bin"
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(out)
    validate_clip(destination, hero_id, action_id, sequence, model_bone_count, end_frame)
    return {
        "hero": hero_id,
        "action": action_id,
        "source_sequence": sequence,
        "source_path": source_path.relative_to(ROOT).as_posix(),
        "source_sha256": hashlib.sha256(source_path.read_bytes()).hexdigest(),
        "source_fps": fps,
        "last_frame": end_frame,
        "loop": loop,
        "source_mode": mode,
        **({"overlay": overlay} if overlay else {}),
        "root_axis_correction": "idle_root_inverse_once" if root_name in {track["name"] for track in tracks} else "none",
        "root_bone": root_name,
        "source_root_displacement_removed": source_root_displacement,
        "interpolation": "linear_position_scale_slerp_rotation",
        "source_skeleton_bones": len(source_bones),
        "model_skeleton_bones": model_bone_count,
        "mapped_bones": len(tracks),
        "mapped_keys": sum(len(t.get("position", ())) + len(t.get("rotation", ())) + len(t.get("scale", ())) for t in tracks),
        "source_unmapped_curve_bones": unmapped_curve_bones,
        "source_bones_without_target_model": sorted(source_names - set(bind_by_name)),
        "ignored_curves": ignored,
        "asset": destination.relative_to(ASSETS).as_posix(),
        "bytes": len(out),
        "sha256": hashlib.sha256(out).hexdigest(),
    }


def validate_clip(path: Path, hero_id: str, action_id: str, sequence: str,
                  expected_bones: int, expected_end: int) -> None:
    data = path.read_bytes()
    view = memoryview(data)
    if len(view) < 8 or bytes(view[:4]) != b"APHA" or struct.unpack_from(">I", view, 4)[0] != 1:
        raise ValueError(f"Invalid APHA header: {path}")
    offset = 8

    def read_text():
        nonlocal offset
        if offset + 2 > len(view):
            raise ValueError(f"Truncated APHA string length: {path}")
        size = struct.unpack_from(">H", view, offset)[0]
        offset += 2
        if offset + size > len(view):
            raise ValueError(f"Truncated APHA string: {path}")
        value = bytes(view[offset:offset + size]).decode("utf-8")
        offset += size
        return value

    if (read_text(), read_text(), read_text()) != (hero_id, action_id, sequence):
        raise ValueError(f"APHA identity mismatch: {path}")
    fps, end_frame, loop, source_mode, interpolation, bone_count, track_count = struct.unpack_from(">fIBBBxHH", view, offset)
    offset += struct.calcsize(">fIBBBxHH")
    if not math.isfinite(fps) or fps <= 0 or end_frame != expected_end or bone_count != expected_bones:
        raise ValueError(f"Invalid APHA clip metadata: {path}")
    if loop not in (0, 1) or source_mode not in SOURCE_MODE.values() or interpolation != INTERPOLATION:
        raise ValueError(f"Invalid APHA playback metadata: {path}")
    previous_bone = -1
    for _ in range(track_count):
        if offset + 3 > len(view):
            raise ValueError(f"Truncated APHA bone track: {path}")
        bone_index, mask = struct.unpack_from(">HB", view, offset)
        offset += 3
        if bone_index <= previous_bone or bone_index >= bone_count or not mask or mask & ~7:
            raise ValueError(f"Invalid APHA bone index or channel mask: {path}")
        previous_bone = bone_index
        for bit, width in ((1, 3), (2, 4), (4, 3)):
            if not mask & bit:
                continue
            if offset + 4 > len(view):
                raise ValueError(f"Truncated APHA key count: {path}")
            count = struct.unpack_from(">I", view, offset)[0]
            offset += 4
            if count < 1 or count > 1_000_000:
                raise ValueError(f"Invalid APHA key count: {path}")
            last_frame = -1
            stride = 4 * (width + 1)
            for _ in range(count):
                if offset + stride > len(view):
                    raise ValueError(f"Truncated APHA key data: {path}")
                values = struct.unpack_from(">I" + "f" * width, view, offset)
                offset += stride
                frame = values[0]
                if frame <= last_frame or frame > end_frame or not all(math.isfinite(x) for x in values[1:]):
                    raise ValueError(f"Invalid APHA key: {path}")
                last_frame = frame
    if offset != len(view):
        raise ValueError(f"Trailing APHA bytes ({len(view) - offset}): {path}")


def bake_hero(hero_id: str):
    model_path, model_bones, bind_by_name = read_model_bind(hero_id)
    idle = read_animation(find_animation(*HERO_ACTIONS[hero_id]["idle"]))
    idle_curves, _, _ = curve_rows(idle)
    root_name, idle_root_axis = idle_root_rotation(hero_id, bind_by_name, idle)
    report = {"hero": hero_id, "model_source": model_path.relative_to(ROOT).as_posix(),
              "model_bones": len(model_bones), "model_sha256": hashlib.sha256(model_path.read_bytes()).hexdigest(),
              "root_bone": root_name, "idle_root_axis_reference_xyzw": idle_root_axis, "clips": []}
    for action_id, (source_root, sequence) in HERO_ACTIONS[hero_id].items():
        report["clips"].append(encode_clip(hero_id, action_id, source_root, sequence,
                                           bind_by_name, len(model_bones), root_name, idle_root_axis,
                                           idle, idle_curves, DIRECTIONAL_BLEND.get(action_id)))
    carry_root = ROOT / 'models/source/heirloom-carry-original'
    size = 'heavy' if hero_id == 'pathfinder' else 'medium'
    core = carry_root / f'animseq/humans/class/{size}/mp_pilot_{size}_core'
    for kind in ('dual', 'bat', 'knife'):
        if kind == 'knife':
            directory = MEDIUM_ANIMS
            sequences = {action: f'octane_{action}_knife' + ('_F' if action in {'walk', 'run'} else '')
                         for action in ('idle', 'walk', 'run', 'sprint', 'crouch')}
        else:
            directory = core
            if kind == 'dual':
                sequences = {action: f'{size}_dualkatana_{suffix}' for action, suffix in
                             [('idle', 'idle_stand'), ('walk', 'walk_forward'), ('run', 'run_forward'),
                              ('sprint', 'sprint'), ('crouch', 'idle_crouch')]}
            else:
                direction = 'F' if size == 'heavy' else 'forward'
                sequences = {action: f'{size}_rivnationbat_{action}' if action in {'idle', 'crouch', 'sprint'}
                             else f'{size}_{action}_rivnationbat_{direction}'
                             for action in ('idle', 'walk', 'run', 'sprint', 'crouch')}
        for action, sequence in sequences.items():
            report['clips'].append(encode_clip(hero_id, f'carry_{kind}_{action}', directory, sequence,
                                               bind_by_name, len(model_bones), root_name, idle_root_axis, idle, idle_curves,
                                               1 if action in {'walk', 'run'} and kind == 'knife' else None))
    report["pending_native_actions"] = {}
    return report


def main() -> None:
    reports = [bake_hero(hero_id) for hero_id in HERO_ACTIONS]
    catalog = {
        "format": {
            "name": "APHA",
            "version": 1,
            "endianness": "big",
            "header": "magic[4], version[u32], hero_id[text], action_id[text], source_sequence[text], fps[f32], last_frame[u32], loop[u8], source_mode[u8], interpolation[u8], reserved[u8], target_model_bone_count[u16], track_count[u16]",
            "text": "u16 UTF-8 byte length followed by exact bytes",
            "track": "bone_index[u16], channel_mask[u8]; channels in translation, rotation, scale bit order 1,2,4; each channel has key_count[u32] then repeated frame[u32] and vector3[f32] or quaternion_xyzw[f32 x4]",
            "absolute_curve_encoding": "position = source_local - APHM target bind local; rotation = inverse(target_bind_xyzw) * source_local_xyzw; scale = source_local / target_bind_local",
            "additive_curve_encoding": "CAST additive values are copied as deltas and source_mode marks them additive",
            "root_axis_conversion": "Root orientation is relative to the native idle root. Entity displacement on the root translation channel is removed for in-place playback; Minecraft supplies world movement.",
            "interpolation": {"value": INTERPOLATION, "meaning": "linear position and scale; shortest-path quaternion slerp; source key frame indices retained"},
            "time": "source_time_seconds = frame / fps; loop period = (last_frame + 1) / fps",
            "missing_channels": "No track means retain target model bind channel",
        },
        "runtime_action_map": {
            "idle": "待机",
            "walk": "行走",
            "walk_left": "向左行走",
            "walk_right": "向右行走",
            "run": "跑步",
            "run_left": "向左跑步",
            "run_right": "向右跑步",
            "sprint": "冲刺",
            "sprint_left": "向左冲刺",
            "sprint_right": "向右冲刺",
            "jump": "跳跃",
            "land": "落地",
            "crouch": "蹲伏",
            "slide": "滑铲",
            "melee": "近战",
            "ability": "英雄技能动作",
            "ultimate": "终极技能动作",
            "zipline_mount": "滑索挂载",
            "zipline_idle": "滑索水平骑乘",
            "zipline_mount_vertical": "滑索垂直挂载",
            "zipline_idle_vertical": "滑索垂直骑乘",
        },
        "heroes": reports,
    }
    manifest = ANIMATION_ASSETS / "hero_animation_manifest.json"
    manifest.parent.mkdir(parents=True, exist_ok=True)
    manifest.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for report in reports:
        total = sum(clip["bytes"] for clip in report["clips"])
        print(f"{report['hero']}: {len(report['clips'])} clips, {report['model_bones']} model bones, {total} bytes")
        for clip in report["clips"]:
            print(f"  {clip['action']}: {clip['source_sequence']} @ {clip['source_fps']:g} fps, "
                  f"{clip['last_frame'] + 1} frames, {clip['mapped_bones']} bones, {clip['bytes']} bytes")
        carry_actions = {f'carry_{kind}_{action}' for kind in ('dual', 'bat', 'knife')
                         for action in ('idle', 'walk', 'run', 'sprint', 'crouch')}
        if set(clip["action"] for clip in report["clips"]) != set(HERO_ACTIONS[report["hero"]]) | carry_actions:
            raise ValueError(f"Incomplete action set for {report['hero']}")
    print(f"manifest: {manifest.relative_to(ROOT).as_posix()}")


if __name__ == "__main__":
    main()
