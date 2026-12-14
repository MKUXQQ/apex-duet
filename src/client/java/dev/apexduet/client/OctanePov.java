package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.hero.*;
import java.io.*;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.joml.*;

/** Camera-space animation baked from ptpov_knife_octane and ptpov_octane_epipen_held.
 * Only joint poses are sampled. The nine knife parts share the same atlas and vertex buffer. */
final class OctanePov {
    private static final int[] counts=new int[9];
    private record Joint(Vector3f pos,Quaternionf rot,float scale){
        Joint mix(Joint b,float t){return new Joint(pos.lerp(b.pos,t,new Vector3f()),
            rot.slerp(b.rot,t,new Quaternionf()),scale+(b.scale-scale)*t);}
        Matrix4f matrix(){return new Matrix4f().translationRotateScale(pos,rot,scale);}
        Joint relativeTo(Joint root){
            var inv=root.rot.conjugate(new Quaternionf());
            return new Joint(inv.transform(new Vector3f(pos).sub(root.pos)).div(root.scale),
                inv.mul(rot,new Quaternionf()),scale/root.scale);
        }
        Joint placedOn(Joint root){
            return new Joint(root.rot.transform(new Vector3f(pos).mul(root.scale)).add(root.pos),
                root.rot.mul(rot,new Quaternionf()),scale*root.scale);
        }
    }
    private record Frame(Vector3f main,Vector3f off,Joint[] joints){
        Frame mix(Frame b,float t,boolean rigid){
            if(t<=0)return this;
            if(t>=1)return b;
            Joint[] parts=new Joint[joints.length];
            parts[0]=joints[0].mix(b.joints[0],t);
            for(int i=1;i<parts.length;i++) {
                parts[i]=rigid?joints[i].relativeTo(joints[0]).mix(b.joints[i].relativeTo(b.joints[0]),t).placedOn(parts[0])
                              :joints[i].mix(b.joints[i],t);
            }
            return new Frame(main.lerp(b.main,t,new Vector3f()),off.lerp(b.off,t,new Vector3f()),parts);
        }
    }
    private record Clip(Frame[] frames,float fps){
        float seconds(){return (frames.length-1)/fps;}
        Frame at(float seconds){
            float pos=java.lang.Math.clamp(seconds*fps,0,frames.length-1f);
            int n=(int)pos;
            return frames[n].mix(frames[java.lang.Math.min(n+1,frames.length-1)],pos-n,false);
        }
    }
    private static final Clip[] clips;
    static {
        try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(OctanePov.class.getResourceAsStream("/assets/apexduet/geometry/octane_pov.bin"))))){
            if(in.readInt()!=0x4F505632)throw new IOException("octane pov");clips=new Clip[in.readInt()];
            for(int i=0;i<9;i++)counts[i]=in.readInt();
            for(int i=0;i<clips.length;i++){int n=in.readInt(),j=in.readInt();float fps=in.readFloat();
                var fs=new Frame[n];
                for(int f=0;f<n;f++){var r=vec(in);var l=vec(in);var js=new Joint[j];
                    for(int k=0;k<j;k++){
                        float x0=in.readFloat(),x1=in.readFloat(),x2=in.readFloat(),tx=in.readFloat();
                        float y0=in.readFloat(),y1=in.readFloat(),y2=in.readFloat(),ty=in.readFloat();
                        float z0=in.readFloat(),z1=in.readFloat(),z2=in.readFloat(),tz=in.readFloat();
                        var rot=new Matrix3f(x0,y0,z0,x1,y1,z1,x2,y2,z2);
                        js[k]=new Joint(new Vector3f(tx,ty,tz),new Quaternionf().setFromUnnormalized(rot).normalize(),(float)java.lang.Math.sqrt(x0*x0+y0*y0+z0*z0));
                    }
                    fs[f]=new Frame(r,l,js);
                } clips[i]=new Clip(fs,fps);
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    private static Vector3f vec(DataInputStream in)throws IOException{return new Vector3f(in.readFloat(),in.readFloat(),in.readFloat());}
    private static LocalPlayer owner;
    private static int action,began,variant,demoUntil;
    private static boolean held,swung,queuedAttack;
    private static boolean showcaseVoicePending;
    private static float swingPhase,blendTicks;
    private static Frame transitionFrom;
    static boolean equipped(LocalPlayer p){return ButterflyKnife.held(p);}
    private static Frame pose(float tick){
        Clip clip=clips[action];
        float age=java.lang.Math.max(0,tick-began);
        float seconds=switch(action){case 0->clip.seconds();case 4->(age/20)%clip.seconds();default->age/20;};
        Frame pose=clip.at(seconds);
        if(transitionFrom==null||age>=blendTicks)return pose;
        float t=age/blendTicks;
        return transitionFrom.mix(pose,t*t*(3-2*t),true);
    }
    private static void begin(int next,int tick,float duration){
        transitionFrom=held?pose(tick):null;
        action=next;began=tick;blendTicks=duration;held=true;demoUntil=0;
        if(next==5)HeirloomCombatClient.begin(owner,HeroActionCatalog.Weapon.BUTTERFLY_KNIFE,HeroActionCatalog.Action.ATTACK,0,tick,0);
        else HeirloomCombatClient.cancel(owner,HeroActionCatalog.Weapon.BUTTERFLY_KNIFE);
        queuedAttack=false;
        showcaseVoicePending=next==3;
        ButterflyKnifeAudio.action(next);
    }
    private static int movement(LocalPlayer p){
        return p.isSprinting()&&p.walkAnimation.speed(1)>.10?4:0;
    }
    private static boolean drawing(LocalPlayer p){
        return owner==p&&held&&action==1&&(p.tickCount-began)/20f<clips[1].seconds();
    }
    private static boolean blocked(){
        var mc=Minecraft.getInstance();
        return mc.isPaused()||mc.gui.screen()!=null||mc.gui.overlay()!=null||HeroClient.busy();
    }
    private static boolean demoPlaying(LocalPlayer p){return owner==p&&p!=null&&p.tickCount<demoUntil;}
    static void tick(LocalPlayer p){
        if(owner!=p){ButterflyKnifeAudio.stop();owner=p;held=swung=queuedAttack=false;transitionFrom=null;variant=0;demoUntil=0;}
        if(!equipped(p)){if(held)ButterflyKnifeAudio.stop();held=swung=queuedAttack=false;transitionFrom=null;demoUntil=0;return;}
        if(Minecraft.getInstance().isPaused())return;
        boolean blocked=blocked();
        if(blocked)queuedAttack=false;
        var swingEvent=p.getCurrentSwing();
        boolean swing=p.isSwinging()&&swingEvent!=null&&swingEvent.hand()==net.minecraft.world.InteractionHand.MAIN_HAND;
        float phase=p.getSwingAnimation(1);
        boolean attack=!blocked&&!demoPlaying(p)&&swing&&(!swung||phase+.05f<swingPhase);
        if(!held)begin(1,p.tickCount,0);
        else if(!demoPlaying(p)){
            if(drawing(p)||action==5&&(p.tickCount-began)/20f<clips[5].seconds()){if(attack)queuedAttack=true;}
            else if(queuedAttack||attack)begin(5,p.tickCount,1.6f);
            else if(action==0||action==4||(p.tickCount-began)/20f>=clips[action].seconds()){
                int next=movement(p);
                if(next!=action)begin(next,p.tickCount,3);
            }
        }
        if(showcaseVoicePending && (p.tickCount-began)*30 >= 275*20){
            showcaseVoicePending=false;
            if(Heroes.state(p).octane())LegendVoiceClient.playKnifeInspect(Minecraft.getInstance());
        }
        swung=swing;swingPhase=phase;
    }
    static void interruptInspect(){if(demoPlaying(owner))return;queuedAttack=false;if(held&&owner!=null&&(action==2||action==3))begin(movement(owner),owner.tickCount,2.5f);}
    static void inspect(LocalPlayer p){
        if(!equipped(p)||owner!=p||!held||demoPlaying(p)||drawing(p)||queuedAttack||blocked()||p.isSwinging()||stimActive(p,0))return;
        begin((variant++&1)==0?2:3,p.tickCount,2.5f);
        if(action==2 && Heroes.state(p).octane()) LegendVoiceClient.playKnifeInspect(Minecraft.getInstance());
    }
    private static int demoTrack(HeroActionCatalog.Action action,int style){
        return switch(action){case FIRST_DRAW,DRAW->1;case INSPECT->2+style;case ATTACK->5;
            default->throw new IllegalArgumentException("Unsupported butterfly action: "+action);};
    }
    static float demoDuration(HeroActionCatalog.Action action,int style){return clips[demoTrack(action,style)].seconds();}
    static void demo(LocalPlayer p,HeroActionCatalog.Action action,int style){
        if(!equipped(p))return;
        if(owner!=p){ButterflyKnifeAudio.stop();owner=p;held=swung=queuedAttack=false;transitionFrom=null;variant=0;}
        begin(demoTrack(action,style),p.tickCount,action==HeroActionCatalog.Action.DRAW||action==HeroActionCatalog.Action.FIRST_DRAW?0:1.6f);
        demoUntil=p.tickCount+(int)java.lang.Math.ceil(demoDuration(action,style)*20)+1;
        if(OctanePov.action==2&&Heroes.state(p).octane())LegendVoiceClient.playKnifeInspect(Minecraft.getInstance());
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer p,float partial){
        if(p==null||owner!=p||!held||!equipped(p)||!p.isAlive()||p.isSpectator())return null;
        float age=java.lang.Math.max(0,p.tickCount+HeirloomClock.partial(p,partial)-began)/20f;
        float time=switch(action){case 0->clips[0].seconds();case 4->age%clips[4].seconds();
            default->java.lang.Math.min(age,clips[action].seconds());};
        return new HeirloomPoseClient.Track(HeroActionCatalog.Weapon.BUTTERFLY_KNIFE,
                Integer.toString(action),action==3?1:0,began,time);
    }
    static HeirloomThirdPerson.Frame thirdPersonFrame(HeirloomPoseClient.Track track,Player player,float partial){
        int id;
        try{id=Integer.parseInt(track.clip());}catch(NumberFormatException invalid){return null;}
        if(id<0||id>5)return null;
        Frame frame=player!=null&&player==owner&&held&&id==action&&track.sequence()==began
                ?pose(owner.tickCount+HeirloomClock.partial(owner,partial)):clips[id].at(track.time());
        return new HeirloomThirdPerson.Frame(new Vector3f(frame.main),new Vector3f(frame.off),
                armFrame(frame.main,true),armFrame(frame.off,false),
                (poses,out,light,supportFree,hand)->{
                    int first=0;
                    for(int i=0;i<frame.joints.length;i++){
                        poses.pushPose();
                        poses.mulPose(frame.joints[i].matrix());
                        int last=first+counts[i];
                        Mesh.OCTANE_KNIFE.submitRange(poses,out,light,OverlayTexture.NO_OVERLAY,-1,first,last);
                        poses.popPose();
                        first=last;
                    }
                });
    }
    static HeirloomThirdPerson.Frame restFrame(){
        // Idle holds its final frame; frame zero is still the raised entry pose.
        return thirdPersonFrame(new HeirloomPoseClient.Track(HeroActionCatalog.Weapon.BUTTERFLY_KNIFE,
                "0",0,0,clips[0].seconds()),null,0);
    }
    private static ArmFrame armFrame(Vector3f palm,boolean right){
        return ArmFrame.at(new Motion.Pose(palm.x,palm.y,palm.z,0,0,0),right,false);
    }
    static void knife(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,float partial,int light,boolean mirror){
        var p=Minecraft.getInstance().player;
        if(p==null)return;
        partial=HeirloomClock.partial(p,partial);
        Frame frame=held&&p==owner?pose(p.tickCount+partial):clips[1].frames[0];
        // The original held pose is still. Add only a small gait offset when actually walking.
        float gait=action==0?p.walkAnimation.speed(partial)*.007f*(float)java.lang.Math.sin(p.walkAnimation.position(partial)*2):0;
        poses.pushPose();poses.translate(0,gait,0);
        boolean off=p.getOffhandItem().isEmpty()&&!stimActive(p,partial);
        if(off && action==3 && p==owner && held){
            float f=(p.tickCount-began+partial)*clips[3].fps/20f;
            float weight=inspectContactWeight(f);
            if(weight>0){
                var tip=frame.joints[5].matrix().transformPosition(new Vector3f(.00404533f,-.00004556f,-.00004556f));
                frame=touchTip(frame,tip,slim(state),mirror,true,weight);
            }
        }
        render(frame,true,state,poses,collector,light,mirror,true,off,false);
        poses.popPose();
    }
    private record Phase(int id,float time,boolean surge){}
    record Injection(Matrix4f model,Vector3f palm,boolean surge){}
    private static Phase syringe(net.minecraft.world.entity.player.Player p,float partial){
        var s=OctaneAbilities.state(p);if(s.stimUntil()<=0||p.isSpectator()||!p.isAlive())return null;
        long tick=p.level().getGameTime();
        float age=(tick-(s.stimReady()-OctaneAbilities.STIM_COOLDOWN)+partial)/20f;
        float left=(s.stimUntil()-tick-partial)/20f;
        boolean surge=s.surgeUntil()!=0;
        int draw=surge?9:6, idle=surge?10:7, end=surge?11:8;
        if(age<0)age=0;
        if(age<clips[draw].seconds())return new Phase(draw,age,surge);
        if(left>0)return new Phase(idle,(age-clips[draw].seconds())%clips[idle].seconds(),surge);
        return -left<clips[end].seconds()?new Phase(end,-left,surge):null;
    }
    private static float ease(float value){
        float t=java.lang.Math.clamp(value,0f,1f);
        return t*t*(3f-2f*t);
    }
    private static float inspectContactWeight(float f){
        return ease((f-178f)/14f)*(1f-ease((f-210f)/19f));
    }
    private static boolean slim(PlayerRenderState state){
        var skin=state.avatarRenderState.skin;
        return skin!=null&&skin.model()==net.minecraft.world.entity.player.PlayerModelType.SLIM;
    }
    private static float contactWeight(Phase phase){
        float duration=clips[phase.surge?9:6].seconds();
        if(phase.id==7||phase.id==10)return 1f;
        if(phase.id==6)return ease((phase.time-duration*.24f)/(duration*.76f));
        if(phase.id==9)return ease((phase.time-duration*.58f)/(duration*.42f));
        if(phase.id==8||phase.id==11)return 1f-ease(phase.time/.12f);
        return 0f;
    }
    private static Frame touchTip(Frame frame,Vector3f tip,boolean slim,boolean mirror,boolean knife,float weight){
        if(weight<=0)return frame;
        if(mirror)tip.x=-tip.x;
        var target=new Vector3f(frame.off);
        for(int i=0;i<8;i++){
            var wrist=new Motion.Pose(target.x,target.y,target.z,0,0,0);
            var socket=FirstPerson.armSocket(wrist,false,mirror,slim,knife);
            var delta=tip.sub(socket,new Vector3f());
            if(mirror)delta.x=-delta.x;
            if(delta.lengthSquared()<1e-8f)break;
            target.add(delta);
        }
        return new Frame(frame.main,frame.off.lerp(target,weight,new Vector3f()),frame.joints);
    }
    private static boolean stimActive(LocalPlayer p,float partial){return Heroes.state(p).octane()&&syringe(p,partial)!=null;}
    static Injection observed(net.minecraft.world.entity.player.Player p,float partial){
        var phase=syringe(p,partial);if(phase==null)return null;
        var pose=clips[phase.id].at(phase.time);
        return new Injection(pose.joints[0].matrix(),pose.off,phase.surge);
    }
    static boolean stim(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,float partial){
        var p=Minecraft.getInstance().player;if(p==null||state.avatarRenderState==null||!Heroes.state(p).octane())return false;
        var phase=syringe(p,partial);if(phase==null)return false;var av=state.avatarRenderState;
        boolean mirror=av.mainArm==HumanoidArm.LEFT;
        var frame=clips[phase.id].at(phase.time);
        var tip=frame.joints[0].matrix().transformPosition(phase.surge
                ?new Vector3f(.0007743f,-.34957075f,-.000043f):new Vector3f(0,-.3496568f,-.000043f));
        frame=touchTip(frame,tip,slim(state),mirror,false,contactWeight(phase));
        render(frame,false,state,poses,collector,av.lightCoords,mirror,false,true,phase.surge);return true;
    }
    static boolean replacesOffhand(float partial){var p=Minecraft.getInstance().player;return p!=null&&stimActive(p,partial);}
    private static void render(Frame a,boolean knife,PlayerRenderState state,PoseStack p,SubmitNodeCollector c,int light,boolean mirror,boolean main,boolean off,boolean surge){
        if(!state.avatarRenderState.isInvisible){
            if(main)arm(a.main,true,mirror,state,p,c,light);
            if(off)arm(a.off,false,mirror,state,p,c,light);
        }
        int first=0;for(int i=0;i<a.joints.length;i++){p.pushPose();if(mirror)p.scale(-1,1,1);
            p.mulPose(a.joints[i].matrix());
            if(knife){int last=first+counts[i];Mesh.OCTANE_KNIFE.submitRange(p,c,light,OverlayTexture.NO_OVERLAY,-1,first,last);first=last;}
            else if(surge){Mesh.OCTANE_EPIPEN_SURGE.submit(p,c,light,OverlayTexture.NO_OVERLAY);Mesh.OCTANE_EPIPEN_GLASS.submit(p,c,light,OverlayTexture.NO_OVERLAY);}
            else Mesh.OCTANE_EPIPEN_BODY.submit(p,c,light,OverlayTexture.NO_OVERLAY);
            p.popPose();
        }
    }
    private static void arm(Vector3f v,boolean right,boolean mirror,PlayerRenderState s,PoseStack p,SubmitNodeCollector c,int l){
        FirstPerson.arm(s,p,c,l,new Motion.Pose(v.x,v.y,v.z,0,0,0),right,mirror);
    }
    private OctanePov(){}
}
