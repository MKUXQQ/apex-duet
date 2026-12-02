"""Render all ten Veloform retail inspection tracks from their shipping assets, with chaptered audio."""
import argparse
import hashlib
import io
import json
import math
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT=Path(__file__).resolve().parents[2]
STAGE=ROOT/'CAR-Checks/heirloom-motion/duet210'
sys.path.insert(0,str(ROOT/'CAR-Checks/valorant-fox/preview/deps'))
import moderngl as gl
import video_bat29 as helper
from bake_octane_pov import matrices

W,H,FPS=800,450,30
LABELS=('基础检视','双刀花式检视','饮瓶','击杀后饮瓶','寿司 · 正面','寿司 · 角度二','寿司 · 角度三','寿司 · 艾许','寿司 · 探路者','寿司 · 亡灵')
SOUND=('basic','ben','bottle','bottle','sushi_1','sushi_2','sushi_3','sushi_robot','sushi_robot','sushi_robot')
PIECES=(('blade','finish'),('blade','finish'),('duet_cider_bottle','duet_cider'),('duet_cider_cap','duet_cider'),
        ('duet_chopstick_left','duet_chopsticks'),('duet_chopstick_right','duet_chopsticks'),('duet_sushi','duet_sushi'))
ASSETS=ROOT/'fabric-26.3/src/main/resources/assets/apexduet'
MESH_DT=np.dtype([('v','>f4',(8,)),('lit','u1')])


class Assets:
    def __init__(self,jar):
        self.z=zipfile.ZipFile(jar) if jar else None
        self.digests={}
    def read(self,path):
        key='assets/apexduet/'+path
        raw=self.z.read(key) if self.z else (ASSETS/path).read_bytes()
        self.digests[key]=hashlib.sha256(raw).hexdigest()
        return raw


class Renderer(helper.Render):
    def __init__(self,a):
        self.ctx=c=gl.create_standalone_context()
        self.fbo=c.simple_framebuffer((W,H),components=3);self.fbo.use();c.enable(gl.DEPTH_TEST)
        self.shader=s=c.program(vertex_shader="""#version 330
            in vec3 pos; in vec2 uv; in vec4 normal_lit;
            uniform mat4 transform; uniform vec2 lens;
            out vec2 tc; out float shade;
            void main(){vec4 p=transform*vec4(pos,1.);
                gl_Position=vec4(p.x*lens.x,p.y*lens.y,-1.0023*p.z-.0921,-p.z);
                tc=uv; vec3 n=normalize(mat3(transform)*normal_lit.xyz);
                shade=mix(.79+.21*abs(dot(n,vec3(-.3,.55,.77))),1.,normal_lit.w);}""",
            fragment_shader="""#version 330
            uniform sampler2D im; in vec2 tc; in float shade; out vec4 frag;
            void main(){vec4 c=texture(im,tc);if(c.a<.25)discard;frag=vec4(c.rgb*shade,1.);}""")
        tan=math.tan(math.radians(35));s['lens'].value=(H/W/tan,1/tan)
        self.mesh={}
        for name,texture in dict.fromkeys(PIECES):
            geo=a.read('geometry/'+name+'.bin');magic,n=struct.unpack('>II',geo[:8]);assert magic==0x44554554
            arr=np.frombuffer(geo[8:],dtype=MESH_DT).reshape(-1,4);assert len(arr)*4==n
            tri=arr[:,[0,1,2,0,2,3]].reshape(-1,3)
            v=tri['v'].astype('f4')
            if name=='blade':v[:,:,:3]*=.91
            good=np.linalg.norm(np.cross(v[:,1,:3]-v[:,0,:3],v[:,2,:3]-v[:,0,:3]),axis=1)>1e-10
            verts=np.concatenate((v[good],tri['lit'][good][:,:,None]),axis=2).astype('f4')
            tex=np.asarray(Image.open(io.BytesIO(a.read('textures/item/'+texture+'.png'))).convert('RGBA'))
            buf=c.buffer(verts.tobytes());self.mesh[name]=self.vao(buf),self.texture(tex),buf
        self.arm_buffer=c.buffer(reserve=72*36);self.arm=self.vao(self.arm_buffer);self.skin=self.texture(helper.pov.skin)
        self.eye=np.eye(4,dtype='f4').tobytes()

    def frame(self,row):
        self.fbo.clear(.20,.25,.28)
        self.fbo.clear(.24,.285,.27,viewport=(0,0,W,H//2))
        stack=[]
        def collect(i,d,xyz,t,uv,lit):stack.append(self.vertices(xyz,uv,lit))
        old=helper.pov.raster;helper.pov.raster=collect
        try:
            for s in (0,1):helper.pov.arm(None,None,row[3*s:3*s+3],1 if s==0 else -1)
        finally:helper.pov.raster=old
        self.skin.use();self.shader['transform'].write(self.eye);self.arm_buffer.write(np.concatenate(stack).tobytes())
        self.arm.render()
        for j,(name,_) in enumerate(PIECES):
            g=6+j*7
            if row[g+1] < -2.0:continue
            m=matrices(row[g:g+3],row[g+3:g+7])[0]
            vao,tex,_=self.mesh[name];tex.use();self.shader['transform'].write(m.T.astype('f4').tobytes());vao.render()
        return Image.frombytes('RGB',(W,H),self.fbo.read(components=3,alignment=1)).transpose(Image.Transpose.FLIP_TOP_BOTTOM)


def load(a):
    f=io.BytesIO(a.read('animations/duet_inspect_retail.bin'))
    assert f.read(8)==struct.pack('>II',0x44495231,10)
    clips=[]
    for _ in LABELS:
        n,fps,s=struct.unpack('>IfI',f.read(12));assert s==55 and fps==FPS
        clips.append(np.frombuffer(f.read(n*s*4),'>f4').reshape(n,s).astype(float))
    assert not f.read(1)
    return clips


def main():
    p=argparse.ArgumentParser();p.add_argument('--jar',type=Path);p.add_argument('--ffmpeg',type=Path,default='D:/video_work/ffmpeg.exe')
    args=p.parse_args();a=Assets(args.jar);clips=load(a);r=Renderer(a)
    registry=json.loads(a.read('sounds.json'))
    for key in dict.fromkeys(SOUND):
        ident='heirloom.blade_retail_'+key
        assert registry[ident]['sounds']==['apexduet:duet_retail/blade_retail_'+key]
    final=ROOT/'Apex-Twin-Blades-Inspects-2.10.mp4'
    total=sum(len(c)-1 for c in clips)
    font=ImageFont.truetype('msyh.ttc',21);small=ImageFont.truetype('msyh.ttc',14)
    sheet=Image.new('RGB',(1000,5*162),'#252c30')
    with tempfile.TemporaryDirectory() as tmp:
        folder=Path(tmp);audio=folder/'joined.f32';metadata=folder/'chapters.txt'
        chapters=[';FFMETADATA1','title=Apex Twin Blades • 10 inspections']
        last=0
        with audio.open('wb') as out:
            for j,(key,clip) in enumerate(zip(SOUND,clips)):
                ogg=a.read('sounds/duet_retail/blade_retail_'+key+'.ogg')
                pcm=subprocess.check_output([str(args.ffmpeg),'-loglevel','error','-i','pipe:0','-ac','1','-ar','48000','-f','f32le','pipe:1'],input=ogg)
                samples=np.frombuffer(pcm,'<f4');duration=(len(clip)-1)*48000//FPS
                assert abs(len(samples)-duration)<=1024 and np.mean(samples*samples)>.000001
                out.write(np.pad(samples,(0,max(0,duration-len(samples))))[:duration].tobytes())
                chapters.extend(['[CHAPTER]','TIMEBASE=1/30','START='+str(last),'END='+str(last+len(clip)-1),'title='+LABELS[j]])
                last+=len(clip)-1
        metadata.write_text('\n'.join(chapters)+'\n',encoding='utf8')
        cmd=[str(args.ffmpeg),'-loglevel','error','-y','-f','rawvideo','-pix_fmt','rgb24','-s',f'{W}x{H+54}',
             '-framerate','30','-i','pipe:0','-f','f32le','-ar','48000','-ac','1','-i',str(audio),'-i',str(metadata),
             '-map','0:v','-map','1:a','-map_metadata','2','-map_chapters','2','-c:v','libx264','-crf','18',
             '-preset','veryfast','-pix_fmt','yuv420p','-c:a','aac','-b:a','160k','-movflags','+faststart',str(final)]
        elapsed=0
        with subprocess.Popen(cmd,stdin=subprocess.PIPE) as enc:
            for j,(clip,label) in enumerate(zip(clips,LABELS)):
                footer=Image.new('RGB',(W,54),'#1b252a');d=ImageDraw.Draw(footer)
                d.text((16,10),f'{j+1:02d}   {label}',font=font,fill='#f4eee2')
                d.text((W-17,18),'APEX 双刀   /   原速检视   /   离线预览',font=small,anchor='ra',fill='#c6d4d0')
                for k,row in enumerate(clip[:-1]):
                    img=r.frame(row)
                    board=Image.new('RGB',(W,H+54));board.paste(img);board.paste(footer,(0,H))
                    ImageDraw.Draw(board).rectangle((0,H,(k+1)*W/(len(clip)-1),H+1),fill='#e7bf84')
                    enc.stdin.write(board.tobytes());elapsed+=1
                    for col,phase in enumerate((.32,.65)):
                        if k==int((len(clip)-1)*phase) and j in (0,2,4,7,9):
                            ix=(0,2,4,7,9).index(j)
                            snap=board.resize((250,158));sheet.paste(snap,((2*col)*250,ix*162))
                    for col,phase in enumerate((.46,.80)):
                        if k==int((len(clip)-1)*phase) and j in (0,2,4,7,9):
                            ix=(0,2,4,7,9).index(j)
                            snap=board.resize((250,158));sheet.paste(snap,((2*col+1)*250,ix*162))
                print(f'{j+1:02d}/10: {len(clip)-1} frames',flush=True)
            enc.stdin.close();assert enc.wait()==0
        assert elapsed==total
    sheet.save(STAGE/'duet-preview-contact.jpg',quality=94)
    (STAGE/'duet-preview-assets.json').write_text(json.dumps(a.digests,indent=2),encoding='utf8')
    print(f'{elapsed/FPS:.3f} seconds, {elapsed} frames, 10 chapters -> {final.name}')


if __name__=='__main__':main()
