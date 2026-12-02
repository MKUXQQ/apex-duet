"""Generate the one RGBA edge mask used by both Octane stim states."""
from math import hypot
from pathlib import Path

from PIL import Image


def smooth(x):
    v = max(0.0, min(1.0, x))
    return v * v * (3 - 2 * v)


def bake():
    texture = Image.new("RGBA", (384, 216))
    pixels = texture.load()
    for y in range(texture.height):
        for x in range(texture.width):
            u = abs(2 * x / (texture.width - 1) - 1)
            v = abs(2 * y / (texture.height - 1) - 1)
            edge = max(u, v)
            corner = smooth((hypot(u, v) - 0.84) / 0.57)
            band = smooth((edge - 0.59) / 0.41)
            weight = 0.63 * band * band + 0.36 * corner
            # Slightly warmer towards the corners, with a softer cool-green inner rim.
            pixels[x, y] = (round(53 + 54 * band), round(222 + 22 * band),
                            round(105 - 41 * band), round(255 * weight))
    out = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/textures/gui/octane_stim_edges.png"
    texture.save(out, optimize=True)


if __name__ == "__main__":
    bake()
