"""Bake native Apex CAST hero models into APHM v1 skinned meshes.

The CAST files and matching *_col.png files must be exported from the installed
Apex packages first. The converter keeps native source coordinates and all
positive vertex weights (up to eight), so the runtime applies only its outer
Minecraft scale/orientation transform.
"""
from __future__ import annotations

import argparse
import hashlib
import math
import shutil
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SOURCE_ROOT = ROOT / "models" / "source"
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "apexduet"
CAST_ROOT = ROOT / "_work" / "dorsal-animation-source-2.33"
sys.path.insert(0, str(CAST_ROOT))
import cast  # noqa: E402


SOURCES = {
    "pathfinder": "pilot_heavy_pathfinder",
    "mad_maggie": "madmaggie_base_w",
    "vantage": "vantage_base_w",
    "octane": "pilot_medium_stim",
}


def walk(node):
    yield node
    for child in getattr(node, "childNodes", ()):
        yield from walk(child)


def find_model(source_name: str) -> Path:
    matches = sorted(SOURCE_ROOT.rglob(source_name + "_LOD0.cast"))
    if len(matches) != 1:
        expected = SOURCE_ROOT / source_name / (source_name + "_LOD0.cast")
        if not matches:
            raise FileNotFoundError(
                f"Missing exported LOD0 CAST: {expected}; export the original model and textures from Apex first"
            )
        raise RuntimeError(f"Expected exactly one {source_name}_LOD0.cast, found: {matches}")
    return matches[0]


def text(value: str) -> bytes:
    data = value.encode("utf-8")
    if len(data) > 65535:
        raise ValueError(f"String is too long: {value!r}")
    return struct.pack(">H", len(data)) + data


def float32(values, label: str) -> tuple[float, ...]:
    result = tuple(float(np.float32(v)) for v in values)
    if not all(math.isfinite(v) for v in result):
        raise ValueError(f"Nonfinite {label}")
    return result


def clip_uv(poly: np.ndarray, axis: int, boundary: float, positive: int) -> np.ndarray:
    result = []
    uv_axis = 3 + axis
    for a, b in zip(poly, np.roll(poly, -1, axis=0)):
        da = (a[uv_axis] - boundary) * positive
        db = (b[uv_axis] - boundary) * positive
        inside_a = da >= -1e-10
        inside_b = db >= -1e-10
        if inside_a:
            result.append(a)
        if inside_a != inside_b:
            result.append(a + (b - a) * (da / (da - db)))
    return np.asarray(result, dtype=np.float64)


def repeated_uv_triangles(positions, normals, uvs, faces, raw_bones, raw_weights):
    """Split native triangles at repeat seams for Minecraft's clamped entity sampler."""
    vertices = []
    indices = []
    vertex_cache = {}
    split_triangles = 0
    degenerate_triangles = 0
    max_area_error = 0.0
    for face in faces.reshape(-1, 3):
        source_positions = positions[face]
        source_uvs = uvs[face]
        source_normals = normals[face]
        source_area = np.cross(source_positions[1] - source_positions[0],
                               source_positions[2] - source_positions[0])
        if np.linalg.norm(source_area) < 1e-14:
            # Native LOD0 exports include coincident/collinear faces. They have
            # no rasterizable surface and can be dropped without changing shape.
            degenerate_triangles += 1
            continue
        original = np.column_stack((np.eye(3, dtype=np.float64), source_uvs))
        first = np.floor(source_uvs.min(axis=0) + 1e-7).astype(int)
        last = np.maximum(first, np.floor(source_uvs.max(axis=0) - 1e-7).astype(int))
        pieces = []
        for u in range(first[0], last[0] + 1):
            for v in range(first[1], last[1] + 1):
                polygon = original.copy()
                for axis, boundary, positive in ((0, u, 1), (0, u + 1, -1),
                                                 (1, v, 1), (1, v + 1, -1)):
                    polygon = clip_uv(polygon, axis, boundary, positive)
                    if len(polygon) < 3:
                        break
                if len(polygon) < 3:
                    continue
                for corner in range(1, len(polygon) - 1):
                    tri = polygon[[0, corner, corner + 1]].copy()
                    bary = tri[:, :3]
                    points = bary @ source_positions
                    if np.linalg.norm(np.cross(points[1] - points[0], points[2] - points[0])) < 1e-14:
                        continue
                    tri[:, 3:5] = np.clip(tri[:, 3:5] - np.array([u, v]), 0.0, 1.0)
                    pieces.append((bary, tri[:, 3:5], points))

        if not pieces:
            raise ValueError("Repeat UV conversion removed a source triangle")
        if len(pieces) != 1 or not np.allclose(pieces[0][1], source_uvs - first, atol=1e-7):
            split_triangles += 1
        actual_area = np.zeros(3, dtype=np.float64)
        for bary, tile_uv, points in pieces:
            actual_area += np.cross(points[1] - points[0], points[2] - points[0])
            for corner in range(3):
                merged = {}
                for source_corner in range(3):
                    for influence, bone in enumerate(raw_bones[face[source_corner]]):
                        bone = int(bone)
                        merged[bone] = merged.get(bone, 0.0) + (
                            bary[corner, source_corner] * raw_weights[face[source_corner], influence])
                selected = sorted(merged.items(), key=lambda row: (-row[1], row[0]))[:8]
                total = sum(value for _, value in selected)
                if total <= 1e-8:
                    raise ValueError("Repeat UV conversion produced empty vertex weights")
                bone_ids = [bone for bone, _ in selected] + [0] * (8 - len(selected))
                bone_values = [value / total for _, value in selected] + [0.0] * (8 - len(selected))
                normal = bary[corner] @ source_normals
                length = np.linalg.norm(normal)
                if length < 1e-8:
                    raise ValueError("Repeat UV conversion produced a zero normal")
                normal /= length
                vertex = (*points[corner], *tile_uv[corner], *normal, *bone_ids, *bone_values)
                index = vertex_cache.get(vertex)
                if index is None:
                    index = len(vertices)
                    vertex_cache[vertex] = index
                    vertices.append(vertex)
                indices.append(index)
        max_area_error = max(max_area_error, float(np.linalg.norm(source_area - actual_area)))
    if max_area_error > 1e-9:
        raise ValueError(f"Repeat UV conversion changed source surfaces: {max_area_error}")
    return np.asarray(vertices, dtype=np.float64), np.asarray(indices, dtype=np.int64), {
        "source_triangles": len(faces) // 3, "runtime_triangles": len(indices) // 3,
        "uv_split_source_triangles": split_triangles, "degenerate_source_triangles": degenerate_triangles,
        "maximum_area_vector_error": max_area_error,
    }


def texture_path(model_path: Path, material_name: str) -> Path:
    basename = model_path.stem.removesuffix("_LOD0")
    filename = f"{material_name}_col.png"
    # Some legend models place the export folder beside the character folder
    # (for example legends/madmaggie and legends/madmaggie_base_w).
    candidates = [model_path.with_name(basename)]
    candidates.extend(parent / basename for parent in model_path.parents[1:4])
    for directory in dict.fromkeys(candidates):
        expected = directory / filename
        if expected.is_file():
            return expected
    # RSX versions may place material outputs next to the CAST instead.
    sibling = model_path.with_name(filename)
    if sibling.is_file():
        return sibling
    nearby = sorted(model_path.parent.rglob(filename))
    if len(nearby) == 1:
        return nearby[0]
    raise FileNotFoundError(f"Missing or ambiguous native color map for material {material_name}: {nearby}")


def bake_emission(color_source: Path, color_target: Path) -> None:
    # RSX's semantic _ilm export is RGB emission. Its black background is usually
    # opaque, so exclude zero-radiance pixels from Minecraft's depth-writing pass.
    name = color_source.name.removesuffix("_col.png") + "_ilm.png"
    source = color_source.with_name(name)
    target = color_target.with_name(name)
    if source.is_file():
        with Image.open(source) as image:
            pixels = np.array(image.convert("RGBA"))
        emits = np.any(pixels[:, :, :3] > 0, axis=2) & (pixels[:, :, 3] > 0)
        if np.any(emits):
            pixels[~emits, 3] = 0
            Image.fromarray(pixels).save(target)
            return
    # This file is generated exclusively by this step. Do not leave a stale glow
    # when a newer source material removes its emissive texture.
    target.unlink(missing_ok=True)


def pack_hero(hero_id: str, source_name: str, source_path: Path | None = None,
              include_bones: set[str] | None = None) -> dict:
    source = source_path if source_path is not None else find_model(source_name)
    roots = cast.Cast.load(str(source)).Roots()
    models = [n for root in roots for n in walk(root) if isinstance(n, cast.Model)]
    if len(models) != 1:
        raise ValueError(f"Expected one CAST model in {source}, found {len(models)}")
    model = models[0]
    bones = model.Skeleton().Bones()
    meshes = model.Meshes()
    selected_faces = {}
    if include_bones:
        selected = [i for i, bone in enumerate(bones) if bone.Name() in include_bones]
        if len(selected) != len(include_bones):
            raise ValueError(f"Missing source part bones: {include_bones}")
        for mesh in meshes:
            ids = np.asarray(mesh.VertexWeightBoneBuffer()).reshape(-1, mesh.MaximumWeightInfluence())
            weights = np.asarray(mesh.VertexWeightValueBuffer()).reshape(ids.shape)
            attached = (np.isin(ids, selected) * weights).sum(axis=1) > .5
            faces = np.asarray(mesh.FaceBuffer()).reshape(-1, 3)
            selected_faces[mesh.Name()] = faces[attached[faces].all(axis=1)].reshape(-1)
        meshes = [mesh for mesh in meshes if len(selected_faces[mesh.Name()])]
    if not bones or not meshes:
        raise ValueError(f"Model has no skeleton or meshes: {source}")
    if len(bones) > 65535 or len(meshes) > 65535:
        raise ValueError(f"Model exceeds APHM limits: {len(bones)} bones, {len(meshes)} meshes")

    out = bytearray(b"APHM")
    out.extend(struct.pack(">I", 1))
    out.extend(text(hero_id))
    out.extend(struct.pack(">HH", len(bones), len(meshes)))
    bone_names = set()
    for index, bone in enumerate(bones):
        name = bone.Name()
        if name in bone_names:
            raise ValueError(f"Duplicate bone name at index {index}: {name}")
        bone_names.add(name)
        parent = int(bone.ParentIndex())
        if parent < -1 or parent >= len(bones) or parent == index:
            raise ValueError(f"Invalid parent for {name}: {parent}")
        pos = float32(bone.LocalPosition(), f"{hero_id}.{name}.position")
        rot = float32(bone.LocalRotation(), f"{hero_id}.{name}.rotation")
        qlen = math.sqrt(sum(v * v for v in rot))
        if qlen < 1e-8:
            raise ValueError(f"Zero bind quaternion for {name}")
        rot = tuple(v / qlen for v in rot)
        out.extend(text(name))
        out.extend(struct.pack(">i3f4f", parent, *pos, *rot))

    copied_textures: dict[str, dict] = {}
    vertex_total = triangle_total = 0
    mesh_rows = []
    for mesh in meshes:
        name = mesh.Name()
        material = mesh.Material().Name()
        positions = np.asarray(mesh.VertexPositionBuffer(), dtype=np.float64).reshape(-1, 3)
        normals = np.asarray(mesh.VertexNormalBuffer(), dtype=np.float64).reshape(-1, 3)
        uvs = np.asarray(mesh.VertexUVLayerBuffer(0), dtype=np.float64).reshape(-1, 2)
        faces = np.asarray(mesh.FaceBuffer(), dtype=np.int64).reshape(-1)
        if include_bones:
            faces = selected_faces[name]
        if not len(positions) or len(normals) != len(positions) or len(uvs) != len(positions):
            raise ValueError(f"Invalid mesh buffers: {name}")
        if len(faces) == 0 or len(faces) % 3:
            raise ValueError(f"Invalid triangle list: {name}")
        if faces.min() < 0 or faces.max() >= len(positions):
            raise ValueError(f"Out-of-range triangle index: {name}")
        if not all(np.isfinite(a).all() for a in (positions, normals, uvs)):
            raise ValueError(f"Nonfinite mesh data: {name}")

        influence_count = len(mesh.VertexWeightValueBuffer()) // len(positions)
        if influence_count < 1 or influence_count > 8:
            raise ValueError(f"Unsupported source influence count {influence_count} in {name}; APHM stores up to 8")
        raw_bones = np.asarray(mesh.VertexWeightBoneBuffer(), dtype=np.int64).reshape(-1, influence_count)
        raw_weights = np.asarray(mesh.VertexWeightValueBuffer(), dtype=np.float64).reshape(-1, influence_count)
        if raw_bones.shape != raw_weights.shape or raw_bones.shape[0] != len(positions):
            raise ValueError(f"Weight buffer size mismatch: {name}")
        if raw_bones.min() < 0 or raw_bones.max() >= len(bones):
            raise ValueError(f"Out-of-range bone index: {name}")
        if not np.isfinite(raw_weights).all() or np.any(raw_weights < 0):
            raise ValueError(f"Invalid skin weights: {name}")
        sums = raw_weights.sum(axis=1)
        if np.any(sums <= 1e-8) or np.max(np.abs(sums - 1.0)) > 0.025:
            raise ValueError(f"Source weights are not normalized: {name}; max sum error={np.max(np.abs(sums - 1.0))}")
        weights = raw_weights / sums[:, None]
        texture_src = texture_path(source, material)
        texture_rel = Path("textures") / "hero" / hero_id / texture_src.name
        texture_dst = ASSETS / texture_rel
        texture_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(texture_src, texture_dst)
        source_sha = hashlib.sha256(texture_src.read_bytes()).hexdigest()
        output_sha = hashlib.sha256(texture_dst.read_bytes()).hexdigest()
        if source_sha != output_sha:
            raise ValueError(f"Color map changed while copying: {texture_src}")
        if material not in copied_textures:
            bake_emission(texture_src, texture_dst)
        copied_textures[material] = {"path": texture_rel.as_posix(), "sha256": source_sha, "bytes": texture_dst.stat().st_size}

        split_vertices, split_faces, repeat_report = repeated_uv_triangles(
            positions, normals, uvs, faces, raw_bones, weights)
        out.extend(text(name))
        out.extend(text(material))
        out.extend(text(texture_rel.as_posix()))
        out.extend(struct.pack(">II", len(split_vertices), len(split_faces)))
        for vi, vertex in enumerate(split_vertices):
            p = float32(vertex[:3], f"{name}.position")
            uv = float32(vertex[3:5], f"{name}.uv")
            normal = float32(vertex[5:8], f"{name}.normal")
            row_bones = [int(i) for i in vertex[8:16]]
            row_weights = [float(np.float32(w)) for w in vertex[16:24]]
            out.extend(struct.pack(">8f8H8f", *p, *uv, *normal, *row_bones, *row_weights))
        out.extend(np.asarray(split_faces, dtype=">u4").tobytes())
        vertex_total += len(split_vertices)
        triangle_total += len(split_faces) // 3
        mesh_rows.append({"name": name, "material": material, "vertices": len(split_vertices),
                          "triangles": len(split_faces) // 3, "source_influences": influence_count,
                          "max_weight_sum_error": float(np.max(np.abs(sums - 1.0))), **repeat_report})

    geometry_rel = Path("geometry") / f"hero_{hero_id}.bin"
    geometry_path = ASSETS / geometry_rel
    geometry_path.parent.mkdir(parents=True, exist_ok=True)
    geometry_path.write_bytes(out)
    validate_saved(geometry_path, hero_id, len(bones), len(meshes))
    return {"hero": hero_id, "source": source.relative_to(ROOT).as_posix(), "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest(),
            "geometry": geometry_rel.as_posix(), "geometry_sha256": hashlib.sha256(out).hexdigest(), "geometry_bytes": len(out),
            "bones": len(bones), "vertices": vertex_total, "triangles": triangle_total, "meshes": mesh_rows,
            "textures": copied_textures,
            **({"source_part_bones": sorted(include_bones), "source_face_selection": "all triangle vertices have more than 50 percent weight on the named original hardware bones"} if include_bones else {})}


def validate_saved(path: Path, hero_id: str, expected_bones: int, expected_meshes: int) -> None:
    data = path.read_bytes()
    view = memoryview(data)
    if len(data) < 12 or data[:4] != b"APHM" or struct.unpack_from(">I", view, 4)[0] != 1:
        raise ValueError(f"Bad APHM header: {path}")
    offset = 8

    def read_text():
        nonlocal offset
        length = struct.unpack_from(">H", view, offset)[0]
        offset += 2
        value = bytes(view[offset:offset + length]).decode("utf-8")
        offset += length
        return value

    if read_text() != hero_id:
        raise ValueError("Hero ID mismatch after write")
    bone_count, mesh_count = struct.unpack_from(">HH", view, offset)
    offset += 4
    if (bone_count, mesh_count) != (expected_bones, expected_meshes):
        raise ValueError("APHM count mismatch after write")
    for _ in range(bone_count):
        read_text()
        parent = struct.unpack_from(">i", view, offset)[0]
        values = struct.unpack_from(">7f", view, offset + 4)
        offset += 32
        if parent < -1 or parent >= bone_count or not all(math.isfinite(v) for v in values):
            raise ValueError("Invalid saved bone record")
    for _ in range(mesh_count):
        read_text()
        read_text()
        texture = read_text()
        vertices, indices = struct.unpack_from(">II", view, offset)
        offset += 8
        if not vertices or not indices or indices % 3:
            raise ValueError("Invalid saved mesh counts")
        vertex_size = struct.calcsize(">8f8H8f")
        for _ in range(vertices):
            row = struct.unpack_from(">8f8H8f", view, offset)
            offset += vertex_size
            values = row[:8] + row[16:]
            weight_sum = sum(row[16:24])
            if not all(math.isfinite(v) for v in values) or abs(weight_sum - 1.0) > 1e-5:
                raise ValueError("Invalid saved vertex or unnormalized weights")
            if any(uv < -1e-6 or uv > 1.0 + 1e-6 for uv in row[3:5]):
                raise ValueError("Repeated UV remains outside the clamped texture tile")
            if any(bone >= bone_count for bone in row[8:16]):
                raise ValueError("Invalid saved vertex bone index")
        face_bytes = indices * 4
        if offset + face_bytes > len(view):
            raise ValueError("Truncated saved face buffer")
        face_data = np.frombuffer(view[offset:offset + face_bytes], dtype=">u4")
        if face_data.max(initial=0) >= vertices:
            raise ValueError("Saved triangle index outside mesh")
        offset += face_bytes
        texture_path_value = ROOT / "src" / "main" / "resources" / "assets" / "apexduet" / texture
        if not texture_path_value.is_file():
            raise ValueError(f"Saved texture does not exist: {texture_path_value}")
    if offset != len(view):
        raise ValueError(f"Trailing bytes in APHM asset: {len(view) - offset}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--hero", choices=tuple(SOURCES), action="append", help="Bake only the named hero; repeatable")
    args = parser.parse_args()
    heroes = args.hero or list(SOURCES)
    rows = [pack_hero(hero_id, SOURCES[hero_id]) for hero_id in heroes]
    for row in rows:
        print(f"{row['hero']}: {row['bones']} bones, {row['vertices']} vertices, {row['triangles']} triangles, "
              f"{row['geometry_bytes']} bytes -> {row['geometry']}")
        print(f"  source: {row['source']} sha256={row['source_sha256']}")
        for material, texture in row["textures"].items():
            print(f"  {material}: {texture['path']} bytes={texture['bytes']} sha256={texture['sha256']}")


if __name__ == "__main__":
    main()
