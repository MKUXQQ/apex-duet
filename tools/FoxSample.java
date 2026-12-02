package dev.apexduet.client;

import java.io.*;
import static dev.apexduet.client.FoxBladeMotion.Clip;

/** Sample the actual shipped pose functions without a game or graphics window. */
public final class FoxSample {
    private static final int FPS=60;
    private static final class Quads implements FoxBladeVfx.Sink {
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private final DataOutputStream data=new DataOutputStream(bytes);
        public void vertex(float x,float y,float z,float u,float v,int rgb,float alpha){
            if(!Float.isFinite(x+y+z+u+v+alpha) || alpha<-.0001f || alpha>1.0001f)throw new IllegalArgumentException("invalid FX vertex");
            try{
                for(float f:new float[]{x,y,z,u,v,(rgb>>16&255)/255f,(rgb>>8&255)/255f,(rgb&255)/255f,alpha})data.writeFloat(f);
            }catch(IOException e){throw new UncheckedIOException(e);}
        }
        void flushTo(DataOutputStream out)throws IOException{
            int n=bytes.size()/36;
            if(n%4!=0)throw new IOException("incomplete effect quad");
            out.writeInt(n);bytes.writeTo(out);bytes.reset();
        }
    }
    public static void main(String[] args) throws Exception {
        try(var out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[0])))){
            boolean redraw=args.length>1&&"--redraw".equals(args[1]);
            var order=new Clip[]{redraw?Clip.REDRAW:Clip.DRAW,Clip.IDLE,Clip.SLASH_RIGHT,Clip.SLASH_LEFT,Clip.HEAVY,Clip.INSPECT,Clip.COMBO_FINISH,Clip.SHEATHE};
            var quads=new Quads();
            out.writeInt(0x464f5834);out.writeInt(FPS);out.writeInt(order.length);
            for(var clip:order){
                int n=clip==Clip.IDLE?60:(int)Math.ceil(FoxBladeMotion.duration(clip)*FPS);
                out.writeInt(n);
                for(int i=0;i<n;i++)for(boolean right:new boolean[]{true,false}){
                    float t=i/(float)FPS;
                    var from=clip.equip()||clip==Clip.IDLE?null:FoxBladeMotion.pose(Clip.IDLE,right,0);
                    var pose=FoxBladeMotion.joined(clip,right,from,t);
                    var bladeFrom=from==null?null:FoxBladeMotion.blade(Clip.IDLE,right,0);
                    var blade=FoxBladeMotion.bladeJoined(clip,right,bladeFrom,t);
                    var q=blade.rotation();
                    var a=FoxBladeTurn.arm(pose,right,false);
                    float[] row={blade.x(),blade.y(),blade.z(),q.x,q.y,q.z,q.w,FoxBladeMotion.SCALE,
                        a.x(),a.y(),a.z(),a.xx(),a.xy(),a.xz(),a.yx(),a.yy(),a.yz(),a.zx(),a.zy(),a.zz()};
                    for(float x:row)out.writeFloat(x);
                    FoxBladeVfx.trail(quads,clip,right,t,at->FoxBladeMotion.bladeJoined(clip,right,bladeFrom,at),redraw);
                    quads.flushTo(out);
                    FoxBladeVfx.aura(quads,clip,right,t,redraw);
                    quads.flushTo(out);
                }
            }
        }
    }
}
