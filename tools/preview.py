"""Render selected frames from packaged meshes, UVs, textures and Java clips."""
from io import BytesIO
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
import zipfile

import numpy as np
from PIL import Image, ImageDraw, ImageFont

project = Path(__file__).resolve().parents[1]
jar = project / 'build/libs/apex-duet-fabric-1.4.0+26.3.jar'
dependencies = json.loads(Path(sys.argv[2]).read_text(encoding='utf-8-sig'))
runtime_classpath = os.pathsep.join([str(jar), *dependencies])
shots = ['WALK,0','WALK,1.57','RUN,0','RUN,1.57',
         'SUSHI_FRONT,0.83','SUSHI_FRONT,1.10','SUSHI_FRONT,1.82','SUSHI_FRONT,2.20',
         'SPIN,0.6,2','INSPIN,1.4,1','DRAW,0.38,0','DRAW,0.42,4','DRAW,0.86,6',
         'INSPECT_HELIX,0.62','INSPECT_HELIX,1.92','INSPECT_HELIX,2.98',
         'INSPECT_FLIP,0.58','INSPECT_FLIP,1.38','INSPECT_FLIP,2.38',
         'INSPECT_FAN,0.78','INSPECT_FAN,1.75','INSPECT_FAN,2.92',
         'INSPECT_ORBIT,0.78','INSPECT_ORBIT,1.83','INSPECT_ORBIT,2.96',
         'INSPECT_REVERSE,0.66','INSPECT_REVERSE,1.98','INSPECT_REVERSE,3.37',
         'INSPECT_CROSS,0.62','INSPECT_CROSS,1.78','INSPECT_CROSS,3.08',
         'INSPECT_TWISTER,0.58','INSPECT_TWISTER,1.68','INSPECT_TWISTER,2.76',
         'INSPECT_SNAPBACK,0.60','INSPECT_SNAPBACK,1.67','INSPECT_SNAPBACK,2.77',
         'INSPECT_MILL,0.74','INSPECT_MILL,1.79','INSPECT_MILL,3.50',
         'INSPECT_RICOCHET,0.62','INSPECT_RICOCHET,1.93','INSPECT_RICOCHET,2.93',
         'STRIKE,0.12,6']
lines = subprocess.check_output(
    [sys.argv[1], '-cp', runtime_classpath, str(project/'tools/MotionCheck.java'), *shots], text=True).splitlines()
width, height = 480, 270
sheet = Image.new('RGB', (width * 4, height * ((len(shots) + 3) // 4)))
font = ImageFont.load_default(size=15)
layout = np.dtype([('values', '>f4', (8,)), ('glow', 'u1')])
geometry, textures = {}, {}

with zipfile.ZipFile(jar) as archive:
    for name in ('blade', 'bottle', 'cork', 'sticks', 'sushi'):
        raw = archive.read('assets/apexduet/geometry/' + name + '.bin')
        magic, count = struct.unpack('>II', raw[:8])
        assert magic == 0x44554554 and count > 0 and count % 4 == 0 and len(raw) == 8 + 33 * count
        geometry[name] = np.frombuffer(raw[8:], dtype=layout).reshape(-1, 4)
    for name in ('finish', 'props'):
        raw = archive.read('assets/apexduet/textures/item/' + name + '.png')
        textures[name] = np.asarray(Image.open(BytesIO(raw)).convert('RGB'))
    assert np.array_equal(textures['finish'], np.asarray(Image.open(project.parent/'Twin-Blades-Finishes.png').convert('RGB')))


def triangle(rgb, zbuffer, xy, depth, uv, tex, light):
    x0, y0 = np.maximum(0, np.floor(xy.min(0)).astype(int))
    x1, y1 = np.minimum([width, height], np.ceil(xy.max(0)).astype(int) + 1)
    if x1 <= x0 or y1 <= y0:
        return
    a, b, c = xy
    ab, ac = b-a, c-a
    det = ab[0]*ac[1] - ab[1]*ac[0]
    if abs(det) < .003:
        return
    y, x = np.ogrid[y0:y1, x0:x1]
    dx, dy = x + .5 - a[0], y + .5 - a[1]
    wb = (dx*ac[1] - dy*ac[0]) / det
    wc = (ab[0]*dy - ab[1]*dx) / det
    wa = 1 - wb - wc
    weights = np.array([wa, wb, wc]) / depth[:, None, None]
    inverse_z = weights.sum(0)
    window = zbuffer[y0:y1, x0:x1]
    mask = (np.minimum(np.minimum(wa, wb), wc) >= 0) & (inverse_z > window)
    if not mask.any():
        return
    mapped = weights[:, mask].T @ uv / inverse_z[mask, None]
    th, tw = tex.shape[:2]
    tx, ty = np.clip((mapped * [tw, th]).astype(int), 0, [tw-1, th-1]).T
    rgb[y0:y1, x0:x1][mask] = tex[ty, tx] * light
    window[mask] = inverse_z[mask]


for index, shot in enumerate(shots):
    rgb = np.full((height, width, 3), [60, 65, 72], dtype='uint8')
    zbuffer = np.zeros((height, width))
    glow = Image.new('RGBA', (width, height))
    glow_draw = ImageDraw.Draw(glow, 'RGBA')
    for line in lines:
        record, part, *values = line.split()
        if record != shot or part != 'ribbon':
            continue
        values = np.asarray(list(map(float, values)))
        points = values[:12].reshape((4, 3))
        depth = -points[:, 2]
        if depth.min() <= .035:
            continue
        projected = (points[:, :2] / depth[:, None] * [1, -1] *
                     (height / 2 / np.tan(np.radians(35))) + [width / 2, height / 2])
        alpha = int(152 * (values[12] + values[13]) * .5)
        if alpha:
            glow_draw.polygon([tuple(p) for p in projected], fill=(145, 55, 255, alpha))
    rgb = np.array(Image.alpha_composite(Image.fromarray(rgb).convert('RGBA'), glow).convert('RGB'))
    for line in lines:
        record, part, *values = line.split()
        if record != shot:
            continue
        if part == 'ribbon':
            continue
        x, y, z, *orientation = map(float, values)
        arm=part.startswith('arm_')
        if arm:
            continue
        a,p,r=np.radians(orientation)
        ca, cp, cr = np.cos((a, p, r))
        sa, sp, sr = np.sin((a, p, r))
        rotation = (np.array([[ca,-sa,0],[sa,ca,0],[0,0,1]]) @
                    np.array([[cp,0,sp],[0,1,0],[-sp,0,cp]]) @ np.array([[1,0,0],[0,cr,-sr],[0,sr,cr]]))
        mesh = geometry[part]
        data = mesh['values']
        points = data[:, :, :3] @ rotation.T * (.91 if part == 'blade' else 1) + [x,y,z]
        normals = data[:, 0, 5:8] @ rotation.T
        lights = np.where(mesh['glow'][:, 0] > 0, 1, .68 + .32 * np.abs(normals @ [.16, .57, .79]))
        texture = textures['finish' if part == 'blade' else 'props']
        uv=data[:,:,3:5]
        depths = -points[:, :, 2]
        screen = (points[:, :, :2] / np.maximum(.035, depths[:, :, None]) *
                  [1, -1] * (height / 2 / np.tan(np.radians(35))) + [width / 2, height / 2])
        visible = (depths.min(1) > .035) & ((normals * -points[:, 0, :]).sum(1) > 0)
        for face in np.flatnonzero(visible):
            for tri in ([0,1,2], [0,2,3]):
                triangle(rgb, zbuffer, screen[face, tri], depths[face, tri], uv[face,tri], texture, lights[face])
    assert np.count_nonzero(zbuffer) > 18, shot
    image = Image.fromarray(rgb)
    ImageDraw.Draw(image).text((10, 8), shot.replace(',', '  '), font=font, fill='#eceff2')
    sheet.paste(image, ((index % 4)*width, (index // 4)*height))
sheet.save(project.parent/'checks/motion-poses-1.4.jpg', quality=93)
