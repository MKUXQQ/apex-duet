package dev.apexduet.hero;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record HeroState(int legend, int evo, int maggieBlue, int maggiePurple, int vantageBlue, int vantagePurple,
                        int octaneBlue, int octanePurple, int pathfinderBlue, int pathfinderPurple,
                        long drillAt, long spareAt, long ballAt, long ziplineSpareAt, float shield, boolean evolving) {
    public static final int NONE=0, MAGGIE=1, VANTAGE=2, OCTANE=3, PATHFINDER=4;
    public static final int TACTICAL=28*20, PATHFINDER_TACTICAL=20*20, ULTIMATE=120*20, BLUE_EVO=450, PURPLE_EVO=BLUE_EVO+1700, APEX_PER_HP=5;
    private record UltCooldowns(long ballAt,long ziplineSpareAt) {}
    private static final MapCodec<UltCooldowns> ULT_COOLDOWNS=RecordCodecBuilder.mapCodec(i->i.group(
        Codec.LONG.fieldOf("ball_at").forGetter(UltCooldowns::ballAt),
        Codec.LONG.optionalFieldOf("zipline_spare_at",0L).forGetter(UltCooldowns::ziplineSpareAt)
    ).apply(i,UltCooldowns::new));
    public static final HeroState EMPTY=new HeroState(NONE,0,0,0,0,0,0,0,0,0,0,0,0,0,10f,false);
    public static final Codec<HeroState> CODEC=RecordCodecBuilder.create(i->i.group(
        Codec.intRange(NONE,PATHFINDER).optionalFieldOf("legend",-1).forGetter(HeroState::legend),
        Codec.BOOL.optionalFieldOf("maggie",false).forGetter(HeroState::maggie),
        Codec.intRange(0,PURPLE_EVO).fieldOf("evo").forGetter(HeroState::evo),
        Codec.intRange(0,2).fieldOf("blue").forGetter(HeroState::maggieBlue),
        Codec.intRange(0,2).fieldOf("purple").forGetter(HeroState::maggiePurple),
        Codec.intRange(0,2).optionalFieldOf("vantage_blue",0).forGetter(HeroState::vantageBlue),
        Codec.intRange(0,2).optionalFieldOf("vantage_purple",0).forGetter(HeroState::vantagePurple),
        Codec.intRange(0,2).optionalFieldOf("octane_blue",0).forGetter(HeroState::octaneBlue),
        Codec.intRange(0,2).optionalFieldOf("octane_purple",0).forGetter(HeroState::octanePurple),
        Codec.intRange(0,2).optionalFieldOf("pathfinder_blue",0).forGetter(HeroState::pathfinderBlue),
        Codec.intRange(0,2).optionalFieldOf("pathfinder_purple",0).forGetter(HeroState::pathfinderPurple),
        Codec.LONG.fieldOf("drill_at").forGetter(HeroState::drillAt),
        Codec.LONG.fieldOf("spare_at").forGetter(HeroState::spareAt),
        ULT_COOLDOWNS.forGetter(s->new UltCooldowns(s.ballAt(),s.ziplineSpareAt())),
        Codec.FLOAT.optionalFieldOf("shield_hp",-1f).forGetter(HeroState::shield),
        Codec.BOOL.optionalFieldOf("evolving",false).forGetter(HeroState::evolving)
    ).apply(i,HeroState::load));
    public static final StreamCodec<ByteBuf,HeroState> STREAM=StreamCodec.composite(
        ByteBufCodecs.VAR_INT,HeroState::legend,ByteBufCodecs.VAR_INT,HeroState::evo,
        ByteBufCodecs.VAR_INT,s->s.maggieBlue | s.maggiePurple<<2 | s.vantageBlue<<4 | s.vantagePurple<<6 | s.octaneBlue<<8 | s.octanePurple<<10 | s.pathfinderBlue<<12 | s.pathfinderPurple<<14,
        ByteBufCodecs.VAR_LONG,HeroState::drillAt,ByteBufCodecs.VAR_LONG,HeroState::spareAt,ByteBufCodecs.VAR_LONG,HeroState::ballAt,
        ByteBufCodecs.VAR_LONG,HeroState::ziplineSpareAt,
        ByteBufCodecs.FLOAT,HeroState::shield,ByteBufCodecs.BOOL,HeroState::evolving,
        (id,e,b,d,s,a,za,h,r)->new HeroState(id,e,b&3,(b>>2)&3,(b>>4)&3,(b>>6)&3,(b>>8)&3,(b>>10)&3,(b>>12)&3,(b>>14)&3,d,s,a,za,h,r));
    private static HeroState load(int id,boolean legacy,int eo,int mb,int mp,int vb,int vp,int ob,int op,int pb,int pp,long drill,long spare,UltCooldowns cooldowns,float hp,boolean regen) {
        if (hp<0) {
            eo=eo<100?eo*BLUE_EVO/100:BLUE_EVO+(Math.min(eo,300)-100)*(PURPLE_EVO-BLUE_EVO)/200;
            hp=capacity(eo);
        }
        return new HeroState(id<0?(legacy?MAGGIE:NONE):id,eo,mb,mp,vb,vp,ob,op,pb,pp,drill,spare,cooldowns.ballAt(),cooldowns.ziplineSpareAt(),Math.clamp(hp,0f,capacity(eo)),regen);
    }
    public boolean active() { return maggie() || vantage() || octane() || pathfinder(); }
    public boolean maggie() { return legend==MAGGIE; }
    public boolean vantage() { return legend==VANTAGE; }
    public boolean octane() { return legend==OCTANE; }
    public boolean pathfinder() { return legend==PATHFINDER; }
    public int blue() { return pathfinder()?pathfinderBlue:vantage()?vantageBlue:octane()?octaneBlue:maggie()?maggieBlue:0; }
    public int purple() { return pathfinder()?pathfinderPurple:vantage()?vantagePurple:octane()?octanePurple:maggie()?maggiePurple:0; }
    private static int capacity(int points) { return points>=PURPLE_EVO?20:points>=BLUE_EVO?15:10; }
    public int capacity() { return capacity(evo); }
    public int tier() { return capacity()/5-1; }
    public int remaining() { return Math.max(0,(evo<BLUE_EVO?BLUE_EVO:PURPLE_EVO)-evo); }
    public HeroState shield(float hp,boolean regen) {
        float value=Math.clamp(hp,0f,capacity());
        return new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,drillAt,spareAt,ballAt,ziplineSpareAt,value,regen&&value<capacity());
    }
    public HeroState select(int id) {
        return new HeroState(id,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,
                0,0,0,0,shield,id!=NONE && evolving);
    }
    public HeroState resetArmor() {
        return new HeroState(legend,0,0,0,0,0,0,0,0,0,maggiePurple==2?nextDrill():drillAt,0,ballAt,ziplineSpareAt,capacity(0),false);
    }
    public int pendingTier() {
        if (!active()) return 0;
        if (pathfinder()) {
            if (pathfinderBlue==0 && evo>=BLUE_EVO) return 2;
            if (pathfinderBlue!=0 && pathfinderPurple==0 && evo>=PURPLE_EVO) return 3;
            return 0;
        }
        if (blue()==0 && evo>=BLUE_EVO) return 2;
        return blue()!=0 && purple()==0 && evo>=PURPLE_EVO ? 3 : 0;
    }
    public HeroState earn(int amount) {
        int points=Math.clamp(evo+amount,0,PURPLE_EVO);
        return new HeroState(legend,points,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,drillAt,spareAt,ballAt,ziplineSpareAt,shield,evolving||capacity(points)>capacity());
    }
    public HeroState blue(int choice) { return new HeroState(legend,evo,maggie()?choice:maggieBlue,maggiePurple,vantage()?choice:vantageBlue,vantagePurple,octane()?choice:octaneBlue,octanePurple,pathfinder()?choice:pathfinderBlue,pathfinderPurple,drillAt,spareAt,ballAt,ziplineSpareAt,shield,evolving); }
    public HeroState purple(int choice) { return new HeroState(legend,evo,maggieBlue,maggie()?choice:maggiePurple,vantageBlue,vantage()?choice:vantagePurple,octaneBlue,octane()?choice:octanePurple,pathfinderBlue,pathfinder()?choice:pathfinderPurple,drillAt,spareAt,ballAt,pathfinder()?0:ziplineSpareAt,shield,evolving); }
    public int drillCount(long now) { return (drillAt<=now?1:0)+(maggiePurple==2 && spareAt<=now?1:0); }
    public long nextDrill() { return maggiePurple==2?Math.min(drillAt,spareAt):drillAt; }
    public HeroState useDrill(long now) {
        long ready=(maggiePurple==2?Math.max(now,Math.max(drillAt,spareAt)):now)+TACTICAL;
        boolean main=maggiePurple!=2 || drillAt<=spareAt;
        return new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,main?ready:drillAt,main?spareAt:ready,ballAt,ziplineSpareAt,shield,evolving);
    }
    public int pathfinderGrappleCount(long now) { return (drillAt<=now?1:0)+(spareAt<=now?1:0); }
    public long pathfinderGrappleNextAt(long now) {
        long next=Math.min(drillAt>now?drillAt:Long.MAX_VALUE,spareAt>now?spareAt:Long.MAX_VALUE);
        return next==Long.MAX_VALUE?now:next;
    }
    public HeroState usePathfinderGrapple(long now) {
        long ready=now+PATHFINDER_TACTICAL;
        return drillAt<=spareAt
                ? new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,ready,spareAt,ballAt,ziplineSpareAt,shield,evolving)
                : new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,drillAt,ready,ballAt,ziplineSpareAt,shield,evolving);
    }
    public int pathfinderZiplineCount(long now) { return (ballAt<=now?1:0)+(pathfinderPurple==2 && ziplineSpareAt<=now?1:0); }
    public long pathfinderZiplineNextAt(long now) {
        long next=ballAt>now?ballAt:Long.MAX_VALUE;
        if (pathfinderPurple==2 && ziplineSpareAt>now) next=Math.min(next,ziplineSpareAt);
        return next==Long.MAX_VALUE?now:next;
    }
    public HeroState usePathfinderZipline(long now) {
        long ready=now+ULTIMATE;
        if (ballAt<=now) return new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,drillAt,spareAt,ready,ziplineSpareAt,shield,evolving);
        if (pathfinderPurple==2 && ziplineSpareAt<=now) return new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,drillAt,spareAt,ballAt,ready,shield,evolving);
        return this;
    }
    public HeroState useBall(long now) { return new HeroState(legend,evo,maggieBlue,maggiePurple,vantageBlue,vantagePurple,octaneBlue,octanePurple,pathfinderBlue,pathfinderPurple,drillAt,spareAt,now+ULTIMATE,ziplineSpareAt,shield,evolving); }
}
