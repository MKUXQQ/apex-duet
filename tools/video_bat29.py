"""Offscreen Grand Slam motion sample; use the clips and sounds from an installed 2.9 jar."""
import argparse
import io
import math
import struct
import subprocess
import tempfile
import zipfile
from pathlib import Path

import moderngl as gl
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from preview_bat29 import model, pov, matrices

W,H=768,420
FPS=30
SEGMENTS=((3,0,0,36,'持棍'),(1,0,0,26,'挥棒'),(3,0,0,14,'持棍'),(2,0,0,150,'双手检视'))

def tracks(z):
    f=io.BytesIO(z.read('assets/apexduet/animations/bat_retail.bin'))
    assert f.read(4)==b'BRT1'
    groups=[]
    for count in (11,12,6,8):
        assert struct.unpack('>I',f.read(4))==(count,)
        group=[]
        for _ in range(count):
            n,fps,s=struct.unpack('>IfI',f.read(12))
            arr=np.frombuffer(f.read(n*s*4),'>f4').reshape(n,s)
            group.append((arr,fps))
        groups.append(group)
    return groups

class Render:
    def __init__(self,z):
        # Use the checked six-pose preview's mesh loader and palm/arm conventions.
        for name in ('geometry/grand_slam.bin','textures/item/grand_slam.png'):
            assert z.read('assets/apexduet/'+name)==(pov.assets/name).read_bytes()
        geom,lit,tex=model('grand_slam','grand_slam')
        self.ctx=c=gl.create_standalone_context()
        self.fbo=c.simple_framebuffer((W,H),components=3)
        self.fbo.use();c.enable(gl.DEPTH_TEST)
        self.shader=s=c.program(vertex_shader="""#version 330
            in vec3 pos; in vec2 uv; in vec4 normal_lit;
            uniform mat4 transform; uniform vec2 lens;
            out vec2 tc; out float shade;
            void main(){
                vec4 p=transform*vec4(pos,1.);
                gl_Position=vec4(p.x*lens.x,p.y*lens.y,-1.0023*p.z-.0921,-p.z);
                tc=uv; vec3 n=normalize(mat3(transform)*normal_lit.xyz);
                shade=mix(.79+.21*abs(dot(n,vec3(-.3,.55,.77))),1.,normal_lit.w);
            }""",fragment_shader="""#version 330
            uniform sampler2D im; in vec2 tc; in float shade; out vec4 frag;
            void main(){vec4 c=texture(im,tc);if(c.a<.25)discard;frag=vec4(c.rgb*shade,1.);}
            """)
        tan=math.tan(math.radians(35))
        s['lens'].value=(H/W/tan,1/tan)
        self.bat_tex=self.texture(tex);self.skin=self.texture(pov.skin)
        v=self.vertices((geom[:,:,:3]-[.5,5/48,.5])*1.90,geom[:,:,3:5],lit)
        self.bat_buffer=c.buffer(v.tobytes()); self.bat=self.vao(self.bat_buffer)
        self.arm_buffer=c.buffer(reserve=72*36);self.arm=self.vao(self.arm_buffer)
    def vao(self,buf):return self.ctx.vertex_array(self.shader,[(buf,'3f 2f 4f','pos','uv','normal_lit')])
    def texture(self,a):
        tex=self.ctx.texture((a.shape[1],a.shape[0]),4,a.tobytes())
        tex.filter=(gl.NEAREST,gl.NEAREST);tex.repeat_x=False;tex.repeat_y=False
        return tex
    def vertices(self,xyz,uv,lit):
        n=np.cross(xyz[:,1]-xyz[:,0],xyz[:,2]-xyz[:,0]);n/=np.maximum(1e-9,np.linalg.norm(n,axis=1))[:,None]
        norms=np.repeat(np.column_stack((n,lit))[:,None],3,axis=1)
        return np.concatenate((xyz,uv,norms),axis=2).astype('f4')
    def frame(self,row):
        self.fbo.clear(.204,.255,.275); self.fbo.clear(.241,.285,.280,viewport=(0,0,W,H//2))
        queue=[]
        def collect(_,__,xyz,tex,uv,lit):queue.append(self.vertices(xyz,uv,lit))
        original=pov.raster;pov.raster=collect
        try:
            for side in (0,1):pov.arm(None,None,row[3*side:3*side+3],1 if side==0 else -1)
        finally:pov.raster=original
        self.skin.use();self.shader['transform'].write(np.eye(4,dtype='f4').tobytes())
        self.arm_buffer.write(np.concatenate(queue).tobytes()); self.arm.render()
        mat=matrices(row[6:9],row[9:13])[0]
        self.shader['transform'].write(mat.T.astype('f4').tobytes());self.bat_tex.use();self.bat.render()
        im=Image.frombytes('RGB',(W,H),self.fbo.read(components=3,alignment=1))
        return im.transpose(Image.Transpose.FLIP_TOP_BOTTOM)

def blend(entry,row,t):
    if t>=1:return row
    t=t*t*(3-2*t)
    out=row.copy();out[:9]=entry[:9]*(1-t)+row[:9]*t
    a=entry[9:13];b=row[9:13]
    b=b if a@b>=0 else -b
    q=(1-t)*a+t*b;out[9:13]=q/np.linalg.norm(q)
    return out

def main():
    p=argparse.ArgumentParser();p.add_argument('jar',type=Path);p.add_argument('ffmpeg',type=Path);p.add_argument('output',type=Path)
    args=p.parse_args();nframes=sum(s[3] for s in SEGMENTS)
    font=ImageFont.truetype('msyh.ttc',21);small=ImageFont.truetype('msyh.ttc',15)
    with zipfile.ZipFile(args.jar) as z,tempfile.TemporaryDirectory() as temp:
        clips=tracks(z);r=Render(z);tmp=Path(temp);snd=[]
        for key in ('bat_attack_0','bat_look'):
            path=tmp/(key+'.ogg');path.write_bytes(z.read('assets/apexduet/sounds/heirloom/'+key+'.ogg'));snd+=['-i',str(path)]
        ts=round(sum(t[3] for t in SEGMENTS[:3])/FPS*48000)
        mix=f'[1:a]aresample=48000,adelay=57600S:all=1[a];[2:a]aresample=48000,atrim=end=5,afade=t=out:st=4.88:d=0.12,adelay={ts}S:all=1[b];[a][b]amix=inputs=2:normalize=0[m]'
        cmd=[str(args.ffmpeg),'-hide_banner','-loglevel','error','-y','-f','rawvideo','-pix_fmt','rgb24','-s',f'{W}x{H+52}','-framerate',str(FPS),'-i','-',*snd,'-filter_complex',mix,'-map','0:v','-map','[m]','-t',str(nframes/FPS),'-c:v','libx264','-preset','fast','-crf','17','-pix_fmt','yuv420p','-c:a','aac','-b:a','192k','-movflags','+faststart',str(args.output)]
        with subprocess.Popen(cmd,stdin=subprocess.PIPE) as enc:
            last=None;elapsed=0
            for group,ix,first,length,label in SEGMENTS:
                arr,fps=clips[group][ix];assert fps==FPS and first+length<=len(arr)
                entry=last
                for i in range(length):
                    row=arr[first+i]
                    if entry is not None:row=blend(entry,row,i/(FPS*(.105 if group==3 else .075)))
                    visual=r.frame(row);last=row
                    out=Image.new('RGB',(W,H+52),'#182124');out.paste(visual)
                    d=ImageDraw.Draw(out)
                    d.text((17,H+11),label,font=font,fill='#ebf0ec')
                    d.text((W-17,H+16),'棒球棍  /  原速动作预览   2.9',font=small,anchor='ra',fill='#c1ccca')
                    d.rectangle((0,H,W,H+1),fill='#3b484b');d.rectangle((0,H,(elapsed+1)*W/nframes,H+1),fill='#e2b867')
                    enc.stdin.write(out.tobytes());elapsed+=1
            enc.stdin.close();assert enc.wait()==0
    print(args.output,nframes,'frames')

if __name__=='__main__':main()
