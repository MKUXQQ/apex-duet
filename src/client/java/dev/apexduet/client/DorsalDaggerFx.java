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
import dev.apexduet.client.Motion.Pose;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.ArrayList;

/** Fixed continuous meshes measured against the footage; no particle or history system. */
final class DorsalDaggerFx {
    private record Vertex(float x,float y,float z,float u,float v) {}
    private record Shape(Vertex[] vertices) {}
    private static final Shape EDGE_WAKE=wake();
    private static final Shape HEAT_RAY=beam();
    private static final Shape RELEASE_HEAD=release();
    private static RenderType edge,ray,release;

    @FunctionalInterface interface Sink {
        void vertex(float x,float y,float z,float u,float v,float alpha,int material);
    }

    static void init(){
        if(edge!=null)return;
        edge=create("dorsal_slash_arc","DORSAL_WAKE");
        ray=create("dorsal_heat_ray","DORSAL_BEAM");
        release=create("dorsal_release","DORSAL_RELEASE");
    }
    private static RenderType create(String texture,String define){
        var pipeline=RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/"+texture))
                .withVertexShader(Duet.id("core/dorsal_dagger"))
                .withFragmentShader(Duet.id("core/dorsal_dagger"))
                .withShaderDefine(define)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0,DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,false))
                .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                .withCull(false).build());
        var setup=RenderSetup.builder(pipeline).withTexture("Sampler0",Duet.id("textures/item/"+texture+".png"))
                .sortOnUpload().createRenderSetup();
        return dev.apexduet.client.mixin.RenderTypeInvoker.apexduet$create(texture,setup);
    }
    static void submit(PoseStack stack,SubmitNodeCollector collector,DorsalDaggerEffectState state,
                       DorsalDaggerMotion.Clip clip,int variant,float clock,Matrix4f[] joints){
        if(state.edgeWake()<=0&&state.beamAlpha()<=0)return;
        init();
        for(int material=0;material<2;material++){
            if(material==0&&state.edgeWake()<=0||material==1&&state.beamAlpha()<=0)continue;
            int pass=material;
            int stamp=Math.clamp(Math.round(Math.max(0,clock)*4096),0,0xffffff);
            float red=pass==1?(stamp>>>16)/255f:1f;
            float green=pass==1?((stamp>>>8)&255)/255f:1f;
            float blue=pass==1?(stamp&255)/255f:1f;
            collector.order(2+pass).submitCustomGeometry(stack,pass==0?edge:ray,(pose,out)->
                    emit((x,y,z,u,v,a,m)->out.addVertex(pose,x,y,z).setUv(u,v).setColor(red,green,blue,a),state,clip,variant,clock,pass,joints));
        }
    }

    /** Compatibility entry for callers that do not adapt the native camera framing. */
    static void submitRelease(PoseStack stack,SubmitNodeCollector collector,DorsalDaggerEffectState state,float clock){
        submitRelease(stack,collector,state,clock,null);
    }

    /** Submit before the knife-local transform, after the caller's left-hand mirror. */
    public static void submitRelease(PoseStack stack,SubmitNodeCollector collector,DorsalDaggerEffectState state,float clock,Pose knife){
        if(state.releaseAlpha()<=0||state.releaseScale()<=0)return;
        init();
        int stamp=Math.clamp(Math.round(Math.max(0,clock)*4096),0,0xffffff);
        float red=(stamp>>>16)/255f,green=((stamp>>>8)&255)/255f,blue=(stamp&255)/255f;
        collector.order(4).submitCustomGeometry(stack,release,(pose,out)->
                emitDetached((x,y,z,u,v,a,m)->out.addVertex(pose,x,y,z).setUv(u,v).setColor(red,green,blue,a),state,clock,knife));
    }

    /** Materials 0/1 use knife space. The detached head has its own camera-space entry. */
    static void emit(Sink sink,DorsalDaggerEffectState state,DorsalDaggerMotion.Clip clip,int variant,float clock,int material,Matrix4f[] joints){
        if(material==0&&state.edgeWake()>0){
            float pulse=.86f+.14f*(float)Math.sin(clock*19);
            draw(sink,EDGE_WAKE,joints[10],state.edgeWake()*pulse,0,clock);
        }
        if(material==1&&state.beamAlpha()>0&&state.beamLength()>0&&state.beamRadius()>0){
            // The real TIP has weight 1 on native def_c_blade_slide. Keep its
            // animated location/axis, without stretching the beam with the blade.
            var tip=beamFrame(joints);
            var body=new Matrix4f(tip).scale(state.beamRadius(),state.beamRadius(),state.beamLength());
            draw(sink,HEAT_RAY,body,.72f*state.beamAlpha(),1,clock);
        }
    }

    static void emitDetached(Sink sink,DorsalDaggerEffectState state,float clock,Pose knife){
        if(state.releaseAlpha()<=0||state.releaseScale()<=0)return;
        Matrix4f frame=releaseFrame(clock,knife);
        frame.scale(state.releaseScale(),state.releaseScale(),state.releaseScale()*.92f);
        draw(sink,RELEASE_HEAD,frame,.72f*state.releaseAlpha(),2,clock);
    }

    /** The release follows the mouth only until detachment, then keeps its launch axis. */
    static Matrix4f releaseFrame(float clock,Pose knife){
        float launch=Math.min(clock,7.80f);
        Pose source=DorsalDaggerMotion.sample(DorsalDaggerMotion.Clip.INSPECT,1,launch,0,0,0).knife();
        Matrix4f local=beamFrame(DorsalDaggerMotion.skin(DorsalDaggerMotion.Clip.INSPECT,1,launch,0,0));
        Matrix4f nativeFrame=new Matrix4f().translation(source.x(),source.y(),source.z())
                .rotate(source.rotation()).scale(DorsalDaggerItemModel.FIRST_PERSON_SCALE).mul(local);
        Vector3f origin=nativeFrame.getTranslation(new Vector3f());
        Vector3f forward=nativeFrame.transformDirection(new Vector3f(0,0,1)).normalize();
        Vector3f right=nativeFrame.transformDirection(new Vector3f(1,0,0)).normalize();
        Vector3f up=new Vector3f(forward).cross(right).normalize();
        float travel=.29f*DorsalDaggerEffectState.smooth((clock-7.53f)/.48f)
                +.66f*DorsalDaggerEffectState.smooth((clock-7.80f)/1.45f);
        origin.fma(travel,forward);
        if(knife!=null){
            // Only compensate the common camera-framing translation once. Do not
            // rotate/follow the returning knife or add the view adapter's offset.
            Pose nativeNow=DorsalDaggerMotion.sample(DorsalDaggerMotion.Clip.INSPECT,1,clock,0,0,0).knife();
            origin.add(knife.x()-nativeNow.x(),knife.y()-nativeNow.y(),knife.z()-nativeNow.z());
        }
        return new Matrix4f(right.x,right.y,right.z,0,up.x,up.y,up.z,0,
                forward.x,forward.y,forward.z,0,origin.x,origin.y,origin.z,1);
    }
    static Matrix4f beamFrame(Matrix4f[] joints){
        Matrix4f blade=joints[10];
        Vector3f origin=blade.transformPosition(new Vector3f(DorsalDaggerItemModel.TIP_X,DorsalDaggerItemModel.TIP_Y,-.000020165f));
        Vector3f forward=blade.transformDirection(new Vector3f(1,0,0)).normalize();
        Vector3f right=blade.transformDirection(new Vector3f(0,1,0)).cross(forward).normalize();
        Vector3f up=new Vector3f(forward).cross(right).normalize();
        return new Matrix4f(right.x,right.y,right.z,0,up.x,up.y,up.z,0,
                forward.x,forward.y,forward.z,0,origin.x,origin.y,origin.z,1);
    }
    private static void draw(Sink sink,Shape shape,Matrix4f matrix,float alpha,int material,float clock){
        Vector3f point=new Vector3f();
        // UVs remain local; submit packs the smooth action clock in RGB at 1/4096 s.
        for(Vertex vertex:shape.vertices){
            point.set(vertex.x,vertex.y,vertex.z);
            if(material==1){
                float t=vertex.v,shift=t*(1-t);
                float angle=vertex.u*(float)Math.PI*2;
                float ridge=1+.075f*(float)Math.sin(22*t-9.3f*clock+angle*3)
                        +.035f*(float)Math.sin(37*t-13.1f*clock-angle*2);
                point.x*=ridge;point.y*=ridge;
                point.x+=.10f*(float)Math.sin(17*t-clock*8.2f)*shift;
                point.y+=.07f*(float)Math.sin(11*t-clock*6.4f)*shift;
            }else if(material==2){
                float a=vertex.u*(float)Math.PI*2,b=vertex.v*(float)Math.PI;
                float lobe=1+.045f*(float)Math.sin(a*3+b*3-clock*4.3f)
                        +.030f*(float)Math.cos(a*5-b*4+clock*5.7f);
                point.mul(lobe);
            }
            matrix.transformPosition(point);
            sink.vertex(point.x,point.y,point.z,vertex.u,vertex.v,alpha,material);
        }
    }

    private static Shape wake(){
        ArrayList<Vertex> vertices=new ArrayList<>(384);
        for(int ribbon=0;ribbon<3;ribbon++)for(int i=0;i<8;i++)for(int side=0;side<4;side++){
            float a=i/8f,b=(i+1)/8f,c=side/4f,d=(side+1)/4f;
            vertices.add(wakePoint(ribbon,a,c));vertices.add(wakePoint(ribbon,a,d));
            vertices.add(wakePoint(ribbon,b,d));vertices.add(wakePoint(ribbon,b,c));
        }
        return new Shape(vertices.toArray(Vertex[]::new));
    }
    private static Vertex wakePoint(int ribbon,float t,float side){
        float rootX=ribbon==0?DorsalDaggerItemModel.TIP_X:ribbon==1?.301054f:.176755f;
        float rootY=ribbon==0?DorsalDaggerItemModel.TIP_Y:ribbon==1?.110947f:.074810f;
        float length=ribbon==0?.105f:ribbon==1?.085f:.058f;
        float width=(ribbon==0?.013f:.011f)*(1-t)*(1-t);
        float angle=side*(float)Math.PI*2;
        float x=rootX+length*t+(float)Math.sin(t*Math.PI)*.024f;
        float y=rootY+(ribbon==0?.035f:.075f)*t+width*(float)Math.cos(angle);
        return new Vertex(x,y,width*(float)Math.sin(angle),side,t);
    }

    private static Shape beam(){
        ArrayList<Vertex> vertices=new ArrayList<>(3584);
        for(int layer=0;layer<2;layer++)for(int side=0;side<16;side++)for(int i=0;i<28;i++){
            float a=beamAlong(i),b=beamAlong(i+1),c=side/16f,d=(side+1)/16f;
            vertices.add(beamPoint(a,c,layer));vertices.add(beamPoint(a,d,layer));
            vertices.add(beamPoint(b,d,layer));vertices.add(beamPoint(b,c,layer));
        }
        return new Shape(vertices.toArray(Vertex[]::new));
    }
    private static float beamAlong(int section){
        return section<=3?section*.004f:.012f+.988f*(section-3)/25f;
    }
    private static Vertex beamPoint(float t,float side,int layer){
        float angle=side*(float)Math.PI*2;
        float width=(layer==0?.73f:.46f)+.065f*(float)Math.sin(t*11+angle*3)+.025f*(float)Math.cos(t*21-angle*2);
        width*=.10f+.90f*DorsalDaggerEffectState.smooth(t/.015f);
        width*=1-DorsalDaggerEffectState.smooth((t-.86f)/.14f);
        float pathX=.19f*(float)Math.sin(t*3.7f),pathY=.12f*(float)Math.sin(t*6.1f);
        return new Vertex(pathX+width*(float)Math.cos(angle),pathY+width*(float)Math.sin(angle),t,side+layer*2,t);
    }

    private static Shape release(){
        ArrayList<Vertex> vertices=new ArrayList<>(3072);
        for(int layer=0;layer<2;layer++)for(int side=0;side<24;side++)for(int ring=0;ring<16;ring++){
            float a=side/24f,b=(side+1)/24f,c=ring/16f,d=(ring+1)/16f;
            vertices.add(releasePoint(a,c,layer));vertices.add(releasePoint(b,c,layer));
            vertices.add(releasePoint(b,d,layer));vertices.add(releasePoint(a,d,layer));
        }
        return new Shape(vertices.toArray(Vertex[]::new));
    }
    private static Vertex releasePoint(float side,float along,int layer){
        float a=side*(float)Math.PI*2,b=along*(float)Math.PI,r=layer==0?1:.91f;
        return new Vertex(r*(float)(Math.sin(b)*Math.cos(a)),r*(float)(Math.sin(b)*Math.sin(a)),
                r*(float)Math.cos(b),side+layer*2,along);
    }

    private DorsalDaggerFx(){}
}
