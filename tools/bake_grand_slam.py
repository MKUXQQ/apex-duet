"""Bake the static Blockbench Grand Slam mesh for the custom item renderer."""
import base64
import json
import math
import shutil
import struct
from pathlib import Path

root = Path(__file__).resolve().parents[1]
source_root = root.parent
model_path = source_root / "Apex-Grand-Slam.bbmodel"
texture_path = source_root / "Grand-Slam-Finishes.png"
assets = root / "src/main/resources/assets/apexduet"

model = json.loads(model_path.read_text(encoding="utf-8"))
texture = model["textures"][0]
width = int(model["resolution"]["width"])
height = int(model["resolution"]["height"])
if width <= 0 or height <= 0:
    raise ValueError("Invalid texture resolution")

embedded_source = texture.get("source", "")
if embedded_source.startswith("data:") and "," in embedded_source:
    embedded = base64.b64decode(embedded_source.split(",", 1)[1])
    if embedded != texture_path.read_bytes():
        raise ValueError("The external finish atlas differs from the model's embedded texture")

groups = {group["uuid"]: group for group in model["groups"]}
elements = {element["uuid"]: element for element in model["elements"]}
group_paths = {}


def collect_groups(node, parents=()):
    if isinstance(node, dict):
        group = groups.get(node.get("uuid"))
        path = parents + ((group,) if group else ())
        for child in node.get("children", ()):
            collect_groups(child, path)
    elif isinstance(node, str):
        if node in elements:
            group_paths[node] = parents
        elif node in groups:
            group_paths[node] = parents + (groups[node],)


for node in model.get("outliner", ()):
    collect_groups(node)


def rotate_about(point, pivot, rotation):
    x, y, z = (point[i] - pivot[i] for i in range(3))
    rx, ry, rz = (math.radians(value) for value in rotation)

    cy, sy = math.cos(rx), math.sin(rx)
    y, z = y * cy - z * sy, y * sy + z * cy
    cy, sy = math.cos(ry), math.sin(ry)
    x, z = x * cy + z * sy, -x * sy + z * cy
    cy, sy = math.cos(rz), math.sin(rz)
    x, y = x * cy - y * sy, x * sy + y * cy
    return (x + pivot[0], y + pivot[1], z + pivot[2])


def model_position(element, vertex):
    point = tuple(float(vertex[i]) + float(element["origin"][i]) for i in range(3))
    point = rotate_about(point, element["origin"], element.get("rotation", (0, 0, 0)))
    for group in group_paths.get(element["uuid"], ()):
        point = rotate_about(point, group["origin"], group.get("rotation", (0, 0, 0)))
    return (point[0] / 48.0 + 0.5, point[1] / 48.0, point[2] / 48.0 + 0.5)


def subtract(a, b):
    return tuple(a[i] - b[i] for i in range(3))


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0])


def normalize(vector):
    length = math.sqrt(sum(value * value for value in vector))
    if length < 1e-12:
        return None
    return tuple(value / length for value in vector)


sections = [[] for _ in range(4)]
face_count = 0
triangle_count = 0
for element in model["elements"]:
    if element.get("type") != "mesh" or not element.get("visibility", True) or not element.get("export", True):
        continue
    for face in element["faces"].values():
        if face.get("texture") != 0:
            raise ValueError(f"Unexpected texture index in {element['name']}")
        ids = face["vertices"]
        if len(ids) not in (3, 4):
            raise ValueError(f"Unsupported {len(ids)}-sided face in {element['name']}")

        points = [model_position(element, element["vertices"][key]) for key in ids]
        name = element["name"].lower()
        crown = "upper crown fairing" in name or "recessed gold crown scoop" in name
        retract = sum(p[1] for p in points) / len(points) >= 38.0 / 48
        section = (2 if name.startswith("port") else 3) if crown else (1 if retract else 0)
        normal = normalize(cross(subtract(points[1], points[0]), subtract(points[2], points[0])))
        if normal is None:
            continue
        uvs = [face["uv"][key] for key in ids]
        if len(ids) == 3:
            ids_for_quad = (0, 1, 2, 2)
            triangle_count += 1
        else:
            ids_for_quad = (0, 1, 2, 3)

        for index in ids_for_quad:
            x, y, z = points[index]
            u, v = uvs[index]
            sections[section].append((x, y, z, u / width, v / height, *normal, 0))
        face_count += 1

geometry = assets / "geometry/grand_slam.bin"
geometry.parent.mkdir(parents=True, exist_ok=True)
vertices = [vertex for section in sections for vertex in section]
with geometry.open("wb") as output:
    output.write(struct.pack(">II", 0x44554554, len(vertices)))
    for vertex in vertices:
        output.write(struct.pack(">8fB", *vertex))
(geometry.parent / "grand_slam_sections.bin").write_bytes(struct.pack(">4I", *(len(s) for s in sections)))

destination_texture = assets / "textures/item/grand_slam.png"
destination_texture.parent.mkdir(parents=True, exist_ok=True)
shutil.copyfile(texture_path, destination_texture)

print(f"Baked {face_count} faces ({triangle_count} triangles) into {len(vertices)} vertices")


def bake_motion(filename, clip_numbers):
    clips = [animation for animation in model["animations"]
             if animation["name"][:2] in clip_numbers]
    if len(clips) != len(clip_numbers):
        raise ValueError(f"Missing Grand Slam animation in {filename}")

    tracks = (
        ("00 / Grip path", "position"),
        ("01 / Bat direction", "rotation"),
        ("02 / Longitudinal roll", "rotation"),
    )
    path = assets / "animations" / filename
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("wb") as output:
        output.write(struct.pack(">III", 0x4753414D, 1, len(clips)))
        for clip in clips:
            output.write(struct.pack(">f", float(clip["length"])))
            animators = {animator["name"]: animator for animator in clip["animators"].values()}
            for name, channel in tracks:
                animator = animators.get(name)
                if animator is None:
                    raise ValueError(f"Missing {name} in {clip['name']}")
                keyframes = sorted(
                    (key for key in animator["keyframes"] if key["channel"] == channel),
                    key=lambda key: key["time"],
                )
                if not keyframes or len(keyframes) != len(animator["keyframes"]):
                    raise ValueError(f"Unexpected channels in {clip['name']} / {name}")
                output.write(struct.pack(">I", len(keyframes)))
                for key in keyframes:
                    if key.get("interpolation") != "bezier" or len(key["data_points"]) != 1:
                        raise ValueError(f"Unsupported keyframe in {clip['name']} / {name}")
                    point = key["data_points"][0]
                    values = [float(point[axis]) for axis in ("x", "y", "z")]
                    handles = []
                    for field in ("bezier_left_time", "bezier_left_value",
                                  "bezier_right_time", "bezier_right_value"):
                        axes = key.get(field, [0, 0, 0])
                        if len(axes) != 3:
                            raise ValueError(f"Invalid {field} in {clip['name']} / {name}")
                        handles.extend(float(value) for value in axes)
                    output.write(struct.pack(">16f", float(key["time"]), *values, *handles))
    print(f"Baked {len(clips)} Bezier clips into {path}")


bake_motion("grand_slam_inspect.bin", {f"{n:02d}" for n in range(3, 11)})
bake_motion("grand_slam_handling.bin", {"01", "02", "12", "13", "14", "16"})
