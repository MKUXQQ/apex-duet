"""Reference-driven continuous energy masks; no point sprites or particle frames.

Wake is one local tongue mask. Beam is a seamless 32-frame flow around a tube;
the retired detached release atlas stays transparent for resource compatibility.
"""
from pathlib import Path
import json

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'src/main/resources/assets/apexduet/textures/item'
FRAMES = 32


def smooth(a, b, value):
    t = np.clip((value - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def pixels(rgb, alpha):
    assert np.isfinite(rgb).all() and np.isfinite(alpha).all()
    result = np.rint(np.dstack([np.clip(rgb, 0, 1), np.clip(alpha, 0, 1)]) * 255).astype(np.uint8)
    result[result[..., 3] == 0, :3] = 0
    return result


def tongue():
    v, u = np.mgrid[0:128, 0:128].astype(np.float32) / 127
    center = .5 + .09 * np.sin(np.pi * v)
    shoulder = np.exp(-((u - center) / .32) ** 2)
    core = np.exp(-((u - center) / .11) ** 2)
    life = smooth(0, .1, v) * (1 - smooth(.52, .98, v))
    alpha = (shoulder * .38 + core * .60) * life
    rgb = np.zeros((*u.shape, 3), dtype=np.float32)
    rgb[:] = [.06, .53, .91]
    rgb += (np.array([.78, .97, 1]) - rgb) * core[..., None]
    image = pixels(rgb, alpha)
    image[:2] = image[-2:] = 0
    image[:, :2] = image[:, -2:] = 0
    return image


def beam_frame(frame):
    v, u = np.mgrid[0:128, 0:128].astype(np.float32) / 127
    phase = frame / FRAMES * np.pi * 2
    angle = u * np.pi * 2
    # Unequal continuous axial ridges remain readable around the tube.
    bend = angle + .18 * np.sin(v * 5.7 - phase) + .045 * np.cos(v * 11.2 + phase * 2)
    primary = np.exp(-(np.arctan2(np.sin(bend), np.cos(bend)) / .44) ** 2)
    other = bend - 2.35
    secondary = np.exp(-(np.arctan2(np.sin(other), np.cos(other)) / .31) ** 2)
    third = bend - 4.7
    tertiary = np.exp(-(np.arctan2(np.sin(third), np.cos(third)) / .23) ** 2)
    ridge = np.maximum(np.maximum(primary, secondary * .80), tertiary * .61)
    flow = .5 + .5 * np.sin(v * 18 - phase * 2 + .18 * np.sin(angle))
    shoulder = np.maximum(np.maximum(np.sqrt(primary), np.sqrt(secondary) * .73), np.sqrt(tertiary) * .52)
    alpha = .025 + .17 * shoulder + ridge * (.42 + .22 * flow)
    alpha *= smooth(0, .020, v) * (1 - smooth(.88, 1, v))
    white = np.clip(.025 + .94 * primary ** 1.4 + .74 * secondary + .63 * tertiary + .025 * flow, 0, 1)
    rgb = np.zeros((*u.shape, 3), dtype=np.float32)
    rgb[:] = [.025, .40, .93]
    rgb += (np.array([.92, .99, 1]) - rgb) * white[..., None]
    image = pixels(rgb, alpha)
    image[:, -1] = image[:, 0]
    image[:2] = image[-2:] = 0
    return image


def release_frame(frame):
    return np.zeros((256, 256, 4), dtype=np.uint8)


def save(name, frames, seam_u=False):
    image = np.concatenate(frames, axis=0)
    target = OUT / f'{name}.png'
    Image.fromarray(image).save(target)
    target.with_suffix('.png.mcmeta').write_text(
        json.dumps({'texture': {'blur': True, 'clamp': True}}, separators=(',', ':')) + '\n', encoding='utf-8')
    saved = np.asarray(Image.open(target))
    assert np.array_equal(saved, image), name
    assert not saved[saved[..., 3] == 0, :3].any(), name
    height = frames[0].shape[0]
    for i in range(len(frames)):
        current = saved[i*height:(i+1)*height]
        assert not current[:2, :, 3].any() and not current[-2:, :, 3].any(), name
        if seam_u:
            assert np.array_equal(current[:, 0], current[:, -1]), name
        else:
            assert not current[:, :2, 3].any() and not current[:, -2:, 3].any(), name
    if len(frames) > 1 and image[..., 3].any():
        assert len({frame.tobytes() for frame in frames}) == FRAMES, name
    print(f'PASS {name}: RGBA{image.shape[1]}x{image.shape[0]}, frames={len(frames)}, finite, saved pixels/edges')


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    save('dorsal_slash_arc', [tongue()])
    save('dorsal_heat_ray', [beam_frame(i) for i in range(FRAMES)], seam_u=True)
    save('dorsal_release', [release_frame(i) for i in range(FRAMES)])


if __name__ == '__main__':
    main()
