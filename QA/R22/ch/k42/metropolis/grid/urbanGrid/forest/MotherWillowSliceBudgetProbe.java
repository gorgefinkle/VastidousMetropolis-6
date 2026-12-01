package ch.k42.metropolis.grid.urbanGrid.forest;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Exercises every target chunk in a 41x41 area around one Mother Willow.
 * This is a slice-work budget regression: the whole tree must be distributed
 * across chunks without walking the complete branch/boles for distant slices.
 */
public final class MotherWillowSliceBudgetProbe {
    public static void main(String[] args) {
        final long seed=-1482741523194359869L;
        final int rootX=0,rootZ=0,groundY=64,maxHeight=320;
        MotherWillowGeometry.Terrain land=new MotherWillowGeometry.Terrain() {
            @Override public int groundAt(int x,int z){return groundY;}
            @Override public boolean allows(int x,int z){return true;}
        };
        long started=System.nanoTime(),writes=0;
        int touched=0,empty=0;
        double slowestMs=0.0;
        int slowX=0,slowZ=0;
        for(int cx=-20;cx<=20;cx++) {
            for(int cz=-20;cz<=20;cz++) {
                final int targetX=cx,targetZ=cz;
                AtomicLong chunkWrites=new AtomicLong();
                long chunkStarted=System.nanoTime();
                MotherWillowGeometry.growChunk((x,y,z,state)->{
                    if((x>>4)!=targetX || (z>>4)!=targetZ)
                        throw new AssertionError("slice wrote outside target chunk ["+targetX+","+targetZ+"] at "+x+","+z);
                    chunkWrites.incrementAndGet();
                },land,rootX,rootZ,seed,cx,cz,maxHeight);
                double ms=(System.nanoTime()-chunkStarted)/1_000_000.0;
                writes+=chunkWrites.get();
                if(chunkWrites.get()>0)touched++;else empty++;
                if(ms>slowestMs){slowestMs=ms;slowX=cx;slowZ=cz;}
            }
        }
        long elapsedMs=(System.nanoTime()-started)/1_000_000L;
        if(touched<100)throw new AssertionError("willow slice footprint unexpectedly small: "+touched);
        if(writes<1_000_000L)throw new AssertionError("willow canopy/wood slices missing: writes="+writes);
        if(elapsedMs>15_000L)
            throw new AssertionError("willow 41x41 slice plan exceeded 15s generation budget: "+elapsedMs+"ms");
        System.out.println("PASS willowSliceBudget area=41x41 touched="+touched+" empty="+empty
                +" writes="+writes+" elapsedMs="+elapsedMs
                +" slowestMs="+String.format(java.util.Locale.ROOT,"%.2f",slowestMs)
                +" slowestChunk="+slowX+","+slowZ);
    }
}
