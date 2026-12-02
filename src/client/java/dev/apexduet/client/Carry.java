package dev.apexduet.client;

import static dev.apexduet.client.Motion.*;

public final class Carry {
    private float phase, previousPhase, speed, previousSpeed, run, previousRun, crouch, previousCrouch;
    private float phaseStep;
    private boolean wasSprinting,wasCrouching,fromSlide;
    private float slide,previousSlide,standTime=1,previousStandTime=1;

    public void reset(boolean sprinting, boolean crouching) {
        phase=previousPhase=speed=previousSpeed=phaseStep=0;
        run=previousRun=sprinting?1:0;
        crouch=previousCrouch=crouching?1:0;
        wasSprinting=sprinting;wasCrouching=crouching;fromSlide=false;
        slide=previousSlide=0;standTime=previousStandTime=1;
    }

    public void tick(double distance, boolean sprinting, boolean crouching, boolean grounded) {
        previousPhase=phase; previousSpeed=speed; previousRun=run; previousCrouch=crouch;
        previousSlide=slide;previousStandTime=standTime;
        float step=grounded && distance<1.2 ? (float)distance : 0;
        if(crouching && !wasCrouching)fromSlide=wasSprinting;
        if(!crouching && wasCrouching){standTime=previousStandTime=0;}
        standTime=Math.min(1f,standTime+.05f);
        slide+=Math.clamp((crouching && fromSlide && step>.12f?1f:0f)-slide,-.23f,.33f);
        wasSprinting=sprinting;wasCrouching=crouching;
        float phaseBefore=phase;
        phase+=step*(sprinting?1.55f:2.50f);
        phaseStep=phase-phaseBefore;
        if(previousPhase>Math.PI*2){previousPhase-=(float)(Math.PI*2);phase-=(float)(Math.PI*2);}
        speed+=.42f*(Math.min(1,step/(sprinting?.245f:.16f))-speed);
        run+=Math.clamp((sprinting?1f:0f)-run,-.28f,.28f);
        crouch+=Math.clamp((crouching?1f:0f)-crouch,-.30f,.30f);
    }

    public Pose pose(boolean right,float partial,float seconds) {
        return poseAtLag(right,partial,seconds,0);
    }

    Pose poseAtLag(boolean right,float partial,float seconds,float age) {
        float phaseAt=previousPhase+(phase-previousPhase)*partial;
        phaseAt-=phaseStep*age*20;
        float step=previousSpeed+(speed-previousSpeed)*partial;
        float running=previousRun+(run-previousRun)*partial;
        float low=previousCrouch+(crouch-previousCrouch)*partial;
        Pose pose=pose(right,phaseAt,step,running,low,seconds-age);
        float sliding=previousSlide+(slide-previousSlide)*partial;
        pose=Pose.mix(pose,pose(right,phaseAt,step,1,0,seconds-age),sliding);
        float stand=Math.max(0,previousStandTime+(standTime-previousStandTime)*partial-age);
        float recovery=stand<.4f?(float)Math.sin(Math.PI*stand/.4f)*(1-low):0;
        return pose.shift((right?1:-1)*.039f*recovery,-.15f*recovery,-.036f*recovery,
                (right?-11:16)*recovery,7*recovery,(fromSlide?35:18)*recovery);
    }

    public static Pose pose(boolean right,float phase,float step,float run,float low,float seconds){
        float side=right?1:-1;
        float swing=(float)Math.sin(phase)*side*step;
        float rise=(float)Math.cos(phase*2)*step;
        float breath=.0035f*(float)Math.sin(seconds*2)*(1-step);
        Pose walk=(right?R:L).shift(.021f*swing,.012f*rise+.013f*swing+breath,-.023f*swing,
                2.2f*swing,2.8f*swing,1.4f*rise);
        Pose sprint=(right?RUN_R:RUN_L).shift((right?.028f:.048f)*swing,
                (right?.018f:.013f)*rise+(right?.015f:.009f)*swing,-.024f*swing,
                (right?2.7f:4.3f)*swing,(right?2.1f:3.4f)*swing,2.2f*rise);
        return Pose.mix(Pose.mix(walk,sprint,run),right?LOW_R:LOW_L,low);
    }

}
