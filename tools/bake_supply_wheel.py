"""Render the radial menu and its four icons from the same meshes used in hand."""
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet"
GUI = ASSETS / "textures/gui"
ORDER = ("shield_battery", "med_kit", "syringe", "shield_cell")
SIZE, SS = 224, 4
VERTEX = np.dtype([("v", ">f4", (8,)), ("emissive", "u1")])


def radial(radius, angle):
    return tuple(round((112 + radius * f(math.radians(angle))) * SS) for f in (math.cos, math.sin))


def arc(radius, lo, hi):
    n = max(2, math.ceil(abs(hi-lo)/1.3))
    return [radial(radius, lo+(hi-lo)*i/n) for i in range(n+1)]


def ring(active):
    im = Image.new("RGBA", (SIZE*SS, SIZE*SS))
    d = ImageDraw.Draw(im)
    for i in range(1 if active else 4):
        mid = -90 + 90*i
        a, b = mid-43.7, mid+43.7
        tone = (255, 201, 120, 255) if active else (203, 206, 208, 166)
        d.polygon(arc(107, a, b) + arc(46, b, a),
                  fill=(133, 82, 36, 158) if active else (24, 28, 32, 183))
        d.polygon(arc(103, a, b) + arc(96.5, b, a),
                  fill=(167, 102, 37, 173) if active else (41, 46, 50, 186))
        d.line(arc(106.5, a, b), tone, width=round(SS*(1.7 if active else .7)))
        d.line(arc(46.4, a, b), tone, width=round(SS*(1.5 if active else .7)))
        for edge in (a, b):
            d.line([radial(47, edge), radial(106, edge)], tone, width=round(SS*.8))
        for delta in range(-36, 37, 6):
            outer = 102.5
            d.line([radial(outer-(3 if delta % 18 == 0 else 1.6), mid+delta), radial(outer, mid+delta)],
                   tone if delta % 18 == 0 else (189, 189, 184, 168), width=round(SS*.8))
        d.line(arc(104.9, mid-8, mid+8), tone, width=round(SS*(2.1 if active else 1.25)))
        if active:
            d.polygon([radial(54, mid-4.8), radial(48, mid), radial(54, mid+4.8)], fill=(255, 220, 157, 255))
    return im.resize((SIZE*2, SIZE*2), Image.Resampling.LANCZOS)


def unit(v):
    return np.array(v) / np.linalg.norm(v)


def icon(kind, atlas):
    tex_h, tex_w = atlas.shape[:2]
    faces = np.concatenate([
        np.frombuffer((ASSETS / f"geometry/supply_{kind}_{part}.bin").read_bytes(), VERTEX, offset=8)
        for part in ("body", "mechanism", "tool")]).reshape(-1, 4)
    values = faces["v"]
    xyz = values[:, :, :3]
    kit = kind == "med_kit"
    eye = unit((.43, 1.05 if kit else .4, .89))
    right = unit(np.cross((0, 1, 0), eye))
    up = np.cross(eye, right)
    angle = math.radians(11 if kit else -28 if kind == "syringe" else -22)
    c, s = math.cos(angle), math.sin(angle)
    axes = np.stack((right*c-up*s, -right*s-up*c))
    xy = xyz @ axes.T
    lo = xy.min(axis=(0, 1)); hi = xy.max(axis=(0, 1))
    size = 168
    xy = (xy-(lo+hi)*.5)*((size-18)/np.max(hi-lo)) + size*.5
    z = xyz @ eye
    light = unit(eye*.8 + up*1.15 - right*.6)
    rgba = np.zeros((size, size, 4), dtype=np.uint8)
    zbuf = np.full((size, size), -np.inf)
    for i, n in enumerate(values[:, 0, 5:8]):
        if n @ eye <= 0:
            continue
        illumination = 1.12 if faces["emissive"][i, 0] else .81 + .24*(n @ light)
        for ids in ([0, 1, 2], [0, 2, 3]):
            tri = xy[i, ids]
            a, b, c = tri
            ab, ac = b-a, c-a
            det = ab[0]*ac[1] - ab[1]*ac[0]
            if abs(det) < .001:
                continue
            x0, y0 = np.maximum(0, np.floor(tri.min(0)).astype(int))
            x1, y1 = np.minimum(size, np.ceil(tri.max(0)).astype(int)+1)
            yy, xx = np.ogrid[y0:y1, x0:x1]
            dx, dy = xx+.5-a[0], yy+.5-a[1]
            wb = (dx*ac[1]-dy*ac[0])/det
            wc = (ab[0]*dy-ab[1]*dx)/det
            weights = np.stack((1-wb-wc, wb, wc), axis=-1)
            depth = weights @ z[i, ids]
            target = zbuf[y0:y1, x0:x1]
            mask = (weights.min(axis=-1) >= -.0001) & (depth > target)
            if not mask.any():
                continue
            uv = (weights[mask] @ values[i, ids, 3:5]) * [tex_w, tex_h]
            tx, ty = np.clip(uv.astype(int), 0, [tex_w-1, tex_h-1]).T
            color = atlas[ty, tx].copy()
            color[:, :3] = np.clip(color[:, :3]*illumination+5, 0, 255)
            rgba[y0:y1, x0:x1][mask] = color
            target[mask] = depth[mask]
    core = Image.fromarray(rgba)
    outline = Image.new("RGBA", core.size, (193, 207, 210, 255))
    outline.putalpha(core.getchannel("A").filter(ImageFilter.MaxFilter(5)).point(lambda a: a*3//4))
    outline.alpha_composite(core)
    return outline.resize((96, 96), Image.Resampling.LANCZOS)


if __name__ == "__main__":
    ring(False).save(GUI / "supply_wheel.png")
    ring(True).save(GUI / "supply_wheel_hot.png")
    atlas = np.asarray(Image.open(ASSETS / "textures/item/supply_atlas.png").convert("RGBA"))
    sheet = Image.new("RGBA", (4*96, 2*96))
    for i, kind in enumerate(ORDER):
        live = icon(kind, atlas)
        muted = ImageEnhance.Color(live).enhance(.23)
        muted = ImageEnhance.Brightness(muted).enhance(.72)
        sheet.paste(live, (96*i, 0))
        sheet.paste(muted, (96*i, 96))
    sheet.save(GUI / "supply_wheel_icons.png")
