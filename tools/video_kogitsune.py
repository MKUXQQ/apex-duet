"""Headless first-person Kogitsune sample from FoxSample's Java poses and shipped meshes."""
import argparse
import io
import math
from pathlib import Path
import struct
import subprocess
import sys
import zipfile

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
PREVIEW = ROOT / "CAR-Checks/valorant-fox/preview"
sys.path.insert(0, str(PREVIEW / "deps"))
import moderngl as gl

FPS, W, H = 60, 1280, 720
BASE = ROOT / "fabric-26.3/src/main/resources/assets/apexduet"
CLIPS = ("出场翻刀", "持刀", "右手斜斩", "左手横扫", "重击", "双刃检视", "第三下前刺", "收刀")
SOUNDS = ("draw", None, "swing_1", "swing_2", "heavy", "inspect", "swing_3", None)


class Track:
    def __init__(self, rows, effects):
        self.rows=rows
        self.effects=effects
    def __len__(self): return len(self.rows)
    def __getitem__(self,k): return self.rows[k]


def poses(path=None):
    def get(f,n):
        data=f.read(n)
        if len(data)!=n: raise ValueError("truncated Java sample")
        return data
    with (Path(path) if path is not None else PREVIEW / "regrip" / "frames.bin").open("rb") as f:
        magic,fps,num=struct.unpack(">III",get(f,12))
        assert (magic,fps)==(0x464f5834,FPS) and num in (7,len(CLIPS))
        result=[]
        for _ in range(num):
            n,=struct.unpack(">I",get(f,4)); rows=np.empty((n,2,20),"f4")
            effect_frames=[]
            for frame in range(n):
                effects=[]
                for h in (0,1):
                    rows[frame,h]=np.frombuffer(get(f,80),">f4")
                    hand=[]
                    for layer in range(2):
                        count,=struct.unpack(">I",get(f,4))
                        if count%4 or count>65536: raise ValueError("invalid FX vertex count")
                        vertices=np.frombuffer(get(f,36*count),">f4").astype("f4").reshape(-1,4,9)
                        hand.append(vertices)
                    effects.append(hand)
                effect_frames.append(effects)
            result.append(Track(rows,effect_frames))
        assert not f.read(1)
    return result


def mat(row):
    x,y,z,w = row[3:7]
    m = np.eye(4)
    m[:3,:3] = np.array([[1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],
                         [2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],
                         [2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])*row[7]
    m[:3,3] = row[:3]
    return m


def arm(side):
    corners=np.array([[x,y,z] for x in (-(2+side),2-side) for y in (-2,10) for z in (-2,2)], float)
    corners=(corners+[side,-8.8,0])/16*[.62,1.04,.62]
    faces = [[0,2,3,1],[4,5,7,6],[0,4,6,2],[1,3,7,5],[2,6,7,3],[0,1,5,4]]
    idx = [0,1,2,0,2,3]
    u,v = (40,16) if side==1 else (32,48)
    done = []
    for face, uv in zip(faces,[(0,4,4,12),(8,4,4,12),(4,4,4,12),(12,4,4,12),(8,0,4,4),(4,0,4,4)]):
        sx,sy,sw,sh=uv
        if uv[3]==12:
            st=np.array([[u+sx+(j%2 if face in faces[:2] else j//4)*(sw-.01),v+sy+(j//2%2)*(sh-.01)] for j in face])/64
        else:
            st=np.array([[u+sx,v+sy],[u+sx,v+sy+sh],[u+sx+sw,v+sy+sh],[u+sx+sw,v+sy]])/64
        xyz=corners[face];n=np.cross(xyz[1]-xyz[0],xyz[2]-xyz[0]);n/=np.linalg.norm(n)
        done.append(np.column_stack([xyz,st,np.tile(n,(4,1)),np.zeros(4)])[idx])
    return np.concatenate(done).astype("f4")


def mesh(name):
    raw=(BASE/"geometry"/(name+".bin")).read_bytes()
    magic,count=struct.unpack(">II",raw[:8]);assert magic==0x44554554 and len(raw)==8+33*count and count%4==0
    v=np.frombuffer(raw[8:],dtype=[("v",">f4",(8,)),("lit","u1")])
    a=np.column_stack([v["v"],v["lit"]]).reshape(-1,4,9)
    return a[:,[0,1,2,0,2,3]].reshape(-1,9).astype("f4")


def smooth(x):
    x=np.clip(x,0.,1.);return x*x*(3-2*x)


class Scene:
    def __init__(self):
        self.c=c=gl.create_standalone_context()
        self.fbo=c.simple_framebuffer((W,H),components=3);self.fbo.use()
        projection="vec4 project(vec3 p){return vec4(p.x*%.8f,p.y*%.8f,-1.0023*p.z-.0921,-p.z);}" % (H/W/math.tan(math.radians(35)),1/math.tan(math.radians(35)))
        self.geom_program=c.program(vertex_shader="""#version 330
            in vec3 pos;in vec2 st;in vec3 n;in float lit;uniform mat4 m;uniform float coatingTime;
            out vec2 tc;out float shade;out float steelShade;out float dormant;
            """+projection+"""
            void main(){tc=st;vec3 normal=normalize(mat3(m)*n);
                steelShade=.77+.23*abs(dot(normal,vec3(-.3,.55,.77)));shade=mix(steelShade,1.,lit);
                float extinguish=1.00+.28*st.x, kindle=1.89+.45*(1.-st.x);
                dormant=(st.y<100./256.?1.:0.)*smoothstep(extinguish,extinguish+.14,coatingTime)
                    *(1.-smoothstep(kindle,kindle+.12,coatingTime));
                gl_Position=project((m*vec4(pos,1)).xyz);}""",
            fragment_shader="""#version 330
            uniform sampler2D image;uniform sampler2D steel;in vec2 tc;in float shade;in float steelShade;in float dormant;out vec4 color;
            void main(){vec4 c=texture(image,tc);if(c.a<.25)discard;
                color=vec4(mix(c.rgb*shade,texture(steel,tc).rgb*steelShade,dormant),1.);}""")
        def geometry(a):return c.vertex_array(self.geom_program,[(c.buffer(a.tobytes()),"3f 2f 3f 1f","pos","st","n","lit")])
        self.geo=[geometry(mesh("fox_blades_right")),geometry(mesh("fox_blades_left"))]
        self.arms=[geometry(arm(1)),geometry(arm(-1))]
        def texture(im):
            im=im.convert("RGBA");tx=c.texture(im.size,4,im.tobytes());tx.filter=(gl.NEAREST,gl.NEAREST);return tx
        self.atlas=texture(Image.open(BASE/"textures/item/fox_blades.png"))
        self.steel=texture(Image.open(BASE/"textures/item/fox_blades_steel.png"))
        self.geom_program["steel"].value=1
        vanilla=Path.home()/".gradle/caches/fabric-loom/26.3/minecraft-client.jar"
        with zipfile.ZipFile(vanilla) as jar:
            self.skin=texture(Image.open(io.BytesIO(jar.read("assets/minecraft/textures/entity/player/wide/steve.png"))))
        self.fx=c.program(vertex_shader="""#version 330
            in vec3 pos;in vec2 st;in vec4 col;out vec2 tc;out vec4 rgba;"""+projection+"""
            void main(){tc=st;rgba=col;gl_Position=project(pos);}""",
            fragment_shader="""#version 330
            uniform sampler2D image;in vec2 tc;in vec4 rgba;out vec4 color;void main(){color=texture(image,tc)*rgba;}""")
        self.fx_tex=texture(Image.open(BASE/"textures/item/fox_blades_fx.png"))
        self.fx_tex.repeat_x=False;self.fx_tex.repeat_y=False
        self.fx_tex.filter=(gl.LINEAR,gl.LINEAR)
        self.fx_buffer=c.buffer(reserve=8192*9*4)
        self.fx_vao=c.vertex_array(self.fx,[(self.fx_buffer,"3f 2f 4f","pos","st","col")])
        sky=c.program(vertex_shader="""#version 330
            in vec2 xy;out vec2 coord;void main(){coord=xy;gl_Position=vec4(xy,0,1);}""",
            fragment_shader="""#version 330
            in vec2 coord;out vec4 color;
            void main(){
                float y=coord.y; vec3 c=mix(vec3(.145,.185,.204),vec3(.285,.335,.343),clamp(.5-.47*y,0,1));
                if(y<-.11){float d=max(.01,-y-.11);vec2 world=vec2(coord.x*1.778,1.)/d;
                vec2 grid=abs(fract(world*1.25-.5)-.5)/max(fwidth(world*1.25),vec2(.001));
                float line=(1.-min(min(grid.x,grid.y),1.))*min(.14,d*.18);
                c=mix(c,vec3(.54,.59,.59),line);}
                color=vec4(c,1.);}""")
        self.bg=c.vertex_array(sky,[(c.buffer(np.array([[-1,-1],[3,-1],[-1,3]],"f4").tobytes()),"2f","xy")])

    def effects(self, track, idx, frame, h, matrix):
        trail,aura=track.effects[frame][h]
        if aura.size:
            aura=aura.copy()
            aura[...,:3]=aura[...,:3]@matrix[:3,:3].T + matrix[:3,3]
        return [a for a in (trail,aura) if a.size]

    def render(self, rows, idx, i, lit_draw=False):
        c=self.c; self.fbo.clear();c.disable(gl.DEPTH_TEST|gl.BLEND);self.bg.render();c.enable(gl.DEPTH_TEST)
        effects=[]
        self.steel.use(1)
        t=i/FPS
        coating=t if idx==5 else 1.76+max(0,t-.67)*1.85 if idx==0 and not lit_draw else -20.
        for h in (0,1):
            row=rows[i,h];w=mat(row);a=np.eye(4);a[:3,:3]=row[11:20].reshape(3,3).T;a[:3,3]=row[8:11]
            for m,va,tx in [(a,self.arms[h],self.skin),(w,self.geo[h],self.atlas)]:
                self.geom_program["coatingTime"].value=coating if tx is self.atlas else -20.
                self.geom_program["m"].write(m.T.astype("f4").tobytes());tx.use();va.render()
            effects.extend(self.effects(rows,idx,i,h,w))
        if effects:
            c.enable(gl.BLEND);c.blend_func=gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA
            self.fbo.depth_mask=False
            # Alpha surfaces use their real UVs and colors in camera space. Sort complete quads back-to-front.
            items=np.concatenate(effects);items=items[np.argsort(items[:,:,2].mean(axis=1),kind="stable")]
            vertices=np.ascontiguousarray(items[:,[0,1,2,0,2,3]],dtype="f4").reshape(-1,9)
            if vertices.nbytes>self.fx_buffer.size: self.fx_buffer.orphan(vertices.nbytes)
            self.fx_tex.use();self.fx_buffer.write(vertices.tobytes());self.fx_vao.render(vertices=len(vertices))
            self.fbo.depth_mask=True
        return Image.frombytes("RGB",(W,H),self.fbo.read(components=3,alignment=1)).transpose(Image.Transpose.FLIP_TOP_BOTTOM)


def main():
    p=argparse.ArgumentParser();p.add_argument("--ffmpeg",default="D:/video_work/ffmpeg.exe");p.add_argument("--check",action="store_true")
    p.add_argument("--samples",type=Path);p.add_argument("--sheet",type=Path)
    p.add_argument("--output",type=Path)
    a=p.parse_args();rows=poses(a.samples);n=sum(map(len,rows));scene=Scene()
    font=ImageFont.truetype("msyh.ttc",29);small=ImageFont.truetype("msyh.ttc",18)
    def annotated(idx,i,whole):
        im=scene.render(rows[idx],idx,i);d=ImageDraw.Draw(im)
        d.text((37,27),"稚狐夜刃",font=font,fill="#fff1de");d.text((39,72),"KOGITSUNE   /   "+CLIPS[idx],font=small,fill="#d9e2e2")
        d.text((W-36,40),f"{idx+1:02d}   /   {len(CLIPS):02d}",anchor="ra",font=small,fill="#d7e1e0")
        d.rectangle((0,H-3,round((whole+1)*W/n),H),fill="#e66a62")
        return im
    sheet=Image.new("RGB",(1600,450));at=0
    for idx,(rows_for_clip,s) in enumerate(zip(rows,[.40,.3,.23,.30,.30,2.26,.36,.20])):
        j=min(len(rows_for_clip)-1,round(s*FPS));sheet.paste(annotated(idx,j,at+j).resize((400,225),Image.Resampling.LANCZOS),((idx%4)*400,idx//4*225));at+=len(rows_for_clip)
    sheet.save(a.sheet or PREVIEW/"regrip"/"keyframes.jpg",quality=95)
    if a.check:return
    target=a.output or PREVIEW/"regrip"/"kogitsune-first-person.mp4"
    inputs=[];events=[];labels=[];at=0
    for idx,(r,name) in enumerate(zip(rows,SOUNDS)):
        if name is not None:
            inputs += ["-i",str(BASE/"sounds/fox_blades"/(name+".ogg"))]
            ix=len(labels)+1;label=f"s{ix}";labels.append("["+label+"]")
            limit=len(r)/FPS if idx else (len(r)+len(rows[1]))/FPS
            events.append(f"[{ix}:a]aresample=48000,atrim=end={limit:.8f},adelay={round(at*48000/FPS)}S:all=1[{label}]")
        at+=len(r)
    events.append("".join(labels)+f"amix=inputs={len(labels)}:normalize=0,volume=0.91,apad[out]")
    cmd=[a.ffmpeg,"-hide_banner","-loglevel","error","-y","-f","rawvideo","-pix_fmt","rgb24","-s",f"{W}x{H}","-framerate",str(FPS),"-i","pipe:0",*inputs,"-filter_complex",";".join(events),"-map","0:v","-map","[out]","-t",f"{n/FPS:.8f}","-c:v","libx264","-preset","veryfast","-crf","17","-pix_fmt","yuv420p","-c:a","aac","-b:a","192k","-movflags","+faststart",str(target)]
    with subprocess.Popen(cmd,stdin=subprocess.PIPE) as enc:
        at=0
        for idx,track in enumerate(rows):
            for i in range(len(track)):
                enc.stdin.write(annotated(idx,i,at).tobytes());at+=1
        enc.stdin.close();assert enc.wait()==0
    subprocess.run([a.ffmpeg,"-v","error","-i",str(target),"-f","null","-"],check=True)
    print(target, [len(r) for r in rows], n/FPS, flush=True)


if __name__=="__main__":main()
