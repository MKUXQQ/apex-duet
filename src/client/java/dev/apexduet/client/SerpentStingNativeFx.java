package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.apexduet.Duet;
import dev.apexduet.client.SerpentStingMotion.Clip;
import dev.apexduet.client.mixin.RenderTypeInvoker;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The original 40-triangle HookSword smear, driven by its original local joint curves. */
public final class SerpentStingNativeFx {
    private static final int BONES=12, INFLUENCES=3, STRIDE=7+BONES*10;
    private static final float SOURCE_UNIT=.0235f;
    private static final Data DATA=loadMesh();
    private static final Track[] DRAWS=loadSet("draw",9);
    private static final Track[] INSPECTIONS=loadSet("inspect",4);
    private static final Track[] ATTACKS=loadSet("attack",11);
    private static RenderType material;

    /** Caller has applied only the view mirror; saved base keys already use camera coordinates. */
    public static void submit(PoseStack poses, SubmitNodeCollector collector, Clip clip,
                              int variant, float time, float crouch, float sprint) {
        if(clip==null||clip==Clip.IDLE||clip==Clip.SPIN||clip==Clip.SHEATHE)return;
        Track[] set=switch(clip) {
            case DRAW -> DRAWS;
            case INSPECT -> INSPECTIONS;
            case ATTACK -> ATTACKS;
            default -> throw new IllegalStateException("Not an original smear sequence");
        };
        float[] frame=set[Math.floorMod(variant,set.length)].sample(time);
        Matrix4f outer=new Matrix4f().translation(frame[0],frame[1],frame[2])
                .rotate(rotation(frame,3)).scale(SOURCE_UNIT);
        Matrix4f[] localToBase=new Matrix4f[BONES],skin=new Matrix4f[BONES];
        for(int bone=0;bone<BONES;bone++) {
            int offset=7+bone*10;
            Matrix4f local=new Matrix4f().translation(frame[offset],frame[offset+1],frame[offset+2])
                    .rotate(rotation(frame,offset+3))
                    .scale(frame[offset+7],frame[offset+8],frame[offset+9]);
            int parent=DATA.parents[bone];
            localToBase[bone]=parent<0?local:new Matrix4f(localToBase[parent]).mul(local);
            skin[bone]=new Matrix4f(outer).mul(localToBase[bone]).mul(DATA.inverseBind[bone]);
        }
        // Every deferred callback owns its deformed vertex values. No joint cache can change them.
        float[] snapshot=new float[DATA.rest.length/5*3];
        Vector3f point=new Vector3f();
        for(int vertex=0;vertex<snapshot.length/3;vertex++) {
            int r=vertex*5,w=vertex*INFLUENCES,d=vertex*3;
            for(int slot=0;slot<INFLUENCES;slot++) {
                float weight=DATA.weights[w+slot];
                if(weight<=0)continue;
                skin[DATA.joints[w+slot]&255].transformPosition(DATA.rest[r],DATA.rest[r+1],DATA.rest[r+2],point);
                snapshot[d]+=weight*point.x;
                snapshot[d+1]+=weight*point.y;
                snapshot[d+2]+=weight*point.z;
            }
        }
        // Source rest smear is an almost closed strip, not a permanently visible glowing plane.
        float widthSquared=0;
        for(int i=0;i<DATA.widthPairs.length;i+=2) {
            int a=DATA.widthPairs[i]*3,b=DATA.widthPairs[i+1]*3;
            float x=snapshot[a]-snapshot[b],y=snapshot[a+1]-snapshot[b+1],z=snapshot[a+2]-snapshot[b+2];
            widthSquared=Math.max(widthSquared,x*x+y*y+z*z);
        }
        float minimum=DATA.bindWidth*SOURCE_UNIT*1.025f;
        if(widthSquared<=minimum*minimum)return;
        collector.order(2).submitCustomGeometry(poses,material(),(pose,out)->emit(pose,out,snapshot));
    }

    private static void emit(PoseStack.Pose pose,VertexConsumer out,float[] snapshot) {
        boolean reflected=pose.pose().determinant3x3()<0;
        for(int face=0;face<DATA.faces.length;face+=3) {
            int a=DATA.faces[face]*3,b=DATA.faces[face+1]*3,c=DATA.faces[face+2]*3;
            float ux=snapshot[b]-snapshot[a],uy=snapshot[b+1]-snapshot[a+1],uz=snapshot[b+2]-snapshot[a+2];
            float vx=snapshot[c]-snapshot[a],vy=snapshot[c+1]-snapshot[a+1],vz=snapshot[c+2]-snapshot[a+2];
            float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
            if(nx*nx+ny*ny+nz*nz<1e-18f)continue; // Includes native zero-scale hide keys.
            for(int corner=0;corner<4;corner++) {
                int k=reflected?3-corner:corner;
                int vertex=DATA.faces[face+Math.min(k,2)],s=vertex*3,r=vertex*5;
                out.addVertex(pose,snapshot[s],snapshot[s+1],snapshot[s+2])
                        .setUv(DATA.rest[r+3],DATA.rest[r+4]).setColor(128,128,255,255);
            }
        }
    }

    private static RenderType material() {
        if(material!=null)return material;
        var pipeline=RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/serpent_sting_smear"))
                .withVertexShader(Duet.id("core/dorsal_surface"))
                .withFragmentShader(Duet.id("core/serpent_sting_smear"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0,DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,false))
                .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                .withCull(false).build());
        material=RenderTypeInvoker.apexduet$create("serpent_sting_smear",RenderSetup.builder(pipeline)
                .withTexture("Sampler0",Duet.id("textures/item/serpent_sting_smear.png")).createRenderSetup());
        return material;
    }

    private record Data(int[] parents,Matrix4f[] inverseBind,float[] rest,byte[] joints,
                        float[] weights,char[] faces,char[] widthPairs,float bindWidth) {}

    private static Data loadMesh() {
        String path="/assets/apexduet/geometry/serpent_sting_native_smear.bin";
        try(var in=open(path)) {
            if(in.readInt()!=0x53534D52||in.readInt()!=1)throw new IOException("Original smear header");
            int vertices=in.readInt(),faces=in.readInt(),bones=in.readInt(),influences=in.readInt();
            float width=finite(in);int pairs=in.readInt();
            if(vertices!=33||faces!=40||bones!=BONES||influences!=INFLUENCES||width<=0||pairs<=0||pairs>vertices)
                throw new IOException("Original smear dimensions");
            int[] parents=new int[bones];Matrix4f[] inverseBind=new Matrix4f[bones];
            for(int bone=0;bone<bones;bone++) {
                parents[bone]=in.readInt();
                if(parents[bone]<-1||parents[bone]>=bone)throw new IOException("Original smear hierarchy");
                float[] m=new float[12];for(int j=0;j<m.length;j++)m[j]=finite(in);
                inverseBind[bone]=new Matrix4f(m[0],m[4],m[8],0,m[1],m[5],m[9],0,
                        m[2],m[6],m[10],0,m[3],m[7],m[11],1);
            }
            float[] rest=new float[vertices*5],weights=new float[vertices*INFLUENCES];
            byte[] joints=new byte[weights.length];
            for(int vertex=0;vertex<vertices;vertex++) {
                for(int j=0;j<5;j++)rest[vertex*5+j]=finite(in);
                float total=0;
                for(int slot=0;slot<INFLUENCES;slot++) {
                    int index=vertex*INFLUENCES+slot,joint=in.readUnsignedByte();float weight=finite(in);
                    if(joint>=bones||weight<0||weight>1)throw new IOException("Original smear influence");
                    joints[index]=(byte)joint;weights[index]=weight;total+=weight;
                }
                // Retain the source half-float weights; do not alter its original deformation.
                if(Math.abs(total-1)>.0002f)throw new IOException("Original smear weight sum");
            }
            char[] indices=new char[faces*3],widthPairs=new char[pairs*2];
            for(int i=0;i<indices.length;i++)indices[i]=index(in,vertices);
            for(int i=0;i<widthPairs.length;i++)widthPairs[i]=index(in,vertices);
            if(in.read()!=-1)throw new IOException("Original smear trailing geometry");
            return new Data(parents,inverseBind,rest,joints,weights,indices,widthPairs,width);
        }catch(IOException error){throw new UncheckedIOException("Cannot read original HookSword smear",error);}
    }

    private static Track[] loadSet(String group,int count) {
        Track[] result=new Track[count];
        for(int i=0;i<count;i++)result[i]=Track.load("serpent_fx_"+group+"_"+i+".bin");
        return result;
    }

    private record Track(float fps,float[][] frames) {
        static Track load(String name) {
            try(var in=open("/assets/apexduet/animations/"+name)) {
                if(in.readInt()!=0x53465831||in.readInt()!=1)throw new IOException("Original smear motion header");
                float fps=finite(in);int count=in.readInt();
                if(fps<=0||fps>240||count<2||count>12000)throw new IOException("Original smear motion dimensions");
                float[][] frames=new float[count][STRIDE];
                for(float[] frame:frames) {
                    for(int j=0;j<frame.length;j++)frame[j]=finite(in);
                    validateRotation(frame,3);
                    for(int bone=0;bone<BONES;bone++)validateRotation(frame,7+bone*10+3);
                }
                if(in.read()!=-1)throw new IOException("Original smear trailing motion");
                return new Track(fps,frames);
            }catch(IOException error){throw new UncheckedIOException("Cannot read original smear motion "+name,error);}
        }
        float[] sample(float time) {
            float frame=Math.clamp((Float.isFinite(time)?Math.max(0,time):0)*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            float[] a=frames[lo],b=frames[hi],result=new float[STRIDE];
            for(int j=0;j<STRIDE;j++)result[j]=a[j]+(b[j]-a[j])*u;
            interpolateRotation(a,b,result,3,u);
            for(int bone=0;bone<BONES;bone++)interpolateRotation(a,b,result,7+bone*10+3,u);
            return result;
        }
    }

    private static DataInputStream open(String path)throws IOException {
        var stream=SerpentStingNativeFx.class.getResourceAsStream(path);
        if(stream==null)throw new IOException("Missing "+path);
        return new DataInputStream(new BufferedInputStream(stream));
    }
    private static float finite(DataInputStream in)throws IOException {
        float value=in.readFloat();if(!Float.isFinite(value))throw new IOException("Nonfinite original smear value");
        return value;
    }
    private static char index(DataInputStream in,int vertices)throws IOException {
        int index=in.readUnsignedShort();if(index>=vertices)throw new IOException("Original smear index");return (char)index;
    }
    private static void validateRotation(float[] frame,int offset)throws IOException {
        float norm=0;for(int j=0;j<4;j++)norm+=frame[offset+j]*frame[offset+j];
        if(Math.abs(norm-1)>.001f)throw new IOException("Original smear quaternion");
    }
    private static Quaternionf rotation(float[] frame,int offset) {
        return new Quaternionf(frame[offset],frame[offset+1],frame[offset+2],frame[offset+3]).normalize();
    }
    private static void interpolateRotation(float[] a,float[] b,float[] result,int offset,float u) {
        Quaternionf q=rotation(a,offset).slerp(rotation(b,offset),u);
        result[offset]=q.x;result[offset+1]=q.y;result[offset+2]=q.z;result[offset+3]=q.w;
    }
    private SerpentStingNativeFx() {}
}
