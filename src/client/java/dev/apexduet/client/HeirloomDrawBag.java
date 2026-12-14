package dev.apexduet.client;

import java.util.function.IntUnaryOperator;

/** Every repeat draw once per bag, including across stance changes. */
final class HeirloomDrawBag {
    private final int[] variants;
    private int cursor,last=-1;

    HeirloomDrawBag(int first,int count) {
        if(count<1)throw new IllegalArgumentException("empty draw pool");
        variants=new int[count];
        for(int i=0;i<count;i++)variants[i]=first+i;
        cursor=count;
    }

    int next(IntUnaryOperator nextInt) {
        if(cursor==variants.length) {
            for(int i=variants.length-1;i>0;i--)swap(i,nextInt.applyAsInt(i+1));
            if(variants.length>1&&variants[0]==last)swap(0,1+nextInt.applyAsInt(variants.length-1));
            cursor=0;
        }
        return last=variants[cursor++];
    }

    void reset() {cursor=variants.length;last=-1;}

    private void swap(int a,int b) {int value=variants[a];variants[a]=variants[b];variants[b]=value;}
}
