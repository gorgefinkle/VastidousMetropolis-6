package ch.k42.metropolis.grid.urbanGrid.river;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Exhaustive set-equivalence and lower-bound ordering test for the creek-bank tile search. */
public final class CreekBankSpatialSearchProbe {
    private CreekBankSpatialSearchProbe() { }

    public static void main(String[] args) {
        Random random = new Random(0x435245454B42414EL);
        double[] radii = {0.0, 1.0, 511.0, 1024.0, 1600.0, 2400.0, 3200.0};
        for (int sample = 0; sample < 20000; sample++) {
            double x = random.nextInt(2_000_001) - 1_000_000 + random.nextDouble();
            double z = random.nextInt(2_000_001) - 1_000_000 + random.nextDouble();
            int tileX = Math.floorDiv((int)Math.floor(x / 16.0), 64);
            int tileZ = Math.floorDiv((int)Math.floor(z / 16.0), 64);
            double radius = radii[random.nextInt(radii.length)];
            List<CreekBankSpatialSearch.TileProbe> actual =
                    CreekBankSpatialSearch.tilesWithinRadius(x,z,tileX,tileZ,64,radius,8);
            Set<Long> actualKeys = new HashSet<>();
            double previous = -1.0;
            for (CreekBankSpatialSearch.TileProbe probe : actual) {
                require(probe.lowerBoundBlocks() >= previous,
                        "tile probes must be ordered by nondecreasing lower bound");
                previous = probe.lowerBoundBlocks();
                require(probe.lowerBoundBlocks() <= radius,
                        "tile outside the exact search circle was returned");
                require(actualKeys.add(key(probe.tileX(),probe.tileZ())),
                        "a tile bucket was returned twice");
            }

            // Match the production 3,200-block maximum: the exhaustive ring
            // contains every possible intersecting 64-chunk bucket.
            int rings = Math.max(1,Math.min(8,(int)Math.ceil(radius/(64.0*16.0))+1));
            Set<Long> expected = new HashSet<>();
            for(int dx=-rings;dx<=rings;dx++) for(int dz=-rings;dz<=rings;dz++) {
                int tx=tileX+dx,tz=tileZ+dz;
                double minX=tx*1024.0,minZ=tz*1024.0;
                double d=distance(x,z,minX,minZ,minX+1024.0,minZ+1024.0);
                if(d<=radius) expected.add(key(tx,tz));
            }
            require(actualKeys.equals(expected),
                    "circle-pruned bucket set differs from exhaustive exact AABB query at sample "+sample);
        }

        // The envelope distance must be a lower bound for every point inside
        // the inclusive chunk envelope, including negative coordinates.
        for(int sample=0;sample<50000;sample++) {
            int minX=random.nextInt(2001)-1000,minZ=random.nextInt(2001)-1000;
            int maxX=minX+random.nextInt(120),maxZ=minZ+random.nextInt(120);
            double qx=(random.nextInt(40001)-20000)+random.nextDouble();
            double qz=(random.nextInt(40001)-20000)+random.nextDouble();
            double lower=CreekBankSpatialSearch.distanceToChunkEnvelope(qx,qz,minX,minZ,maxX,maxZ);
            for(int point=0;point<5;point++) {
                double px=(minX+random.nextDouble()*(maxX-minX+1))*16.0;
                double pz=(minZ+random.nextDouble()*(maxZ-minZ+1))*16.0;
                require(lower<=Math.hypot(px-qx,pz-qz)+1e-9,
                        "envelope distance is not a safe lower bound");
            }
        }
        System.out.println("CreekBankSpatialSearchProbe: PASS");
    }

    private static double distance(double x,double z,double minX,double minZ,double maxX,double maxZ) {
        double dx=x<minX?minX-x:(x>maxX?x-maxX:0.0);
        double dz=z<minZ?minZ-z:(z>maxZ?z-maxZ:0.0);
        return Math.hypot(dx,dz);
    }
    private static long key(int x,int z) { return ((long)x<<32) ^ (z&0xffffffffL); }
    private static void require(boolean value,String message) {
        if(!value) throw new AssertionError(message);
    }
}
