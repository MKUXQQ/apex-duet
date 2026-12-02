package dev.apexduet.hero;
import static dev.apexduet.hero.OctaneAbilities.*;
final class OctaneRules {
    static float cost(HeroState h){return STIM_HEALTH_COST-(h.blue()==1?5f/HeroState.APEX_PER_HP:0);}
    static int surgeTicks(HeroState h,float hp,float max){return STIM_DURATION+(h.purple()==1?Math.round(120*Math.clamp((max-hp)/Math.max(1,max-1),0,1)):0);}
    static float remainingHealth(float hp,float hit){return Float.isFinite(hit)&&hit>0?Math.max(0,hp-hit):hp;}
    private OctaneRules(){}
}
