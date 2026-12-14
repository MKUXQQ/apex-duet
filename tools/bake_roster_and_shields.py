"""Crop EA's legend portraits for the selector and draw both shield consumable sprites."""
import io
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urlparse
from urllib.request import Request, urlopen

from PIL import Image, ImageDraw, ImageOps

TEXTURES = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/textures"
HUB = "https://www.ea.com/games/apex-legends/apex-legends/characters-hub"
# Aim point, vertical crop start and crop width in hundredths of the original square artwork.
ROSTER = [
    ("Bangalore", 48, 7, 36), ("Revenant", 48, 3, 35), ("Fuse", 41, 6, 39),
    ("MadMaggie", 49, 7, 34), ("Ballistic", 73, 6, 40), ("Pathfinder", 54, 11, 42),
    ("Wraith", 57, 3, 35), ("Octane", 52, 8, 36), ("Horizon", 40, 6, 39),
    ("Ash", 47, 0, 34), ("Alter", 50, 17, 39), ("Axle", 45, 0, 34),
    ("Bloodhound", 53, 5, 39), ("Crypto", 46, 10, 36), ("Valkyrie", 51, 4, 39),
    ("Seer", 49, 4, 42), ("Vantage", 49, 6, 39), ("Sparrow", 46, 1, 35),
    ("Gibraltar", 44, 4, 42), ("Lifeline", 55, 28, 43), ("Mirage", 55, 7, 37),
    ("Loba", 45, 7, 37), ("Newcastle", 42, 6, 40), ("Conduit", 49, 7, 39),
    ("Caustic", 51, 7, 36), ("Wattson", 55, 6, 35), ("Rampart", 36, 8, 35),
    ("Catalyst", 45, 6, 37),
]


class RosterHTML(HTMLParser):
    def __init__(self):
        super().__init__()
        self.art = {}

    def handle_starttag(self, tag, attrs):
        if tag != "img":
            return
        src = dict(attrs).get("src", "")
        url = urlparse(src)
        stem = Path(url.path).stem.lower()
        if url.hostname == "drop-assets.ea.com" and stem.startswith("apex-grid-tile-legends-"):
            self.art[stem.removeprefix("apex-grid-tile-legends-")] = src


def fetch(url):
    with urlopen(Request(url, headers={"User-Agent": "Mozilla/5.0"}), timeout=18) as response:
        return response.read()


def roster():
    parser = RosterHTML()
    for page in (HUB, HUB + "?page=2"):
        parser.feed(fetch(page).decode("utf-8"))
    atlas = Image.new("RGB", (448, 256), (36, 36, 36))
    for index, (name, x, y, size) in enumerate(ROSTER):
        if name == "MadMaggie":
            with Image.open(TEXTURES / "gui/mad_maggie.png") as original:
                tile = original.convert("RGB").resize((64, 64), Image.Resampling.LANCZOS)
        else:
            with Image.open(io.BytesIO(fetch(parser.art[name.lower()]))) as original:
                w, h = original.size
                box = (round((x - size/2)*w/100), round(y*h/100),
                       round((x + size/2)*w/100), round((y + size)*h/100))
                crop = original.crop(box)
                if name == "Pathfinder":
                    # Keep the official Pathfinder artwork in color for the hero's own screens.
                    pathfinder = crop.convert("RGBA").resize((512, 512), Image.Resampling.LANCZOS)
                    pathfinder.save(TEXTURES / "gui/pathfinder_portrait.png", optimize=True)
                    tile_rgba = crop.convert("RGBA").resize((64, 64), Image.Resampling.LANCZOS)
                    tile_bg = Image.new("RGBA", tile_rgba.size, (36, 36, 36, 255))
                    tile_bg.alpha_composite(tile_rgba)
                    tile = tile_bg.convert("RGB")
                else:
                    gray = ImageOps.autocontrast(crop.convert("L"), cutoff=(1, 1.5))
                    tile = ImageOps.colorize(gray, (36, 36, 36), (209, 209, 209), mid=(113, 113, 113))
                    tile = tile.resize((64,64), Image.Resampling.LANCZOS)
        atlas.paste(tile, ((index % 7)*64, (index // 7)*64))
    atlas.save(TEXTURES / "gui/legend_roster.png")


def pathfinder_only():
    """Refresh only Pathfinder's color portrait and roster tile from EA's official hub."""
    parser = RosterHTML()
    for page in (HUB, HUB + "?page=2"):
        parser.feed(fetch(page).decode("utf-8"))
    index, (name, x, y, size) = next(
        (index, item) for index, item in enumerate(ROSTER) if item[0] == "Pathfinder"
    )
    with Image.open(io.BytesIO(fetch(parser.art[name.lower()]))) as original:
        w, h = original.size
        box = (round((x - size/2)*w/100), round(y*h/100),
               round((x + size/2)*w/100), round((y + size)*h/100))
        crop = original.crop(box)
        portrait = crop.convert("RGBA").resize((512, 512), Image.Resampling.LANCZOS)
        portrait.save(TEXTURES / "gui/pathfinder_portrait.png", optimize=True)
        tile_rgba = crop.convert("RGBA").resize((64, 64), Image.Resampling.LANCZOS)
        tile_bg = Image.new("RGBA", tile_rgba.size, (36, 36, 36, 255))
        tile_bg.alpha_composite(tile_rgba)
        tile = tile_bg.convert("RGB")

    atlas_path = TEXTURES / "gui/legend_roster.png"
    atlas = Image.open(atlas_path).convert("RGB")
    atlas.paste(tile, ((index % 7) * 64, (index // 7) * 64))
    atlas.save(atlas_path)


def recharge(battery):
    sprite = Image.new("RGBA", (32,32))
    d = ImageDraw.Draw(sprite)
    ink, deep, blue, azure, aqua = "#102334", "#163e77", "#2176bd", "#409de4", "#81ddf7"
    metal, highlight, shade = "#b8cdd2", "#eaf4ed", "#658095"
    if battery:
        l, r, cap, base = 8, 23, 4, 28
    else:
        l, r, cap, base = 9, 23, 9, 25
    cx = (l+r)//2
    d.rectangle((l,cap,r,base-2), fill=ink)
    d.ellipse((l,base-5,r,base+1), fill=ink)
    d.ellipse((l+1,base-5,r-1,base-1), fill=shade)
    d.rectangle((l+1,cap,r-1,base-4), fill=deep)
    d.rectangle((l+2,cap+1,cx+1,base-5), fill=blue)
    d.rectangle((l+3,cap+2,l+5,base-5), fill=azure)
    d.line((l+3,cap+4,l+3,base-6),fill=aqua)
    d.ellipse((l,cap-3,r,cap+4),fill=ink)
    d.ellipse((l+1,cap-2,r-1,cap+2),fill=metal)
    d.ellipse((l+3,cap-2,r-3,cap+1),fill=highlight)
    d.line((cx-2,cap-1,cx+2,cap-1),fill=shade)
    d.line((l+1,base-3,cx,base-2,r-1,base-3),fill=metal)
    d.line((l+2,cap+5,cx,cap+6,r-2,cap+4),fill="#35648e")
    if battery:
        d.rectangle((l+2,base-11,r-2,base-8),fill=shade)
        d.rectangle((l+3,base-11,cx+1,base-8),fill=metal)
        d.line((l+4,base-10,l+6,base-10),fill=highlight)
        d.rectangle((r-4,cap+5,r-3,base-5),fill=deep)
        d.line((r-3,cap+5,r-3,cap+10),fill=aqua)
        badge_y = cap+7
    else:
        badge_y = cap+6
    d.polygon([(cx-2,badge_y),(cx+3,badge_y-1),(cx+3,badge_y+2),
               (cx,badge_y+5),(cx-2,badge_y+3)],fill=highlight)
    d.line((cx,badge_y+1,cx,badge_y+3),fill=blue)
    sprite = sprite.rotate(-24 if battery else -16, resample=Image.Resampling.NEAREST)
    sprite.save(TEXTURES / "item" / ("shield_battery.png" if battery else "shield_cell.png"))


if __name__ == "__main__":
    recharge(False)
    recharge(True)
    roster()
