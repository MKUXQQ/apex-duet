"""Measure the exposed blade pixels with the exact same arm pose, camera and depth buffer."""
import json
import io
import subprocess
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import video_kogitsune as movie


def visible(scene, track, idx, i):
    class NoDraw:
        def render(self, *args, **kwargs): pass
    blades = scene.geo[:2]
    original = scene.effects
    try:
        scene.effects = lambda *args: []
        full = scene.render(track, idx, i)
        scene.geo[:2] = [NoDraw(), NoDraw()]
        empty = scene.render(track, idx, i)
        delta = np.abs(np.asarray(full, dtype=int) - np.asarray(empty, dtype=int)).max(axis=2)
        mask = delta >= 3
        ys,xs = np.where(mask)
        assert len(ys)
        return full, {
            "visible_pixels": int(mask.sum()),
            "frame_coverage": float(mask.mean()),
            "bounds": [int(xs.min()), int(ys.min()), int(xs.max()), int(ys.max())],
        }
    finally:
        scene.geo[:2] = blades
        scene.effects = original


def main():
    import argparse
    p=argparse.ArgumentParser(); p.add_argument("label"); a=p.parse_args()
    dest=movie.PREVIEW/'regrip'; dest.mkdir(exist_ok=True)
    tracks=movie.poses(); scene=movie.Scene(); out={}
    for name,idx,t in [('idle',1,.30),('inspect',5,2.10)]:
        i=round(t*movie.FPS)
        full,metrics=visible(scene,tracks[idx],idx,i)
        beauty=scene.render(tracks[idx],idx,i)
        beauty.save(dest/f'{a.label}-{name}.png')
        out[name]=metrics
    print(out)
    (dest/f'{a.label}-coverage.json').write_text(json.dumps(out,indent=2),encoding='utf8')
    if a.label!='2.10':
        # Photos are shown at identical scale and camera FOV. Metrics omit FX to measure the blades themselves.
        archived=movie.ROOT/'Valorant-Kogitsune-First-Person-2.10.mp4'
        def archive_frame(t):
            args=['D:/video_work/ffmpeg.exe','-v','error','-ss',str(t),'-i',str(archived),
                  '-frames:v','1','-f','image2pipe','-c:v','png','pipe:1']
            im=Image.open(io.BytesIO(subprocess.check_output(args))).convert('RGB')
            with Image.open(movie.PREVIEW/'final-form'/'2.10-idle.png') as background:
                # The 2.10 MP4 has permanent titles. Use the same empty background only in the title/border regions.
                im.paste(background.crop((0,0,im.width,110)),(0,0))
                im.paste(background.crop((0,im.height-3,im.width,im.height)),(0,im.height-3))
            return im
        # Old Java sampler's clip counts: 37,20,54,66,61,139 frames at 30 fps.
        archived_frames={'idle':archive_frame(46/30),'inspect':archive_frame(301/30)}
        canvas=Image.new('RGB',(1280,858),'#171d20')
        d=ImageDraw.Draw(canvas); large=ImageFont.truetype("msyhbd.ttc",25)
        caption=ImageFont.truetype("msyh.ttc",16)
        d.text((20,10),'稚狐夜刃  /  第一人称前后对照',font=large,fill='#f4f0e9')
        d.text((1260,20),'70° 垂直视场角    ·    同比例画面',font=caption,fill='#c2c9c8',anchor='ra')
        for col,(tag,caption_text) in enumerate([('2.10','旧版'),(a.label,'最终升级形态')]):
            x=col*640
            for row,(name,action) in enumerate([('idle','持刀'),('inspect','检视')]):
                y=50+row*400
                im=archived_frames[name] if tag=='2.10' else Image.open(dest/f'{tag}-{name}.png')
                canvas.paste(im.resize((640,360),Image.Resampling.LANCZOS),(x,y+38))
                d.text((x+20,y+5),f'{caption_text}   /   {action}',font=caption,fill='#ecedeb')
        canvas.save(dest/'2.10-current-visibility-comparison.jpg',quality=95)


if __name__ == '__main__': main()
