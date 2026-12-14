"""Export Pathfinder's original Apex CAST LOD0 as an editable Blockbench mesh.

The exported free-format project preserves the original source triangle surfaces,
UV0 sampling, and color textures. Blockbench free meshes do not carry Apex's
per-vertex skin weights, so runtime animation remains in APHM/APHA.
"""
from __future__ import annotations

import base64
import hashlib
import json
import sys
import uuid
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
CAST_ROOT = ROOT / "_work" / "dorsal-animation-source-2.33"
SOURCE = ROOT / "models" / "source" / "pathfinder-original" / "mdl" / "humans" / "class" / "heavy" / "pilot_heavy_pathfinder_LOD0.cast"
PROJECT = ROOT / "models" / "blockbench" / "pathfinder_original_lod0.bbmodel"
REPORT = ROOT / "models" / "blockbench" / "pathfinder_original_lod0.report.json"
NAMESPACE = uuid.UUID("8dd73a19-4018-4cdd-83b4-3796414b7874")
PIXELS_PER_SOURCE_UNIT = 16.0

sys.path.insert(0, str(CAST_ROOT))
import cast  # noqa: E402


def uid(name: str) -> str:
    return str(uuid.uuid5(NAMESPACE, name))


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def walk(node):
    yield node
    for child in node.childNodes:
        yield from walk(child)


def texture_path(model_path: Path, material: str) -> Path:
    filename = material + "_col.png"
    candidates = [model_path.with_name(model_path.stem.removesuffix("_LOD0"))]
    candidates.extend(parent / model_path.stem.removesuffix("_LOD0") for parent in model_path.parents[1:4])
    candidates.append(model_path.parent)
    matches = [directory / filename for directory in dict.fromkeys(candidates) if (directory / filename).is_file()]
    if len(matches) != 1:
        raise FileNotFoundError(f"Expected one original color map for {material}, found {matches}")
    return matches[0]


def clip_uv(poly: np.ndarray, axis: int, boundary: float, positive: int) -> np.ndarray:
    """Clip a triangle polygon to one repeated-texture tile boundary."""
    result = []
    for a, b in zip(poly, np.roll(poly, -1, axis=0)):
        da = (a[3 + axis] - boundary) * positive
        db = (b[3 + axis] - boundary) * positive
        inside_a = da >= -1e-10
        inside_b = db >= -1e-10
        if inside_a:
            result.append(a)
        if inside_a != inside_b:
            result.append(a + (b - a) * (da / (da - db)))
    return np.asarray(result, dtype=np.float64)


def split_repeating_triangle(points: np.ndarray, uv: np.ndarray):
    """Return triangles with clamped 0..1 UVs and the same repeated source image."""
    original = np.column_stack((points, uv))
    first = np.floor(uv.min(axis=0) + 1e-7).astype(int)
    last = np.maximum(first, np.floor(uv.max(axis=0) - 1e-7).astype(int))
    for u in range(first[0], last[0] + 1):
        for v in range(first[1], last[1] + 1):
            polygon = original.copy()
            for axis, boundary, positive in ((0, u, 1), (0, u + 1, -1), (1, v, 1), (1, v + 1, -1)):
                polygon = clip_uv(polygon, axis, boundary, positive)
                if len(polygon) < 3:
                    break
            if len(polygon) < 3:
                continue
            for index in range(1, len(polygon) - 1):
                tri = polygon[[0, index, index + 1]].copy()
                if np.linalg.norm(np.cross(tri[1, :3] - tri[0, :3], tri[2, :3] - tri[0, :3])) < 1e-14:
                    continue
                tri[:, 3:5] = np.clip(tri[:, 3:5] - np.array([u, v]), 0.0, 1.0)
                yield tri


def label(mesh_name: str) -> str:
    suffix = mesh_name.rsplit("_pathfinder_base_", 1)[-1]
    labels = {
        "body": "身体主体",
        "gear": "装备",
        "head": "头部",
        "lens": "镜片",
        "emotes": "胸屏表情",
    }
    if suffix.startswith("body") and "left_hand" in mesh_name:
        return "左手"
    if suffix.startswith("gear") and "left_hand" in mesh_name:
        return "左手装备"
    return labels.get(suffix, suffix)


def main() -> None:
    if not SOURCE.is_file():
        raise FileNotFoundError(f"Missing project-local original Apex CAST: {SOURCE}")
    roots = cast.Cast.load(str(SOURCE)).Roots()
    models = [node for root in roots for node in walk(root) if isinstance(node, cast.Model)]
    if len(models) != 1:
        raise ValueError(f"Expected exactly one CAST model in {SOURCE}, found {len(models)}")
    model = models[0]
    bones = model.Skeleton().Bones()
    if len(bones) != 100:
        raise ValueError(f"Unexpected Pathfinder source skeleton size: {len(bones)}")

    texture_rows = []
    texture_indices = {}
    texture_hashes = {}
    for mesh in model.Meshes():
        material = mesh.Material().Name()
        if material in texture_indices:
            continue
        source_texture = texture_path(SOURCE, material)
        with Image.open(source_texture) as image:
            width, height = image.size
        index = len(texture_rows)
        texture_indices[material] = index
        data = source_texture.read_bytes()
        texture_hashes[material] = hashlib.sha256(data).hexdigest()
        relative = Path("..") / "source" / source_texture.relative_to(ROOT / "models" / "source")
        texture_rows.append({
            "id": str(index),
            "uuid": uid("texture:" + material),
            "material": material,
            "name": source_texture.name,
            "width": width,
            "height": height,
            "uv_width": width,
            "uv_height": height,
            "saved": True,
            "mode": "bitmap",
            "source": "data:image/png;base64," + base64.b64encode(data).decode("ascii"),
            "path": relative.as_posix(),
            "relative_path": relative.as_posix(),
        })

    elements = []
    outliner = []
    groups = []
    mesh_report = []
    totals = {"source_vertices": 0, "source_triangles": 0, "blockbench_vertices": 0,
              "blockbench_triangles": 0, "uv_split_source_triangles": 0}
    for mesh_index, mesh in enumerate(model.Meshes()):
        name = mesh.Name()
        material = mesh.Material().Name()
        points = np.asarray(mesh.VertexPositionBuffer(), dtype=np.float64).reshape(-1, 3)
        uvs = np.asarray(mesh.VertexUVLayerBuffer(0), dtype=np.float64).reshape(-1, 2)
        faces = np.asarray(mesh.FaceBuffer(), dtype=np.int64).reshape(-1, 3)
        if not len(points) or len(uvs) != len(points) or not len(faces):
            raise ValueError(f"Invalid original CAST mesh buffers: {name}")
        if faces.min() < 0 or faces.max() >= len(points) or not np.isfinite(points).all() or not np.isfinite(uvs).all():
            raise ValueError(f"Invalid indices or non-finite values in {name}")

        vertex_map = {}
        vertices = {}
        bb_faces = {}
        split_triangles = 0
        maximum_area_error = 0.0
        for face_index, face in enumerate(faces):
            source_points = points[face]
            source_uv = uvs[face]
            expected_area = np.cross(source_points[1] - source_points[0], source_points[2] - source_points[0])
            pieces = list(split_repeating_triangle(source_points, source_uv))
            if not pieces:
                raise ValueError(f"UV repeat conversion removed source face {face_index} in {name}")
            if len(pieces) != 1 or not np.allclose(pieces[0][:, 3:5], source_uv, atol=1e-8):
                split_triangles += 1
            actual_area = sum((np.cross(tri[1, :3] - tri[0, :3], tri[2, :3] - tri[0, :3]) for tri in pieces), np.zeros(3))
            maximum_area_error = max(maximum_area_error, float(np.linalg.norm(expected_area - actual_area)))
            for piece_index, tri in enumerate(pieces):
                face_vertices = []
                face_uv = {}
                for corner in range(3):
                    position = tri[corner, :3] * PIXELS_PER_SOURCE_UNIT
                    uv = tri[corner, 3:5] * np.array([texture_rows[texture_indices[material]]["width"],
                                                       texture_rows[texture_indices[material]]["height"]])
                    key_tuple = tuple(float(np.float32(v)) for v in (*position, *uv))
                    vertex_id = vertex_map.get(key_tuple)
                    if vertex_id is None:
                        vertex_id = f"v{len(vertex_map):x}"
                        vertex_map[key_tuple] = vertex_id
                        vertices[vertex_id] = [float(v) for v in position]
                    face_vertices.append(vertex_id)
                    face_uv[vertex_id] = [float(v) for v in uv]
                face_id = f"f{face_index:x}_{piece_index:x}"
                bb_faces[face_id] = {"vertices": face_vertices, "uv": face_uv,
                                     "texture": texture_indices[material]}
        if maximum_area_error > 1e-8:
            raise ValueError(f"UV wrapping changed the original surface in {name}: {maximum_area_error}")

        element_uuid = uid("element:" + name)
        group_uuid = uid("group:" + name)
        elements.append({"type": "mesh", "name": name, "uuid": element_uuid,
                         "origin": [0, 0, 0], "rotation": [0, 0, 0], "color": 0,
                         "export": True, "vertices": vertices, "faces": bb_faces})
        group = {"name": label(name), "uuid": group_uuid, "origin": [0, 0, 0], "rotation": [0, 0, 0],
                 "children": [element_uuid]}
        outliner.append(group)
        groups.append({key: value for key, value in group.items() if key != "children"})
        raw_uv = uvs
        source_triangles = len(faces)
        totals["source_vertices"] += len(points)
        totals["source_triangles"] += source_triangles
        totals["blockbench_vertices"] += len(vertices)
        totals["blockbench_triangles"] += len(bb_faces)
        totals["uv_split_source_triangles"] += split_triangles
        mesh_report.append({
            "source_mesh": name,
            "source_material": material,
            "source_vertices": len(points),
            "source_triangles": source_triangles,
            "blockbench_vertices": len(vertices),
            "blockbench_triangles": len(bb_faces),
            "uv_split_source_triangles": split_triangles,
            "source_bounds": [points.min(axis=0).tolist(), points.max(axis=0).tolist()],
            "source_uv_bounds": [raw_uv.min(axis=0).tolist(), raw_uv.max(axis=0).tolist()],
            "max_surface_area_vector_error": maximum_area_error,
        })

    project = {
        "meta": {"format_version": "4.10", "model_format": "free", "box_uv": False},
        "name": "探路者原版模型 LOD0 - Apex CAST 原始网格",
        "resolution": {"width": 2048, "height": 2048},
        "elements": elements,
        "outliner": outliner,
        "groups": groups,
        "textures": texture_rows,
    }
    PROJECT.parent.mkdir(parents=True, exist_ok=True)
    encoded = json.dumps(project, ensure_ascii=False, separators=(",", ":")) + "\n"
    PROJECT.write_text(encoded, encoding="utf-8")
    reread = json.loads(PROJECT.read_text(encoding="utf-8"))
    if len(reread["elements"]) != len(model.Meshes()) or sum(len(e["faces"]) for e in reread["elements"]) != totals["blockbench_triangles"]:
        raise ValueError("Saved Blockbench structure failed round-trip validation")
    for texture in reread["textures"]:
        raw = base64.b64decode(texture["source"].split(",", 1)[1], validate=True)
        if hashlib.sha256(raw).hexdigest() != texture_hashes[texture["material"]]:
            raise ValueError(f"Embedded texture changed: {texture['name']}")

    report = {
        "status": "PASS",
        "source_cast": SOURCE.relative_to(ROOT).as_posix(),
        "source_cast_sha256": sha256(SOURCE),
        "source_skeleton_bones": len(bones),
        "project": PROJECT.relative_to(ROOT).as_posix(),
        "project_sha256": hashlib.sha256(PROJECT.read_bytes()).hexdigest(),
        "project_format": "Blockbench free mesh, static bind geometry",
        "source_color_texture_sha256": texture_hashes,
        "textures_byte_identical": True,
        "surface_preservation": "Original triangles are split only where required to reproduce repeating UVs with clamped texture sampling; interpolated pieces preserve the original surface area vectors.",
        "runtime_skinning": "Per-vertex Apex skin weights and native animation remain in the separate APHM/APHA runtime assets; Blockbench free mesh does not store these weights.",
        "meshes": mesh_report,
        "totals": totals,
    }
    REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"project": str(PROJECT.relative_to(ROOT)), "report": str(REPORT.relative_to(ROOT)),
                      "sha256": report["project_sha256"], "bones": len(bones), "textures": len(texture_rows),
                      **totals}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
