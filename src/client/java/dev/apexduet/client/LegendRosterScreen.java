package dev.apexduet.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.apexduet.Duet;
import dev.apexduet.client.HeroSelectScreen.Legend;
import dev.apexduet.hero.HeroItems;
import dev.apexduet.hero.HeroNetwork;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.Heroes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class LegendRosterScreen extends Screen {
    private static final Identifier FACES=Duet.id("textures/gui/legend_roster.png");
    private static final Identifier PATHFINDER_PORTRAIT=Duet.id("textures/gui/pathfinder_portrait.png");
    private static final String[] NAMES={"bangalore","revenant","fuse","maggie","ballistic","pathfinder","wraith","octane",
        "horizon","ash","alter","axle","bloodhound","crypto","valkyrie","seer","vantage","sparrow","gibraltar","lifeline",
        "mirage","loba","newcastle","conduit","caustic","wattson","rampart","catalyst"};
    private static final String[] CLASSES={"assault","skirmisher","recon","support","controller"};
    private static final int[] START={0,5,12,18,24,28};
    private static final int[] COLORS={0xffe85742,0xffe3bc49,0xffbb83ea,0xff66b7ec,0xff7ac479};
    private static final int[][] GLYPHS={
        {0b00100,0b10101,0b10101,0b11111,0b11111}, {0b00100,0b01110,0b11111,0b00100,0b00100},
        {0b00000,0b01110,0b10101,0b01110,0b00000}, {0b11111,0b10101,0b11011,0b01110,0b00100},
        {0b10101,0b10101,0b11111,0b01110,0b00100}
    };
    private final Face[] faces=new Face[NAMES.length];
    private final int[] groupX=new int[5], groupY=new int[5];
    private int cell,header,foot,gap;
    private int selected;

    LegendRosterScreen() { super(tr("roster")); }
    private static Component tr(String key,Object... args) { return Component.translatable("hero.apexduet."+key,args); }
    static boolean available(LocalPlayer p) {
        return p!=null && p.isAlive() && !p.isSpectator() && p.isHolding(HeroItems.TERMINAL);
    }
    static boolean toggle(LocalPlayer p,Legend legend) {
        if (!available(p) || legend==null) return false;
        HeroClient.send(Heroes.state(p).legend()==legend.id?HeroNetwork.CLEAR:legend.selectAction);
        return true;
    }
    @Override protected void init() {
        gap=width>=500?12:5;
        cell=Math.max(8,Math.min(48,Math.min((width-18-2*gap)/16,(height-75)/2)));
        int rowH=cell+12, rowsH=rowH*2+7;
        int firstY=(height-rowsH)/2;
        header=firstY-25; foot=firstY+rowsH+7;
        placeRow(0,2,firstY);
        placeRow(2,5,firstY+rowH+7);
        var close=Button.builder(Component.translatable("gui.apexduet.done"),b->onClose()).bounds(width-58,header,49,17).build();
        addRenderableWidget(close);
        refresh();
    }
    private void placeRow(int from,int to,int y) {
        int count=START[to]-START[from], x=(width-count*cell-(to-from-1)*gap)/2;
        for (int group=from;group<to;group++) {
            groupX[group]=x; groupY[group]=y;
            for (int i=START[group];i<START[group+1];i++) {
                faces[i]=addRenderableWidget(new Face(i,x,y));
                x+=cell;
            }
            x+=gap;
        }
    }
    private void refresh() {
        selected=minecraft.player==null?HeroState.NONE:Heroes.state(minecraft.player).legend();
        boolean enabled=available(minecraft.player);
        for (var legend:Legend.values()) faces[legend.rosterIndex].active=enabled;
    }
    @Override public void tick() {
        if (!available(minecraft.player)) { onClose(); return; }
        refresh();
    }
    private void pick(int i) {
        if (toggle(minecraft.player,Legend.forRoster(i))) super.onClose();
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean twice) {
        if (event.button()==InputConstants.MOUSE_BUTTON_RIGHT && available(minecraft.player)) {
            for (var face:faces) if (face.contains((int)event.x(),(int)event.y())) {
                minecraft.gui.setScreen(face.legend==null?new Preview(face.index):new HeroSelectScreen(face.legend));
                return true;
            }
            return true;
        }
        return event.button()==InputConstants.MOUSE_BUTTON_LEFT && super.mouseClicked(event,twice);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean isInGameUi() { return true; }
    static void corners(GuiGraphicsExtractor g,int x,int y,int w,int h,int color) {
        int a=Math.min(6,w/3);
        for (int dx:new int[]{0,w-a}) {
            g.fill(x+dx,y,x+dx+a,y+1,color);
            g.fill(x+dx,y+h-1,x+dx+a,y+h,color);
        }
        g.fill(x,y,x+1,y+a,color); g.fill(x+w-1,y,x+w,y+a,color);
        g.fill(x,y+h-a,x+1,y+h,color); g.fill(x+w-1,y+h-a,x+w,y+h,color);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float partial) {
        g.fillGradient(0,0,width,height,0xdb291518,0xe611161e);
        g.fillGradient(0,header-7,width,foot+21,0xc54f211e,0xd62d191b);
        g.fill(0,header-8,width,header-7,0xff9a4d3c);
        g.fill(0,foot+20,width,foot+21,0xff78473b);
        g.fill(9,header+1,12,header+14,0xffed603e);
        g.text(font,title,17,header+4,0xfff6efe3,false);
        for (int i=0;i<5;i++) {
            int x=groupX[i], y=groupY[i]+cell, w=(START[i+1]-START[i])*cell-1;
            int cap=Math.min(7,cell/4);
            for (int line=0;line<10;line++) {
                int cut=line*cap/10;
                g.fill(x+cut,y+line,x+w-cut,y+line+1,0xff29282b);
            }
            g.fill(x+cap,y+10,x+w-cap,y+12,COLORS[i]);
            Component name=tr("class."+CLASSES[i]);
            int tx=x+(w-font.width(name)+7)/2;
            for (int row=0;row<5;row++) for (int bit=0;bit<5;bit++)
                if ((GLYPHS[i][row]&(1<<(4-bit)))!=0) g.fill(tx-8+bit,y+2+row,tx-7+bit,y+3+row,COLORS[i]);
            g.text(font,name,tx,y+1,0xffe4dfda,false);
        }
        Face over=null;
        for (Face face:faces) if (face.contains(mouseX,mouseY)) { over=face; break; }
        if (over==null) {
            Legend current=Legend.forId(selected);
            over=getFocused() instanceof Face f?f:faces[current==null?Legend.MAGGIE.rosterIndex:current.rosterIndex];
        }
        Component status=over.legend!=null?tr(over.legend.id==selected?"roster_repick":"roster_pick"):tr("roster_locked");
        Component line=over.getMessage().copy().append("  /  ").append(status);
        g.centeredText(font,line,width/2,foot+3,over.legend!=null?0xffffcba5:0xffbeb9b6);
        super.extractRenderState(g,mouseX,mouseY,partial);
    }
    static void drawPortrait(GuiGraphicsExtractor g,int index,int left,int top,int right,int bottom) {
        if (index==Legend.PATHFINDER.rosterIndex) {
            g.blit(PATHFINDER_PORTRAIT,left,top,right,bottom,0,1,0,1);
            return;
        }
        int col=index%7,row=index/7;
        g.blit(FACES,left,top,right,bottom,col/7f,(col+1)/7f,row/4f,(row+1)/4f);
    }
    private static final class Preview extends Screen {
        private final int index;
        Preview(int index) { super(tr(NAMES[index])); this.index=index; }
        @Override protected void init() {
            addRenderableWidget(Button.builder(Component.translatable("gui.apexduet.back"),b->onClose())
                    .bounds(width/2-29,height/2+51,58,18).build());
        }
        @Override public void onClose() { minecraft.gui.setScreen(new LegendRosterScreen()); }
        @Override public void tick() { if (!available(minecraft.player)) super.onClose(); }
        @Override public boolean mouseClicked(MouseButtonEvent event,boolean twice) {
            if (event.button()==InputConstants.MOUSE_BUTTON_RIGHT) { onClose(); return true; }
            return event.button()==InputConstants.MOUSE_BUTTON_LEFT && super.mouseClicked(event,twice);
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public boolean isInGameUi() { return true; }
        @Override public void extractRenderState(GuiGraphicsExtractor g,int x,int y,float dt) {
            int cx=width/2,cy=height/2,group=0;
            while (index>=START[group+1]) group++;
            g.fillGradient(0,0,width,height,0xe32b1b1f,0xf214171e);
            drawPortrait(g,index,cx-32,cy-51,cx+32,cy+13);
            corners(g,cx-33,cy-52,66,66,COLORS[group]);
            g.centeredText(font,title,cx,cy+18,0xfff3e4d9);
            g.centeredText(font,tr("class."+CLASSES[group]).copy().append(" / ").append(tr("unavailable")),cx,cy+33,COLORS[group]);
            super.extractRenderState(g,x,y,dt);
        }
    }
    private final class Face extends Button {
        final int index;
        final Legend legend;
        Face(int i,int x,int y) {
            super(x,y,cell-1,cell-1,tr(NAMES[i]),ignored->pick(i),DEFAULT_NARRATION);
            index=i; legend=Legend.forRoster(i); active=legend!=null;
        }
        boolean contains(int x,int y) {
            return x>=getX()&&x<getX()+getWidth()&&y>=getY()&&y<getY()+getHeight();
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            int x=getX(),y=getY(),w=getWidth(),h=getHeight();
            g.fill(x,y,x+w,y+h,0xff120f11);
            if (legend==null) {
                drawPortrait(g,index,x+1,y+1,x+w-1,y+h-1);
                g.fill(x+1,y+1,x+w-1,y+h-1,0x29191a1c);
            } else legend.drawPortrait(g,x+1,y+1,x+w-1,y+h-1);
            boolean picked=legend!=null&&legend.id==selected;
            int border=legend!=null?(picked?0xffffd079:0xffe7825c):0xff655e5d;
            g.outline(x,y,w,h,border);
            if (contains(mx,my)||isFocused()||picked)
                corners(g,x,y,w,h,legend!=null?0xffffeb9c:0xffc7c3c2);
            if (picked) {
                g.fill(x+2,y+h-5,x+7,y+h-2,0xffffc36a);
                g.fill(x+3,y+h-6,x+6,y+h-5,0xffffc36a);
            }
        }
    }
}
