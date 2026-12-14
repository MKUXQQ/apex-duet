package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.apexduet.Duet;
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

/** Original seven-layer bounty projection and its original per-bone source curves. */
public final class SerpentStingHologram {
    private static final int BONES=7;
    private static final Data DATA=loadMesh();
    private static final Track BOUNTY=Track.load();
    private static RenderType material;

    /** Caller applies only its view mirror, as for submitHeld; this method applies the knife pose. */
    public static void submit(PoseStack poses,SubmitNodeCollector collector,int light,int overlay,
                              int variant,float time,SerpentStingMotion.Sample sample) {
        if(Math.floorMod(variant,4)!=3||!Float.isFinite(time)||time<0||time>BOUNTY.duration())return;
        float[][] joints=BOUNTY.at(time);
        // The native bodygroup selection is a depth swap, not seven additive portraits.
        int front=0;
        for(int bone=1;bone<BONES;bone++)if(joints[bone][11]>joints[front][11]+1e-6f)front=bone;
        int selected=front;
        float[] m=joints[selected];
        float[] snapshot=new float[DATA.rest.length/8*3];
        for(int vertex=0;vertex<DATA.bones.length;vertex++) {
            if(DATA.bones[vertex]!=selected)continue;
            int r=vertex*8,d=vertex*3;float x=DATA.rest[r],y=DATA.rest[r+1],z=DATA.rest[r+2];
            snapshot[d]=m[0]*x+m[1]*y+m[2]*z+m[3];
            snapshot[d+1]=m[4]*x+m[5]*y+m[6]*z+m[7];
            snapshot[d+2]=m[8]*x+m[9]*y+m[10]*z+m[11];
        }
        int clock=Math.clamp(Math.round(time*120),0,65535);
        var knife=sample.knife();
        poses.pushPose();
        poses.translate(knife.x(),knife.y(),knife.z());
        poses.rotate(knife.rotation());
        poses.scale(SerpentStingItemModel.FIRST_PERSON_SCALE,SerpentStingItemModel.FIRST_PERSON_SCALE,
                SerpentStingItemModel.FIRST_PERSON_SCALE);
        poses.translate(.160f,0,0);
        collector.order(3).submitCustomGeometry(poses,material(),(pose,out)->{
            boolean reflected=pose.pose().determinant3x3()<0;
            for(int face=0;face<DATA.indices.length;face+=4) {
                if(DATA.bones[DATA.indices[face]]!=selected)continue;
                for(int corner=0;corner<4;corner++) {
                    int vertex=DATA.indices[face+(reflected?3-corner:corner)],s=vertex*3,r=vertex*8;
                    out.addVertex(pose,snapshot[s],snapshot[s+1],snapshot[s+2])
                            .setUv(DATA.rest[r+3],DATA.rest[r+4]).setColor(clock>>>8,clock&255,255,255);
                }
            }
        });
        poses.popPose();
    }

    private static RenderType material() {
        if(material!=null)return material;
        var pipeline=RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/serpent_hologram"))
                .withVertexShader(Duet.id("core/serpent_hologram"))
                .withFragmentShader(Duet.id("core/serpent_hologram"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2)
                .withVertexBinding(0,DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,false))
                .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                .withCull(false).build());
        material=RenderTypeInvoker.apexduet$create("serpent_hologram",RenderSetup.builder(pipeline)
                .withTexture("Sampler0",Duet.id("textures/item/serpent_hologram_col.png"))
                .withTexture("Sampler1",Duet.id("textures/item/serpent_hologram_msk.png"))
                .withTexture("Sampler2",Duet.id("textures/item/serpent_hologram_ilm.png"))
                .createRenderSetup());
        return material;
    }

    private record Data(float[] rest,byte[] bones,char[] indices) {}

    private static Data loadMesh() {
        String path="/assets/apexduet/geometry/serpent_hologram_skin.bin";
        try(var in=open(path)) {
            if(in.readInt()!=0x53484f47||in.readInt()!=1)throw new IOException("Hologram geometry header");
            int vertices=in.readInt(),count=in.readInt();
            if(vertices<=0||vertices>65535||count<=0||count>1_000_000||(count&3)!=0)
                throw new IOException("Hologram geometry dimensions");
            float[] rest=new float[vertices*8];byte[] bones=new byte[vertices];
            for(int vertex=0;vertex<vertices;vertex++) {
                for(int channel=0;channel<8;channel++)rest[vertex*8+channel]=finite(in);
                int bone=in.readUnsignedByte();
                if(bone>=BONES)throw new IOException("Hologram bone index");
                bones[vertex]=(byte)bone;
            }
            char[] indices=new char[count];
            for(int i=0;i<count;i++) {
                int index=in.readUnsignedShort();
                if(index>=vertices)throw new IOException("Hologram vertex index");
                indices[i]=(char)index;
                if((i&3)==3&&indices[i]!=indices[i-1])throw new IOException("Hologram triangle closure");
            }
            for(int i=0;i<count;i+=4)for(int j=1;j<4;j++)
                if(bones[indices[i]]!=bones[indices[i+j]])throw new IOException("Hologram cross-bone face");
            if(in.read()!=-1)throw new IOException("Hologram trailing geometry");
            return new Data(rest,bones,indices);
        }catch(IOException error){throw new UncheckedIOException("Cannot read original hologram",error);}
    }

    private record Track(float fps,float[][][] frames) {
        static Track load() {
            try(var in=open("/assets/apexduet/animations/serpent_hologram_inspect_bounty.bin")) {
                if(in.readInt()!=0x53484f41||in.readInt()!=1)throw new IOException("Hologram motion header");
                float fps=finite(in);int count=in.readInt(),bones=in.readInt();
                if(fps<=0||fps>240||count<2||count>12000||bones!=BONES)
                    throw new IOException("Hologram motion dimensions");
                float[][][] frames=new float[count][bones][12];
                for(float[][] frame:frames)for(float[] matrix:frame)for(int i=0;i<12;i++)matrix[i]=finite(in);
                if(in.read()!=-1)throw new IOException("Hologram trailing motion");
                return new Track(fps,frames);
            }catch(IOException error){throw new UncheckedIOException("Cannot read original bounty motion",error);}
        }
        float duration(){return (frames.length-1)/fps;}
        float[][] at(float time) {
            float frame=Math.clamp(time*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            float[][] result=new float[BONES][12];
            for(int bone=0;bone<BONES;bone++)for(int i=0;i<12;i++)
                result[bone][i]=frames[lo][bone][i]+(frames[hi][bone][i]-frames[lo][bone][i])*u;
            return result;
        }
    }

    private static float finite(DataInputStream in)throws IOException {
        float value=in.readFloat();if(!Float.isFinite(value))throw new IOException("Nonfinite hologram data");return value;
    }
    private static DataInputStream open(String path)throws IOException {
        var stream=SerpentStingHologram.class.getResourceAsStream(path);
        if(stream==null)throw new IOException("Missing "+path);
        return new DataInputStream(new BufferedInputStream(stream));
    }
    private SerpentStingHologram() {}
}
