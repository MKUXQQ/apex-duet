"""Decode Riot's level-two collection reel at its native 60 Hz, and export timecoded contact sheets."""
from pathlib import Path
import subprocess
import sys
from PIL import Image, ImageDraw, ImageFont

ROOT=Path(__file__).resolve().parents[2]
DIR=ROOT/"CAR-Checks/valorant-fox"
OUT=DIR/"preview/regrip"
SOURCES={1:DIR/"audio/riot-kogitsune-level1.mp4",2:DIR/"audio/riot-kogitsune-level2.mp4"}
FPS=60
FFMPEG="D:/video_work/ffmpeg.exe"
def source_frames(frames,width=320,level=2):
    frames=sorted(set(frames))
    if not frames:return {}
    height=width*9//16
    if len(frames)>90:
        out={}
        for start in range(0,len(frames),90):out.update(source_frames(frames[start:start+90],width,level))
        return out
    expr="+".join(f"eq(n\\,{f})" for f in frames)
    cmd=[FFMPEG,"-hide_banner","-loglevel","error","-i",str(SOURCES[level]),"-an","-vf",f"select={expr},scale={width}:{height}:flags=lanczos","-fps_mode","passthrough","-pix_fmt","rgb24","-f","rawvideo","pipe:1"]
    data=subprocess.check_output(cmd)
    block=width*height*3
    assert len(data)==len(frames)*block, (len(data),len(frames)*block)
    return {n:Image.frombytes("RGB",(width,height),data[i*block:(i+1)*block]) for i,n in enumerate(frames)}

def draw_sheets():
    OUT.mkdir(exist_ok=True,parents=True)
    specs={"all-A":range(0,580,15),"all-B":range(580,1161,15),
           "draw":range(37,91,2),"inspect-entry":range(170,227,2),
           "inspect-exit":range(353,407,2),"thrust":range(450,552,3),
           "later-A":range(565,712,4),"later-B":range(888,1150,6),
           "slash-A":range(709,777,2),"slash-B":range(821,893,3)}
    all_frames=source_frames(set(n for ns in specs.values() for n in ns))
    for key,seq in specs.items():
        w,h=240,135;sheet=Image.new("RGB",(w*5,158*((len(seq)+4)//5)),(20,23,25))
        d=ImageDraw.Draw(sheet)
        for i,n in enumerate(seq):
            x,y=i%5*w,i//5*158
            sheet.paste(all_frames[n].resize((w,h),Image.Resampling.LANCZOS),(x,y))
            d.text((x+4,y+h+2),f"{n/FPS:.3f}s    f{n:04d}",fill=(255,246,213))
        sheet.save(OUT/f"riot-{key}.jpg",quality=90)
    motion_frames=list(range(0,804,30))
    motion_images=source_frames(motion_frames,320,level=1)
    w,h=320,204;sheet=Image.new("RGB",(w*4, h*((len(motion_frames)+3)//4)),(20,23,25));d=ImageDraw.Draw(sheet)
    font=ImageFont.truetype("C:/Windows/Fonts/msyh.ttc",15)
    for i,n in enumerate(motion_frames):
        x,y=i%4*w,i//4*h
        sheet.paste(motion_images[n].resize((w,180),Image.Resampling.LANCZOS),(x,y+24))
        d.text((x+8,y+3),f"{n/FPS:.1f}s  f{n:04d}",font=font,fill="#ffffff")
    sheet.save(OUT/"riot-level1-timeline.jpg",quality=92)
    for label,seq in (("draw",range(0,240,6)),("attacks",range(240,480,6)),("late",range(480,804,12))):
        seq=list(seq);images=source_frames(seq,240,level=1)
        w,h=240,159;sheet=Image.new("RGB",(w*5,h*((len(seq)+4)//5)),(20,23,25));d=ImageDraw.Draw(sheet)
        for i,n in enumerate(seq):
            x,y=i%5*w,i//5*h
            sheet.paste(images[n].resize((w,135),Image.Resampling.LANCZOS),(x,y+24))
            d.text((x+6,y+3),f"{n/FPS:.2f}s  f{n:04d}",font=font,fill="#ffffff")
        sheet.save(OUT/f"riot-level1-{label}.jpg",quality=92)
if __name__=="__main__":draw_sheets()
