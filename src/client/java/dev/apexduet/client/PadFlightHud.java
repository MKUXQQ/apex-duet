package dev.apexduet.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class PadFlightHud {
    static void draw(GuiGraphicsExtractor g, DeltaTracker dt){
        var mc=Minecraft.getInstance();
        var p=mc.player;
        if(p==null||mc.getCameraEntity()!=p||!p.isAlive()||p.isSpectator()||p.isPassenger())return;
        int count=HeroClient.airJumps(p.tickCount);
        if(count<0)return;
        String label=Component.translatable("hud.apexduet.air_jumps",count).getString();
        int x=g.guiWidth()/2,y=g.guiHeight()/2+26,half=mc.font.width(label)/2+6;
        int accent=count==0?0xffa6ada8:0xffa9ed72;
        g.fill(x-half,y-3,x+half+1,y+11,0xb21a2326);
        g.fill(x-half,y-3,x-half+2,y+11,accent);
        g.centeredText(mc.font,label,x,y,accent);
    }
    private PadFlightHud(){}
}
