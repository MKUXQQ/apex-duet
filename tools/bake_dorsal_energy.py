"""Bake the dorsal dagger's seamless cobalt/ice plasma, redrawn from video.

The shader scrolls V continuously; U stays transparent at both ribbon edges.
Only Pillow and NumPy are required. No original game texture is extracted.
"""
from pathlib import Path
import json
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'src/main/resources/assets/apexduet/textures/item'
SIZE = 256
V, U = np.mgrid[0:SIZE, 0:SIZE].astype(np.float32) / (SIZE - 1)
TAU = np.float32(2 * np.pi)


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def bake():
    # Integer V frequencies make the moving plasma exactly periodic.
    curl = .046 * np.sin(TAU * V * 2) + .019 * np.sin(TAU * (V * 5 + .16))
    center = .5 + curl
    turbulence = .5 + .26 * np.sin(TAU * (V * 7 + U * 1.8))
    turbulence += .14 * np.sin(TAU * (V * 13 - U * 4.1))
    turbulence += .08 * np.cos(TAU * (V * 23 + U * 7.2))
    shoulder = np.exp(-((U - center) / (.18 + .025 * turbulence)) ** 2)
    core = np.exp(-((U - center) / (.024 + .011 * turbulence)) ** 2)
    vein = np.zeros_like(U)
    for phase, width, weight in ((.21, .011, .50), (.54, .007, .32), (.81, .006, .25)):
        path = .5 + .19 * np.sin(TAU * (V * 2 + phase))
        gate = .35 + .65 * smooth(-.15, .65, np.sin(TAU * (V * 3 + phase)))
        vein = np.maximum(vein, np.exp(-((U - path) / width) ** 2) * gate * weight)
    alpha = np.clip(shoulder * (.32 + .24 * turbulence) + core * .45 + vein * .27, 0, .98)
    alpha *= smooth(.012, .10, U) * (1 - smooth(.90, .988, U))
    light = np.clip(core * .89 + vein * .50, 0, 1)
    cobalt = np.array([.025, .20, .69], dtype=np.float32)
    ice = np.array([.69, .95, 1.0], dtype=np.float32)
    rgb = cobalt + (ice - cobalt) * light[..., None]
    rgb += np.array([.015, .12, .13], dtype=np.float32) * shoulder[..., None]
    rgba = np.dstack([np.clip(rgb, 0, 1), alpha])
    assert np.isfinite(rgba).all()
    pixels = np.rint(rgba * 255).astype(np.uint8)
    pixels[-1] = pixels[0]
    pixels[:, :2] = 0
    pixels[:, -2:] = 0
    pixels[pixels[..., 3] == 0, :3] = 0
    return pixels


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    target = OUT / 'dorsal_energy.png'
    Image.fromarray(bake(), 'RGBA').save(target)
    target.with_suffix('.png.mcmeta').write_text(
        json.dumps({'texture': {'blur': True, 'clamp': False}}, separators=(',', ':')) + '\n',
        encoding='utf-8')
    saved = np.asarray(Image.open(target).convert('RGBA'))
    assert saved.shape == (SIZE, SIZE, 4)
    assert not saved[:, :2, 3].any() and not saved[:, -2:, 3].any()
    assert np.array_equal(saved[0], saved[-1])
    assert not saved[saved[..., 3] == 0, :3].any()
    assert saved[..., 3].max() > 200 and np.unique(saved[..., 3]).size > 128
    print('PASS: dorsal_energy RGBA256, seamless V, transparent U edges, finite plasma')
