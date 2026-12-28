package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure regression probe for the overflow-slice -> adjacent-road cutout handoff. */
public final class OverflowCutoutRecoveryProbe {
    private OverflowCutoutRecoveryProbe() { }

    public static void main(String[] args) {
        int[][] coordinates = {
                {0, 0},
                {68, -319},
                {-103, 266},
                {-1, -1},
                {30_000, -30_000}
        };
        for (int[] coordinate : coordinates) {
            verifyFourDistinctAdjacentPairs(coordinate[0], coordinate[1]);
        }

        boolean rejectedSameChunk = false;
        try {
            new ParcelCutoutDirectionMask.CutoutPair(10, -4, 10, -4);
        } catch (IllegalArgumentException expected) {
            rejectedSameChunk = true;
        }
        check(rejectedSameChunk, "same-chunk building/road pair must be rejected");

        boolean rejectedDiagonal = false;
        try {
            new ParcelCutoutDirectionMask.CutoutPair(10, -4, 11, -3);
        } catch (IllegalArgumentException expected) {
            rejectedDiagonal = true;
        }
        check(rejectedDiagonal, "diagonal building/road pair must be rejected");

        System.out.println("R124 overflow cutout recovery probe: PASS");
    }

    private static void verifyFourDistinctAdjacentPairs(int buildingX, int buildingZ) {
        List<ParcelCutoutDirectionMask.CutoutPair> pairs =
                ParcelCutoutDirectionMask.adjacentRoadPairs(buildingX, buildingZ);
        check(pairs.size() == 4, "exactly four cardinal neighbors must be considered");

        Set<Long> roadChunks = new HashSet<>();
        for (ParcelCutoutDirectionMask.CutoutPair pair : pairs) {
            check(pair.buildingX() == buildingX && pair.buildingZ() == buildingZ,
                    "the overflow slice must remain the building side");
            check(pair.buildingX() != pair.roadX() || pair.buildingZ() != pair.roadZ(),
                    "building and road dependencies must never alias");
            int direction = ParcelCutoutDirectionMask.fromAdjacentChunks(
                    pair.buildingX(), pair.buildingZ(), pair.roadX(), pair.roadZ());
            check(direction == ParcelCutoutDirectionMask.NORTH
                            || direction == ParcelCutoutDirectionMask.SOUTH
                            || direction == ParcelCutoutDirectionMask.EAST
                            || direction == ParcelCutoutDirectionMask.WEST,
                    "every pair must map to one cardinal cutout bit");
            long roadKey = chunkKey(pair.roadX(), pair.roadZ());
            check(roadChunks.add(roadKey), "neighbor coordinates must be unique");
            Set<Long> dependencies = Set.of(
                    chunkKey(pair.buildingX(), pair.buildingZ()),
                    chunkKey(pair.roadX(), pair.roadZ()));
            check(dependencies.size() == 2, "each scheduler pair must have two distinct dependencies");
        }
        check(roadChunks.size() == 4, "the four neighbor coordinates must be distinct");
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
