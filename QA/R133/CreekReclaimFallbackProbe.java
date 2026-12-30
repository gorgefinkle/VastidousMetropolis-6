package ch.k42.metropolis.grid.urbanGrid.layout;

/** Regression probe for the below-minimum, already-enclosed 2x2 creek fallback. */
public final class CreekReclaimFallbackProbe {
    private CreekReclaimFallbackProbe() {}

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void ring(byte[][] kind, boolean[][] connected, int x, int z, boolean complete) {
        for (int px=x-1;px<=x+2;px++) {
            for (int pz=z-1;pz<=z+2;pz++) {
                if (px!=x-1 && px!=x+2 && pz!=z-1 && pz!=z+2) continue;
                kind[px][pz]=2; // existing STREET
                connected[px][pz]=true;
            }
        }
        if (!complete) kind[x-1][z+1]=0;
    }

    private static void makeAvailable(boolean[][] available, int x, int z) {
        for (int px=x;px<x+2;px++)
            for (int pz=z;pz<z+2;pz++) available[px][pz]=true;
    }

    public static void main(String[] args) {
        byte[][] kind=new byte[6][6];
        boolean[][] available=new boolean[6][6];
        boolean[][] connected=new boolean[6][6];
        ring(kind,connected,2,2,true);
        makeAvailable(available,2,2);
        CreekReclaim.Trial good=new CreekReclaim.Trial(kind);
        CreekReclaim.promoteEnclosedTwoByTwoRemainders(kind,available,connected,good);
        check(good.blocks.size()==1,"fully road-enclosed 2x2 remainder did not become a district");
        check(good.blocks.get(0).w==2 && good.blocks.get(0).h==2,"fallback district footprint is not 2x2");
        check(good.buildingCells==4,"fallback district did not claim exactly four cells");
        for(int x=2;x<4;x++)for(int z=2;z<4;z++)
            check(kind[x][z]==3 && !available[x][z],"fallback did not claim its full 2x2 footprint");
        for(int x=1;x<=4;x++) {
            check(kind[x][1]==2 && kind[x][4]==2,"fallback changed or lost its existing horizontal road frame");
        }
        for(int z=1;z<=4;z++) {
            check(kind[1][z]==2 && kind[4][z]==2,"fallback changed or lost its existing vertical road frame");
        }

        byte[][] openKind=new byte[6][6];
        boolean[][] openAvailable=new boolean[6][6];
        boolean[][] openConnected=new boolean[6][6];
        ring(openKind,openConnected,2,2,false);
        makeAvailable(openAvailable,2,2);
        CreekReclaim.Trial open=new CreekReclaim.Trial(openKind);
        CreekReclaim.promoteEnclosedTwoByTwoRemainders(openKind,openAvailable,openConnected,open);
        check(open.blocks.isEmpty(),"2x2 without a complete existing road frame was promoted");
        for(int x=2;x<4;x++)for(int z=2;z<4;z++)
            check(openKind[x][z]!=3 && openAvailable[x][z],"unwrapped 2x2 was consumed by the fallback");

        byte[][] disconnectedKind=new byte[6][6];
        boolean[][] disconnectedAvailable=new boolean[6][6];
        boolean[][] disconnectedRoads=new boolean[6][6];
        ring(disconnectedKind,disconnectedRoads,2,2,true);
        disconnectedRoads[1][2]=false;
        makeAvailable(disconnectedAvailable,2,2);
        CreekReclaim.Trial disconnected=new CreekReclaim.Trial(disconnectedKind);
        CreekReclaim.promoteEnclosedTwoByTwoRemainders(disconnectedKind,disconnectedAvailable,disconnectedRoads,disconnected);
        check(disconnected.blocks.isEmpty(),"disconnected perimeter was accepted as a district frame");
        System.out.println("PASS R133: already-enclosed 2x2 becomes a district; open/disconnected 2x2 remains unclaimed for creek ownership.");
    }
}
