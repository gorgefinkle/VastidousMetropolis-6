package ch.k42.metropolis.grid.urbanGrid.forest;
import java.util.concurrent.atomic.AtomicInteger;
public final class BloomlandsTreeFootprintProbe {
    public static void main(String[] args) {
        AtomicInteger writes = new AtomicInteger();
        BloomUnderstoryGeometry.Terrain narrow = new BloomUnderstoryGeometry.Terrain() {
            public int groundAt(int x,int z) { return 60; }
            public boolean allows(int x,int z) { return x == 0 && z == 0; }
        };
        boolean accepted = BloomUnderstoryGeometry.grow((x,y,z,state)->writes.incrementAndGet(),narrow,0,0,12345L,0);
        require(!accepted && writes.get()==0,"understory tree must reject as a whole at a biome boundary");
        writes.set(0);
        BloomUnderstoryGeometry.Terrain all = new BloomUnderstoryGeometry.Terrain() {
            public int groundAt(int x,int z) { return 60; }
            public boolean allows(int x,int z) { return true; }
        };
        accepted = BloomUnderstoryGeometry.grow((x,y,z,state)->writes.incrementAndGet(),all,0,0,12345L,0);
        require(accepted && writes.get()>0,"fully owned understory tree should paint");
        writes.set(0);
        CompanionTreeGeometry.Terrain companionNarrow = new CompanionTreeGeometry.Terrain() {
            public int groundAt(int x,int z) { return 60; }
            public boolean allows(int x,int z) { return x == 0 && z == 0; }
        };
        accepted = CompanionTreeGeometry.grow((x,y,z,state)->writes.incrementAndGet(),companionNarrow,0,0,98765L);
        require(!accepted && writes.get()==0,"companion tree must reject as a whole at a biome boundary");
        writes.set(0);
        CompanionTreeGeometry.Terrain companionAll = new CompanionTreeGeometry.Terrain() {
            public int groundAt(int x,int z) { return 60; }
            public boolean allows(int x,int z) { return true; }
        };
        accepted = CompanionTreeGeometry.grow((x,y,z,state)->writes.incrementAndGet(),companionAll,0,0,98765L);
        require(accepted && writes.get()>0,"fully owned companion tree should paint");
        System.out.println("PASS BloomlandsTreeFootprintProbe: rejected trees write zero blocks; accepted trees write complete geometry.");
    }
    private static void require(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
}
