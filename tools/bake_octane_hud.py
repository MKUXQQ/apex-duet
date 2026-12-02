"""Octane's active EA roster portrait, EVO plate and four upgrade icons."""
from PIL import Image, ImageOps, ImageEnhance, ImageDraw
from pathlib import Path
from bake_hud_plates import GUI,legend
root=Path(__file__).resolve().parents[2]
im=Image.open(root/'CAR-Checks/octane/official/revision/octane.jpg').convert('RGB')
w,h=im.size
portrait=im.crop((int(.34*w),int(.074*h),int(.69*w),int(.074*h+.35*w))).resize((180,180),Image.Resampling.LANCZOS)
portrait=ImageEnhance.Color(ImageEnhance.Brightness(portrait).enhance(1.17)).enhance(1.18)
portrait.save(GUI/'octane.png');legend('octane.png','evo_plate_octane.png',(2,3,177,170),(.5,.44))
icons=[]
for i in range(4):
    im=Image.new('RGBA',(96,96));d=ImageDraw.Draw(im)
    white='#f1f8e9';accent='#acdc68'
    if i==0:
        d.line([(48,9),(76,20),(72,49),(62,67),(48,82),(34,67),(24,49),(20,20),(48,9)],white,6)
        d.line([(32,42),(44,54),(65,30)],accent,7)
    if i==1:
        for dx,dy in [(0,13),(31,-3)]:
            d.ellipse((24+dx,19+dy,36+dx,31+dy),fill=white)
            d.line([(17+dx,45+dy),(29+dx,35+dy),(41+dx,46+dy),(51+dx,43+dy)],white,5)
            d.line([(29+dx,36+dy),(24+dx,53+dy),(12+dx,64+dy)],accent,5)
            d.line([(24+dx,53+dy),(37+dx,56+dy),(41+dx,69+dy)],white,5)
    if i==2:
        d.polygon([(49,79),(16,43),(17,27),(28,17),(40,19),(48,27),(59,18),(70,18),(80,29),(80,43)],outline=white,width=5)
        d.line([(13,49),(34,49),(42,35),(51,61),(60,43),(82,43)],accent,5)
    if i==3:
        for y in [13,35,57]:d.line([(19,y+21),(47,y),(76,y+21)],white if y!=13 else accent,7)
    icons.append(im)
sheet=Image.new('RGBA',(384,96))
for i,ic in enumerate(icons):sheet.paste(ic,(i*96,0))
sheet.save(GUI/'perk_icons_octane.png')
hud=Image.open(GUI/'hud_talents.png').convert('RGBA');cell=hud.height
for i,ic in enumerate(icons):
    layer=Image.new('RGBA',(cell,cell),(116,205,255,0) if i<2 else (220,163,255,0));layer.putalpha(ic.getchannel('A').resize((cell,cell),Image.Resampling.LANCZOS));hud.paste(layer,((i+3)*cell,0))
hud.save(GUI/'hud_talents_octane.png')
