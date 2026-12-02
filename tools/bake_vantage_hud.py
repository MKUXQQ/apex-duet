"""Paint Vantage's HUD symbols and crop EA's Vantage roster portrait for the legend menus."""
import argparse
import io
import math

from PIL import Image

from bake_hud_plates import GUI, Plate, legend
from bake_perk_banner import sheet
from bake_roster_and_shields import fetch

ROSTER_ART = ("https://drop-assets.ea.com/images/6wNJrehz7BfFeKFwWINpCD/"
              "e25ce64fad589ca8fee6e4024119cd92/apex-grid-tile-legends-Vantage.jpg")
WHITE, ICE, GOLD, DARK = "#fbf9ed", "#bed3da", "#ffb660", "#35444d"
OPEN = (0, 0, 0, 0)


def portrait():
    with Image.open(io.BytesIO(fetch(ROSTER_ART))) as src:
        if src.size != (652, 729):
            raise ValueError("Unexpected EA Vantage roster image dimensions")
        src.crop((193, 44, 447, 298)).convert("RGB").resize((160, 160), Image.Resampling.LANCZOS).save(GUI/"vantage.png")


def arc(p, cx, cy, r, a, b, c, w=1.7, sy=1):
    points = []
    for i in range(max(4, round((b-a)/5))+1):
        t = a + (b-a)*i/max(4, round((b-a)/5))
        points.append((cx+math.cos(math.radians(t))*r, cy+math.sin(math.radians(t))*r*sy))
    p.line(points, c, w)


def lens():
    p = Plate(40, 40)
    p.polygon([(4,15),(7.3,10),(13.8,8.6),(17.7,5),(25,5.2),(30.9,9),
               (32.6,12.7),(37,14.8),(35.8,24),(30,25.7),(26.6,30),
               (17.1,31.3),(12.4,27.1),(8,25.9),(4,22)], DARK)
    p.line([(3.8,22),(4,15),(7.5,10),(13.6,8.8)], ICE, 2.1)
    p.line([(30,11),(36.7,14.6),(35.5,21.8)], GOLD, 2.2)
    p.line([(30.7,27.1),(26.7,31.4),(18.4,32.5)], ICE, 1.6)
    for a,b in [(9,81),(102,169),(194,266),(286,352)]:
        arc(p,20.4,19.2,9.9,a,b,WHITE,1.9)
    p.line([(15,19.2),(18.3,19.2)], ICE, 1.35)
    p.line([(22.5,19.2),(25.8,19.2)], ICE, 1.35)
    p.line([(20.4,13.6),(20.4,16.5)], ICE, 1.35)
    p.line([(20.4,21.9),(20.4,24.7)], ICE, 1.35)
    p.polygon([(20.4,17.6),(22,19.2),(20.4,20.8),(18.8,19.2)], GOLD)
    p.line([(4.8,28.8),(4.8,33.3),(10.3,33.3)], GOLD, 1.7)
    return p


def bat():
    p = Plate(40, 40)
    # Fanned wing fingers, two high ears and the scalloped trailing edge break up the silhouette.
    wing=[(19.4,19.1),(16.4,16.9),(14,14.5),(11.3,12.4),(5.5,10.7),(1.2,10.2),
          (4.4,13.1),(7.5,16.8),(9,20.7),(9.7,23.6),(11.8,22.5),(14.3,23.7),
          (15.3,26),(16.9,24.9),(19.1,27.1)]
    rib=[(4.2,11.8),(10.6,15.5),(14.8,19.5),(17,23.3)]
    for sign in (-1,1):
        mirror = lambda pts:[(20+sign*(x-20),y) for x,y in pts]
        p.polygon(mirror(wing), WHITE)
        p.line(mirror(rib),DARK,1.25)
        p.line(mirror([(9.7,15.5),(11.7,20.2)]),DARK,1.05)
        p.line(mirror([(4.1,14.5),(7,19),(7.7,22.2)]),ICE,1.15)
    p.polygon([(17.8,18),(17,11),(18.6,11.7),(20.1,15.2),(21.7,12.4),(23.4,10.8),
               (22.5,18.6),(23.7,21),(22.4,23.6),(21,26.5),(19.5,31.3),(18.1,26.7),
               (17.6,23.8),(16.6,21.1)], WHITE)
    p.line([(17.9,19.3),(19,20)], DARK, 1.25)
    p.line([(22,19.3),(20.9,20)], DARK, 1.25)
    p.line([(7.5,27),(10.5,30.2),(13.4,30.2)], GOLD,1.8)
    p.line([(29.3,27),(27.3,31),(23.7,33.4)], GOLD,1.8)
    return p


def mark():
    p=Plate(40,40)
    p.line([(3,15),(3,8),(9.7,8)],GOLD,1.85)
    p.line([(30.2,31.6),(37,31.6),(37,24.5)],GOLD,1.85)
    p.polygon([(2.5,26.6),(7,25),(9.2,21.8),(16,20.1),(19.7,16.5),(24.4,15.1),
               (26.4,14.5),(27.4,12.4),(34.1,10.3),(35.9,9.7),(37,11.2),(35,12.9),
               (29.1,14.7),(27.8,16.5),(23.5,18),(21.3,20.7),(17.4,22.4),(15.1,22.8),
               (13.4,25.7),(11.1,25.8),(11.2,24.3),(9.1,25.1),(5.5,29.5),(3.4,29.9)],WHITE)
    p.polygon([(13.2,18.7),(13,17.2),(16.5,15.4),(17.6,15.9),(20.5,14.4),(21.2,13),
               (24.1,12),(25.3,13.8),(22.8,15.4),(21.9,15.2),(16.6,17.7),(16,18.8)],ICE)
    p.line([(13,23.1),(15.9,22.2),(15.4,24.2),(13.8,25.2)], ICE,1.1)
    p.line([(26.1,21.4),(30,20),(32.7,21.5)],GOLD,1.3)
    return p


def perk(i):
    p=Plate(40,40)
    if i==0:
        for a,b in [(-65,-12),(13,62),(114,168),(194,248)]:
            arc(p,20,20,15,a,b,WHITE,2)
        for a,b in [(13,68),(123,167),(193,244)]:
            arc(p,20,20,10.6,a,b,ICE,1.35)
        p.polygon([(20,20),(29.1,9.3),(31.3,12.5),(25.4,19.4)],WHITE)
        p.polygon([(19.7,16.9),(22.1,19.8),(20,22.8),(17.5,20)],WHITE)
        p.line([(7,28.5),(10.8,27.4),(12.2,29.3)],WHITE,1.5)
    elif i==1:
        for a,b in [(-76,-6),(14,83),(106,165),(184,243)]:
            arc(p,22.8,17.2,11.6,a,b,WHITE,2.15)
        p.line([(22.8,3),(22.8,10.4)],WHITE,1.5)
        p.line([(29.5,17.2),(37.5,17.2)],WHITE,1.5)
        p.polygon([(23.6,14.4),(24.1,16.6),(23.5,19),(16,26.5),
                   (12.9,23.3),(20.5,15.8)],WHITE)
        p.line([(15.1,27.8),(8,34.8)],WHITE,2)
        p.line([(11.3,24.1),(5.4,29.8)],ICE,1.6)
    elif i==2:
        p.line([(4,17),(4,7),(13.2,7)],WHITE,2)
        p.line([(35.6,23),(35.6,33),(26.5,33)],WHITE,2)
        for x,y,r in [(12,22,28),(22.5,12,-18)]:
            def t(pts):
                c,s=math.cos(math.radians(r)),math.sin(math.radians(r))
                return [(x+px*c-py*s,y+px*s+py*c) for px,py in pts]
            p.polygon(t([(-2.5,-5),(-1,-6),(1.8,-5.7),(3,-3.2),(2.8,.8),(1.2,2.6),
                         (-1,2.5),(-2.3,.4)]),WHITE)
            p.polygon(t([(-.8,3.7),(1.3,3.9),(1.9,6.2),(.5,8.6),(-1.4,7.4),(-1.7,5.2)]),ICE)
        p.line([(25.2,27.1),(27.4,24.4),(30.1,24.5)],ICE,1.4)
    else:
        p.polygon([(20,3.2),(33.8,9.3),(31.9,23.3),(27.3,29.8),(20,35.8),
                   (12.7,29.8),(8.1,23.3),(6.2,9.3)],WHITE)
        p.polygon([(20,7.1),(30,11.4),(28.4,22.3),(24.5,27.5),(20,31.4),
                   (15.5,27.5),(11.6,22.3),(10,11.4)],OPEN)
        arc(p,20,18.8,5.7,0,360,ICE,1.55)
        for path in [[(12.3,18.8),(16.5,18.8)],[(23.5,18.8),(27.7,18.8)],
                     [(20,11.1),(20,15.3)],[(20,22.3),(20,26.5)]]:
            p.line(path,WHITE,1.55)
    return p


def talents(icons):
    with Image.open(GUI/"hud_talents.png") as original:
        out=original.convert("RGBA")
    cell=out.height
    for i,symbol in enumerate(icons):
        alpha=symbol.image.getchannel("A").resize((cell,cell),Image.Resampling.LANCZOS)
        tint=(116,205,255) if i<2 else (220,163,255)
        glyph=Image.new("RGBA",(cell,cell),tint+(0,))
        glyph.putalpha(alpha)
        out.paste(glyph,((i+3)*cell,0))
    out.save(GUI/"hud_talents_vantage.png",optimize=True)


if __name__=="__main__":
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--refresh-portrait",action="store_true",help="download EA's roster source again")
    if cli.parse_args().refresh_portrait or not (GUI/"vantage.png").exists():
        portrait()
    legend("vantage.png","evo_plate_vantage.png",(8,7,155,151),(.51,.37))
    for name,icon in [("lens",lens()),("tactical",bat()),("ultimate",mark())]:
        icon.save("vantage_"+name+".png")
    icons=[perk(i) for i in range(4)]
    sheet("perk_icons_vantage.png",[icons])
    talents(icons)
