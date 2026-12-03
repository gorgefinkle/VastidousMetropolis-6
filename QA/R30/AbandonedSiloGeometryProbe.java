package ch.k42.metropolis.grid.urbanGrid.farm;

import java.util.HashMap;
import java.util.Map;

public final class AbandonedSiloGeometryProbe {
    private record Pos(int x, int y, int z) {}
    private record State(int id, int data) {}
    private static final class Capture implements FarmAbandonedSiloGeometry.Sink {
        final Map<Pos, State> blocks = new HashMap<>();
        int chestTier = -1;
        @Override public void set(int x,int y,int z,int id,int data){ blocks.put(new Pos(x,y,z),new State(id,data)); }
        @Override public void chest(int x,int y,int z,int facing,int salt,int tier){ chestTier=tier; blocks.put(new Pos(x,y,z),new State(54,facing)); }
    }
    private static Capture render(int o,int h,boolean flood) {
        Capture c=new Capture();
        FarmAbandonedSiloGeometry.paint(c,1024,-512,72,-64,0x6A09E667F3BCC909L,o,h,flood);
        return c;
    }
    private static void require(boolean b,String m){if(!b)throw new AssertionError(m);}
    public static void main(String[] args) {
        int states=0;
        for(int o=0;o<4;o++) for(int h=0;h<4;h++) for(boolean flood:new boolean[]{false,true}) {
            Capture c=render(o,h,flood);
            require(!c.blocks.isEmpty(),"empty silo");
            boolean chest=false,tnt=false,facility=false;
            for(Map.Entry<Pos,State> e:c.blocks.entrySet()) {
                Pos p=e.getKey(); State s=e.getValue();
                require(Math.abs(p.x-1024)<=63 && Math.abs(p.z+512)<=63,"extent");
                require(p.y>=-64 && p.y<320,"height");
                chest |= s.id==54;
                tnt |= s.id==46;
                facility |= s.id==26 || s.id==47 || s.id==71;
            }
            require(chest,"rocket loot chest missing");
            require(c.chestTier==2,"rocket chest is not top-tier");
            require(tnt,"rocket TNT payload missing");
            require(!facility,"legacy underground facility blocks remain");
            // Flood water must not overwrite the rocket cargo deck.
            int bottom=Math.max(-64+8,Math.max(-64+12,72-64)-2)+4;
            require(c.blocks.get(new Pos(1024,bottom+2,-512)).id==54,"flood overwrote rocket chest");
            states++;
        }
        Capture a=render(1,2,true), b=render(1,2,true);
        require(a.blocks.equals(b.blocks),"non-deterministic geometry");
        System.out.println("PASS silo states="+states+" orientations=4 hatchStates=4 floodStates=2");
        System.out.println("PASS accessible rocket cargo deck, top-tier chest, TNT payload and flood protection");
        System.out.println("PASS no underground facility; deterministic bounds-safe geometry");
    }
}