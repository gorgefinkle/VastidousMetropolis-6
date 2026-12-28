package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.districts.MorphomosRegion;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Pure-Java round-trip, corruption, and identity checks for R123. */
public final class PersistentDomainStoreProbe {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static long key(int a, int b) {
        return ((long) a << 32) ^ (b & 0xffffffffL);
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("metropolis-r123-domain-store-");
        try {
            WorldLayoutDomainStore store = new WorldLayoutDomainStore(root, 991827L,
                    16, 0, 0, 2, 12, 0, "config-sha-256-test");
            WorldLayout.Domain source = new WorldLayout.Domain(17, 0, 0,
                    0, 0, 31, 15, 2);
            source.solved = true;
            source.planBuildComplete = true;
            source.bendFringeFinalized = true;
            source.coverageAudited = true;
            source.preCoverageSolved = true;
            source.coverageFailureAdded = true;
            source.preCoverageFailNote = "pre-audit";
            source.failNote = "none";
            source.attempts = 3;
            source.unresolvedDryCells = 2;
            source.dryRemainderFallbackFailures = 1;
            source.naturalRemainderCells = 18;
            source.shoreRemainderCells = 4;
            source.creekReclaimBlocks = 2;
            source.creekReclaimBuildings = 1;
            source.creekReclaimRoads = 3;
            source.creekReclaimUnassignedDry = 5;
            source.ringSkipped = 6;
            for (int x = 0; x < 32; x++) for (int z = 0; z < 16; z++) {
                source.kind[x][z] = (byte) ((x + z) % 6);
                source.diagnosticZoneOrigin[x][z] = (byte) ((x + z) % 5);
                source.owned[x][z] = x < 16 || x >= 16; // both adjacent super-cells are owned
            }
            source.owned[4][4] = false; // one deliberately non-owned cell in the bounding mask
            source.shoreRoad = new boolean[32][16];
            source.noRing = new boolean[32][16];
            source.fixedRoadBeforeCarve = new boolean[32][16];
            source.shoreRoad[2][3] = true;
            source.noRing[6][7] = true;
            source.fixedRoadBeforeCarve[9][10] = true;
            WorldLayout.Rect blockA = new WorldLayout.Rect(1, 1, 8, 8);
            WorldLayout.Rect blockB = new WorldLayout.Rect(17, 1, 24, 8);
            source.blocks.add(blockA);
            source.blocks.add(blockB);
            source.contexts.put(blockA, ContextType.FOREST);
            source.contexts.put(blockB, ContextType.FARM);
            source.urbanBoundaryRoads.add(key(1, 2));
            source.ruralBoundaryRoads.add(key(3, 4));
            source.provisionalRecoveredFrameRoads.add(key(5, 6));
            Set<Long> members = new HashSet<>();
            members.add(key(0, 0));
            members.add(key(1, 0));
            check(store.save(source, 16, 0, 0, 2, 12, 0), "completed ordinary domain should persist");
            check(Files.isDirectory(root.resolve("00")), "shard directory must be created before atomic write");

            WorldLayout.Domain restored = store.load(source.stableKey, 16, 0, 0, 2, 12, 0, members);
            check(restored != null, "snapshot should load");
            check(restored.stableKey == source.stableKey, "stable domain key must survive");
            check(restored.minX == source.minX && restored.maxZ == source.maxZ, "domain bounds must survive");
            check(restored.superCells == 2, "member count must survive");
            check(restored.kind[10][11] == source.kind[10][11], "kind grid must survive");
            check(restored.diagnosticZoneOrigin[13][4] == source.diagnosticZoneOrigin[13][4], "diagnostic grid must survive");
            check(!restored.owned[4][4] && restored.owned[20][5], "ownership mask must survive exactly");
            check(restored.shoreRoad[2][3] && restored.noRing[6][7]
                    && restored.fixedRoadBeforeCarve[9][10], "planning masks must survive");
            check(restored.blocks.size() == 2, "block rectangles must survive");
            check(restored.contexts.get(new WorldLayout.Rect(1, 1, 8, 8)) == ContextType.FOREST,
                    "rectangle contexts must use coordinate identity after reload");
            check(restored.contexts.get(new WorldLayout.Rect(17, 1, 24, 8)) == ContextType.FARM,
                    "second rectangle context must survive");
            check(restored.urbanBoundaryRoads.contains(key(1, 2))
                    && restored.ruralBoundaryRoads.contains(key(3, 4))
                    && restored.provisionalRecoveredFrameRoads.contains(key(5, 6)), "boundary ownership sets must survive");
            check(restored.coverageAudited && restored.preCoverageSolved && restored.coverageFailureAdded,
                    "coverage/finalization state must survive");
            check(restored.attempts == 3 && restored.unresolvedDryCells == 2
                    && restored.dryRemainderFallbackFailures == 1 && restored.naturalRemainderCells == 18
                    && restored.shoreRemainderCells == 4 && restored.creekReclaimBlocks == 2
                    && restored.creekReclaimBuildings == 1 && restored.creekReclaimRoads == 3
                    && restored.creekReclaimUnassignedDry == 5 && restored.ringSkipped == 6,
                    "domain diagnostics must survive");
            check(restored.snapshotPersisted && restored.snapshotAttempted, "loaded record must not be rewritten each chunk");

            WorldLayout.Domain reserved = new WorldLayout.Domain(18, 4, 4, 64, 64, 79, 79, 1);
            reserved.solved = reserved.planBuildComplete = reserved.bendFringeFinalized = true;
            reserved.landmarks.put(new WorldLayout.Rect(65, 65, 70, 70),
                    new WorldLayout.Landmark(66, 66, 4, 4, ContextType.FOREST, new Object()));
            check(!store.save(reserved, 16, 0, 0, 2, 12, 0),
                    "planner-owned landmark objects must never be persisted by this codec");

            Path snapshot = root.resolve("00").resolve("domain_0_0.mld");
            byte[] bytes = Files.readAllBytes(snapshot);
            bytes[bytes.length / 2] ^= 0x40;
            Files.write(snapshot, bytes);
            check(store.load(source.stableKey, 16, 0, 0, 2, 12, 0, members) == null,
                    "corrupt snapshot must become a cache miss");
            check(!Files.exists(snapshot), "corrupt snapshot must be removed, not reused");
            store.save(source, 16, 0, 0, 2, 12, 0);
            store.clear();
            check(!Files.exists(snapshot), "cache clear must remove nested shard snapshots");

            MorphomosRegion plannedA = new MorphomosRegion(4, 12345L, ContextType.FOREST, 10, 20, 30, 40);
            MorphomosRegion plannedB = new MorphomosRegion(999, 12345L, ContextType.FOREST, 10, 20, 30, 40);
            MorphomosRegion different = new MorphomosRegion(4, 12345L, ContextType.FARM, 10, 20, 30, 40);
            MorphomosRegion otherWorld = new MorphomosRegion(4, 54321L, ContextType.FOREST, 10, 20, 30, 40);
            MorphomosRegion localA = new MorphomosRegion(4, ContextType.FOREST);
            MorphomosRegion localB = new MorphomosRegion(4, ContextType.FOREST);
            check(plannedA.equals(plannedB) && plannedA.hashCode() == plannedB.hashCode(),
                    "recreated planned regions must share stable logical identity");
            check(!plannedA.equals(different) && !plannedA.equals(otherWorld) && !localA.equals(localB),
                    "context/world changes and synthetic regions must preserve distinct identity");
            check(new WorldLayout.Rect(1, 2, 3, 4).equals(new WorldLayout.Rect(1, 2, 3, 4)),
                    "reloaded rectangle keys must compare by coordinates");
            System.out.println("R123 persistent domain store and region identity: PASS");
        } finally {
            try (var paths = Files.walk(root)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }
}
