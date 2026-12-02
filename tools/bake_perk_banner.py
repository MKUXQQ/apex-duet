"""Draw the world-space HUD overlay artwork for Maggie's two upgrade tiers."""
from PIL import Image, ImageDraw
from bake_hud_plates import D, GUI, Plate

BLUE = ((23, 29, 36), (31, 53, 77), (76, 133, 182), (65, 168, 247), (152, 220, 255))
PURPLE = ((28, 25, 34), (57, 42, 78), (122, 90, 166), (174, 119, 238), (232, 193, 255))
AMBER = ((31, 29, 30), (76, 65, 63), (151, 112, 78), (251, 152, 63), (255, 210, 139))


def mix(a, b, amount):
    return tuple(round(k + (m - k) * amount) for k, m in zip(a, b))


def wing(palette):
    p = Plate(220, 72)
    outer, middle, inner, rim, glint = palette
    shape = [(1.4, 1.5), (188, 1.5), (180, 15), (210.5, 69.7),
             (2.6, 69.7), (.7, 67.9), (.7, 2.4)]
    mask = Image.new("L", p.image.size)
    ImageDraw.Draw(mask).polygon(p.xy(shape), 255)
    fill = Image.new("RGBA", p.image.size)
    ink = ImageDraw.Draw(fill)
    for x in range(fill.width):
        t = min(x / (207 * D), 1)
        if t < .51:
            color = mix(outer, middle, t / .51)
        else:
            color = mix(middle, inner, (t - .51) / .49)
        ink.line([(x, 0), (x, fill.height)], (*color, round(218 + t * 23)))
    p.image.paste(fill, (0, 0), mask)
    p.line(shape + [shape[0]], (*rim, 230), 1.35)
    p.line([(2.1, 3.2), (185.4, 3.2)], (*glint, 155), .55)
    p.line([(2, 68.2), (207.7, 68.2)], (*glint, 125), .55)
    p.line([(186.2, 1.8), (178.6, 15), (208.9, 69.6)], (*rim, 255), 2)
    p.line([(185.3, 2), (177.8, 15), (207.7, 69.1)], (*glint, 215), .55)
    for y in (27, 37):
        x = 180 + (y - 15) * .555
        p.line([(x - .5, y), (x + 1.8, y + 4.1)], (16, 21, 28, 255), 2.4)
    p.line([(1.4, 6), (1.4, 2.2), (16.6, 2.2)], (*glint, 245), 1)
    p.line([(1.4, 63.2), (1.4, 67.6), (3.1, 69), (13, 69)], (*glint, 213), .75)
    return p


def armor(p, palette):
    base, light = palette[3], palette[4]
    shadow = mix(palette[1], palette[2], .5)
    dark = mix(palette[0], palette[1], .8)

    def mirror(points):
        return [(88 - x, y) for x, y in points]

    # The shoulders sit clear of the torso; the negative space reads at HUD scale.
    shoulder = [(26.8, 32.9), (30.2, 28.4), (35.5, 26.8), (34, 31.2),
                (30.8, 33.8), (27.1, 34.1)]
    strap = [(36, 26.9), (39.1, 27.8), (38.7, 31.8), (35.6, 34.4), (34.3, 32.6)]
    for part, color in ((shoulder, base), (strap, light)):
        p.polygon(part, (*color, 255))
        p.polygon(mirror(part), (*color, 255))
    torso = [(35.4, 33.6), (39.1, 30.4), (49, 30.4), (52.6, 33.6), (52.1, 40.5),
             (49.4, 46.3), (44, 49.1), (38.6, 46.3), (35.9, 40.5)]
    p.polygon(torso, (*base, 255))
    p.line([(39.8, 30.7), (39.6, 33.5), (44, 35.4), (48.4, 33.5), (48.2, 30.7)],
           (*shadow, 255), 1.1)
    p.polygon([(44.5, 36.4), (41, 40.9), (43.2, 41), (43.3, 44.3), (47, 39.3),
               (44.6, 39.1)], (*dark, 255))
    panel = [(36.8, 42.3), (39.8, 46.7), (39.5, 51.1), (37.1, 49.6)]
    for pts in (panel, mirror(panel)):
        p.polygon(pts, (*base, 255))
    for y in (47.8, 51.1, 54.3):
        p.polygon([(39.6, y - 1), (44, y + .75), (48.4, y - 1), (48, y + 1.3),
                   (44, y + 3.2), (40, y + 1.3)], (*base, 255))


def badge(palette, hovered):
    p = Plate(88, 72)
    base, light = palette[3], palette[4]
    left = [(13.4, 1), (4.5, 15), (35.7, 70.3)]
    right = [(88 - x, y) for x, y in left]
    shape = [left[0], right[0], right[1], right[2], left[2], left[1]]
    p.polygon(shape, (*mix(palette[0], palette[1], .65), 250))
    p.polygon([(16, 3.6), (71.8, 3.6), (79.3, 15.2), (51, 66.9),
               (37, 66.9), (8.7, 15.2)], (*mix(palette[0], palette[1], .35), 253))
    p.line(shape + [shape[0]], (*base, 251), 1.75)
    p.line([(14.4, 2.3), (73.3, 2.3)], (*light, 244), 1)
    for i, edge in enumerate((left, right), 1):
        line, highlight = AMBER[3:5] if i == hovered else (base, light)
        p.line(edge, (*line, 255), 2.5)
        p.line([(edge[0][0], 1.25), edge[1], (edge[2][0], 70.1)], (*highlight, 227), .65)
    p.line([(36.8, 69.6), (51.2, 69.6)], (*light, 225), 1.25)
    armor(p, palette)
    return p


WHITE = (245, 248, 249, 255)
ICE = (202, 217, 227, 255)


def icon(index):
    p = Plate(40, 40)
    if index == 0:
        p.polygon([(4.5, 16.3), (12, 12.3), (20, 12.3), (22, 9), (33.8, 9),
                   (36.2, 11.3), (34, 15.7), (24.6, 15.7), (21.5, 19.5),
                   (17, 20), (13.8, 28.5), (8.7, 28.5), (11.3, 19.2), (5.1, 19.2)], WHITE)
        p.line([(23.5, 17.5), (21, 22.9), (16.1, 22.9)], ICE, 1.65)
        p.line([(3.6, 11.9), (9, 9.5), (15.3, 9.5)], ICE, 1.7)
        p.line([(2.2, 25), (8, 25)], WHITE, 1.65)
        p.line([(2, 29), (6.7, 29)], ICE, 1.4)
        p.polygon([(20.9, 25), (27.3, 25), (32, 29), (22.3, 35), (24.8, 29)], WHITE)
        p.line([(33.1, 25.7), (36, 28.7), (30.2, 32.6)], WHITE, 1.9)
    elif index == 1:
        p.polygon([(4, 13.4), (14.5, 14.5), (8.6, 4.7), (20.6, 12), (20, 4.1),
                   (29, 12.3), (33.2, 17), (35.1, 22.5), (34.2, 28), (30.7, 32.4),
                   (25.5, 35), (19.5, 35), (14.2, 32.5), (9.8, 27.2), (6.7, 22.2),
                   (12.8, 23.7)], WHITE)
        core = [(16.8, 20), (21.5, 16.7), (26.8, 17.3), (30.5, 21.7),
                (30.3, 27), (26, 30.5), (20.5, 30.1), (16.8, 26.4)]
        p.polygon(core, (0, 0, 0, 0))
        p.line([(18.6, 23.7), (22, 19.8), (26, 20.3)], WHITE, 1.65)
        p.polygon([(20.8, 24.4), (24.1, 21.9), (27.4, 24), (26.5, 27.5),
                   (22.4, 28)], ICE)
    else:
        def drill(x, y, scale):
            def pts(points):
                return [(x + i * scale, y + j * scale) for i, j in points]
            p.polygon(pts([(-5.3, 1), (5.3, 1), (7.3, 3.3), (7.3, 8.9),
                           (-7.3, 8.9), (-7.3, 3.3)]), WHITE)
            p.polygon(pts([(-7.3, 10.7), (7.3, 10.7), (6, 15.3),
                           (-3.7, 19), (-6.1, 16)]), WHITE)
            p.polygon(pts([(-4.6, 20.3), (5.3, 16.5), (3.7, 21.5),
                           (-1.8, 24.9)]), WHITE)
            p.polygon(pts([(-2.5, 26.1), (2.8, 22.7), (.2, 30.8)]), ICE)
            p.line(pts([(-4, 4), (2.5, 4)]), (0, 0, 0, 0), 1.45 * scale)
        if index == 2:
            drill(20, 3, 1.1)
            p.line([(9.4, 16.4), (4.3, 20), (8.7, 23.4)], WHITE, 1.8)
            p.line([(30.6, 16.4), (35.7, 20), (31.3, 23.4)], WHITE, 1.8)
        else:
            drill(12.1, 5.5, .89)
            drill(27.8, 5.5, .89)
            p.line([(14.4, 35.4), (20, 32.6), (25.6, 35.4)], ICE, 1.9)
    return p


def sheet(name, cells):
    height, width = len(cells), len(cells[0])
    w, h = cells[0][0].size
    atlas = Image.new("RGBA", (width * w * 2, height * h * 2))
    for y, row in enumerate(cells):
        for x, tile in enumerate(row):
            image = tile.image.resize((w * 2, h * 2), Image.Resampling.LANCZOS)
            atlas.paste(image, (x * w * 2, y * h * 2))
    atlas.save(GUI / name, optimize=True)


if __name__ == "__main__":
    sheet("perk_wings.png", [[wing(p)] for p in (BLUE, PURPLE, AMBER)])
    sheet("perk_badges.png", [[badge(p, i) for i in range(3)] for p in (BLUE, PURPLE)])
    sheet("perk_icons.png", [[icon(i) for i in range(4)]])
