package dev.apexduet.hero;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
public class OctaneStateCheck{
    static void ok(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args){
        var h=HeroState.EMPTY.select(HeroState.OCTANE);
        ok(h.pendingTier()==0);h=h.earn(HeroState.BLUE_EVO);ok(h.pendingTier()==2);h=h.blue(1).earn(HeroState.PURPLE_EVO);
        ok(h.pendingTier()==3);h=h.purple(1);ok(h.pendingTier()==0);
        var other=h.select(HeroState.VANTAGE);ok(other.blue()==0&&other.purple()==0);ok(other.select(HeroState.OCTANE).purple()==1);
        ok(OctaneRules.cost(h)==3&&OctaneRules.cost(h.blue(2))==4);
        ok(OctaneRules.surgeTicks(h,20,20)==120&&OctaneRules.surgeTicks(h,1,20)==240&&OctaneRules.surgeTicks(h,10,20)>120);
        ok(OctaneRules.surgeTicks(h.purple(2),1,20)==120);
        var legacy=OctaneAbilities.State.CODEC.parse(JsonOps.INSTANCE,JsonParser.parseString("{\"pad_ready\":1200,\"stim_ready\":25}")).getOrThrow();
        ok(legacy.charges(30)==1 && legacy.charges(1200)==2);
        var full=OctaneAbilities.State.EMPTY;var one=full.spentPad(23992);var none=one.spentPad(24004);
        ok(one.charges(23993)==1 && none.charges(24004)==0 && none.charges(23992+1800)==1 && none.charges(23992+3600)==2);
        var base=new OctaneAbilities.State(220,114,0,0,0,0);ok(!base.canStim(113)&&base.canStim(114));
        var surge=new OctaneAbilities.State(234,128,0,0,234,514);ok(!surge.canStim(233)&&surge.canStim(234));
        var buf=Unpooled.buffer();try{OctaneAbilities.State.STREAM.encode(buf,surge);ok(surge.equals(OctaneAbilities.State.STREAM.decode(buf)));}finally{buf.release();}
        float health=OctaneRules.remainingHealth(20,7);ok(health==13&&OctaneRules.remainingHealth(health,13)==0);
        ok(OctaneRules.remainingHealth(health,Float.NaN)==health);
        System.out.println("PASS: upgrade path, cross-legend picks, health costs, Surge durations, charge recharge, old-save decode, network round trip and pad HP.");
    }
}
