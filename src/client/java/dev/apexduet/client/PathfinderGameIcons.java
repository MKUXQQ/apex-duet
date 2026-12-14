package dev.apexduet.client;

import dev.apexduet.Duet;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Exact game-extracted Pathfinder icons, drawn with their original aspect ratios. */
final class PathfinderGameIcons {
    static Identifier get(String name) { return Duet.id("textures/gui/pathfinder_"+name+".png"); }

    static void draw(GuiGraphicsExtractor graphics,String name,int left,int top,int size) {
        int width,height;
        switch (name) {
            case "passive" -> { width=128; height=128; }
            case "grapple" -> { width=100; height=128; }
            case "zipline" -> { width=105; height=128; }
            case "field_research" -> { width=128; height=104; }
            case "ringmaster" -> { width=128; height=120; }
            case "landing_gear" -> { width=107; height=128; }
            case "feeling_zippy" -> { width=118; height=128; }
            default -> throw new IllegalArgumentException("Unknown game-extracted Pathfinder icon: "+name);
        }
        float scale=Math.min(size/(float)width,size/(float)height);
        int drawWidth=Math.max(1,Math.round(width*scale));
        int drawHeight=Math.max(1,Math.round(height*scale));
        int x=left+(size-drawWidth)/2, y=top+(size-drawHeight)/2;
        graphics.blit(get(name),x,y,x+drawWidth,y+drawHeight,0,1,0,1);
    }

    private PathfinderGameIcons() {}
}
