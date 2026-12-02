"""Time-synced official/reconstruction proof for fast flips, inspection and the full attack chain."""
from pathlib import Path
import argparse
import subprocess
from PIL import Image, ImageDraw, ImageFont
from fox_reference_reel import source_frames
import video_kogitsune as preview

ROOT=preview.ROOT
FPS=60
ORIGINS={0:.625,1:1.55,2:11.82,3:13.68,4:7.5,5:2.86,6:15.8}
# Exact, absolute source frames; reconstruction is sampled with no time warping.
PANELS=[
    (0,47,"右刀起翻"),(0,53,"刀尖经过手下"),(0,61,"左刀跟进"),(0,75,"握回双刀"),
    (5,192,"检视交刃"),(5,225,"平展"),(5,268,"雾覆刀身"),(5,307,"红线复燃"),
    (5,379,"松掌回旋"),(5,389,"掌下交接"),(5,396,"回收"),(5,407,"重新握住"),
    (6,962,"三连：斜斩"),(6,992,"三连：横扫"),(6,1020,"三连：短刺"),(6,1073,"三连：收刀")]
SLOW_SEGMENTS=[(0,40,79,"出鞘／掌下转刀"),(5,184,225,"检视／双刀展平"),
               (5,266,319,"检视／掠刃复燃"),(5,369,405,"检视／翻回接刀"),
               (6,953,1088,"三连击／短刺收刀")]

def local_idx(tracks,clip,n):
    # Resolve the half-frame draw origin once; rounding each delta repeats alternate frames.
    origin_frame=int(FPS*ORIGINS[clip]+.5)
    return max(0,min(len(tracks[clip])-1,n-origin_frame))
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sheet-only',action='store_true',help='Render just the review sheet for quick feedback.')
    args=parser.parse_args()
    rows=preview.poses()
    sc=preview.Scene()
    fnt=ImageFont.truetype("msyh.ttc",23);small=ImageFont.truetype("msyh.ttc",16)
    w,h=384,216
    panels=source_frames([f for _,f,_ in PANELS],384)
    sheet=Image.new("RGB",(w*4,(h*2+58)*4+75),"#121a1d")
    d=ImageDraw.Draw(sheet)
    d.text((16,9),"稚狐夜刃   /   官方逐帧对照",font=fnt,fill="#ffead9")
    d.text((16,45),"每格上排 Riot 二级演示，下排模组离线画面；秒数为官方原片时间。",font=small,fill="#d0d7d5")
    for i,(clip,n,title) in enumerate(PANELS):
        idx=local_idx(rows,clip,n);x,y=i%4*w,75+i//4*(h*2+58)
        d.text((x+8,y+7),title,font=small,fill="#fff3e4")
        d.text((x+w-7,y+9),f"{n/FPS:.3f} s",font=small,fill="#edb6a2",anchor="ra")
        sheet.paste(panels[n],(x,y+34))
        sheet.paste(sc.render(rows[clip],clip,idx).resize((w,h),Image.Resampling.LANCZOS),(x,y+34+h))
    sheet.save(ROOT/"Valorant-Kogitsune-2.12-Frame-Comparison.jpg",quality=91,optimize=True)
    if args.sheet_only:return
    dst=ROOT/"Valorant-Kogitsune-2.12-Flip-Comparison.mp4"
    width,height=1280,420
    requested=[n for _,lo,hi,_ in SLOW_SEGMENTS for n in range(lo,hi+1)]
    src=source_frames(requested,640)
    cmd=["D:/video_work/ffmpeg.exe","-hide_banner","-loglevel","error","-y","-f","rawvideo","-pix_fmt","rgb24","-s",f"{width}x{height}","-framerate","30","-i","pipe:0","-an","-c:v","libx264","-preset","veryfast","-crf","17","-pix_fmt","yuv420p","-movflags","+faststart",str(dst)]
    with subprocess.Popen(cmd,stdin=subprocess.PIPE) as enc:
        for clip,lo,hi,title in SLOW_SEGMENTS:
            for n in range(lo,hi+1):
                i=local_idx(rows,clip,n)
                frame=Image.new("RGB",(width,height),"#13191e");d=ImageDraw.Draw(frame)
                d.text((14,10),f"RIOT  /  {n/FPS:.3f} s",font=small,fill="#e2e3de")
                d.text((652,10),"模组离线画面   /   "+title,font=small,fill="#fff2db")
                d.text((1264,10),"0.5×",font=small,fill="#e2e3de",anchor="ra")
                frame.paste(src[n],(0,43));frame.paste(sc.render(rows[clip],clip,i).resize((640,360),Image.Resampling.LANCZOS),(640,43))
                enc.stdin.write(frame.tobytes())
        enc.stdin.close()
        if enc.wait()!=0:raise RuntimeError("comparison encode failed")
    subprocess.run(["D:/video_work/ffmpeg.exe","-v","error","-i",str(dst),"-f","null","-"],check=True)
    print(dst,len(requested)/30)
if __name__=="__main__":main()
