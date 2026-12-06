package dev.apexduet.client;

import static dev.apexduet.client.DorsalDaggerMotion.Clip;

/** Native action seconds, with optical envelopes cross-checked against the official showcase. */
public record DorsalDaggerEffectState(
        float edgeWake,float beamAlpha,float beamLength,float beamRadius,
        float releaseScale,float releaseAlpha,
        float baseEnergy,float midEnergy,float tipEnergy) {

    public float finScale(int level){return 1;}
    public float finEnergy(int level){return level==0?baseEnergy:level==1?midEnergy:tipEnergy;}

    public static DorsalDaggerEffectState forAction(Clip clip,int variant,float time){
        float t=Math.max(0,time),wake=0,beam=0,length=0,radius=0,release=0,releaseAlpha=0;
        float[] energy=new float[3];
        for(int i=0;i<3;i++)energy[i]=.44f+.018f*(float)Math.sin(t*1.9f-i*.65f);
        if(clip==Clip.DRAW){
            if(Math.floorMod(variant,9)==0){
                for(int i=0;i<3;i++){
                    float charge=window(t,.75f+i*.15f,1.05f+i*.15f,1.85f,2.35f);
                    energy[i]=mix(energy[i],.78f,charge);
                }
            }
        }else if(clip==Clip.SPIN||clip==Clip.ATTACK){
            // Follow the actual blade velocity, not flash times from an obsolete video edit.
            float end=DorsalDaggerMotion.duration(clip,variant);
            float a=Math.max(0,t-.0125f),b=Math.min(end,t+.0125f);
            if(b>a){
                var from=DorsalDaggerMotion.sample(clip,variant,a,0,0,0).knife();
                var to=DorsalDaggerMotion.sample(clip,variant,b,0,0,0).knife();
                var tip=new org.joml.Vector3f(DorsalDaggerItemModel.TIP_X,DorsalDaggerItemModel.TIP_Y,0)
                        .mul(DorsalDaggerItemModel.FIRST_PERSON_SCALE);
                var p=from.rotation().transform(new org.joml.Vector3f(tip)).add(from.x(),from.y(),from.z());
                var q=to.rotation().transform(tip).add(to.x(),to.y(),to.z());
                float speed=p.distance(q)/(b-a);
                wake=(clip==Clip.SPIN?.30f:.24f)*smooth((speed-.9f)/3.8f)
                        *window(t,0,.025f,end-.04f,end);
            }
        }else if(clip==Clip.INSPECT){
            int style=Math.floorMod(variant,3);
            if(style!=0){
                // These are visible optical boundaries, not exported sequence notifies.
                // The forward shot becomes detached after 7.80; it must not remain
                // a beam attached to the blade for the remainder of that inspect.
                float start=style==1?6.50f:9.60f,full=style==1?6.73f:9.76f;
                float fade=style==1?7.53f:12.80f,end=style==1?7.80f:13.07f;
                float chargeStart=style==1?2.90f:4.50f;
                for(int i=0;i<3;i++){
                    float from=chargeStart+i*.65f;
                    float charge=smooth((t-from)/(start-.10f-from));
                    float cooling=1-smooth((t-end)/.50f);
                    energy[i]=mix(energy[i],.98f,charge*cooling);
                }
                beam=window(t,start,full,fade,end);
                length=(style==1?1.25f:6.5f)*smooth((t-start)/.10f);
                radius=(style==1?.115f:.095f)*(.16f+.84f*smooth((t-start)/.16f));
                radius*=1-.90f*smooth((t-fade)/(end-fade));
                if(style==2){
                    // A short, faint continuous mouth flow precedes the hard sky ray.
                    // It is the same fixed mesh, never a smoke/point emitter.
                    float pre=.10f*smooth((t-7.43f)/.45f)*(1-smooth((t-start)/.10f));
                    beam=Math.max(beam,pre);
                    float extension=smooth((t-start)/.10f);
                    if(pre>0){
                        length=mix(.32f,length,extension);
                        radius=mix(.045f,radius,extension);
                    }
                }
            }
        }
        return new DorsalDaggerEffectState(wake,beam,length,radius,release,releaseAlpha,energy[0],energy[1],energy[2]);
    }
    static float mix(float a,float b,float t){return a+(b-a)*t;}
    static float smooth(float t){t=Math.clamp(t,0,1);return t*t*(3-2*t);}
    static float window(float t,float a,float b,float c,float d){return smooth((t-a)/(b-a))*(1-smooth((t-c)/(d-c)));}
}
