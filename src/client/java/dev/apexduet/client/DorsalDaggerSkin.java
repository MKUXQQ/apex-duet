package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.Objects;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Original DUET surfaces deformed by their original native skin weights. */
public final class DorsalDaggerSkin {
    private static final String[] JOINTS={
            "def_c_base","def_c_plate_04","def_c_plate_05","def_l_jaw","def_l_teef",
            "def_r_jaw","def_r_teef","def_c_plate_03","def_c_plate_02","def_c_plate_01","def_c_blade_slide"};
    private static final String[] PARTS={"dorsal_blade_core","dorsal_spine_0","dorsal_spine_1",
            "dorsal_spine_2","dorsal_spine_3","dorsal_blade_panel_0","dorsal_blade_panel_1",
            "dorsal_blade_panel_2","dorsal_blade_panel_3","dorsal_blade_panel_4",
            "dorsal_blade_panel_5","dorsal_blade_panel_6"};
    private static final int[] LEVEL={0,2,1,1,0,2,2,1,1,1,1,0};
    private static final Data DATA=load();
    private static final ArrayDeque<Frame> FREE=new ArrayDeque<>();

    public static void submit(PoseStack poses,SubmitNodeCollector collector,float energy,
                              DorsalDaggerEffectState effects,Matrix4f[] joints) {
        if(joints==null||joints.length!=JOINTS.length)throw new IllegalArgumentException("Dorsal skin requires 11 joints");
        Frame frame;
        synchronized(FREE){frame=FREE.pollFirst();}
        if(frame==null)frame=new Frame();
        frame.snapshot(joints,energy,effects);
        Frame captured=frame;
        collector.submitCustomGeometry(poses,DorsalDaggerMaterial.base(),(pose,out)->{
            try{captured.emit(pose,out,false);}finally{captured.finish();}
        });
        collector.order(1).submitCustomGeometry(poses,DorsalDaggerMaterial.crystal(),(pose,out)->{
            try{captured.emit(pose,out,true);}finally{captured.finish();}
        });
    }

    private record Data(float[] rest,int[] partEnds,char[] sets,byte[] bones,float[] weights) {}

    private static DataInputStream resource(String name) {
        return new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                DorsalDaggerSkin.class.getResourceAsStream("/assets/apexduet/geometry/"+name+".bin"),name)));
    }

    private static Data load() {
        try(var in=resource("dorsal_skin_weights")){
            if(in.readInt()!=0x4457534B||in.readInt()!=1||in.readInt()!=JOINTS.length||in.readInt()!=PARTS.length)
                throw new IOException("Dorsal skin header");
            int count=in.readInt(),setCount=in.readInt();
            if(count<=0||count>1_000_000||setCount<=0||setCount>65536)throw new IOException("Dorsal skin counts");
            for(String joint:JOINTS)if(!joint.equals(in.readUTF()))throw new IOException("Dorsal joint order");
            int[] ends=new int[PARTS.length];
            int total=0;
            for(int i=0;i<PARTS.length;i++){
                if(!PARTS[i].equals(in.readUTF()))throw new IOException("Dorsal part order");
                int vertices=in.readInt();
                if(vertices<=0||(vertices&3)!=0||vertices>count-total)throw new IOException("Dorsal part count");
                ends[i]=total+=vertices;
            }
            if(total!=count)throw new IOException("Dorsal vertex count");
            byte[] bones=new byte[setCount*4];
            float[] weights=new float[bones.length];
            for(int i=0;i<setCount;i++){
                for(int j=0;j<4;j++){
                    int bone=in.readUnsignedByte();
                    if(bone>=JOINTS.length)throw new IOException("Dorsal bone index");
                    bones[i*4+j]=(byte)bone;
                }
                float sum=0;
                for(int j=0;j<4;j++){
                    float weight=in.readFloat();
                    if(!Float.isFinite(weight)||weight<0||weight>1)throw new IOException("Dorsal bone weight");
                    weights[i*4+j]=weight;sum+=weight;
                }
                if(Math.abs(sum-1)>1e-5f)throw new IOException("Dorsal weight sum");
            }
            char[] sets=new char[count];
            for(int i=0;i<count;i++){
                int set=in.readUnsignedShort();
                if(set>=setCount)throw new IOException("Dorsal weight set");
                sets[i]=(char)set;
            }
            if(in.read()!=-1)throw new IOException("Dorsal weight trailing data");
            float[] rest=new float[count*8];
            int begin=0;
            for(int part=0;part<PARTS.length;part++){
                try(var mesh=resource(PARTS[part])){
                    if(mesh.readInt()!=0x44554554||mesh.readInt()!=ends[part]-begin)throw new IOException("Dorsal DUET count");
                    for(int vertex=begin;vertex<ends[part];vertex++){
                        for(int channel=0;channel<8;channel++){
                            float value=mesh.readFloat();
                            if(!Float.isFinite(value))throw new IOException("Dorsal nonfinite vertex");
                            rest[vertex*8+channel]=value;
                        }
                        mesh.readUnsignedByte();
                    }
                    if(mesh.read()!=-1)throw new IOException("Dorsal DUET trailing data");
                }
                begin=ends[part];
            }
            return new Data(rest,ends,sets,bones,weights);
        }catch(IOException e){throw new UncheckedIOException(e);}
    }

    // Callbacks are deferred: both passes own one snapshot until both have emitted.
    private static final class Frame {
        private final float[] affine=new float[JOINTS.length*12],normals=new float[JOINTS.length*9];
        private final float[] skinned=new float[DATA.sets.length*6];
        private final int[] crystal=new int[PARTS.length];
        private int alpha,pending;
        private boolean prepared;

        void snapshot(Matrix4f[] joints,float energy,DorsalDaggerEffectState effects){
            alpha=opacity(energy);
            for(int i=0;i<crystal.length;i++)crystal[i]=opacity(effects==null?energy:effects.finEnergy(LEVEL[i]));
            for(int j=0;j<JOINTS.length;j++){
                Matrix4f m=Objects.requireNonNull(joints[j],JOINTS[j]);
                int k=j*12,n=j*9;
                float a=m.m00(),b=m.m10(),c=m.m20(),d=m.m01(),e=m.m11(),f=m.m21(),g=m.m02(),h=m.m12(),i=m.m22();
                affine[k]=a;affine[k+1]=b;affine[k+2]=c;affine[k+3]=m.m30();
                affine[k+4]=d;affine[k+5]=e;affine[k+6]=f;affine[k+7]=m.m31();
                affine[k+8]=g;affine[k+9]=h;affine[k+10]=i;affine[k+11]=m.m32();
                float det=a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g);
                if(Math.abs(det)>1e-10f){
                    float q=1/det;
                    normals[n]=(e*i-f*h)*q;normals[n+1]=(f*g-d*i)*q;normals[n+2]=(d*h-e*g)*q;
                    normals[n+3]=(c*h-b*i)*q;normals[n+4]=(a*i-c*g)*q;normals[n+5]=(b*g-a*h)*q;
                    normals[n+6]=(b*f-c*e)*q;normals[n+7]=(c*d-a*f)*q;normals[n+8]=(a*e-b*d)*q;
                }else{
                    // Native zero-scale hide keys have no inverse normal matrix.
                    normals[n]=a;normals[n+1]=b;normals[n+2]=c;normals[n+3]=d;normals[n+4]=e;
                    normals[n+5]=f;normals[n+6]=g;normals[n+7]=h;normals[n+8]=i;
                }
            }
            for(float value:affine)if(!Float.isFinite(value))throw new IllegalArgumentException("Nonfinite Dorsal joint");
            for(float value:normals)if(!Float.isFinite(value))throw new IllegalArgumentException("Nonfinite Dorsal normal matrix");
            prepared=false;pending=2;
        }

        private synchronized void prepare(){
            if(prepared)return;
            float[] rest=DATA.rest,weights=DATA.weights;
            for(int v=0;v<DATA.sets.length;v++){
                int dst=v*6;
                if((v&3)==3){System.arraycopy(skinned,dst-6,skinned,dst,6);continue;}
                int src=v*8,set=DATA.sets[v]*4;
                float x=rest[src],y=rest[src+1],z=rest[src+2],nx=rest[src+5],ny=rest[src+6],nz=rest[src+7];
                float px=0,py=0,pz=0,ox=0,oy=0,oz=0;
                for(int influence=0;influence<4;influence++){
                    float w=weights[set+influence];
                    if(w==0)continue;
                    int joint=DATA.bones[set+influence]&255,k=joint*12,n=joint*9;
                    px+=w*(affine[k]*x+affine[k+1]*y+affine[k+2]*z+affine[k+3]);
                    py+=w*(affine[k+4]*x+affine[k+5]*y+affine[k+6]*z+affine[k+7]);
                    pz+=w*(affine[k+8]*x+affine[k+9]*y+affine[k+10]*z+affine[k+11]);
                    ox+=w*(normals[n]*nx+normals[n+1]*ny+normals[n+2]*nz);
                    oy+=w*(normals[n+3]*nx+normals[n+4]*ny+normals[n+5]*nz);
                    oz+=w*(normals[n+6]*nx+normals[n+7]*ny+normals[n+8]*nz);
                }
                float length=(float)Math.sqrt(ox*ox+oy*oy+oz*oz);
                if(length>1e-10f){ox/=length;oy/=length;oz/=length;}else{ox=nx;oy=ny;oz=nz;}
                skinned[dst]=px;skinned[dst+1]=py;skinned[dst+2]=pz;
                skinned[dst+3]=ox;skinned[dst+4]=oy;skinned[dst+5]=oz;
            }
            prepared=true;
        }

        void emit(PoseStack.Pose pose,VertexConsumer out,boolean glow){
            prepare();
            boolean reflected=pose.pose().determinant3x3()<0;
            Vector3f normal=new Vector3f();
            int begin=0;
            for(int part=0;part<PARTS.length;part++){
                int opacity=glow?crystal[part]:alpha;
                for(int n=begin;n<DATA.partEnds[part];n++){
                    int v=reflected?(n&~3)+(3-(n&3)):n,s=v*6,r=v*8;
                    pose.transformNormal(skinned[s+3],skinned[s+4],skinned[s+5],normal);
                    out.addVertex(pose,skinned[s],skinned[s+1],skinned[s+2]).setUv(DATA.rest[r+3],DATA.rest[r+4])
                            .setColor(Math.round((normal.x*.5f+.5f)*255),Math.round((normal.y*.5f+.5f)*255),
                                    Math.round((normal.z*.5f+.5f)*255),opacity);
                }
                begin=DATA.partEnds[part];
            }
        }

        synchronized void finish(){
            if(--pending==0)synchronized(FREE){if(FREE.size()<2)FREE.addFirst(this);}
        }
    }

    private static int opacity(float value){return Math.round(Math.clamp(Float.isFinite(value)?value:0,0,1)*255);}
    private DorsalDaggerSkin(){}
}
