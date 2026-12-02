import dev.apexduet.client.Motion;
import dev.apexduet.client.Motion.*;
import dev.apexduet.client.InspectProps;
import dev.apexduet.client.Carry;
import dev.apexduet.client.ArmFrame;
import dev.apexduet.client.Trail;
import dev.apexduet.client.FirstPerson;
import java.util.*;

class MotionCheck {
    private static void printPose(String shot,String part,Pose pose){
        if(pose==null)return;
        System.out.printf(Locale.ROOT,"%s %s %.6f %.6f %.6f %.6f %.6f %.6f%n",
            shot,part,pose.x(),pose.y(),pose.z(),pose.angle(),pose.pitch(),pose.roll());
    }
    public static void main(String[] args){
        if(args.length>0){
            for(String record:args){
                String[] parts=record.split(",");
                boolean gait=parts[0].equals("RUN")||parts[0].equals("WALK");
                boolean runningSpin=parts[0].equals("SPIN")||parts[0].equals("SPRINT_SPIN");
                boolean spin=runningSpin||parts[0].equals("INSPIN")||parts[0].equals("INSPECT_SPIN");
                Clip c=gait?Clip.REST:runningSpin?Clip.SPRINT_SPIN:
                        spin?Clip.INSPECT_SPIN:Clip.valueOf(parts[0]);
                float t=Float.parseFloat(parts[1]);
                int style=parts.length>2?Integer.parseInt(parts[2]):0;
                for(boolean right:new boolean[]{false,true}){
                    boolean moving=gait||runningSpin;
                    Pose carrying=Carry.pose(right,moving?t:0,moving?1:0,moving?1:0,0,0);
                    Pose wrist=FirstPerson.wristPose(c,right,t,style,carrying);
                    var f=ArmFrame.at(wrist,right,false);
                    System.out.printf(Locale.ROOT,"%s arm_%s %f %f %f %f %f %f %f %f %f %f %f %f%n",
                            record,right?"r":"l",f.x(),f.y(),f.z(),f.xx(),f.xy(),f.xz(),f.yx(),f.yy(),f.yz(),f.zx(),f.zy(),f.zz());
                    if(!InspectProps.active(c,t) || c==Clip.TOAST && right && t>1.58f && t<2.56f){
                        printPose(record,"blade",Motion.bladePose(c,right,t,style,wrist));
                        if(Motion.hasTrail(c)){
                            Carry trailCarry=new Carry();
                            trailCarry.reset(gait||runningSpin,false);
                            for(var ribbon:Trail.ribbons(c,right,t,style,trailCarry,1f,1f)){
                                System.out.printf(Locale.ROOT,"%s ribbon %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f%n",
                                        record,ribbon.tipNow().x(),ribbon.tipNow().y(),ribbon.tipNow().z(),
                                        ribbon.heelNow().x(),ribbon.heelNow().y(),ribbon.heelNow().z(),
                                        ribbon.heelOld().x(),ribbon.heelOld().y(),ribbon.heelOld().z(),
                                        ribbon.tipOld().x(),ribbon.tipOld().y(),ribbon.tipOld().z(),
                                        ribbon.fadeNow(),ribbon.fadeOld());
                            }
                        }
                    }
                    for(var part:InspectProps.Part.values()){
                        boolean rightHand=part==InspectProps.Part.STICKS || part==InspectProps.Part.SUSHI;
                        if(right==rightHand)printPose(record,part.name().toLowerCase(Locale.ROOT),InspectProps.pose(part,c,t,wrist));
                    }
                }
            }
            return;
        }
        int frames=0;
        var rng=new Random(203);
        var inspectChoices=List.of(Clip.INSPECT_SPIN,Clip.INSPECT_HELIX,Clip.INSPECT_FLIP,
                Clip.INSPECT_FAN,Clip.INSPECT_ORBIT,Clip.INSPECT_REVERSE,Clip.INSPECT_CROSS,
                Clip.INSPECT_TWISTER,Clip.INSPECT_SNAPBACK,Clip.INSPECT_MILL,Clip.INSPECT_RICOCHET);
        var chosen=EnumSet.noneOf(Clip.class);
        var inspectCounts=new EnumMap<Clip,Integer>(Clip.class);
        for(int i=0;i<110_000;i++){
            Clip clip=Motion.inspect(rng,false);
            chosen.add(clip);
            inspectCounts.merge(clip,1,Integer::sum);
            if(InspectProps.active(clip,Motion.duration(clip)*.5f))
                throw new AssertionError("Inspect replaces the blades "+clip);
        }
        if(!chosen.equals(EnumSet.copyOf(inspectChoices)))
            throw new AssertionError("Inspect pool "+chosen);
        int minInspect=inspectChoices.stream().mapToInt(inspectCounts::get).min().orElseThrow();
        int maxInspect=inspectChoices.stream().mapToInt(inspectCounts::get).max().orElseThrow();
        if(maxInspect-minInspect>900)throw new AssertionError("Inspect odds are not even "+inspectCounts);
        for(int i=0;i<100;i++)if(Motion.inspect(rng,true)!=Clip.SUSHI_FRONT)
            throw new AssertionError("Crouch food action changed");
        int dualDrawStyles=0;
        for(int style=0;style<9;style++)if(Motion.hasDualDrawPop(style))dualDrawStyles++;
        if(dualDrawStyles!=7)throw new AssertionError("Expected a stronger bilateral draw chance");
        var drawCounts=new int[9];
        int selectedDualDraws=0;
        for(int i=0;i<90_000;i++){
            int style=Motion.drawStyle(rng);
            drawCounts[style]++;
            if(Motion.hasDualDrawPop(style))selectedDualDraws++;
        }
        int minDraw=Arrays.stream(drawCounts).min().orElseThrow();
        int maxDraw=Arrays.stream(drawCounts).max().orElseThrow();
        if(maxDraw-minDraw>900 || Math.abs(selectedDualDraws-70_000)>650)
            throw new AssertionError("Draw styles are not evenly sampled "+Arrays.toString(drawCounts));
        for(var clip:Clip.values()){
            int variants=clip==Clip.DRAW?9:clip==Clip.STRIKE?10:1;
            for(int i=0;i<variants;i++)for(boolean right:new boolean[]{true,false}){
                float duration=Motion.duration(clip,i);
                Pose home=right?Motion.R:Motion.L;
                for(int f=0;f<=Math.ceil(duration*60);f++){
                    float t=f/60f;
                    var wrist=Motion.pose(clip,right,t,i);
                    var blade=Motion.bladePose(clip,right,t,i,wrist);
                    if(!Float.isFinite(blade.x()+blade.y()+blade.z()+blade.angle()+blade.pitch()+blade.roll()))
                        throw new AssertionError(clip+" "+t);
                    frames++;
                }
                var end=Motion.pose(clip,right,duration+.01f,i);
                if(Math.abs(end.x()-home.x())+Math.abs(end.y()-home.y())+Math.abs(end.z()-home.z())>.0001f ||
                   Math.abs(Math.IEEEremainder(end.angle()-home.angle(),360))>.002 ||
                   Math.abs(Math.IEEEremainder(end.pitch()-home.pitch(),360))>.002 ||
                   Math.abs(Math.IEEEremainder(end.roll()-home.roll(),360))>.002)
                    throw new AssertionError("Return pose: "+clip+" "+i+" "+end);
            }
        }
        if(Carry.duringSprint(Clip.SPRINT_SPIN,true)!=Clip.SPRINT_SPIN
                ||Carry.duringSprint(Clip.INSPECT_SPIN,true)!=Clip.REST
                ||Carry.duringSprint(Clip.STRIKE,true)!=Clip.STRIKE
                ||Carry.duringSprint(Clip.TRIAL,true)!=Clip.REST)
            throw new AssertionError("Sprint action priority");
        var choreographies=inspectChoices.stream().filter(clip->clip!=Clip.INSPECT_SPIN).toList();
        for(var clip:choreographies){
            float duration=Motion.duration(clip);
            for(boolean right:new boolean[]{false,true}){
                Pose startPose=Motion.pose(clip,right,0,0),endPose=Motion.pose(clip,right,duration,0);
                if(Math.abs(startPose.x()-(right?Motion.R:Motion.L).x())>.0001f
                        ||Math.abs(endPose.x()-(right?Motion.R:Motion.L).x())>.0001f
                        ||Math.abs(endPose.y()-(right?Motion.R:Motion.L).y())>.0001f)
                    throw new AssertionError("Inspect choreography does not return "+clip);
            }
        }
        var signatures=new HashSet<String>();
        for(var clip:choreographies){
            var signature=new StringBuilder();
            for(boolean right:new boolean[]{false,true})for(float progress:new float[]{.22f,.48f,.74f}){
                Pose pose=Motion.pose(clip,right,Motion.duration(clip)*progress,0);
                signature.append(Math.round(pose.x()*1000)).append(':')
                        .append(Math.round(pose.y()*1000)).append(':')
                        .append(Math.round(pose.angle())).append(':')
                        .append(Math.round(pose.pitch())).append(':')
                        .append(Math.round(pose.roll())).append(';');
            }
            if(!signatures.add(signature.toString()))
                throw new AssertionError("Duplicate inspect choreography "+clip);
        }
        for(var clip:inspectChoices){
            Carry traceCarry=new Carry();
            traceCarry.reset(false,false);
            float t=Motion.duration(clip)*.52f;
            var ribbons=Trail.ribbons(clip,true,t,0,traceCarry,1f,1f);
            if(ribbons.length!=32)throw new AssertionError("Missing inspect trail "+clip);
            for(var ribbon:ribbons)for(var point:List.of(ribbon.tipNow(),ribbon.heelNow(),
                    ribbon.heelOld(),ribbon.tipOld()))
                if(!Float.isFinite(point.x()+point.y()+point.z()))
                    throw new AssertionError("Non-finite trail point "+clip);
        }
        for(var spin:List.of(Clip.INSPECT_SPIN,Clip.SPRINT_SPIN))
            for(int style=0;style<3;style++)for(boolean right:new boolean[]{false,true}){
                Pose carrying=Carry.pose(right,0,1,1,0,0);
                Pose start=Motion.bladePose(spin,right,0,style,carrying);
                Pose middle=Motion.bladePose(spin,right,Motion.duration(spin)*.5f,style,carrying);
                Pose end=Motion.bladePose(spin,right,Motion.duration(spin),style,carrying);
                if(Math.abs(Math.IEEEremainder(end.roll()-start.roll(),360))>.002f
                        || Math.abs(end.z()-start.z())>.0001f
                        || Math.abs(middle.angle()-start.angle())<300)
                    throw new AssertionError("Spin does not return to its carry pose "+spin);
        }
        for(var clip:List.of(Clip.TOAST)){
            var part=InspectProps.Part.CORK;
            float release=7.18f;
            Pose before=InspectProps.pose(part,clip,release,Motion.pose(clip,false,release,0));
            Pose after=InspectProps.pose(part,clip,release+.001f,Motion.R);
            Pose later=InspectProps.pose(part,clip,release+.26f,Motion.L);
            if(before==null||after==null||later==null||Math.abs(before.y()-after.y())>.002f||
                    later.y()<=after.y())
                throw new AssertionError("Detached prop "+clip);
        }
        for(int i=0;i<360;i++)for(boolean right:new boolean[]{false,true}){
            Pose w=Carry.pose(right,(float)Math.toRadians(i),1,1,0,0);
            double a=Math.toRadians(w.angle()),p=Math.toRadians(w.pitch());
            double depth=-w.z()+.89*Math.sin(p);
            double u=.5+(w.x()+.89*Math.cos(p)*Math.cos(a))/(depth*2*Math.tan(Math.toRadians(35))*16/9);
            double v=.5-(w.y()+.89*Math.cos(p)*Math.sin(a))/(depth*2*Math.tan(Math.toRadians(35)));
            if(right ? u<.56||u>.72||v<.29||v>.5 : u<.06||u>.24||v<.63||v>.84)
                throw new AssertionError("Sprint tip out of reference band "+u+" "+v);
            for(boolean mirror:new boolean[]{false,true}){
                var f=ArmFrame.at(w,right,mirror);
                if(f.xx()>-.55f || f.zy()>-.45f || Math.abs(
                        f.xx()*(f.yy()*f.zz()-f.yz()*f.zy())+f.xy()*(f.yz()*f.zx()-f.yx()*f.zz())
                        +f.xz()*(f.yx()*f.zy()-f.yy()*f.zx())-1)>.0001)
                    throw new AssertionError("Skin basis or handedness");
            }
        }
        for(var clip:List.of(Clip.SUSHI_FRONT)){
            float length=Motion.duration(clip);
            for(float t=.35f;t<length*.76f;t+=1/120f){
                Pose wrist=Motion.pose(clip,true,t,0), rods=InspectProps.pose(InspectProps.Part.STICKS,clip,t,wrist),
                        food=InspectProps.pose(InspectProps.Part.SUSHI,clip,t,wrist);
                double a=Math.toRadians(rods.angle()),p=Math.toRadians(rods.pitch());
                double error=Math.abs(food.x()-rods.x()-.371*Math.cos(a)*Math.cos(p))+
                        Math.abs(food.y()-rods.y()-.371*Math.sin(a)*Math.cos(p))+
                        Math.abs(food.z()-rods.z()+.371*Math.sin(p));
                if(error>.0001)throw new AssertionError("Food slipped from chopstick tips");
            }
        }
        System.out.println("PASS "+frames+" clip samples, eleven even-probability blade inspections, seven bilateral draw styles, swept purple-trail paths, sprint framing, arm axes and chopstick contacts");
    }
}
