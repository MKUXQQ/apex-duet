package dev.apexduet.client;

import java.lang.reflect.Field;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.Motion.*;

/** A draw interrupted while both blades are airborne must preserve both world transforms. */
public final class HeirloomContinuityCheck {
    private static void check(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}
    private static float distance(Pose a,Pose b){
        return Vector3f.distance(a.x(),a.y(),a.z(),b.x(),b.y(),b.z());
    }
    private static void setEntry(String field,Pose value)throws Exception{
        Field f=DuetClient.class.getDeclaredField(field);f.setAccessible(true);f.set(null,value);
    }
    public static void main(String[] args)throws Exception{
        int samples=0;
        int[] counts={11,12,1};
        for(int group=0;group<3;group++)for(int style=0;style<counts[group];style++){
            for(int i=0;i<=120;i++){
                var s=HeirloomCapture.bat(group,style,i/120f);
                check(s.grip().isFinite()&&s.main().isFinite()&&s.support().isFinite(),"bat "+group+" "+style);
                check(Math.abs(s.orientation().lengthSquared()-1)<.0001,"bat rotation");samples++;
            }
        }
        float maxInstant=0, maxReturn=0, maxHeld=0;
        for(int style=0;style<9;style++)for(int i=0;i<=100;i+=2){
            setEntry("entryRight",null);setEntry("entryLeft",null);FirstPerson.resetBladeEntry();
            float time=duration(Clip.DRAW,style)*i/100f;
            Pose[] palm=new Pose[2],blade=new Pose[2];
            for(int h=0;h<2;h++){
                boolean right=h==0;
                palm[h]=FirstPerson.wristPose(Clip.DRAW,right,time,style,right?R:L);
                blade[h]=FirstPerson.weaponPose(Clip.DRAW,right,time,style,palm[h]);
            }
            FirstPerson.captureBlades(Clip.DRAW,time,style,palm[0],palm[1]);
            setEntry("entryRight",palm[0]);setEntry("entryLeft",palm[1]);
            for(int h=0;h<2;h++){
                boolean right=h==0;Pose home=right?R:L;
                Pose wrist=FirstPerson.wristPose(Clip.STRIKE,right,0,2,home);
                Pose now=FirstPerson.weaponPose(Clip.STRIKE,right,0,2,wrist);
                maxInstant=Math.max(maxInstant,distance(now,blade[h]));
                check(Math.abs(now.rotation().dot(blade[h].rotation()))>.99999,"snapped angle");
                float end=duration(Clip.STRIKE,2);
                Pose closed=FirstPerson.wristPose(Clip.STRIKE,right,end,2,home);
                Pose caught=FirstPerson.weaponPose(Clip.STRIKE,right,end,2,closed);
                maxReturn=Math.max(maxReturn,Math.max(distance(home,closed),distance(home,caught)));
                for(boolean mirror:new boolean[]{false,true}){
                    var f=ArmFrame.at(wrist,right,mirror);
                    float dx=f.x()-(mirror?-wrist.x():wrist.x());
                    check(Math.abs(Math.abs(dx)-.024f)<.00001,"mirrored skin moved away");samples++;
                }
            }
        }
        setEntry("entryRight",null);setEntry("entryLeft",null);FirstPerson.resetBladeEntry();
        for(Clip c:new Clip[]{Clip.INSPECT_SPIN,Clip.SPRINT_SPIN,Clip.PALM_SPIN})
            for(boolean right:new boolean[]{true,false})for(int i=0;i<=120;i++){
                float t=duration(c)*i/120f;Pose palm=FirstPerson.wristPose(c,right,t,0,right?R:L);
                maxHeld=Math.max(maxHeld,distance(palm,FirstPerson.weaponPose(c,right,t,0,palm)));samples++;
            }
        check(maxInstant<.00001&&maxReturn<.00001&&maxHeld<.00001,"grip position continuity");
        System.out.printf("PASS %d poses; interruption=%.9f return=%.9f palm spins=%.9f%n",
                samples,maxInstant,maxReturn,maxHeld);
    }
}
