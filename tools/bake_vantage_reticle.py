"""Original scope reticle and HUD target glyph, with no game art or model texture inputs."""
from math import cos, radians, sin
from pathlib import Path
from PIL import Image, ImageDraw

GUI = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/textures/gui"


def scope():
    n = 640
    c = n // 2
    im = Image.new("RGBA", (n, n), (16, 22, 24, 255))
    d = ImageDraw.Draw(im)
    for r, rgba in ((311, "#273033"), (307, "#425054"), (302, "#20292c"), (296, "#6a7472"),
                    (294, (20, 36, 33, 200)), (290, (13, 28, 29, 70)), (286, (0, 0, 0, 0))):
        d.ellipse((c-r, c-r, c+r, c+r), fill=rgba)
    glass = (143, 198, 182, 170)
    for angle in range(0, 360, 3):
        a = radians(angle)
        r = 276 if angle % 30 == 0 else 281 if angle % 15 == 0 else 284
        d.line([(c+cos(a)*r, c+sin(a)*r), (c+cos(a)*289, c+sin(a)*289)], fill=glass, width=2)
    dark = (24, 37, 39, 218)
    for side in (-1, 1):
        d.line((c+side*12, c, c+side*219, c), fill=dark, width=2)
        d.line((c+side*219, c, c+side*284, c), fill=dark, width=5)
        for t in range(1, 12):
            x = c+side*t*17
            h = 5 if t % 2 else 9
            d.line((x, c-h, x, c+h), fill=dark, width=2)
    d.line((c, c+10, c, c+120), fill=dark, width=2)
    for i in range(1, 6):
        d.line((c-i*3, c+i*19, c+i*3, c+i*19), fill=dark, width=2)
    d.line([(c-6, c+5), (c, c-1), (c+6, c+5)], fill=(255, 165, 68, 255), width=3)
    im.save(GUI/"vantage_scope.png")


def mark():
    im = Image.new("RGBA", (48, 48))
    d = ImageDraw.Draw(im)
    outline = [(24, 1), (45, 19), (45, 24), (24, 46), (3, 24), (3, 19)]
    d.polygon(outline, fill=(24, 29, 34, 222), outline="#fff0cb", width=2)
    d.line([(8, 21), (24, 7), (40, 21), (24, 38), (8, 21)], fill="#ffa548", width=3)
    d.line([(15, 22), (24, 15), (33, 22), (24, 28), (15, 22)], fill="#fff3cb", width=2)
    d.ellipse((22, 19, 26, 24), fill="#ffb64f")
    im.save(GUI/"vantage_mark.png")


if __name__ == "__main__":
    scope()
    mark()
