package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import java.io.*;
import java.util.Objects;
import java.util.function.DoubleUnaryOperator;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

public final class Mesh {
    static final Mesh BLADE = new Mesh("blade", "twin_blades"), GRAND_SLAM = new Mesh("grand_slam", "grand_slam"),
            OCTANE_KNIFE = new Mesh("octane_butterfly_knife", "octane_heirloom"),
            OCTANE_EPIPEN_BODY = new Mesh("octane_epipen_body", "octane_epipen"),
            OCTANE_EPIPEN_SURGE = new Mesh("octane_epipen_surge", "octane_epipen"),
            OCTANE_EPIPEN_GLASS = new Mesh("octane_epipen_glass", "octane_epipen"),
            BOTTLE = new Mesh("bottle","props"),
            CORK = new Mesh("cork","props"), STICKS = new Mesh("sticks","props",0,.015f,-.043f),
            FOOD = new Mesh(STICKS,new Mesh("sushi","props"));
    private final float[] vertices;
    private final boolean[] luminous;
    private final Identifier texture;
    Mesh(String name, String atlas) {
        this(name,atlas,0,0,0);
    }
    private Mesh(String name,String atlas,float offsetX,float offsetY,float offsetZ) {
        texture = Duet.id("textures/item/"+atlas+".png");
        try (var stream = new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                Mesh.class.getResourceAsStream("/assets/apexduet/geometry/"+name+".bin"))))) {
            if (stream.readInt()!=0x44554554) throw new IOException(name);
            int count=stream.readInt();
            vertices=new float[count*8]; luminous=new boolean[count];
            for(int v=0;v<count;v++) {
                for(int k=0;k<8;k++) {
                    float value=stream.readFloat();
                    vertices[v*8+k]=value+(k==0?offsetX:k==1?offsetY:k==2?offsetZ:0);
                }
                luminous[v]=stream.readUnsignedByte()!=0;
            }
        } catch(IOException e) { throw new UncheckedIOException(e); }
    }
    private Mesh(Mesh sticks,Mesh sushi) {
        texture=sticks.texture;
        vertices=new float[sticks.vertices.length+sushi.vertices.length];
        luminous=new boolean[sticks.luminous.length+sushi.luminous.length];
        System.arraycopy(sticks.vertices,0,vertices,0,sticks.vertices.length);
        System.arraycopy(sticks.luminous,0,luminous,0,sticks.luminous.length);
        int offset=sticks.vertices.length;
        for(int i=0;i<sushi.vertices.length;i+=8) {
            vertices[offset+i]=sushi.vertices[i]+.371f;
            vertices[offset+i+1]=.015f-sushi.vertices[i+1];
            vertices[offset+i+2]=-.043f-sushi.vertices[i+2];
            vertices[offset+i+3]=sushi.vertices[i+3];
            vertices[offset+i+4]=sushi.vertices[i+4];
            vertices[offset+i+5]=sushi.vertices[i+5];
            vertices[offset+i+6]=-sushi.vertices[i+6];
            vertices[offset+i+7]=-sushi.vertices[i+7];
        }
    }
    void submit(PoseStack poses, SubmitNodeCollector collector,int light,int overlay) {
        submit(poses,collector,light,overlay,-1);
    }
    void submit(PoseStack poses, SubmitNodeCollector collector,int light,int overlay,int tint) {
        submitRange(poses,collector,light,overlay,tint,0,luminous.length);
    }
    void submitRange(PoseStack poses,SubmitNodeCollector collector,int light,int overlay,int tint,int begin,int end) {
        emit(poses,collector,light,overlay,tint,begin,end,texture,null,1);
    }
    void overlayStrip(PoseStack poses,SubmitNodeCollector collector,int light,int overlay,
                      Identifier material,float maxV,DoubleUnaryOperator opacity){
        emit(poses,collector,light,overlay,-1,0,luminous.length,material,opacity,maxV);
    }
    /** Encodes the transformed surface normal and energy for the Dorsal material only. */
    void submitSurface(PoseStack poses,net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
                       net.minecraft.client.renderer.rendertype.RenderType material,float energy) {
        collector.submitCustomGeometry(poses,material,(pose,out)->{
            boolean reflected=pose.pose().determinant3x3()<0;
            var normal=new org.joml.Vector3f();
            for(int n=0;n<luminous.length;n++){
                int v=reflected?(n&~3)+(3-(n&3)):n,i=v*8;
                pose.transformNormal(vertices[i+5],vertices[i+6],vertices[i+7],normal);
                out.addVertex(pose,vertices[i],vertices[i+1],vertices[i+2])
                    .setUv(vertices[i+3],vertices[i+4])
                    .setColor(Math.round((normal.x*.5f+.5f)*255),Math.round((normal.y*.5f+.5f)*255),
                        Math.round((normal.z*.5f+.5f)*255),Math.round(Math.clamp(energy,0,1)*255));
            }
        });
    }
    private void emit(PoseStack poses,SubmitNodeCollector collector,int light,int overlay,int tint,int begin,int end,
                      Identifier material,DoubleUnaryOperator opacity,float maxV){
        collector.submitCustomGeometry(poses, opacity==null?RenderTypes.entityCutout(material):RenderTypes.entityTranslucent(material),(pose,consumer)->{
            boolean reflected=pose.pose().determinant3x3()<0;
            var matrix=pose.pose();
            var normal=new org.joml.Vector3f();
            for(int n=begin;n<end;n++){
                // The UV islands on each quad belong to a single material.
                if(opacity!=null && (n&3)==0 && vertices[n*8+4]>maxV){n+=3;continue;}
                int v=reflected?(n&~3)+(3-(n&3)):n;
                int i=v*8;
                if((n&3)==0)pose.transformNormal(vertices[i+5],vertices[i+6],vertices[i+7],normal);
                float x=vertices[i], y=vertices[i+1], z=vertices[i+2];
                consumer.addVertex(matrix.m00()*x+matrix.m10()*y+matrix.m20()*z+matrix.m30(),
                    matrix.m01()*x+matrix.m11()*y+matrix.m21()*z+matrix.m31(),
                    matrix.m02()*x+matrix.m12()*y+matrix.m22()*z+matrix.m32(),
                    opacity==null?tint:(((int)Math.round(255*opacity.applyAsDouble(vertices[i+3])))<<24)|0xffffff,
                    vertices[i+3],vertices[i+4],overlay,opacity==null&&luminous[v]?0xf000f0:light,normal.x,normal.y,normal.z);
            }
        });
    }
}
