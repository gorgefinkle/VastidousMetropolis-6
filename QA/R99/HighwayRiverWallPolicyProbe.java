package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.util.Arrays;

public final class HighwayRiverWallPolicyProbe {
    private HighwayRiverWallPolicyProbe() { }

    public static void main(String[] args) {
        int roadY = 63;
        boolean[] dry = new boolean[16];
        int[] flat = new int[16];
        Arrays.fill(flat, roadY);
        HighwayRiverWallPolicy.Assessment flatEdge = HighwayRiverWallPolicy.assess(dry, flat, roadY);
        require(!flatEdge.required(), "flat wilderness beside a highway must stay open");

        int[] gentle = flat.clone();
        Arrays.fill(gentle, 0, 8, roadY - 3);
        require(!HighwayRiverWallPolicy.assess(dry, gentle, roadY).required(),
                "a three-block difference must not count as a significant drop");

        int[] shortDrop = flat.clone();
        Arrays.fill(shortDrop, 4, 6, roadY - 8);
        require(!HighwayRiverWallPolicy.assess(dry, shortDrop, roadY).required(),
                "a drop under three adjacent columns must not create a wall");

        int[] cliff = flat.clone();
        Arrays.fill(cliff, 5, 8, roadY - 4);
        HighwayRiverWallPolicy.Assessment dryCliff = HighwayRiverWallPolicy.assess(dry, cliff, roadY);
        require(dryCliff.required() && dryCliff.terrainDrop() && !dryCliff.waterAtEdge(),
                "a sustained four-block drop must receive a retaining wall");
        require(dryCliff.wallAtColumn(5) && dryCliff.wallAtColumn(6) && dryCliff.wallAtColumn(7)
                        && !dryCliff.wallAtColumn(4) && !dryCliff.wallAtColumn(8),
                "dry retaining walls must occupy only the qualifying cliff section");
        require(dryCliff.groundY(5) == roadY - 4,
                "dry cliff bottom must be anchored to its local terrain");

        int[] separated = flat.clone();
        separated[2] = separated[4] = separated[6] = roadY - 10;
        require(!HighwayRiverWallPolicy.assess(dry, separated, roadY).required(),
                "isolated low columns separated by flat ground must not create walls");

        boolean[] water = dry.clone();
        water[11] = true;
        HighwayRiverWallPolicy.Assessment overWater = HighwayRiverWallPolicy.assess(water, flat, roadY);
        require(overWater.required() && overWater.waterAtEdge(),
                "water at the highway-facing edge must retain the existing wall");
        for (int i = 0; i < 16; i++) require(overWater.wallAtColumn(i),
                "a water crossing keeps the continuous wall at column " + i);

        System.out.println("PASS HighwayRiverWallPolicy: water edges retain walls, sustained dry cliffs get local walls, and flat wilderness stays open.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("FAIL highway retaining wall policy: " + message);
    }
}
