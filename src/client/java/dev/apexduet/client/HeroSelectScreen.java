package dev.apexduet.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.apexduet.Duet;
import dev.apexduet.hero.HeroNetwork;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.Heroes;
import java.time.Duration;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class HeroSelectScreen extends Screen {
    private static final int PAPER=0xFFF0F1EA, MUTED=0xFFABB5AF, RED=0xFFDD634B,
        BLUE=0xFF77C7EB, PURPLE=0xFFC6A1F5, GREEN=0xFF98D1A6, STROKE=0xFF48534F;
    enum Legend {
        MAGGIE(HeroState.MAGGIE,3,HeroNetwork.SELECT,"maggie","assault","mad_maggie",
                new String[]{"passive","drill","ball"},new String[]{null,"riot_drill","wrecking_ball"},
                new String[]{"gunrunning","fire_ball","big_drill","drillslinger"},""),
        PATHFINDER(HeroState.PATHFINDER,5,HeroNetwork.SELECT_PATHFINDER,"pathfinder","skirmisher","pathfinder_portrait",
                new String[]{"pathfinder_passive","pathfinder_grapple","pathfinder_zipline"},
                new String[]{"pathfinder_passive","pathfinder_grapple","pathfinder_zipline"},
                new String[]{"field_research","ringmaster","landing_gear","feeling_zippy"},""),
        VANTAGE(HeroState.VANTAGE,16,HeroNetwork.SELECT_VANTAGE,"vantage","recon","vantage",
                new String[]{"spotters_lens","echo_relocation","snipers_mark"},
                new String[]{"vantage_lens","vantage_tactical","vantage_ultimate"},
                new String[]{"ultimate_control","reinforced_shot","tracking_instinct","tactical_sheath"},"_vantage"),
        OCTANE(HeroState.OCTANE,7,HeroNetwork.SELECT_OCTANE,"octane","skirmisher","octane",
                new String[]{"stim","jump_pad","butterfly_knife"},
                new String[]{"octane_stim","octane_pad","octane_knife"},new String[]{"thick_skin","squad_rush","daredevil","triple_jump"},"_octane");

        final int id, rosterIndex, selectAction;
        final Component heroName, category;
        final Identifier portrait, perkIcons, talentGlyphs, plate;
        final Identifier[] abilityIcons = new Identifier[3];
        final String[] abilities, perks;
        Legend(int id,int rosterIndex,int selectAction,String hero,String role,String image,
               String[] abilities,String[] icons,String[] perks,String suffix) {
            this.id=id; this.rosterIndex=rosterIndex; this.selectAction=selectAction;
            this.heroName=tr(hero); this.category=tr("class."+role); this.portrait=image==null?null:gui(image);
            this.abilities=abilities; this.perks=perks; this.perkIcons=gui("perk_icons"+suffix);
            this.talentGlyphs=gui("hud_talents"+suffix);
            this.plate=gui("evo_plate"+(id==HeroState.PATHFINDER?"_pathfinder":suffix));
            for(int i=0;i<icons.length;i++) if(icons[i]!=null) this.abilityIcons[i]=gui(icons[i]);
        }
        private static Identifier gui(String path) { return Duet.id("textures/gui/"+path+".png"); }
        static Legend forRoster(int index) {
            for (Legend legend : values()) if (legend.rosterIndex==index) return legend;
            return null;
        }
        static Legend forId(int id) {
            for (Legend legend : values()) if (legend.id==id) return legend;
            return null;
        }
        static Legend current(HeroState state) { return forId(state.legend()); }
        void drawPortrait(GuiGraphicsExtractor g,int left,int top,int right,int bottom) {
            if (portrait!=null) g.blit(portrait,left,top,right,bottom,0,1,0,1);
            else LegendRosterScreen.drawPortrait(g,rosterIndex,left,top,right,bottom);
        }
        int choice(HeroState state,boolean purple) {
            return this==PATHFINDER ? (purple?state.pathfinderPurple():state.pathfinderBlue())
                    : this==VANTAGE ? (purple?state.vantagePurple():state.vantageBlue())
                    : this==MAGGIE ? (purple?state.maggiePurple():state.maggieBlue()) : (purple?state.octanePurple():state.octaneBlue());
        }
        void perkIcon(GuiGraphicsExtractor g,int index,int left,int top,int size) {
            if (this==PATHFINDER) {
                String icon=switch(index) {
                    case 0 -> "pathfinder_field_research";
                    case 1 -> "pathfinder_ringmaster";
                    case 2 -> "pathfinder_landing_gear";
                    case 3 -> "pathfinder_feeling_zippy";
                    default -> null;
                };
                if (icon!=null) PathfinderGameIcons.draw(g,icon.substring("pathfinder_".length()),left,top,size);
                return;
            }
            g.blit(perkIcons,left,top,left+size,top+size,index*.25f,(index+1)*.25f,0,1);
        }
    }
    private static final Component ACTIVE=tr("active"),
        READY=tr("ready"), LOCKED=tr("locked"), CHOSEN=tr("chosen"), TIER2=tr("tier2"), TIER3=tr("tier3");
    private static final Duration TOOLTIP_DELAY=Duration.ofMillis(300);
    private static Component tr(String name,Object... args) { return Component.translatable("hero.apexduet."+name,args); }

    private enum Kind { HERO, ABILITY, UPGRADE, ACTION, BACK }
    private int x,y,w,h,body,right,bodyTop,base,blueY,purpleY,detail=-1;
    private Tile hero,action;
    private final Tile[] perks=new Tile[4];
    private HeroState state=HeroState.EMPTY;
    private final Legend legend;
    private boolean canUse;
    private Component evo=tr("evo",0,HeroState.PURPLE_EVO);

    HeroSelectScreen(Legend legend) { super(tr("legend_details")); this.legend=legend; }

    @Override protected void init() {
        w=Math.min(492,Math.max(1,width-12)); h=Math.min(235,Math.max(1,height-10));
        x=(width-w)/2; y=(height-h)/2; right=x+w-8;
        bodyTop=y+30; base=y+h-9;
        hero=null;
        if (detail<0) {
            int innerHeight=base-bodyTop;
            int portrait=Math.min(Math.max(52,Math.min(138,w*28/100)),Math.max(48,innerHeight-28));
            int portraitHeight=Math.min(portrait+34,innerHeight);
            body=x+8+portrait+9;
            int areaW=right-body;
            hero=tile(x+8,bodyTop,portrait,portraitHeight,legend.heroName,Kind.HERO,0,b->toggleHero());

            int abilityH=Math.clamp((innerHeight-52)/3,18,38);
            for (int i=0;i<legend.abilities.length;i++) {
                final int index=i;
                int left=body+i*(areaW+3)/3, end=body+(i+1)*(areaW+3)/3-3;
                var b=tile(left,bodyTop,end-left,abilityH,tr(legend.abilities[i]),Kind.ABILITY,i,ignored->{
                    detail=index; rebuildWidgets();
                });
                tip(b,legend.abilities[i]);
            }
            blueY=bodyTop+abilityH+9;
            int tierSpace=Math.max(22,(base-18-blueY)/2);
            purpleY=blueY+tierSpace;
            int perkH=Math.clamp(tierSpace-15,13,35);
            for (int i=0;i<legend.perks.length;i++) {
                final int entry=i+3;
                int col=i%2, left=body+col*(areaW+4)/2, end=body+(col+1)*(areaW+4)/2-4;
                perks[i]=tile(left,(i<2?blueY:purpleY)+12,end-left,perkH,tr(legend.perks[i]),Kind.UPGRADE,i,
                    ignored->{detail=entry; rebuildWidgets();});
                tip(perks[i],legend.perks[i]);
            }
        }
        int actionW=actionWidth();
        action=tile(right-50-actionW,y+4,actionW,17,tr("select"),Kind.ACTION,0,b->toggleHero());
        tile(right-46,y+4,46,17,Component.translatable("gui.apexduet.back"),Kind.BACK,0,b->onClose());
        refresh(true);
    }

    private Tile tile(int x,int y,int w,int h,Component text,Kind kind,int index,Button.OnPress action) {
        return addRenderableWidget(new Tile(x,y,w,h,text,kind,index,action));
    }
    private void tip(Button button,String key) {
        button.setTooltip(Tooltip.create(tr(key+".desc")));
        button.setTooltipDelay(TOOLTIP_DELAY);
    }
    private boolean unlocked(boolean purple) {
        return state.legend()==legend.id && canUse && (!purple || state.blue()!=0)
            && state.evo()>=(purple?HeroState.PURPLE_EVO:HeroState.BLUE_EVO);
    }
    private int actionWidth() {
        return Math.min(Math.max(44,w/3),Math.max(font.width(tr("select")),font.width(tr("clear")))+12);
    }
    private void toggleHero() {
        if (LegendRosterScreen.toggle(minecraft.player,legend)) super.onClose();
    }
    private void refresh(boolean force) {
        var player=minecraft.player;
        var next=player==null?HeroState.EMPTY:Heroes.state(player);
        boolean newCanUse=LegendRosterScreen.available(player);
        if (!force && next.equals(state) && newCanUse==canUse) return;
        state=next;canUse=newCanUse;
        evo=tr("evo",state.evo(),HeroState.PURPLE_EVO);
        action.active=canUse;
        action.setMessage(tr(state.legend()==legend.id?"clear":"select"));
        if (hero==null) return;
        hero.active=canUse;
        hero.setMessage(legend.heroName.copy().append(": ").append(action.getMessage()));
        for (int i=0;i<legend.perks.length;i++) {
            int choice=legend.choice(state,i>=2);
            perks[i].chosen=choice==1+(i&1);
            perks[i].active=true;
        }
    }
    @Override public void tick() {
        if (!LegendRosterScreen.available(minecraft.player)) { super.onClose(); return; }
        refresh(false);
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean twice) {
        if (!LegendRosterScreen.available(minecraft.player)) { super.onClose(); return true; }
        if (event.button()==InputConstants.MOUSE_BUTTON_RIGHT) {
            if (detail<0) for (var child:children()) {
                if (!(child instanceof Tile tile)||!tile.isMouseOver(event.x(),event.y())) continue;
                if (tile.kind==Kind.ABILITY||tile.kind==Kind.UPGRADE) {
                    detail=tile.kind==Kind.UPGRADE?3+tile.index:tile.index;
                    rebuildWidgets();
                    return true;
                }
            }
            onClose();
            return true;
        }
        if (event.button()!=InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (detail<0) for (var child:children()) {
            if (child instanceof Tile tile && (tile.kind==Kind.ABILITY||tile.kind==Kind.UPGRADE)
                    && tile.isMouseOver(event.x(),event.y())) {
                return true;
            }
        }
        return super.mouseClicked(event,twice);
    }
    @Override public void onClose() {
        if (detail>=0) { detail=-1; rebuildWidgets(); } else minecraft.gui.setScreen(new LegendRosterScreen());
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean isInGameUi() { return true; }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta) {
        g.fill(x,y,x+w,y+h,0xF51C2222);
        g.fill(x,y,x+w,y+1,STROKE);
        g.fill(x,y,x+Math.min(54,w),y+2,RED);
        g.fill(x+8,y+23,right,y+24,STROKE);
        label(g,title,x+9,y+8,action.getX()-x-15,PAPER);
        if (detail<0) {
            tier(g,blueY,TIER2,false);
            tier(g,purpleY,TIER3,true);
            g.fill(body,base-3,right,base,0xFF404A46);
            int length=(right-body)*state.evo()/HeroState.PURPLE_EVO;
            if (length>0) g.fill(body,base-3,body+length,base,state.evo()>=HeroState.BLUE_EVO?PURPLE:BLUE);
            int marker=body+(right-body)*HeroState.BLUE_EVO/HeroState.PURPLE_EVO;
            g.fill(marker,base-4,marker+1,base+1,PAPER);
            label(g,evo,body,base-14,right-body,MUTED);
        } else {
            int iy=bodyTop+3, tx=x+46;
            String key=detail<3?legend.abilities[detail]:legend.perks[detail-3];
            if (detail<3) icon(g,detail,x+11,iy,28);
            else legend.perkIcon(g,detail-3,x+11,iy,28);
            label(g,legend.heroName,tx,iy+1,right-tx,MUTED);
            label(g,tr(key),tx,iy+14,right-tx,PAPER);
            g.fill(x+10,iy+34,right,iy+35,STROKE);
            g.textWithWordWrap(font,tr(key+".desc"),x+11,iy+44,w-23,PAPER,false);
        }
        super.extractRenderState(g,mouseX,mouseY,delta);
    }

    private void tier(GuiGraphicsExtractor g,int ty,Component title,boolean purple) {
        int tint=purple?PURPLE:BLUE, threshold=purple?HeroState.PURPLE_EVO:HeroState.BLUE_EVO;
        int choice=legend.choice(state,purple);
        Component status=choice!=0?CHOSEN:unlocked(purple)?READY:LOCKED;
        int sw=font.width(status), avail=right-body;
        g.fill(body,ty,body+2,ty+8,tint);
        int statusW=sw+8<avail-font.width(title)-8?sw:0;
        label(g,title,body+5,ty,avail-6-(statusW==0?0:statusW+4),tint);
        if (statusW>0) {
            int tx=right-sw;
            if (choice==0 && !unlocked(purple) && state.evo()<threshold) {
                String number=threshold+" 进化点";
                int nx=tx-font.width(number)-6;
                if (nx>body+font.width(title)+12) g.text(font,number,nx,ty,MUTED,false);
            }
            g.text(font,status,tx,ty,choice!=0||unlocked(purple)?PAPER:MUTED,false);
        }
    }
    private void label(GuiGraphicsExtractor g,Component value,int left,int top,int available,int color) {
        if (available<3) return;
        if (font.width(value)<=available) { g.text(font,value,left,top,color,false); return; }
        int dots=font.width("...");
        if (available>dots) g.text(font,font.plainSubstrByWidth(value.getString(),available-dots)+"...",left,top,color,false);
    }
    private void icon(GuiGraphicsExtractor g,int i,int left,int top,int size) {
        if (legend.abilityIcons[i]!=null) {
            if (legend==Legend.PATHFINDER) PathfinderGameIcons.draw(g,
                    switch(i) { case 0 -> "passive"; case 1 -> "grapple"; default -> "zipline"; },left,top,size);
            else g.blit(legend.abilityIcons[i],left,top,left+size,top+size,0,1,0,1);
            return;
        }
        int m=size/2,t=Math.max(1,size/9),a=Math.max(2,size/5),cx=left+m,cy=top+m;
        g.fill(cx-t,top+1,cx+t,top+a+1,RED); g.fill(cx-t,top+size-a-1,cx+t,top+size-1,RED);
        g.fill(left+1,cy-t,left+a+1,cy+t,RED); g.fill(left+size-a-1,cy-t,left+size-1,cy+t,RED);
        g.outline(cx-a,cy-a,2*a+1,2*a+1,PAPER);
    }
    private final class Tile extends Button {
        private final Kind kind;
        private final int index;
        private boolean chosen;
        Tile(int x,int y,int w,int h,Component message,Kind kind,int index,OnPress action) {
            super(x,y,w,h,message,action,DEFAULT_NARRATION);
            this.kind=kind; this.index=index;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta) {
            int x=getX(), y=getY(), w=getWidth(), h=getHeight();
            boolean hot=active&&isHoveredOrFocused();
            int tint=kind==Kind.UPGRADE?(index<2?BLUE:PURPLE):RED;
            g.fill(x,y,x+w,y+h,hot?0xFF39423E:chosen?0xFF353D3B:0xFF29302F);
            if (kind==Kind.HERO) {
                int s=Math.min(w-4,h-29), imageX=x+(w-s)/2;
                legend.drawPortrait(g,imageX,y+2,imageX+s,y+2+s);
                if (state.legend()==legend.id && font.width(ACTIVE)<w-12) {
                    g.fill(x+4,y+4,x+10+font.width(ACTIVE),y+16,0xE51F3930);
                    g.text(font,ACTIVE,x+7,y+6,GREEN,false);
                }
                g.fill(x+1,y+h-27,x+w-1,y+h-26,state.legend()==legend.id?GREEN:RED);
                label(g,legend.heroName,x+5,y+h-23,w-9,PAPER);
                label(g,legend.category,x+5,y+h-12,w-9,MUTED);
            } else if (kind==Kind.ABILITY) {
                int s=Math.min(20,h-4);
                if (w>=s+font.width(getMessage())+10) {
                    icon(g,index,x+4,y+(h-s)/2,s);
                    label(g,getMessage(),x+s+7,y+(h-8)/2,w-s-10,PAPER);
                } else if (h>=27) {
                    s=Math.min(20,h-14);
                    icon(g,index,x+(w-s)/2,y+2,s);
                    label(g,getMessage(),x+4,y+h-11,w-8,PAPER);
                } else icon(g,index,x+(w-s)/2,y+(h-s)/2,s);
            } else if (kind==Kind.UPGRADE) {
                int marker=chosen?9:0;
                g.fill(x+1,y+2,x+3,y+h-2,chosen||active?tint:STROKE);
                if (chosen) {
                    int cy=y+h/2;
                    g.fill(x+6,cy,x+8,cy+2,tint);
                    g.fill(x+8,cy+2,x+10,cy+4,tint);
                    g.fill(x+10,cy-1,x+12,cy+2,tint);
                    g.fill(x+12,cy-3,x+14,cy,tint);
                }
                label(g,getMessage(),x+6+marker,y+(h-8)/2,w-10-marker,chosen||active?PAPER:MUTED);
            } else {
                int tw=font.width(getMessage());
                label(g,getMessage(),x+Math.max(2,(w-tw)/2),y+(h-8)/2,w-4,PAPER);
            }
            if (hot||chosen||kind==Kind.HERO&&state.legend()==legend.id)
                g.outline(x,y,w,h,hot?PAPER:chosen?tint:GREEN);
        }
    }
}
