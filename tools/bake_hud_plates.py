"""Paint the legend HUD frames at double density, using the project's portrait."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageOps

GUI = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/textures/gui"
D = 4


class Plate:
    def __init__(self, w, h):
        self.size = w, h
        self.image = Image.new("RGBA", (w * D, h * D))
        self.draw = ImageDraw.Draw(self.image)

    @staticmethod
    def xy(points):
        return [(round(x * D), round(y * D)) for x, y in points]

    def polygon(self, coords, fill):
        self.draw.polygon(self.xy(coords), fill)

    def line(self, coords, fill, width=1):
        self.draw.line(self.xy(coords), fill, width=max(1, round(width * D)), joint="curve")

    def save(self, name):
        self.image.resize(tuple(i * 2 for i in self.size), Image.Resampling.LANCZOS).save(GUI / name)


def legend(portrait_name="mad_maggie.png", output="evo_plate.png", crop=(20, 11, 148, 151),
           centering=(.55, .34)):
    p = Plate(256, 66)
    body = [(36, 22), (233, 22), (253, 53), (247, 64), (45, 64), (25, 38)]
    p.polygon(body, (22, 23, 27, 204))
    p.polygon([(35, 24), (78, 24), (103, 63), (46, 63), (26, 38)], (47, 45, 42, 225))
    p.line(body + [body[0]], (223, 194, 140, 238), 1)
    p.line([(25, 37), (43, 63), (65, 63)], (224, 161, 72, 249), 3.5)
    p.line([(43, 62), (63, 62)], (255, 219, 153, 236), .8)
    p.line([(226, 63), (246, 63), (250, 56)], (223, 161, 66, 243), 2.5)
    p.line([(233, 24), (251, 51)], (222, 207, 175, 176), .7)
    # Restrict the actual portrait to the narrow angled opening, never to a rectangular card.
    port = [(38, 24), (81, 24), (91, 59), (86, 62), (46, 62), (30, 39)]
    with Image.open(GUI / portrait_name) as source:
        portrait = source.convert("RGBA").crop(crop)
    portrait = ImageOps.fit(portrait, ((92 - 30) * D, (63 - 24) * D),
                            Image.Resampling.LANCZOS, centering=centering)
    full = Image.new("RGBA", p.image.size)
    full.paste(portrait, (30 * D, 24 * D))
    mask = Image.new("L", p.image.size)
    ImageDraw.Draw(mask).polygon(p.xy(port), 255)
    p.image.paste(full, (0, 0), mask)
    p.line([(30, 39), (46, 62), (85, 62)], (239, 187, 108, 230), 1)
    p.line([(83, 24), (93, 58)], (241, 223, 183, 117), .7)
    band = [(37, 4), (158, 4), (171, 24), (29, 24)]
    p.polygon(band, (22, 23, 27, 229))
    p.line(band + [band[0]], (213, 213, 208, 242), 1)
    p.line([(132, 2), (158, 2), (160, 5)], (255, 251, 240, 248), 1.6)
    for x in (159, 188):
        cell = [(x, 3), (x + 28, 3), (x + 41, 24), (x + 13, 24)]
        p.polygon(cell, (31, 30, 30, 211))
        p.line(cell + [cell[0]], (158, 156, 149, 214), 1)
    badge = [(6, 6), (39, 6), (36, 14), (22, 34), (15, 34), (1, 12)]
    p.polygon(badge, (33, 31, 31, 244))
    p.line(badge + [badge[0]], (253, 244, 215, 255), 1.4)
    p.line([(6, 8), (3, 12), (13, 28)], (211, 173, 101, 255), 1.6)
    p.save(output)


def ability(name, w, h, outer, inner, accents):
    p = Plate(w, h)
    p.polygon(outer, (26, 28, 30, 194))
    p.line(outer + [outer[0]], (190, 188, 179, 234), 1)
    p.polygon(inner, (27, 28, 30, 210))
    p.line(inner + [inner[0]], (125, 127, 129, 149), .7)
    for points in accents:
        p.line(points, (249, 207, 126, 255), 2)
    p.save(name)


def talents():
    p = Plate(7 * 16, 16)
    for i in range(7):
        x = i * 16
        c = [(140, 139, 136, 205), (116, 205, 255, 255),
             (220, 163, 255, 255)][0 if i == 0 else 1 if i in (1, 3, 4) else 2]
        def line(points, width=1.6):
            p.line([(x + a, b) for a, b in points], c, width)
        if i == 0:
            line([(3, 3), (13, 13)])
            line([(13, 3), (7.8, 8), (3, 13)])
        elif i in (1, 2):
            line([(8, 1.5), (14.5, 8), (8, 14.5), (1.5, 8), (8, 1.5)], 1)
            line([(5, 8), (11, 8)])
            line([(8, 5), (8, 11)])
        elif i == 3:
            line([(1, 7), (8, 3), (14, 3), (12, 6), (5, 9), (3, 13)])
            line([(2, 11), (6, 10)], 1)
        elif i == 4:
            line([(6, 1), (7, 5), (11, 3), (10, 6), (14, 8), (12, 12),
                  (8, 14), (4, 12), (2, 9), (5, 10), (6, 1)])
        else:
            for xx, half in ([(8, 4)] if i == 5 else [(4.6, 2.4), (11.4, 2.4)]):
                line([(xx, 1), (xx + half, 6), (xx, 13.5), (xx - half, 6), (xx, 1)], 1.4)
                line([(xx - half + .4, 7), (xx + half - .4, 5)], 1)
    p.save("hud_talents.png")


if __name__ == "__main__":
    legend()
    talents()
    ability("tactical_plate.png", 49, 46,
            [(4, 1), (37, 1), (47, 13), (47, 36), (41, 44), (5, 44), (1, 39), (1, 8)],
            [(5, 5), (35, 5), (43, 14), (43, 29), (6, 29)],
            [[(4, 10), (4, 6), (8, 3), (16, 3)], [(32, 43), (41, 43), (45, 38)]])
    ability("ultimate_plate.png", 64, 63,
            [(21, 1), (42, 1), (62, 23), (52, 43), (42, 51), (21, 51), (11, 43), (1, 23)],
            [(22, 5), (41, 5), (57, 24), (48, 40), (39, 46), (24, 46), (15, 40), (6, 24)],
            [[(5, 21), (19, 6)], [(45, 6), (59, 21)]])
