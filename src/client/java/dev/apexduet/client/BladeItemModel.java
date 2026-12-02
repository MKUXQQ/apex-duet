package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.Codec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.*;
import org.joml.*;

public final class BladeItemModel implements NoDataSpecialModelRenderer {
    private final boolean single;
    private BladeItemModel(boolean single){this.single=single;}
    public record Definition(boolean single) implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC=Codec.BOOL.optionalFieldOf("single",false).xmap(Definition::new,Definition::single);
        public MapCodec<Definition> type(){return CODEC;}
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx){return new BladeItemModel(single);}
    }
    public void submit(PoseStack p,SubmitNodeCollector c,int light,int overlay,boolean foil,int outline){
        for (int i=0;i<(single?1:2);i++){
            p.pushPose();
            p.translate(single?.50f:.19f,single?.50f:.27f+.28f*i,.48f+.07f*i);
            p.rotateDegrees(Axis.ZP,12+i*9);
            p.scale(.8f,.8f,.8f);
            Mesh.BLADE.submit(p,c,light,overlay);
            p.popPose();
        }
    }
    public void getExtents(Consumer<Vector3fc> output){
        for(float x:new float[]{-.05f,1.05f})for(float y:new float[]{.1f,.98f})for(float z:new float[]{.43f,.61f})
            output.accept(new Vector3f(x,y,z));
    }
}
