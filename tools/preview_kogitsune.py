"""Draw the shipped grip-local meshes, including UVs and emissive face flags, entirely off screen."""
import math
import struct
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/apexduet'
CHECKS=ROOT.parent/'CAR-Checks/valorant-fox/model'
DT=np.dtype([('f','>f4',(8,)),('lit','u1')])
ATLAS=np.asarray(Image.open(ASSETS/'textures/item/fox_blades.png').convert('RGB'))


def load(side):
    raw=(ASSETS/'geometry'/('fox_blades_'+side+'.bin')).read_bytes()
    magic,n=struct.unpack('>II',raw[:8])
    assert magic==0x44554554 and n%4==0 and len(raw)==8+n*DT.itemsize
    arr=np.frombuffer(raw[8:],dtype=DT).reshape(-1,4)
    v=arr['f'].astype(float); glow=arr['lit']
    assert np.isfinite(v).all() and np.all(np.abs(np.linalg.norm(v[:,:,5:],axis=2)-1)<1e-4)
    assert v[:,:,3:5].min()>=0 and v[:,:,3:5].max()<=1 and np.array_equal(glow,glow[:,[0,0,0,0]])
    assert 0<int(glow[:,0].sum())<len(v)
    return v,glow[:,0].astype(bool)


def rotation(deg):
    x,y,z=np.radians(deg)
    ax=np.array([[1,0,0],[0,math.cos(x),-math.sin(x)],[0,math.sin(x),math.cos(x)]])
    ay=np.array([[math.cos(y),0,math.sin(y)],[0,1,0],[-math.sin(y),0,math.cos(y)]])
    az=np.array([[math.cos(z),-math.sin(z),0],[math.sin(z),math.cos(z),0],[0,0,1]])
    return az@ay@ax


def draw(w,h,scene,scale,origin,boost=0):
    target=np.zeros((h,w,4),np.uint8);depth=np.full((h,w),-1.e10)
    for mesh,angles,offset in scene:
        data,glow=mesh
        rot=rotation(angles)
        q=data[:,:,:3]@rot.T+offset
        xy=q[:,:,:2]*[scale,-scale]+origin
        norm=data[:,0,5:]@rot.T
        li=np.array([-.18,.55,.81]);li/=np.linalg.norm(li)
        for f in np.where(norm[:,2]>0)[0]:
            light=1 if glow[f] else min(1.36,.68+.45*max(0,np.dot(li,norm[f]))+boost)
            for ids in ((0,1,2),(0,2,3)):
                ids=list(ids);a,b,c=xy[f,ids]
                lo=np.maximum(np.floor(np.min([a,b,c],axis=0)).astype(int),[0,0])
                hi=np.minimum(np.ceil(np.max([a,b,c],axis=0)).astype(int)+1,[w,h])
                if np.any(hi<=lo):continue
                x0,y0=lo;x1,y1=hi
                YY,XX=np.mgrid[y0:y1,x0:x1]
                X,Y=XX+.5-a[0],YY+.5-a[1];d=b-a;e=c-a;det=d[0]*e[1]-d[1]*e[0]
                if abs(det)<1e-8:continue
                u=(X*e[1]-Y*e[0])/det;v=(d[0]*Y-d[1]*X)/det
                hit=(u>=-1e-6)&(v>=-1e-6)&(u+v<=1.000001)
                z=q[f,ids,2];zmap=z[0]+(z[1]-z[0])*u+(z[2]-z[0])*v
                mask=hit&(zmap>=depth[y0:y1,x0:x1]);iy,ix=np.nonzero(mask)
                if not len(ix):continue
                uv=data[f,ids,3:5];coords=(uv[0]+(uv[1]-uv[0])*u[iy,ix,None]+(uv[2]-uv[0])*v[iy,ix,None])*256
                coords=np.clip(coords.astype(int),0,255)
                pix=np.clip(ATLAS[coords[:,1],coords[:,0]]*light,0,255)
                target[iy+y0,ix+x0,:3]=pix;target[iy+y0,ix+x0,3]=255
                depth[iy+y0,ix+x0]=zmap[iy,ix]
    return Image.fromarray(target)


def main():
    r,l=load('right'),load('left')
    # Offset the parallel pair laterally for a clean icon at actual 16px display sizes.
    def shifted(deg,center):return np.asarray(center)-rotation(deg)@np.array([.282,0,0])
    a=(20,-12,40);b=(-18,-14,222)
    icon=draw(256,256,[(l,b,shifted(b,(-.092,.092,-.06))),(r,a,shifted(a,(.092,-.092,.06)))],
              274,(128,128),.13)
    icon.resize((64,64),Image.Resampling.LANCZOS).save(ASSETS/'textures/item/fox_blades_icon.png')
    board=Image.new('RGB',(1400,1070),(38,42,49));d=ImageDraw.Draw(board)
    title=ImageFont.truetype('msyh.ttc',37);f=ImageFont.truetype('msyh.ttc',20);small=ImageFont.truetype('msyh.ttc',16)
    d.text((46,23),'稚狐夜刃',font=title,fill='#fcf8ee');d.text((250,45),'KOGITSUNE   /   AYAKASHI',font=small,fill='#deb8ab')
    d.line((48,91,1352,91),fill='#6f6668',width=1)
    def row(x,y,w,h,deg,mesh,scale,center):
        pane=draw(w,h,[(mesh,deg,shifted(deg,center))],scale,(w/2,h/2))
        board.paste(pane,(x,y),pane)
    d.text((48,111),'01   刀面与红刃',font=f,fill='#d7d7d9')
    row(45,142,1310,294,(4,-1,0),r,1270,(0,-.007,0))
    d.text((48,442),'02   背面与刀背',font=f,fill='#d7d7d9')
    row(45,476,1310,254,(157,20,2),l,1250,(0,.010,0))
    d.line((48,755,1352,755),fill='#666269')
    d.text((48,774),'03   刀镡与镂空柄尾',font=f,fill='#d7d7d9')
    deg=(38,-32,-8);detail=draw(860,220,[(r,deg,-rotation(deg)@np.array([.015,0,0]))],1020,(360,119))
    board.paste(detail,(48,808),detail)
    d.line((960,783,960,1024),fill='#666269')
    d.text((991,774),'04   物品栏图标',font=f,fill='#d7d7d9')
    ico=icon.resize((180,180),Image.Resampling.LANCZOS);board.paste(ico,(1057,825),ico)
    d.text((48,1031),'最终升级阶段  /  默认绯红刃   ·   实际游戏网格与发光分区离线渲染',font=small,fill='#aaa7a8')
    board.save(ROOT.parent/'Valorant-Kogitsune-Preview.png')
    print('Verified both game meshes and rendered the atlas-mapped views and inventory icon.')


if __name__=='__main__':main()
