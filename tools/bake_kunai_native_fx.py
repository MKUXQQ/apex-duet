"""Retain Kunai source energy surfaces and their authored transparent coverage."""
from pathlib import Path
import json
import struct
import numpy as np
from PIL import Image
from bake_dorsal_native_skin import read_cast, walk

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / '_work/kunai-repair-2026-12-08'
ASSETS = ROOT / 'src/main/resources/assets/apexduet'
UNIT = .0254


def nodes(path):
    return list(walk(read_cast(path)))


def save_texture(name, image):
    target = ASSETS / f'textures/item/{name}.png'
    image.save(target)
    target.with_suffix('.png.mcmeta').write_text(
        json.dumps({'texture': {'blur': True, 'clamp': True}}) + '\n', encoding='utf-8')


def surface(name, mesh, texture, mask=None):
    positions = np.asarray(mesh['vp'], dtype=float) * UNIT
    uv = np.asarray(mesh['u0'], dtype=float)
    faces = np.asarray(mesh['f']).reshape(-1, 3)
    blob = struct.pack('>III', 0x4b465331, len(positions), len(faces))
    blob += np.column_stack((positions, uv)).astype('>f4').tobytes()
    blob += faces.astype('>u2').tobytes()
    (ASSETS / f'geometry/{name}.bin').write_bytes(blob)
    image = Image.open(texture).convert('RGBA')
    if mask is not None:
        alpha = Image.open(mask).convert('L')
        if alpha.size != image.size:
            alpha = alpha.resize(image.size, Image.Resampling.BILINEAR)
        # The COL alpha is the authored wispy coverage; MSK is not a replacement
        # opacity map. Replacing it fills every transparent black texel.
        coverage = np.asarray(image.getchannel('A'), dtype=np.float32)
        coverage *= np.asarray(alpha, dtype=np.float32) / 255.0
        image.putalpha(Image.fromarray(np.rint(coverage).astype(np.uint8)))
    save_texture(name, image)
    print(name, len(positions), 'vertices', len(faces), 'triangles', image.size, flush=True)


def main():
    texture = next(SOURCE.rglob('base_smear_col.png'))
    image = Image.open(texture).convert('RGBA')
    pixels = np.asarray(image, dtype=np.float32).copy()
    # This source is an additive intensity map with an opaque black background.
    pixels[:, :, 3] *= np.max(pixels[:, :, :3], axis=2) / 255.0
    pixels[:, :, :3] = 255
    save_texture('kunai_native_smear', Image.fromarray(np.rint(pixels).astype(np.uint8)))
    for model_name, prefix, parts in [
        ('wraith_Kunai_w_all', 'wraith_Kunai_w', ('energy', 'energy_dark', 'energy_glow')),
        ('wraith_Kunai_2_tip', 'Wraith_heirloom_tip', ('energy',)),
    ]:
        path = next(SOURCE.rglob(model_name + '_LOD0.cast'))
        meshes = [n['p'] for n in nodes(path) if n['tag'] == 'mesh']
        for part in parts:
            mesh = next(m for m in meshes if m['n'][0].endswith(prefix + '_' + part))
            col = next(SOURCE.rglob(prefix + '_' + part + '_col.png'))
            masks = list(SOURCE.rglob(prefix + '_' + part + '_msk.png'))
            name = 'kunai_native_' + ('tip' if model_name.endswith('tip') else 'w_' + part)
            surface(name, mesh, col, masks[0] if masks else None)


if __name__ == '__main__':
    main()
