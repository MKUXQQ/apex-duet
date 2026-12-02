"""Bake the Blockbench surge puck and the animated field-rendering texture atlas."""
import base64
import json
import math
import struct
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/apexduet"
W, H = 64, 32


def bake_puck():
    project = json.loads((ROOT.parent / "Mad-Maggie-Surge-Puck.bbmodel").read_bytes())
    tw, th = (project["resolution"][axis] for axis in ("width", "height"))
    raw = bytearray()
    for mesh in project["elements"]:
        if any(mesh["rotation"]):
            raise ValueError("Puck bake expects mesh coordinates without an element rotation")
        points = {key: tuple((x + mesh["origin"][i]) / 16 for i, x in enumerate(value))
                  for key, value in mesh["vertices"].items()}
        for face in mesh["faces"].values():
            keys = face["vertices"]
            p, q, r = [points[key] for key in keys[:3]]
            a, b, c = [q[i] - p[i] for i in range(3)]
            d, e, f = [r[i] - p[i] for i in range(3)]
            normal = [b*f - c*e, c*d - a*f, a*e - b*d]
            norm = math.hypot(*normal)
            normal = [v / norm for v in normal]
            luminous = int(mesh["name"] == "Light guides")
            for k in keys if len(keys) == 4 else [*keys, keys[-1]]:
                uv = face["uv"][k]
                raw.extend(struct.pack(">8fB", *points[k], uv[0]/tw, uv[1]/th, *normal, luminous))
    texture = project["textures"][0]["source"].split(",", 1)[1]
    (ASSETS / "geometry/surge_puck.bin").write_bytes(struct.pack(">II", 0x44554554, len(raw)//33) + raw)
    (ASSETS / "textures/item/surge_puck.png").write_bytes(base64.b64decode(texture))


def mix(a, b, t):
    return a + (b - a) * t


def clamp(x):
    return min(1., max(0., x))


def smooth(x):
    x = clamp(x)
    return x*x*(3 - 2*x)


def texture():
    atlas = Image.new("RGBA", (4*W, 3*H))
    ramp = [(110, 20, 10), (224, 43, 7), (255, 105, 11), (255, 181, 36), (255, 232, 132), (255, 252, 224)]
    for frame in range(8):
        phase = frame * math.tau / 8
        for py in range(H):
            for px in range(W):
                s, y = (px+.5)/W, 2*(py+.5)/H - 1
                # Unequal, hooking tongues stretch down the jet. Advection is periodic at the atlas seam.
                value = 0.
                for i, (base, size, length) in enumerate([(-.52,.28,.80),(-.20,.26,.97),(.04,.36,.93),(.31,.24,.99),(.59,.23,.75)]):
                    wave = math.sin(12*s - phase + i*1.76)
                    fold = math.sin(24*s - 2*phase + i)
                    end = length - .09*(1-math.sin(phase + i*1.7))
                    progress = s / end
                    center = base + .15*math.sin(8*s - phase + i)*s + .11*fold*s
                    width = size*(.48 + .52*math.sin(math.pi*min(1., progress))) * (1 + .28*wave)
                    width *= 1 - smooth((progress - .55) / .53)*.84
                    spine = 1 - abs(y - center)/max(.018, width)
                    soft = smooth((1 - progress)/.18)
                    value = max(value, max(0., spine) * soft * (1 - .20*s))
                root = (1 - abs(y)/(.48+.09*math.sin(13*s-phase))) * (1-smooth((s-.12)/.51))
                value = max(value, root)
                if value < .008:
                    continue
                heat = clamp(.08 + .79*value + .21*(1-s) + .05*math.sin(22*s-phase*2+y*6))
                f = heat * (len(ramp)-1)
                idx = min(len(ramp)-2, int(f))
                rgb = [round(mix(ramp[idx][i], ramp[idx+1][i], f-idx)) for i in range(3)]
                alpha = round(255 * smooth(value/.36) * (.67 + .33*value))
                atlas.putpixel((frame%4*W + px, frame//4*H + py), (*rgb, alpha))
    for y in range(H):
        for x in range(W):
            d = math.hypot(2*(x+.5)/W-1, 2*(y+.5)/H-1)
            atlas.putpixel((x, 2*H+y), (255,255,255,round(255*clamp(1-d)**1.85)))
            atlas.putpixel((W+x, 2*H+y), (255,255,255,255))
    atlas.save(ASSETS / "textures/item/maggie_field.png")


def concussion_edges():
    edges = Image.new("RGBA", (128,128))
    for y in range(128):
        for x in range(128):
            xx, yy = abs(2*(x+.5)/128 - 1), abs(2*(y+.5)/128 - 1)
            contour = (xx**5 + yy**5)**.2
            falloff = smooth((contour - .58)/.52)
            rim = smooth((max(xx, yy) - .87)/.13)
            edges.putpixel((x,y), (2,4,7,round(255*clamp(.76*falloff+.2*rim))))
    edges.save(ASSETS / "textures/gui/concussion.png")


if __name__ == "__main__":
    bake_puck()
    texture()
    concussion_edges()
