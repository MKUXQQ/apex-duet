"""Extract two reusable broken-off armour panels from the artist's Blockbench wrecking ball."""
import json
import math
import struct
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
TARGET = ROOT / "src/main/resources/assets/apexduet/geometry"


def components(mesh):
    positions = mesh["vertices"]
    parents = {key: key for key in positions}

    def root(key):
        while key != parents[key]:
            parents[key] = parents[parents[key]]
            key = parents[key]
        return key

    for face in mesh["faces"].values():
        a, *others = face["vertices"]
        for b in others:
            parents[root(b)] = root(a)
    groups = {}
    for face in mesh["faces"].values():
        groups.setdefault(root(face["vertices"][0]), []).append(face)
    result = []
    for faces in groups.values():
        vertices = {key for face in faces for key in face["vertices"]}
        center = tuple(sum(positions[key][d] for key in vertices) / len(vertices) for d in range(3))
        result.append((center, faces, positions))
    return result


def bake():
    project = json.loads((ROOT.parent / "Mad-Maggie-Wrecking-Ball.bbmodel").read_bytes())
    tw, th = (project["resolution"][axis] for axis in ("width", "height"))
    parts = {el["name"].removesuffix(" mesh"): components(el) for el in project["elements"]
             if el["name"] in {"Segmented armor mesh", "Hexagonal metallic rim mesh",
                               "Recessed graphite face mesh", "Raised sensor bezel mesh", "Blue-white lens mesh"}}
    shells = parts.pop("Segmented armor")
    for label, face_count in (("a", 20), ("b", 16)):
        main = next(section for section in shells if len(section[1]) == face_count)
        origin = main[0]
        shell_direction = tuple(x / math.hypot(*origin) for x in origin)

        def angle_distance(section):
            center = section[0]
            return 1 - sum(x*y for x, y in zip(shell_direction, center)) / math.hypot(*center)

        unit = [main] + [min(groups, key=angle_distance) for groups in parts.values()]
        out = bytearray()
        for _, faces, points in unit:
            for face in faces:
                keys = face["vertices"]
                p, q, r = (points[key] for key in keys[:3])
                ax, ay, az = (b - a for a, b in zip(p, q))
                bx, by, bz = (b - a for a, b in zip(p, r))
                n = (ay*bz - az*by, az*bx - ax*bz, ax*by - ay*bx)
                length = math.hypot(*n)
                if length < 1e-8:
                    continue
                uv0 = face["uv"][keys[0]][0]
                for k in [*keys, keys[-1]] if len(keys) == 3 else keys:
                    xyz = [(x - base) * 2.86 / 20 for x, base in zip(points[k], origin)]
                    u, v = face["uv"][k]
                    out.extend(struct.pack(">8fB", *xyz, u/tw, v/th, *(x/length for x in n),
                                           int(int(uv0) // 8 in (1, 4))))
        count = len(out) // 33
        (TARGET / ("ball_plate_" + label + ".bin")).write_bytes(struct.pack(">II", 0x44554554, count) + out)
        print(f"ball_plate_{label}: {count//4} faces, existing wrecking_ball texture")


if __name__ == "__main__":
    bake()
