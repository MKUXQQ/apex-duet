package dev.apexduet.client;

import static dev.apexduet.client.Motion.Pose;
import org.joml.Vector3f;

/** Tick state for movement that is outside the stationary weapon demonstration. */
final class FoxBladeCarry {
    private record State(float phase,float pace,float sprint,float crouch,float air,float slide) {}
    private State last,now;
    private int sinceSprint,land;
    private boolean grounded,sliding;
    FoxBladeCarry(){reset(true,false);}
    void reset(boolean ground,boolean crouch){
        grounded=ground;sliding=false;sinceSprint=land=100;
        last=now=new State(0,0,0,crouch?1:0,ground?0:1,0);
    }
    private static float ease(float a,float b,float step){return a+Math.clamp(b-a,-step,step);}
    void tick(float distance,boolean sprint,boolean crouch,boolean ground){
        last=now;
        sinceSprint=sprint?0:Math.min(100,sinceSprint+1);
        if(crouch&&last.crouch==0&&sinceSprint<5&&distance>.075f)sliding=true;
        if(!crouch||distance<.045f)sliding=false;
        land=ground&&!grounded?0:Math.min(100,land+1);
        grounded=ground;
        float stride=ground?Math.clamp(distance,0,.36f):0;
        now=new State(last.phase+stride*(sprint?2.55f:3.9f),
                ease(last.pace,Math.min(1,stride/.18f),.25f),
                ease(last.sprint,sprint?1:0,.22f),ease(last.crouch,crouch?1:0,.22f),
                ease(last.air,ground?0:1,.25f),ease(last.slide,sliding?1:0,.20f));
        if(last.phase>6.284f){
            float lap=(float)(2*Math.PI);
            last=new State(last.phase-lap,last.pace,last.sprint,last.crouch,last.air,last.slide);
            now=new State(now.phase-lap,now.pace,now.sprint,now.crouch,now.air,now.slide);
        }
    }
    private static float lerp(float a,float b,float f){return a+(b-a)*f;}
    record Offset(float x,float y,float z,float direction,float lift,float twist) {
        Pose hand(Pose p){return p.shift(x,y,z,direction,lift,twist);}
        Pose blade(Pose p){
            float rad=(float)(Math.PI/180);
            var q=p.rotation().rotateLocalZ(-direction*rad).rotateLocalX(lift*rad).rotateX(twist*rad);
            var e=q.getEulerAnglesZYX(new Vector3f()).div(rad);
            return new Pose(p.x()+x,p.y()+y,p.z()+z,e.z,e.y,e.x);
        }
    }
    Offset at(boolean right,float f,float seconds){
        float side=right?1:-1, g=lerp(last.phase,now.phase,f);
        float low=lerp(last.crouch,now.crouch,f),run=lerp(last.sprint,now.sprint,f);
        float air=lerp(last.air,now.air,f),slide=lerp(last.slide,now.slide,f);
        float pace=lerp(last.pace,now.pace,f)*(1-.84f*low)*(1-slide)*(1-air);
        float stride=(float)Math.sin(g)*side*pace,step=(float)Math.cos(2*g)*pace;
        float breath=(float)Math.sin(seconds*1.65f)*side*(1-.65f*pace);
        float settle=land>=6?0:(float)Math.sin(Math.PI*Math.min(1,(land+f)/6));
        return new Offset(stride*(.012f+.034f*run)+side*(air*.014f+slide*.045f),
                .0025f*breath+stride*(.010f+.019f*run)+.007f*step-.034f*low+.016f*air-.044f*settle,
                -stride*(.017f+.040f*run)-.052f*air-.065f*slide+.012f*settle,
                side*(1.0f+3.8f*run)*stride+side*(slide*5.5f+air*2.5f),
                .8f*breath+1.8f*stride+2.6f*air-2.8f*settle,
                .65f*breath+(1.4f+3.4f*run)*stride+side*(3*air+4*slide));
    }
}
