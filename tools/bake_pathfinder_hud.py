"""Replace the Maggie portrait in the shared EVO plate with the bundled Pathfinder art."""

from collections import deque
from pathlib import Path

from PIL import Image, ImageChops


ROOT = Path(__file__).resolve().parents[1]
GUI = ROOT / "src/main/resources/assets/apexduet/textures/gui"
PORTRAIT = GUI / "pathfinder.png"
OUTPUT = GUI / "evo_plate_pathfinder.png"


def remove_connected_red_background(image: Image.Image) -> Image.Image:
    image = image.convert("RGBA")
    width, height = image.size
    pixels = image.load()
    seen = bytearray(width * height)
    pending = deque()

    def is_background(x: int, y: int) -> bool:
        red, green, blue, _ = pixels[x, y]
        return red >= 180 and green <= 90 and blue <= 90

    for x in range(width):
        if is_background(x, 0): pending.append((x, 0))
        if is_background(x, height - 1): pending.append((x, height - 1))
    for y in range(height):
        if is_background(0, y): pending.append((0, y))
        if is_background(width - 1, y): pending.append((width - 1, y))

    while pending:
        x, y = pending.pop()
        index = y * width + x
        if seen[index] or not is_background(x, y):
            continue
        seen[index] = 1
        pixels[x, y] = (*pixels[x, y][:3], 0)
        if x: pending.append((x - 1, y))
        if x + 1 < width: pending.append((x + 1, y))
        if y: pending.append((x, y - 1))
        if y + 1 < height: pending.append((x, y + 1))
    return image


def main() -> None:
    plate = Image.open(GUI / "evo_plate.png").convert("RGBA")
    variants = [Image.open(GUI / name).convert("RGBA") for name in
                ("evo_plate_vantage.png", "evo_plate_octane.png")]
    assert plate.size == (512, 132) and all(item.size == plate.size for item in variants)

    # The three plates share the frame; only the embedded portrait area differs.
    replace = ImageChops.lighter(
        ImageChops.difference(plate.convert("RGB"), variants[0].convert("RGB")).convert("L"),
        ImageChops.difference(plate.convert("RGB"), variants[1].convert("RGB")).convert("L"),
    )
    replace = replace.point(lambda value: 255 if value > 12 else 0)
    cleared = plate.copy()
    cleared.putalpha(ImageChops.subtract(cleared.getchannel("A"), replace))

    art = remove_connected_red_background(Image.open(PORTRAIT))
    bounds = art.getchannel("A").getbbox()
    assert bounds is not None
    art = art.crop(bounds)
    art.thumbnail((122, 118), Image.Resampling.LANCZOS)
    cleared.alpha_composite(art, (48, 13))
    cleared.save(OUTPUT)

    check = Image.open(OUTPUT).convert("RGBA")
    assert check.size == (512, 132) and check.getchannel("A").getbbox() is not None
    print(f"Wrote {OUTPUT.relative_to(ROOT)} ({check.width}x{check.height})")


if __name__ == "__main__":
    main()
