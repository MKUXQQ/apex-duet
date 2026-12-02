"""Convert the two supplied rigid Blockbench models to independently animated batches."""
import base64
import json
import math
import struct
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/apexduet"
VERTEX = struct.Struct(">8fB")


def bake(source, atlas, drill):
    model = json.loads((ROOT.parent / source).read_bytes())
    # These two assets have identity rotations throughout their hierarchy. Fail rather
    # than silently ignoring revised pivots if the artist later changes that contract.
    for node in model["elements"] + model["groups"]:
        if any(node.get("rotation", (0, 0, 0))):
            raise ValueError(f"Unbaked rotation in {node['name']}")
    width, height = (model["resolution"][key] for key in ("width", "height"))
    header, data = model["textures"][0]["source"].split(",", 1)
    if header != "data:image/png;base64":
        raise ValueError(header)
    texture = base64.b64decode(data, validate=True)
    if struct.unpack_from(">II", texture, 16) != (width, height):
        raise ValueError("Embedded PNG and UV space disagree")
    (ASSETS / "textures/item" / (atlas + ".png")).write_bytes(texture)
    batches = defaultdict(bytearray)
    for element in model["elements"]:
        if not element.get("export", True) or not element.get("visibility", True):
            continue
        name = element["name"].removesuffix(" mesh")
        ox, oy, oz = element["origin"]
        vertices = {}
        for key, (x, y, z) in element["vertices"].items():
            x, y, z = x + ox, y + oy - 8, z + oz
            vertices[key] = (-z / 32, y / 32, x / 32) if drill else (x / 20, y / 20, z / 20)
        for face in element["faces"].values():
            keys = face["vertices"]
            if len(keys) not in (3, 4) or face.get("texture") != 0:
                raise ValueError(f"Unsupported face in {name}")
            p, q, r = (vertices[k] for k in keys[:3])
            a, b, c = (q[i] - p[i] for i in range(3))
            d, e, f = (r[i] - p[i] for i in range(3))
            nx, ny, nz = b*f-c*e, c*d-a*f, a*e-b*d
            length = math.sqrt(nx*nx + ny*ny + nz*nz)
            if length <= 1e-12:
                continue
            normal = (nx / length, ny / length, nz / length)
            palette = int(face["uv"][keys[0]][0]) // 8
            if drill:
                if name.startswith("Arm "):
                    batch = "drill_arm" + name.split()[-1]
                else:
                    batch = {"Body": "drill_body", "Indicator": "drill_body",
                             "Drill bit": "drill_bit"}[name]
            else:
                batch = "ball_lights" if palette in (1, 4) else "ball_shell"
            buf = batches[batch]
            for key in (*keys, keys[-1]) if len(keys) == 3 else keys:
                u, v = face["uv"][key]
                buf += VERTEX.pack(*vertices[key], u / width, v / height, *normal,
                                   int(drill and palette == 1))
    for name, data in batches.items():
        count = len(data) // VERTEX.size
        if count % 4:
            raise ValueError(name)
        (ASSETS / "geometry" / (name + ".bin")).write_bytes(
            struct.pack(">II", 0x44554554, count) + data)
    print(f"{source}: {sum(len(b) for b in batches.values()) // (VERTEX.size*4)} faces, "
          f"{len(batches)} rigid batches, {width}x{height} original palette")


if __name__ == "__main__":
    bake("Mad-Maggie-Riot-Drill.bbmodel", "riot_drill", True)
    bake("Mad-Maggie-Wrecking-Ball.bbmodel", "wrecking_ball", False)
