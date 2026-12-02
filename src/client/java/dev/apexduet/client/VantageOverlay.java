package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.VantageAbilities;
import dev.apexduet.hero.VantageMarks;
import dev.apexduet.hero.VantageState;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class VantageOverlay {
    private static final Identifier MAIN=Duet.id("textures/gui/vantage_scope.png"), MARK=Duet.id("textures/gui/vantage_mark.png");
    private static final int ICE=0xffaff4e3, AMBER=0xffffbb60, INK=0xca14232a;
    private static ClientLevel world;
    private static List<VantageMarks.Entry> marks=List.of();
    private static boolean rifleLens, mainTube;
    private static int lastPower=3;

    static void replace(ClientLevel level,List<VantageMarks.Entry> entries) { world=level; marks=List.copyOf(entries); }
    static void clear() { world=null; marks=List.of(); }
    static void changeLevel(ClientLevel level) { if (world!=level) clear(); }

    static void echo(GuiGraphicsExtractor g,DeltaTracker delta) {
        var mc=Minecraft.getInstance();
        if (mc.player==null || mc.level==null || mc.getCameraEntity()!=mc.player || !mc.player.isAlive()
                || mc.player.isSpectator() || !Heroes.state(mc.player).vantage() || mc.gui.hud.isHidden()
                || !mc.isWindowActive() || mc.gui.screen()!=null || mc.gui.overlay()!=null
                || HudChoices.active() || SupplyReserveClient.active()) return;
        var state=VantageAbilities.state(mc.player);
        float partial=delta.getGameTimeDeltaPartialTick(false);
        if (state.echoId()>=0) echoRange(g,mc,state,partial);
        long left=VantageClient.jumpRemaining(mc);
        if (left<=0) return;
        int cx=g.guiWidth()/2, y=g.guiHeight()/2+18;
        var prompt=Component.translatable("vantage.apexduet.double_jump",mc.options.keyJump.getTranslatedKeyMessage());
        int half=Math.min((mc.font.width(prompt)+12)/2,g.guiWidth()/2-4);
        g.fill(cx-half,y-3,cx+half,y+12,INK);
        EvoHud.fitted(g,mc.font,prompt.getString(),cx,y,half*2-6,1f,0xfff6fcfa,true);
        int line=Math.round((2*half)*Math.clamp((left-partial)/VantageState.JUMP_WINDOW_TICKS,0f,1f));
        if (line>0) g.fill(cx-half,y+11,cx-half+line,y+12,AMBER);
    }

    private static void echoRange(GuiGraphicsExtractor g,Minecraft mc,VantageState state,float partial) {
        var entity=mc.level.getEntity(state.echoId());
        Vec3 pos=entity instanceof Display.ItemDisplay live && !live.isRemoved()
                ? live.getPosition(partial) : state.echo().position();
        var camera=mc.gameRenderer.mainCamera();
        var eye=camera.position();
        Vec3 rel=pos.subtract(eye);
        double distance=rel.length();
        var forward=camera.forwardVector();
        if (distance<.4 || (rel.x*forward.x()+rel.y*forward.y()+rel.z*forward.z())<distance*.94) return;
        var wall=mc.level.clip(new ClipContext(eye,pos,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
        if (wall.getType()!=HitResult.Type.MISS && wall.getLocation().distanceToSqr(eye)<distance*distance-.01) return;
        Vec3 screen=mc.gameRenderer.projectPointToScreen(pos);
        if (!Double.isFinite(screen.x) || !Double.isFinite(screen.y) || Math.abs(screen.x)>=1 || Math.abs(screen.y)>=1) return;
        int w=g.guiWidth(),h=g.guiHeight();
        int x=(int)Math.round((screen.x+1)*w*.5), y=(int)Math.round((1-screen.y)*h*.5)-16;
        var label=Component.translatable("vantage.apexduet.echo_distance",Math.round(mc.player.getEyePosition(partial).distanceTo(pos)));
        int half=Math.min((mc.font.width(label)+8)/2,w/2-4);
        x=Math.clamp(x,half+2,w-half-2); y=Math.clamp(y,3,h-12);
        if (Math.abs(x-w/2)<half+49 && y+11>=h/2+13 && y<h/2+33 && VantageClient.jumpRemaining(mc)>0)
            y=h/2-15;
        g.fill(x-half,y-2,x+half,y+10,INK);
        g.fill(x-half,y-2,x-half+1,y+10,ICE);
        EvoHud.fitted(g,mc.font,label.getString(),x,y,half*2-4,1f,ICE,true);
    }

    static void markers(GuiGraphicsExtractor g,DeltaTracker delta) {
        var mc=Minecraft.getInstance();
        if (mc.level==null || world!=mc.level || mc.player==null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.gui.screen()!=null || mc.gui.hud.isHidden() || marks.isEmpty()) return;
        long now=mc.level.getGameTime();
        var camera=mc.gameRenderer.mainCamera(); var forward=camera.forwardVector(); var eye=camera.position();
        int width=g.guiWidth(),height=g.guiHeight();
        for (var m:marks) {
            long left=m.expiresAt()-now;
            if (left<=0) continue;
            var e=mc.level.getEntity(m.entityId());
            Vec3 head=m.anchor();
            if (e instanceof LivingEntity live && live.getUUID().equals(m.uuid())) {
                if (!live.isAlive() || live.isRemoved()) continue;
                head=live.getPosition(delta.getGameTimeDeltaPartialTick(false)).add(0,live.getBbHeight()+.22,0);
            }
            if ((head.x-eye.x)*forward.x()+(head.y-eye.y)*forward.y()+(head.z-eye.z)*forward.z()<=.05) continue;
            Vec3 ndc=mc.gameRenderer.projectPointToScreen(head);
            if (!Double.isFinite(ndc.x) || !Double.isFinite(ndc.y) || Math.abs(ndc.x)>1 || Math.abs(ndc.y)>1) continue;
            int x=(int)Math.round((ndc.x+1)*width*.5),y=(int)Math.round((1-ndc.y)*height*.5);
            int size=Math.clamp(height/52,5,9);
            g.blit(MARK,x-size,y-2*size,x+size,y,0,1,0,1);
            int span=2*size-2;
            g.fill(x-size+1,y-2*size-2,x+size-1,y-2*size-1,INK);
            g.fill(x-size+1,y-2*size-2,x-size+1+Math.round(span*Math.clamp(left/200f,0,1)),y-2*size-1,AMBER);
            if (m.healthRatio()>=0) {
                g.fill(x-size-1,y+1,x+size+1,y+4,INK);
                g.fill(x-size,y+2,x-size+Math.round(2*size*Math.clamp(m.healthRatio(),0,1)),y+3,ICE);
                String health = Math.round(m.health()) + "/" + Math.round(m.maxHealth());
                int labelWidth = Math.min(72, Math.max(28, mc.font.width(health) + 8));
                int labelLeft = Math.clamp(x - labelWidth / 2, 2, Math.max(2, g.guiWidth() - labelWidth - 2));
                int top = Math.max(2, y - 2 * size - 15);
                g.fill(labelLeft, top, labelLeft + labelWidth, top + 11, INK);
                EvoHud.fitted(g, mc.font, health, labelLeft + labelWidth / 2, top + 1, labelWidth - 6, .9f, ICE, true);
            }
        }
    }

    static void lens(GuiGraphicsExtractor g,DeltaTracker delta) {
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || mc.gui.hud.isHidden() || mc.gui.screen()!=null
                || mc.gui.overlay()!=null || HudChoices.active() || SupplyReserveClient.active()) return;
        float partial=delta.getGameTimeDeltaPartialTick(false);
        float opacity=VantageHands.lensOpacity(partial);
        if (opacity<.012f) return;
        var state=VantageAbilities.state(mc.player);
        if (VantageClient.scoped()) {
            rifleLens=state.rifleDrawn();
            mainTube=rifleLens && VantageRifleMotion.sample(mc.player,partial).side()<.5f;
            lastPower=(int)VantageClient.magnification();
        }
        int w=g.guiWidth(),h=g.guiHeight(),cx=w/2,cy=h/2,r=Math.min(w,h)*47/100;
        int ice=fade(ICE,opacity), amber=fade(AMBER,opacity), ink=fade(INK,opacity);
        if (mainTube) {
            int edge=fade(0xff101618,opacity);
            g.fill(0,0,cx-r,h,edge); g.fill(cx+r,0,w,h,edge);
            g.fill(cx-r,0,cx+r,cy-r,edge); g.fill(cx-r,cy+r,cx+r,h,edge);
            g.blit(RenderPipelines.GUI_TEXTURED,MAIN,cx-r,cy-r,0,0,r*2,r*2,640,640,640,640,fade(0xffffffff,opacity));
        } else {
            int dx=rifleLens?r/2:r*4/5,dy=rifleLens?r/3:r/2;
            for (int sx:new int[]{-1,1}) for (int sy:new int[]{-1,1}) {
                int x=cx+sx*dx,y=cy+sy*dy;
                g.fill(Math.min(x,x-sx*9),y,Math.max(x,x-sx*9),y+1,ice);
                g.fill(x,Math.min(y,y-sy*6),x+1,Math.max(y,y-sy*6),ice);
            }
            g.fill(cx-7,cy,cx-3,cy+1,ink); g.fill(cx+3,cy,cx+7,cy+1,ink);
            g.fill(cx,cy+3,cx+1,cy+7,ice);
        }
        g.fill(cx-1,cy-1,cx+2,cy+2,fade(0xba12282d,opacity)); g.fill(cx,cy,cx+1,cy+1,amber);
        int y=cy+r*57/100;
        g.centeredText(mc.font,lastPower+"x",cx,y,ice);
        if (rifleLens && Heroes.state(mc.player).purple()==2) {
            int bar=(int)(26*Math.clamp(state.gunShield()/15f,0f,1f));
            g.fill(cx-13,y+11,cx+13,y+13,ink);
            if (bar>0) g.fill(cx-13,y+11,cx-13+bar,y+13,ice);
        }
        var e=mc.level.getEntity(state.scannedId());
        if (e instanceof LivingEntity && state.scanUntil()>mc.level.getGameTime()) {
            int area=Math.min(102,Math.max(28,r*65/100)), x=Math.clamp(cx+r/4,2,Math.max(2,w-area-3));
            int top=cy-r/4;
            g.fill(x-2,top-2,x+area,top+21,ink); g.fill(x-3,top-2,x-2,top+21,amber);
            EvoHud.fitted(g,mc.font,e.getName().getString(),x+2,top+1,area-6,1f,ice,false);
            String info=Component.translatable("hero.apexduet.vantage_scan",Math.round(state.scannedDistance()),
                    state.scannedTier(),state.scannedCount()).getString();
            EvoHud.fitted(g,mc.font,info,x+2,top+11,area-6,.85f,fade(0xffecf2ee,opacity),false);
        }
    }
    private static int fade(int argb,float opacity) {
        return Math.round((argb>>>24)*opacity)<<24 | argb&0xffffff;
    }
    private VantageOverlay() {}
}
