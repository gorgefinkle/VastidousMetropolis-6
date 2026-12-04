package ch.k42.metropolis.grid.urbanGrid.farm;

import java.util.HashMap;
import java.util.Map;

public final class AbandonedSiloGeometryProbe {
    private record Pos(int x, int y, int z) {}
    private record State(int id, int data) {}
    private static final class Capture implements FarmAbandonedSiloGeometry.Sink {
        final Map<Pos, State> blocks = new HashMap<>();
        int chestTier = -1;
        int chestCount = 0;
        @Override public void set(int x,int y,int z,int id,int data) {
            blocks.put(new Pos(x,y,z),new State(id,data));
        }
        @Override public void chest(int x,int y,int z,int facing,int salt,int tier) {
            chestTier=tier;
            chestCount++;
            blocks.put(new Pos(x,y,z),new State(54,facing));
        }
    }
    private static Capture render(int o,int h,boolean flood) {
        Capture c=new Capture();
        FarmAbandonedSiloGeometry.paint(c,1024,-512,72,-64,0x6A09E667F3BCC909L,o,h,flood);
        return c;
    }
    private static void require(boolean b,String m) {
        if(!b) throw new AssertionError(m);
    }
    private static Pos world(int cx,int cz,int orientation,int u,int y,int v) {
        return switch(orientation) {
            case 0 -> new Pos(cx+u,y,cz+v);
            case 1 -> new Pos(cx-v,y,cz+u);
            case 2 -> new Pos(cx-u,y,cz-v);
            default -> new Pos(cx+v,y,cz-u);
        };
    }
    public static void main(String[] args) {
        int states=0;
        for(int o=0;o<4;o++) for(int h=0;h<4;h++) for(boolean flood:new boolean[]{false,true}) {
            Capture c=render(o,h,flood);
            require(!c.blocks.isEmpty(),"empty silo");
            boolean chest=false,facility=false;
            int tntCount=0;
            for(Map.Entry<Pos,State> e:c.blocks.entrySet()) {
                Pos p=e.getKey(); State s=e.getValue();
                require(Math.abs(p.x-1024)<=35 && Math.abs(p.z+512)<=35,"extent");
                require(p.y>=-64 && p.y<320,"height");
                chest |= s.id==54;
                if(s.id==46) tntCount++;
                facility |= s.id==26 || s.id==47;
            }
            int bottom=Math.max(-64+8,Math.max(-64+12,72-64)-2)+4;
            require(chest,"rocket loot chest missing");
            require(c.chestCount==1,"rocket must contain exactly one loot chest");
            require(c.chestTier==2,"rocket chest is not top-tier");
            require(tntCount==4,"rocket must contain exactly four TNT blocks");
            require(!facility,"legacy underground facility blocks remain");
            require(c.blocks.get(new Pos(1024,bottom+1,-512)).id==98,"cargo deck does not support chest");
            for(int[] tntPos : new int[][]{{-2,0},{2,0},{0,-2},{0,2}}) {
                Pos t=world(1024,-512,o,tntPos[0],bottom+2,tntPos[1]);
                Pos support=world(1024,-512,o,tntPos[0],bottom+1,tntPos[1]);
                require(c.blocks.get(t).id==46,"TNT missing from rocket payload");
                require(c.blocks.get(support).id==98,"TNT payload is not supported");
            }
            for(int y=bottom+1;y<=bottom+4;y++) {
                Pos breach=world(1024,-512,o,4,y,0);
                require(c.blocks.containsKey(breach) && c.blocks.get(breach).id==0,"rocket entry breach blocked");
            }
            require(c.blocks.get(new Pos(1024,bottom+2,-512)).id==54,"flood overwrote rocket chest");
            if(flood) {
                for(Map.Entry<Pos,State> e:c.blocks.entrySet()) {
                    Pos p=e.getKey();
                    if(e.getValue().id==9) {
                        double d=Math.hypot(p.x-1024,p.z+512);
                        require(d>5.2,"flood entered rocket cargo exclusion zone");
                    }
                }
            }
            states++;
        }
        Capture a=render(1,2,true), b=render(1,2,true);
        require(a.blocks.equals(b.blocks),"non-deterministic geometry");
        require(a.chestTier==b.chestTier && a.chestCount==b.chestCount,"non-deterministic loot");
        System.out.println("PASS silo states="+states+" orientations=4 hatchStates=4 floodStates=2");
        System.out.println("PASS one top-tier chest, four supported TNT blocks, entry breach and flood exclusion");
        System.out.println("PASS no underground facility; deterministic bounds-safe geometry");
    }
}
