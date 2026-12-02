"""Bake the Maggie HUD icons from the supplied meshes and draw the hero terminal."""
import argparse
import base64
import io
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter


ROOT = Path(__file__).resolve().parents[1]
TEXTURES = ROOT / "src/main/resources/assets/apexduet/textures"
GUI = TEXTURES / "gui"


def unit(v):
    return np.asarray(v) / np.linalg.norm(v)


def ability(model_name, name, camera, roll):
    model = json.loads((ROOT.parent / model_name).read_bytes())
    data = model["textures"][0]["source"].split(",", 1)[1]
    palette = Image.open(io.BytesIO(base64.b64decode(data))).convert("RGB")
    eye = unit(camera)
    right = unit(np.cross((0, 1, 0), eye))
    up = np.cross(eye, right)
    c, s = math.cos(math.radians(roll)), math.sin(math.radians(roll))
    axes = np.stack((right*c - up*s, -right*s - up*c, eye))
    light = unit(eye + up*1.6 - right)
    faces = []
    for elem in model["elements"]:
        verts = {k: np.asarray(v) + elem["origin"] for k, v in elem["vertices"].items()}
        for face in elem["faces"].values():
            keys = face["vertices"]
            xyz = np.asarray([verts[k] for k in keys])
            normal = np.cross(xyz[1] - xyz[0], xyz[2] - xyz[0])
            if np.linalg.norm(normal) < 1e-8:
                continue
            normal = unit(normal)
            xy = xyz @ axes.T
            uv = np.mean([face["uv"][k] for k in keys], axis=0).astype(int)
            color = np.array(palette.getpixel(tuple(uv)))
            # Lift dark graphite above the HUD background while leaving the two
            # source finishes (hot orange and blue-white lamps) distinguishable.
            level = 0.87 + 0.35 * np.dot(normal, light)
            color = np.clip(color * level + (17, 20, 22), 0, 255).astype(int)
            faces.append((xy[:, :2], xy[:, 2].mean(), tuple(color)))
    all_xy = np.concatenate([xy for xy, _, _ in faces])
    center = (all_xy.max(axis=0) + all_xy.min(axis=0)) / 2
    work = Image.new("RGBA", (128, 128))
    draw = ImageDraw.Draw(work)
    scale = 110 / np.ptp(all_xy, axis=0).max()
    for xy, _, color in sorted(faces, key=lambda x: x[1]):
        points = (xy - center) * scale + 64
        draw.polygon([tuple(p) for p in points], fill=color)
    icon = work.resize((32, 32), Image.Resampling.LANCZOS)
    alpha = icon.getchannel("A")
    edge = alpha.point(lambda a: 255 if a >= 100 else 0)
    inner = ImageChops.subtract(edge, edge.filter(ImageFilter.MinFilter(3)))
    icon.paste((198, 212, 215, 255), (0, 0, 32, 32), inner.point(lambda a: a // 3))
    outline = Image.new("RGBA", icon.size, (15, 23, 29))
    outline.putalpha(edge.filter(ImageFilter.MaxFilter(3)))
    outline.alpha_composite(icon)
    outline.save(GUI / (name + ".png"))


def terminal():
    icon = Image.new("RGBA", (32, 32))
    d = ImageDraw.Draw(icon)
    dark, shell, rim, steel = "#131a22", "#303d45", "#52636a", "#a6b9b4"
    ember, ochre, cyan = "#ed7046", "#a74635", "#50bdb1"
    d.polygon([(6, 4), (10, 2), (22, 2), (27, 6), (27, 24), (22, 30),
               (8, 30), (4, 26), (4, 9)], fill=dark)
    d.polygon([(22, 4), (25, 6), (25, 23), (20, 28), (18, 27), (21, 22)], fill=rim)
    d.polygon([(6, 8), (9, 4), (21, 4), (23, 6), (23, 22), (19, 27),
               (8, 27), (6, 25)], fill=shell)
    d.line([(6, 23), (6, 8), (9, 5), (19, 5)], fill=steel, width=1)
    d.polygon([(11, 3), (19, 3), (19, 5), (10, 5)], fill=ember)
    d.rectangle((10, 6, 17, 6), fill=dark)
    d.polygon([(8, 9), (10, 7), (21, 7), (22, 8), (22, 18),
               (20, 20), (8, 20)], fill="#12282d")
    d.polygon([(9, 10), (11, 8), (20, 8), (20, 17), (18, 18), (9, 18)],
              fill="#216662")
    d.line([(9, 13), (9, 10), (11, 8), (17, 8)], fill=cyan)
    d.polygon([(15, 9), (19, 16), (16, 15), (15, 12), (13, 15), (11, 16)],
              fill="#d7f6d7")
    d.rectangle((10, 17, 13, 17), fill=cyan)
    d.rectangle((24, 9, 25, 14), fill=ember)
    d.rectangle((24, 10, 24, 13), fill=ochre)
    d.rectangle((8, 21, 20, 22), fill=dark)
    d.rectangle((9, 21, 13, 21), fill=steel)
    d.rectangle((16, 21, 19, 21), fill=ember)
    d.rectangle((8, 24, 10, 26), fill=ochre)
    d.rectangle((8, 24, 10, 24), fill=ember)
    d.line((13, 24, 18, 24), fill=rim)
    d.line((13, 26, 16, 26), fill=rim)
    d.line((24, 24, 21, 27), fill=steel)
    icon.save(TEXTURES / "item/hero_terminal.png")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--portrait", type=Path, help="EA Mad Maggie legend roster 652x729 portrait JPEG")
    args = parser.parse_args()
    GUI.mkdir(parents=True, exist_ok=True)
    ability("Mad-Maggie-Riot-Drill.bbmodel", "riot_drill", (0.39, 0.5, 0.86), 38)
    ability("Mad-Maggie-Wrecking-Ball.bbmodel", "wrecking_ball", (0.82, 0.29, 0.58), 8)
    terminal()
    if args.portrait:
        # Source: EA Apex Legends, Mad Maggie legend roster art, for the hero selector only.
        with Image.open(args.portrait) as source:
            if source.size != (652, 729):
                raise ValueError("Unexpected EA roster artwork dimensions")
            source.crop((180, 65, 440, 325)).resize((160, 160), Image.Resampling.LANCZOS).save(
                GUI / "mad_maggie.png")
