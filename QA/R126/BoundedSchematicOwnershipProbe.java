package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.util.HashSet;
import java.util.Set;

/** Pure regression probe for declared-boundary ownership and cutout dependencies. */
public final class BoundedSchematicOwnershipProbe {
    private BoundedSchematicOwnershipProbe() { }

    public static void main(String[] args) {
        int[][] anchors = {{0,0},{40,-12871},{-30000,30000}};
        for (int[] a : anchors) {
            int x=a[0], z=a[1];
            Set<Long> dependencies = new HashSet<>();
            dependencies.add(chunkKey(x,z));
            dependencies.add(chunkKey(x+1,z));
            check(dependencies.size()==2,"adjacent parcel boundary must have two distinct chunk dependencies");
            check(ParcelCutoutDirectionMask.fromAdjacentChunks(x,z,x+1,z)==ParcelCutoutDirectionMask.EAST,
                    "east boundary direction changed");
            check(ParcelCutoutDirectionMask.fromAdjacentChunks(x,z,x,z+1)==ParcelCutoutDirectionMask.SOUTH,
                    "south boundary direction changed");
            check(ParcelCutoutDirectionMask.fromAdjacentChunks(x,z,x,z)==0,
                    "same chunk is not a parcel boundary");
            check(ParcelCutoutDirectionMask.fromAdjacentChunks(x,z,x+1,z+1)==0,
                    "diagonal chunks are not a parcel boundary");
        }
        System.out.println("R125 bounded schematic ownership probe: PASS");
    }

    private static long chunkKey(int x,int z) {
        return ((long)x<<32) ^ (z & 0xffffffffL);
    }
    private static void check(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }
}
