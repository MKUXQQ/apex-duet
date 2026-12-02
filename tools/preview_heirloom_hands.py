"""Render sampled palm and prop tracks against the mod's meshes and the player skin."""
import io, struct
import sys, subprocess
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import preview_octane_pov as pov
from bake_octane_pov import matrices

assets=pov.assets
out=pov.ROOT/'Heirloom-Hands-2.8.png'
def model(name,texture):
    raw=(assets/'geometry'/(name+'.bin')).read_bytes()
    vertices=np.frombuffer(raw[8:],dtype=[('v','>f4',(8,)),('lit','u1')]).reshape(-1,4)
    tris=vertices[:,[0,1,2,0,2,3]].reshape(-1,3)
    a=tris['v'].astype(float)
    valid=np.linalg.norm(np.cross(a[:,1,:3]-a[:,0,:3],a[:,2,:3]-a[:,0,:3]),axis=1)>1e-9
    tex=np.asarray(Image.open(assets/'textures/item'/(texture+'.png')).convert('RGBA'))
    return a[valid],tris['lit'][valid,0].astype(bool),tex
bat=model('grand_slam','grand_slam')
knife=model('blade','finish')
file=io.BytesIO((assets/'animations/heirloom_hands.bin').read_bytes())
assert struct.unpack('>I',file.read(4))[0]==0x48505631
groups=[]
for group in range(6):
    tracks=[]
    for take in range(struct.unpack('>I',file.read(4))[0]):
        frames=struct.unpack('>I',file.read(4))[0]
        stride=13 if group<3 else 20
        tracks.append(np.frombuffer(file.read(4*stride*frames),'>f4').reshape(frames,stride))
    groups.append(tracks)
def render(group,take,phase):
    a=groups[group][take]; row=a[round((len(a)-1)*phase)]
    img=np.zeros((pov.H,pov.W,3),dtype='uint8'); img[:]=[45,57,64];img[pov.H//2:]=[54,64,63]
    depth=np.zeros((pov.H,pov.W))
    for side in (0,1):pov.arm(img,depth,row[3*side:3*side+3],1 if side==0 else -1)
    for part in range(1 if group<3 else 2):
        off=6+7*part
        m=matrices(row[off:off+3],row[off+3:off+7])[0]
        geom,lit,tex=bat if group<3 else knife
        pts=geom[:,:,:3]
        pts=((pts-[.5,5/48,.5])*1.90 if group<3 else pts*.91)@m[:3,:3].T+m[:3,3]
        visible=np.max(-pts[:,:,2],axis=1)>.045
        pov.raster(img,depth,pts[visible],tex,geom[visible,:,3:5],lit[visible])
    return Image.fromarray(img)
def video_frame(i):
    # First show the catches, then a strike, each on its existing game action clock.
    if i<45:
        bat_take=(0,4,min(1,i/(30*1.04)))
        blade_take=(3,4,min(1,i/(30*1.18)))
        label=('棒球棍 · 转棍接回','双刀 · 双抛接回')
    else:
        t=(i-45)/30
        bat_take=(1,0,min(1,t/.69));blade_take=(4,1,min(1,t/1.21))
        label=('棒球棍 · 挥击','双刀 · 连斩')
    board=Image.new('RGB',(pov.W*2,pov.H+32),(24,31,36));d=ImageDraw.Draw(board)
    font=ImageFont.truetype('msyh.ttc',15)
    for j,p in enumerate([bat_take,blade_take]):
        board.paste(render(*p),(j*pov.W,0));d.text((j*pov.W+12,pov.H+4),label[j],font=font,fill='#e1ead8')
    return board.tobytes()
if __name__=='__main__':
    if len(sys.argv)>1:
        from concurrent.futures import ProcessPoolExecutor
        dest=pov.ROOT/'Heirloom-Hands-2.8.mp4'
        with ProcessPoolExecutor(max_workers=6) as pool, subprocess.Popen([sys.argv[1],'-y','-loglevel','error',
                '-f','rawvideo','-pix_fmt','rgb24','-s',f'{pov.W*2}x{pov.H+32}','-framerate','30','-i','-',
                '-c:v','libx264','-crf','18','-pix_fmt','yuv420p','-movflags','+faststart',str(dest)],stdin=subprocess.PIPE) as encoder:
            for buf in pool.map(video_frame,range(85)):encoder.stdin.write(buf)
            encoder.stdin.close();assert encoder.wait()==0
        sys.exit(0)
    board=Image.new('RGB',(3*pov.W,2*(pov.H+36)),(24,31,36))
    draw=ImageDraw.Draw(board);font=ImageFont.truetype('msyh.ttc',16)
    for i,(g,t,u,title) in enumerate([(2,0,.54,'棒球棍 · 双手检视'),(0,4,.63,'棒球棍 · 转棍'),(0,4,.92,'棒球棍 · 接回'),
                                      (5,0,.37,'双刀 · 检视'),(3,4,.56,'双刀 · 双抛'),(3,4,.94,'双刀 · 接回')]):
        x=i%3*pov.W;y=i//3*(pov.H+36);board.paste(render(g,t,u),(x,y))
        draw.text((x+13,y+pov.H+6),title,font=font,fill=(230,234,229))
    board.save(out)
