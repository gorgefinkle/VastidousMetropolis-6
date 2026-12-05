package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.plugin.PluginConfig;
import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.urbanGrid.context.ContextConfig;
import ch.k42.metropolis.grid.urbanGrid.context.ContextProviderSimplex;
import ch.k42.metropolis.grid.urbanGrid.context.DistrictContextAssigner;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Logger;
import java.lang.reflect.Proxy;
import java.lang.reflect.Field;

/**
 * Seed-targeted diagnostic for the R53 road/pocket acceptance path.
 *
 * Run from the repository root after test-compile:
 *   java ... R53RoadAbsorptionProbe 4199295574049237295 -29 -190
 *
 * Loads the shipped R53 config and the real seed-derived WaterField,
 * HighwayNetwork and WorldLayout. It does not install runtime creek or
 * schematic-backed landmark planners; the report states that limitation.
 */
public final class R53RoadAbsorptionProbe {
    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DZ = {-1, 0, 1, 0};

    private record Cell(int x, int z) {}
    private record Component(List<Cell> cells, int minX, int minZ, int maxX, int maxZ) {
        int width() { return maxX - minX + 1; }
        int depth() { return maxZ - minZ + 1; }
        int area() { return cells.size(); }
        int distanceTo(int x, int z) {
            int dx = Math.max(0, Math.max(minX - x, x - maxX));
            int dz = Math.max(0, Math.max(minZ - z, z - maxZ));
            return dx + dz;
        }
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 4199295574049237295L;
        int centerX = args.length > 1 ? Integer.parseInt(args[1]) : -29;
        int centerZ = args.length > 2 ? Integer.parseInt(args[2]) : -190;

        File configFile = new File("src/main/resources/config.yml");
        if (!configFile.isFile()) {
            throw new IllegalStateException("Missing shipped R53 config: " + configFile.getAbsolutePath());
        }
        installProbeLogger();
        PluginConfig.loadFromFile(YamlConfiguration.loadConfiguration(configFile));

        WorldLayout layout = WorldLayouts.forSeed(seed);
        if (layout == null) throw new IllegalStateException("WorldLayout is disabled by the loaded config");
        WaterField water = WorldLayouts.waterFor(seed);

        // Match UrbanGrid.prepareWorldPlan(): use the production Simplex
        // provider and neighbor-aware district assigner, with ContextConfig's
        // built-in defaults. A server-specific contexts.json is not in this
        // repository, so the report explicitly identifies the fallback used.
        ContextConfig contextConfig = new ContextConfig();
        MetropolisGenerator generator = generatorWithSeed(seed);
        ContextProviderSimplex simplex = new ContextProviderSimplex(generator, contextConfig);
        DistrictContextAssigner assigner = simplex.getDistrictAssigner();
        if (assigner != null && assigner.isUsable()) {
            layout.setZoner((bx, bz, sx, sz, minX, minZ, maxX, maxZ) -> {
                DistrictContextAssigner.TierLookup none = (x, z) -> -1;
                return assigner.assign(bx, bz, sx, sz, minX, minZ, maxX, maxZ, none, null).contexts;
            });
        }
        WorldLayout.Domain domain = layout.domainAt(centerX, centerZ);

        if (seed == 4199295574049237295L) {
            WorldLayout.Rect expectedFarm = new WorldLayout.Rect(-35,-197,-28,-191);
            boolean farmReframed = domain.blocks().stream().anyMatch(b ->
                    b.minX == expectedFarm.minX && b.maxX == expectedFarm.maxX
                    && b.minZ == expectedFarm.minZ && b.maxZ == expectedFarm.maxZ
                    && domain.contexts.get(b) == ContextType.FARM);
            long southRoadKey = (((long)-32) << 32) ^ (-190 & 0xffffffffL);
            boolean southRoad = domain.kindAt(-32,-190) == WorldLayout.STREET
                    && domain.ruralBoundaryRoads.contains(southRoadKey);
            boolean shorePreserved = domain.kindAt(-28,-190) == WorldLayout.STREET;
            boolean highwayPreserved = domain.kindAt(-27,-190) == WorldLayout.LANE
                    && domain.kindAt(-26,-190) == WorldLayout.LANE;
            boolean dryGapAbsorbed = domain.kindAt(-28,-195) == WorldLayout.BLOCK;
            System.out.println("EXACT_SEED_FARM_BOUNDARY_CAP_RESULT farm8x7=" + farmReframed
                    + " southStreetProtected=" + southRoad + " shorePreserved=" + shorePreserved
                    + " highwayPreserved=" + highwayPreserved + " dryGapAbsorbed=" + dryGapAbsorbed);
            if (!farmReframed || !southRoad || !shorePreserved || !highwayPreserved || !dryGapAbsorbed) {
                throw new AssertionError("Exact-seed 6x8 FARM frontage was not safely reframed into an 8x7 block");
            }
        }

        System.out.println("R53_ROAD_ABSORPTION_PROBE");
        System.out.println("seed=" + seed + " focus=(" + centerX + "," + centerZ + ")");
        System.out.println("config=src/main/resources/config.yml blockSizeMin="
                + PluginConfig.getBlockSizeMin() + " blockSize=" + PluginConfig.getBlockSize()
                + " blockSizeSlack=" + PluginConfig.getBlockSizeSlack()
                + " citySpacing=" + PluginConfig.getCityRingsSpacing()
                + " cityRadius=" + PluginConfig.getCityRingsRadius()
                + " cityVariation=" + PluginConfig.getCityRingsSizeVariation()
                + " highwayBoxScale=" + PluginConfig.getHighwayNetworkBoxScale());
        System.out.println("layoutPitch=" + layout.pitch() + " offsets=(" + layout.offX() + "," + layout.offZ() + ")");
        System.out.println("water=real WaterField river=" + ch.k42.metropolis.grid.urbanGrid.river.RiverConfig.isRiverEnabled()
                + " ocean=" + ch.k42.metropolis.grid.urbanGrid.ocean.OceanConfig.isOceanEnabled()
                + " lattice=" + water.lattice());
        System.out.println("zoning=production ContextProviderSimplex + DistrictContextAssigner; ContextConfig=built-in defaults"
                + " neighborRulesEnabled=" + PluginConfig.isDistrictNeighborRulesEnabled()
                + " assignerUsable=" + (assigner != null && assigner.isUsable()));
        System.out.println("runtime-planner-limitations=server custom contexts.json, schematic-backed LandmarkPlanner, and live creek/hydrology source are unavailable");
        System.out.println("domain=id:" + domain.id + " bounds=[" + domain.minX + ".." + domain.maxX
                + "," + domain.minZ + ".." + domain.maxZ + "] superCells=" + domain.superCells
                + " solved=" + domain.solved + " attempts=" + domain.attempts
                + " blocks=" + domain.blocks().size() + " unresolvedDryCells=" + domain.unresolvedDryCells
                + " fallbackDryFailures=" + domain.dryRemainderFallbackFailures
                + " failNote=" + domain.failNote);

        int[][] counts = new int[6][1];
        List<Component> dryComponents = components(domain, water, counts);
        dryComponents.sort(Comparator.comparingInt(c -> c.distanceTo(centerX, centerZ)));
        int nearMinX = centerX - 48, nearMaxX = centerX + 48;
        int nearMinZ = centerZ - 48, nearMaxZ = centerZ + 48;
        List<Component> relevant = new ArrayList<>();
        for (Component c : dryComponents) {
            boolean near = c.maxX >= nearMinX && c.minX <= nearMaxX
                    && c.maxZ >= nearMinZ && c.minZ <= nearMaxZ;
            boolean skinny = Math.min(c.width(), c.depth()) == 1 && Math.max(c.width(), c.depth()) >= 6;
            if (near || skinny) relevant.add(c);
        }
        relevant.sort(Comparator.comparingInt((Component c) -> c.distanceTo(centerX, centerZ))
                .thenComparingInt(Component::area));
        System.out.println("kind-counts lane=" + counts[WorldLayout.LANE][0]
                + " street=" + counts[WorldLayout.STREET][0]
                + " block=" + counts[WorldLayout.BLOCK][0]
                + " zone=" + counts[WorldLayout.ZONE][0]
                + " natural=" + counts[WorldLayout.NATURAL][0]
                + " dry-components=" + dryComponents.size());
        System.out.println("relevant-dry-components=" + relevant.size());
        int printed = 0;
        for (Component c : relevant) {
            if (printed++ >= 80) break;
            int roadAdjacent = 0, laneAdjacent = 0, parallelGuard = 0, eligibleStreet = 0, blockAdjacent = 0;
            for (Cell cell : c.cells()) {
                boolean street = false, lane = false, block = false;
                for (int d = 0; d < 4; d++) {
                    int k = domain.kindAt(cell.x() + DX[d], cell.z() + DZ[d]);
                    street |= k == WorldLayout.STREET;
                    lane |= k == WorldLayout.LANE;
                    block |= k == WorldLayout.BLOCK;
                }
                if (street || lane) roadAdjacent++;
                if (lane) laneAdjacent++;
                if (block) blockAdjacent++;
                if (street && !lane && makesParallelRoad(domain, cell.x(), cell.z())) parallelGuard++;
                if (street && !lane && !makesParallelRoad(domain, cell.x(), cell.z())) eligibleStreet++;
            }
            System.out.println("DRY_COMPONENT bbox=[" + c.minX() + ".." + c.maxX() + ","
                    + c.minZ() + ".." + c.maxZ() + "] size=" + c.width() + "x" + c.depth()
                    + " area=" + c.area() + " distance=" + c.distanceTo(centerX, centerZ)
                    + " roadAdjacent=" + roadAdjacent + " laneAdjacent=" + laneAdjacent
                    + " parallelGuardRejected=" + parallelGuard + " streetConvertible=" + eligibleStreet
                    + " blockAdjacent=" + blockAdjacent + " cells=" + compactCells(c.cells()));
            if (Math.min(c.width(), c.depth()) == 1 && Math.max(c.width(), c.depth()) >= 6) {
                printComponentNeighborhood(domain, water, c);
                printAdjacentBlocks(domain, c, seed);
            }
        }

        int growOptions = 0;
        int cap = PluginConfig.getBlockSize() + PluginConfig.getBlockSizeSlack();
        for (WorldLayout.Rect block : domain.blocks()) {
            if (domain.landmarks.containsKey(block)) continue;
            for (int side = 0; side < 4; side++) {
                WorldLayout.Rect grown = WorldLayout.growAcrossDryPocket(domain, block, side, cap, water);
                if (grown != null) {
                    growOptions++;
                    if (growOptions <= 30) {
                        System.out.println("POST_ABSORPTION_GROW_OPTION block=" + block + " side=" + side
                                + " -> " + grown + " cap=" + cap);
                    }
                }
            }
        }
        System.out.println("post-absorption-grow-options=" + growOptions);
        printFocus(domain, water, centerX, centerZ, 24);
        System.out.println("BASELINE_PLAN_STATUS solved=" + domain.solved
                + " unresolvedDryCells=" + domain.unresolvedDryCells
                + " failNote=" + domain.failNote);
        System.out.println("PROBE_COMPLETE (diagnostic exit is successful even when the baseline planner reports a failure)");
    }


    /**
     * The production context providers need only MetropolisGenerator.getWorldSeed().
     * Allocate that provider holder without invoking the Paper plugin constructor,
     * then set its real seed field. No zoning behavior is mocked or substituted.
     */
    private static MetropolisGenerator generatorWithSeed(long seed) {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            java.lang.reflect.Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Object unsafe = unsafeField.get(null);
            Object generator = unsafeClass.getMethod("allocateInstance", Class.class)
                    .invoke(unsafe, MetropolisGenerator.class);
            java.lang.reflect.Field seedField = MetropolisGenerator.class.getDeclaredField("worldSeed");
            seedField.setAccessible(true);
            seedField.set(generator, Long.valueOf(seed));
            return (MetropolisGenerator) generator;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to initialize production seed-only generator holder", e);
        }
    }

    /**
     * PluginConfig emits its ordinary load summary through Bukkit's logger.
     * The seed probe runs without a live server, so provide only that logger
     * surface instead of booting Paper or mocking its generation services.
     */
    private static void installProbeLogger() {
        Logger logger = Logger.getLogger("R53RoadAbsorptionProbe");
        Server server = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getLogger")) return logger;
                    Class<?> type = method.getReturnType();
                    if (!type.isPrimitive()) return null;
                    if (type == boolean.class) return false;
                    if (type == char.class) return '\0';
                    if (type == byte.class) return (byte) 0;
                    if (type == short.class) return (short) 0;
                    if (type == int.class) return 0;
                    if (type == long.class) return 0L;
                    if (type == float.class) return 0.0f;
                    if (type == double.class) return 0.0d;
                    return null;
                });
        try {
            Field serverField = Bukkit.class.getDeclaredField("server");
            serverField.setAccessible(true);
            serverField.set(null, server);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to install standalone Bukkit logger", e);
        }
    }


    private static void printAdjacentBlocks(WorldLayout.Domain domain, Component target, long seed) {
        System.out.println("ADJACENT_BLOCK_CANDIDATES_FOR_TARGET:");
        WorldLayout.Rect farmCapCandidate = null;
        for (WorldLayout.Rect block : domain.blocks()) {
            boolean zOverlap = block.maxZ >= target.minZ() && block.minZ <= target.maxZ();
            boolean xOverlap = block.maxX >= target.minX() && block.minX <= target.maxX();
            int eastGap = target.minX() - block.maxX - 1;
            int westGap = block.minX - target.maxX() - 1;
            int northGap = target.minZ() - block.maxZ - 1;
            int southGap = block.minZ - target.maxZ() - 1;
            boolean candidate = zOverlap && eastGap >= 0 && eastGap <= 3
                    || zOverlap && westGap >= 0 && westGap <= 3
                    || xOverlap && northGap >= 0 && northGap <= 3
                    || xOverlap && southGap >= 0 && southGap <= 3;
            if (!candidate) continue;
            System.out.println("BLOCK rect=" + block + " size=" + block.width() + "x" + block.depth()
                    + " context=" + domain.contexts.get(block)
                    + " landmark=" + domain.landmarks.containsKey(block));
            if (zOverlap && eastGap == 1) {
                HighwayNetwork.Snapshot lanes = HighwayNetworks.forSeed(seed)
                        .snapshot(domain.minX - 5, domain.minZ - 5, domain.maxX + 5, domain.maxZ + 5);
                boolean eligible = HighwayFrontageRoads.eligibleAcrossDryGap(
                        domain, WorldLayouts.waterFor(seed), lanes, block, 3,
                        PluginConfig.getBlockSize() + PluginConfig.getBlockSizeSlack());
                System.out.println("EXACT_SEED_DRY_GAP_ELIGIBLE=" + eligible
                        + " side=EAST block=" + block + " dryRowX=" + (block.maxX + 2)
                        + " highwayX=" + (block.maxX + 3) + ".." + (block.maxX + 4));
                if (seed == 4199295574049237295L && block.minX == -35 && block.maxX == -30
                        && block.minZ == -197 && block.maxZ == -191 && !eligible) {
                    throw new AssertionError("Exact-seed highway frontage candidate was rejected by the production predicate");
                }
                WaterField exactWater = WorldLayouts.waterFor(4199295574049237295L);
                for (int z = Math.max(block.minZ, target.minZ()); z <= Math.min(block.maxZ, target.maxZ()); z++) {
                    int streetX = block.maxX + 1, gapX = block.maxX + 2;
                    int laneA = block.maxX + 3, laneB = block.maxX + 4;
                    int si = streetX - domain.minX, gi = gapX - domain.minX;
                    int zi = z - domain.minZ;
                    boolean fixed = domain.fixedRoadBeforeCarve != null && domain.fixedRoadBeforeCarve[si][zi];
                    boolean urban = domain.urbanBoundaryRoads.contains((((long) streetX) << 32) ^ (z & 0xffffffffL));
                    boolean rural = domain.ruralBoundaryRoads.contains((((long) streetX) << 32) ^ (z & 0xffffffffL));
                    boolean provisional = domain.provisionalRecoveredFrameRoads.contains((((long) streetX) << 32) ^ (z & 0xffffffffL));
                    boolean shore = domain.shoreRoad != null && domain.shoreRoad[si][zi];
                    boolean fixedCreek = domain.creekOutletRing.containsKey((((long) streetX) << 32) ^ (z & 0xffffffffL));
                    RoadType pa = HighwayNetwork.pieceFor(lanes, laneA, z);
                    RoadType pb = HighwayNetwork.pieceFor(lanes, laneB, z);
                    System.out.println("FACE z=" + z + " street=" + domain.kindAt(streetX,z)
                            + " fixed=" + fixed + " urban=" + urban + " rural=" + rural
                            + " provisional=" + provisional + " shore=" + shore + " creek=" + fixedCreek
                            + " gapKind=" + domain.kindAt(gapX,z) + " gapOwned=" + domain.owned[gi][zi]
                            + " water=" + exactWater.at(gapX,z)
                            + " laneA=" + pa + "/" + ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.sides(pa)
                            + " laneB=" + pb + "/" + ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.sides(pb));
                }
            }
            if (block.minX == -35 && block.maxX == -30
                    && block.minZ == -197 && block.maxZ == -190) {
                printBlockSouthEdge(domain, WorldLayouts.waterFor(seed), block);
                HighwayNetwork.Snapshot exactLanes = HighwayNetworks.forSeed(seed)
                        .snapshot(domain.minX - 5, domain.minZ - 5, domain.maxX + 5, domain.maxZ + 5);
                WorldLayout.Rect core = HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                        domain, WorldLayouts.waterFor(seed), exactLanes, block, 3,
                        PluginConfig.getBlockSizeMin(),
                        PluginConfig.getBlockSize() + PluginConfig.getBlockSizeSlack());
                System.out.println("EXACT_SEED_FARM_BOUNDARY_CAP_ELIGIBLE=" + (core != null)
                        + " original=" + block + " proposedCore=" + core);
                if (seed == 4199295574049237295L && core == null) {
                    throw new AssertionError("Exact-seed FARM boundary-cap candidate was rejected");
                }
                farmCapCandidate = block;
            }
            if (zOverlap && eastGap >= 0 && eastGap <= 3) {
                System.out.println("  east-face offsets from block edge:");
                for (int dist = 1; dist <= 4; dist++) {
                    StringBuilder line = new StringBuilder("    dist=" + dist + " ");
                    int x = block.maxX + dist;
                    for (int z = Math.max(block.minZ, target.minZ()); z <= Math.min(block.maxZ, target.maxZ()); z++) {
                        line.append(kindGlyph(domain.kindAt(x,z)));
                    }
                    System.out.println(line);
                }
            }
        }
        if (farmCapCandidate != null) {
            HighwayNetwork.Snapshot exactLanes = HighwayNetworks.forSeed(seed)
                    .snapshot(domain.minX - 5, domain.minZ - 5, domain.maxX + 5, domain.maxZ + 5);
            int changed = HighwayFrontageRoads.preventDryGaps(domain, WorldLayouts.waterFor(seed),
                    exactLanes, PluginConfig.getBlockSizeMin(),
                    PluginConfig.getBlockSize() + PluginConfig.getBlockSizeSlack());
            WorldLayout.Rect expected = new WorldLayout.Rect(-35, -197, -28, -191);
            boolean found = domain.blocks().stream().anyMatch(b -> b.minX == expected.minX
                    && b.maxX == expected.maxX && b.minZ == expected.minZ && b.maxZ == expected.maxZ);
            System.out.println("EXACT_SEED_FARM_BOUNDARY_CAP_APPLIED changed=" + changed
                    + " expectedBlock=" + expected + " found=" + found
                    + " southStreetProtected=" + domain.ruralBoundaryRoads.contains((((long)-32) << 32) ^ (-190 & 0xffffffffL))
                    + " retainedShoreRoad=" + (domain.kindAt(-28,-190) == WorldLayout.STREET)
                    + " retainedHighway=" + (domain.kindAt(-27,-190) == WorldLayout.LANE
                                             && domain.kindAt(-26,-190) == WorldLayout.LANE));
            if (seed == 4199295574049237295L && (!found || changed != 20
                    || !domain.ruralBoundaryRoads.contains((((long)-32) << 32) ^ (-190 & 0xffffffffL))
                    || domain.kindAt(-28,-190) != WorldLayout.STREET
                    || domain.kindAt(-27,-190) != WorldLayout.LANE
                    || domain.kindAt(-26,-190) != WorldLayout.LANE)) {
                throw new AssertionError("Exact-seed FARM boundary-cap reframe did not preserve its road owners");
            }
        }
    }


    private static void printBlockSouthEdge(WorldLayout.Domain d, WaterField water, WorldLayout.Rect block) {
        System.out.println("BLOCK_EDGE_DETAIL rect=" + block + " context=" + d.contexts.get(block)
                + " domainMaxZ=" + d.maxZ);
        int x0 = block.minX - 2, x1 = block.maxX + 5;
        int z0 = block.maxZ - 2, z1 = block.maxZ + 2;
        for (int z = z0; z <= z1; z++) {
            StringBuilder row = new StringBuilder("  z=").append(z).append(" ");
            for (int x = x0; x <= x1; x++) {
                int k=d.kindAt(x,z);
                boolean owned=x>=d.minX&&x<=d.maxX&&z>=d.minZ&&z<=d.maxZ
                        && d.owned[x-d.minX][z-d.minZ];
                row.append(kindGlyph(k)).append(owned ? 'o' : '-').append(' ');
            }
            System.out.println(row);
        }
        HighwayNetwork.Snapshot edgeHighways = HighwayNetworks.forSeed(4199295574049237295L)
                .snapshot(d.minX - 5, d.minZ - 5, d.maxX + 5, d.maxZ + 5);
        int z=block.maxZ;
        for(int x=block.minX-1;x<=block.maxX+4;x++) {
            long k=((long)x<<32)^(z&0xffffffffL);
            int kind=d.kindAt(x,z);
            int ix=x-d.minX, iz=z-d.minZ;
            boolean fixed=ix>=0&&ix<d.kind.length&&iz>=0&&iz<d.kind[0].length
                    && d.fixedRoadBeforeCarve!=null&&d.fixedRoadBeforeCarve[ix][iz];
            boolean shore=ix>=0&&ix<d.kind.length&&iz>=0&&iz<d.kind[0].length
                    && d.shoreRoad!=null&&d.shoreRoad[ix][iz];
            System.out.println("  EDGE_CELL x="+x+" z="+z+" kind="+kind+" water="+water.at(x,z)
                    +" fixed="+fixed+" urban="+d.urbanBoundaryRoads.contains(k)
                    +" rural="+d.ruralBoundaryRoads.contains(k)
                    +" provisional="+d.provisionalRecoveredFrameRoads.contains(k)
                    +" shore="+shore+" highway="+(x>=block.maxX+1&&x<=block.maxX+2
                       ? HighwayNetwork.pieceFor(edgeHighways,x,z):null));
        }
    }

    private static char kindGlyph(int kind) {
        return switch (kind) {
            case WorldLayout.LANE -> '=';
            case WorldLayout.STREET -> '+';
            case WorldLayout.BLOCK -> '#';
            case WorldLayout.ZONE -> '.';
            case WorldLayout.NATURAL -> 'n';
            default -> '?';
        };
    }

    private static List<Component> components(WorldLayout.Domain d, WaterField water, int[][] counts) {
        int w = d.maxX - d.minX + 1, h = d.maxZ - d.minZ + 1;
        boolean[][] seen = new boolean[w][h];
        List<Component> out = new ArrayList<>();
        for (int x = 0; x < w; x++) for (int z = 0; z < h; z++) {
            int kind = d.kindAt(d.minX + x, d.minZ + z);
            if (kind >= 0 && kind < counts.length) counts[kind][0]++;
            if (seen[x][z] || !dryPocket(d, water, d.minX + x, d.minZ + z)) continue;
            ArrayDeque<Cell> q = new ArrayDeque<>();
            List<Cell> cells = new ArrayList<>();
            q.add(new Cell(d.minX + x, d.minZ + z));
            seen[x][z] = true;
            int minX = d.minX + x, maxX = minX, minZ = d.minZ + z, maxZ = minZ;
            while (!q.isEmpty()) {
                Cell c = q.removeFirst();
                cells.add(c);
                minX = Math.min(minX, c.x()); maxX = Math.max(maxX, c.x());
                minZ = Math.min(minZ, c.z()); maxZ = Math.max(maxZ, c.z());
                for (int side = 0; side < 4; side++) {
                    int nx = c.x() + DX[side], nz = c.z() + DZ[side];
                    int ix = nx - d.minX, iz = nz - d.minZ;
                    if (ix < 0 || iz < 0 || ix >= w || iz >= h || seen[ix][iz]) continue;
                    if (dryPocket(d, water, nx, nz)) {
                        seen[ix][iz] = true;
                        q.addLast(new Cell(nx, nz));
                    }
                }
            }
            out.add(new Component(cells, minX, minZ, maxX, maxZ));
        }
        return out;
    }

    private static boolean dryPocket(WorldLayout.Domain d, WaterField water, int x, int z) {
        if (x < d.minX || x > d.maxX || z < d.minZ || z > d.maxZ) return false;
        if (!d.owned[x - d.minX][z - d.minZ]) return false;
        int kind = d.kindAt(x, z);
        return (kind == WorldLayout.ZONE || kind == WorldLayout.UNCLAIMED) && !water.at(x, z);
    }

    private static boolean makesParallelRoad(WorldLayout.Domain d, int x, int z) {
        for (int side = 0; side < 4; side++) {
            int nx = x + DX[side], nz = z + DZ[side];
            if (!road(d, nx, nz)) continue;
            int tx = DZ[side], tz = DX[side];
            if (road(d, nx + tx, nz + tz) || road(d, nx - tx, nz - tz)) return true;
        }
        return false;
    }

    private static boolean road(WorldLayout.Domain d, int x, int z) {
        int k = d.kindAt(x, z);
        return k == WorldLayout.STREET || k == WorldLayout.LANE;
    }

    private static String compactCells(List<Cell> cells) {
        if (cells.size() > 28) return cells.size() + " cells";
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) b.append(";");
            b.append(cells.get(i).x()).append(",").append(cells.get(i).z());
        }
        return b.append("]").toString();
    }

    private static void printComponentNeighborhood(WorldLayout.Domain d, WaterField water, Component c) {
        System.out.println("SKINNY_COMPONENT_LOCAL_MAP:");
        int x0 = c.minX() - 2, x1 = c.maxX() + 2;
        int z0 = c.minZ() - 2, z1 = c.maxZ() + 2;
        for (int z = z0; z <= z1; z++) {
            StringBuilder row = new StringBuilder(String.format("%6d ", z));
            for (int x = x0; x <= x1; x++) {
                boolean target = false;
                for (Cell e : c.cells()) if (e.x() == x && e.z() == z) { target = true; break; }
                if (target) row.append('X');
                else row.append(glyph(d.kindAt(x, z), water.at(x, z)));
            }
            System.out.println(row);
        }
    }

    private static void printFocus(WorldLayout.Domain d, WaterField water, int cx, int cz, int radius) {
        System.out.println("FOCUS_MAP x=[" + (cx-radius) + ".." + (cx+radius) + "] z=["
                + (cz-radius) + ".." + (cz+radius) + "] X=east, Z increases south");
        for (int z = cz-radius; z <= cz+radius; z++) {
            StringBuilder row = new StringBuilder(String.format("%6d ", z));
            for (int x = cx-radius; x <= cx+radius; x++) {
                row.append(glyph(d.kindAt(x, z), water.at(x, z)));
            }
            System.out.println(row);
        }
    }

    private static char glyph(int kind, boolean waterZone) {
        return switch (kind) {
            case WorldLayout.LANE -> '=';
            case WorldLayout.STREET -> '+';
            case WorldLayout.BLOCK -> '#';
            case WorldLayout.ZONE -> waterZone ? '~' : '.';
            case WorldLayout.NATURAL -> 'n';
            default -> '?';
        };
    }
}
