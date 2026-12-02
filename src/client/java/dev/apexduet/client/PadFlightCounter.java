package dev.apexduet.client;

/** Owner-only, driven by server launch / spend / end messages. Zero remains visible until landing. */
final class PadFlightCounter {
    private int jumps=-1, deadline;

    void start(int count,int tick){
        if(count<1 || count>2){clear();return;}
        jumps=count;
        deadline=tick+240;
    }
    void update(int count){
        if(count<0){clear();return;}
        if(jumps>=0 && count<jumps)jumps=count;
    }
    void clear(){jumps=-1;deadline=0;}
    int remaining(int tick){return tick<=deadline?jumps:-1;}
}
