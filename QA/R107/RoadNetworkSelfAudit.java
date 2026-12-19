package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.context.ContextConfig;
import ch.k42.metropolis.grid.urbanGrid.context.ContextProviderSimplex;
import ch.k42.metropolis.grid.urbanGrid.context.DistrictContextAssigner;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.highway.OceanHighwaySafety;
import ch.k42.metropolis.grid.urbanGrid.highway.RiverHighwaySafety;
import ch.k42.metropolis.grid.urbanGrid.ocean.OceanConfig;
import ch.k42.metropolis.grid.urbanGrid.layout.WaterField;
import ch.k42.metropolis.grid.urbanGrid.layout.WaterFields;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts;
import ch.k42.metropolis.plugin.PluginConfig;
import ch.k42.metropolis.grid.urbanGrid.river.RiverConfig;
import ch.k42.metropolis.grid.urbanGrid.wild.WildernessFeatures;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Multi-seed, pure-Java self-audit of the committed road plan and the road graph
 * that remains after Morphomos dissolution. It exercises the normal WorldLayout
 * zoning hook so the same frontage reducers used by Paper are included.
 *
 * Broad water cases use a deterministic lattice-snapped stand-in. The first
 * R109 watchdog case uses the server's ocean/river settings, production
 * WorldLayouts/HighwayNetworks factories, uploaded contexts(2).json zoning,
 * and the actual PlanRegions Morphomos ownership pass.
 */
public final class RoadNetworkSelfAudit {
    // Match src/main/resources/config.yml: blockSizeMin=7, blockSize=14,
    // blockSizeSlack=3. The audit must use the production relaxation policy.
    private static final int MIN_BLOCK = 7, MAX_BLOCK = 14, BLOCK_SLACK = 3, PITCH = 99;
    private static final int MIN_ALLOWED_BLOCK = Math.max(2, MIN_BLOCK - BLOCK_SLACK);
    private static final int MAX_ALLOWED_BLOCK = MAX_BLOCK + BLOCK_SLACK;
    private static final int SPACING = 230, RADIUS = 68, LATTICE = MIN_BLOCK + 2;
    private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};
    private static final int[] SIDE = {PieceOpenness.N, PieceOpenness.E, PieceOpenness.S, PieceOpenness.W};

    private RoadNetworkSelfAudit() { }

    private static void setPluginConfig(String fieldName, Object value) {
        try {
            java.lang.reflect.Field field = PluginConfig.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(null, value);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not set crash-seed audit config " + fieldName, failure);
        }
    }

    /** Match the supplied server config before using the production plan factories. */
    private static ContextConfig loadUploadedContextConfig() {
        Path path = Path.of("QA/R109/contexts-provided.json");
        try {
            return new Gson().fromJson(Files.readString(path, StandardCharsets.UTF_8), ContextConfig.class);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read the uploaded contexts(2).json fixture", failure);
        }
    }

    private static void configureCrashSeed() {
        setPluginConfig("blockSize", 14);
        setPluginConfig("blockSizeMin", 7);
        setPluginConfig("blockSizeSlack", 3);
        setPluginConfig("districtNeighborRules", true);
        setPluginConfig("districtNeighborRulesCrossTile", true);
        setPluginConfig("districtNeighborRulesRoadGap", 2);
        setPluginConfig("enableDenseResidential", false);
        setPluginConfig("cityRings", true);
        setPluginConfig("cityRingsRadius", 68);
        setPluginConfig("cityRingsSpacing", 230);
        setPluginConfig("cityRingsSizeVariation", 50);
        setPluginConfig("cityRingsEdgeWobble", 40);
        setPluginConfig("cityRingsFarmBandWidth", 36);
        setPluginConfig("cityRingsFarmForestOverlap", 27);
        setPluginConfig("highwayNetwork", true);
        setPluginConfig("highwayNetworkBoxScale", 100);
        setPluginConfig("highwayNetworkExtraLinks", 0);
        setPluginConfig("highwayNetworkOceanMarginMin", 8);
        setPluginConfig("highwayNetworkOceanMarginMax", 24);
        setPluginConfig("highwayNetworkSingleSeamStreet", true);
        setPluginConfig("enableLandmarkDistricts", true);
        setPluginConfig("landmarkAttemptChancePercent", 100);
        setPluginConfig("landmarkMaxPerGrid", 1);
        setPluginConfig("landmarkCloneRadius", 3);
        setPluginConfig("landmarkMinSpacing", 12);
        setPluginConfig("landmarkZoneMatch", true);
        setPluginConfig("forestGenerate", true);
    }

    /** Run the historical watchdog seed on a daemon worker with a real wall-clock deadline. */
    private static Metrics runWithTimeout(TestCase test, long timeoutMillis) {
        java.util.concurrent.ExecutorService executor =
                java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
                    Thread worker = new Thread(task, "Metropolis-R109-crash-seed-audit");
                    worker.setDaemon(true);
                    return worker;
                });
        java.util.concurrent.Future<Metrics> future = executor.submit(() -> run(test));
        try {
            return future.get(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            future.cancel(true);
            throw new IllegalStateException("R109 watchdog regression seed exceeded "
                    + timeoutMillis + " ms; candidate layout search did not return.", timeout);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("R109 watchdog regression seed audit was interrupted.", interrupted);
        } catch (java.util.concurrent.ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException("R109 watchdog regression seed audit failed.", cause);
        } finally {
            executor.shutdownNow();
        }
    }

    private static final class WaterRibbon implements WorldLayout.Mask {
        private final int lattice;
        private final double base;
        WaterRibbon(long seed, int lattice) {
            this.lattice = lattice;
            this.base = Math.floorMod(mix(seed ^ 0x51DEL), 120L) - 60.0;
        }
        private boolean waterAt(int x, int z) {
            double centre = this.base + 24.0 * Math.sin(2.0 * Math.PI * x / 300.0)
                    + 2.5 * Math.sin(2.0 * Math.PI * x / 100.0 + 1.3);
            return Math.abs(z - centre) <= 4.0;
        }
        @Override public boolean at(int x, int z) {
            int cx = Math.floorDiv(x, this.lattice), cz = Math.floorDiv(z, this.lattice);
            for (int ox = 0; ox < this.lattice; ox++) {
                for (int oz = 0; oz < this.lattice; oz++) {
                    if (waterAt(cx * this.lattice + ox, cz * this.lattice + oz)) return true;
                }
            }
            return false;
        }
    }

    private static final class TestCase {
        final long seed;
        final int centreX, centreZ, size;
        final boolean water;
        final String name;
        TestCase(long seed, int centreX, int centreZ, int size, boolean water, String name) {
            this.seed = seed; this.centreX = centreX; this.centreZ = centreZ;
            this.size = size; this.water = water; this.name = name;
        }
    }

    private static final class Metrics {
        int unclaimed, failedDomains, badBlockSize, uncoveredBlockCells, overlappingBlockCells;
        int rectanglesOverNonBlocks, incompleteFrameCells, blocksTouchingWater;
        int morphomosVisitedCells, morphomosRegionOwners;
        int rawDoubleWindows, rawParallelBesideHighway, rawDeadEnds, rawIsolates;
        int missingSurvivingStreetShapes, missingHighwayLaneShapes, invalidShapeMasks;
        int nonReciprocalOpenEdges, isolatedSurvivingRoads, invalidDeadEndShapes;
        int finalDoubleWindows, finalParallelBesideHighway, graphComponents, singletonComponents;
        long setupMs, preflightMs, planReadMs, preMorphAuditMs, morphomosMs, roadShapeAuditMs, totalMs, morphomosElapsedMs;
        final List<String> examples = new ArrayList<>();
        void example(String text) { if (examples.size() < 12) examples.add(text); }
        /** A failed exact carve is a dry ownership gap, not a harmless graph warning. */
        int roadFailures() {
            return failedDomains + unclaimed + badBlockSize + uncoveredBlockCells + overlappingBlockCells
                    + rectanglesOverNonBlocks + incompleteFrameCells + blocksTouchingWater
                    + missingSurvivingStreetShapes + missingHighwayLaneShapes + invalidShapeMasks
                    + nonReciprocalOpenEdges + isolatedSurvivingRoads + invalidDeadEndShapes
                    + finalDoubleWindows + finalParallelBesideHighway + singletonComponents;
        }

        /** Raw patterns are reported separately; failed exact-carve domains are hard failures. */
        int coverageWarnings() {
            return rawDoubleWindows + rawParallelBesideHighway;
        }
    }

    public static void main(String[] args) throws IOException {
        // Diagnostics only: record an unsolved domain as unclaimed and keep
        // scanning the remaining seeds. Production stays fail-fast.
        System.setProperty("metropolis.auditContinueOnFailedDomain", "true");
        List<TestCase> cases = List.of(
                // Exact seed from the R109 Paper watchdog incident. Run it first
                // so the regression budget is exercised before the broader sweeps.
                new TestCase(-7703867191914166154L, 32, 32, 64, false, "R109-watchdog-crash-seed"),
                // Covers all three R105 runtime-audit clusters in one 768x768 window.
                new TestCase(3924616395535647661L, 0, 150, 768, false, "R105-three-cluster-window"),
                new TestCase(4199295574049237295L, 0, 0, 512, false, "road-absorption-seed"),
                new TestCase(13L, 0, 0, 512, false, "historical-double-frontage-seed"),
                new TestCase(1L, 0, 0, 400, true, "lattice-water-mask"),
                new TestCase(3924616395535647661L, 0, 0, 400, true, "creek-origin-seed-water-mask")
        );
        if (args.length > 1 && "--r105-domain-probe".equals(args[1])) {
            probeR105Domain(cases.get(1), -135, 505);
            return;
        } else if (args.length > 1 && "--crash-seed-only".equals(args[1])) {
            cases = List.of(cases.get(0));
        } else if (args.length > 1 && "--skip-crash-seed".equals(args[1])) {
            cases = List.copyOf(cases.subList(1, cases.size()));
        }
        StringBuilder report = new StringBuilder();
        report.append("METROPOLIS ROAD NETWORK SELF-AUDIT R107\n")
                .append("Block base range=").append(MIN_BLOCK).append("..").append(MAX_BLOCK)
                .append("; configured slack=").append(BLOCK_SLACK)
                .append("; permitted range=").append(MIN_ALLOWED_BLOCK).append("..").append(MAX_ALLOWED_BLOCK)
                .append("; highway spacing=").append(SPACING).append("; pitch=").append(PITCH)
                .append("; zoning hook enabled; raw plan and post-Morphomos graph checked.\n")
                .append("Crash-seed water/highway/context providers are production-backed; ")
                .append("external schematic-dependent landmarks and CreekOrigin lots are not loaded in this QA checkout.\n")
                .append("Broad water cases use a deterministic lattice-snapped stand-in.\n\n");
        int totalFailures = 0;
        for (TestCase test : cases) {
            System.out.println("RUN ROAD AUDIT " + test.name + " seed=" + test.seed
                    + " centre=" + test.centreX + "," + test.centreZ + " size=" + test.size
                    + " water=" + test.water);
            long startedNanos = System.nanoTime();
            Metrics m = "R109-watchdog-crash-seed".equals(test.name)
                    ? runWithTimeout(test, 180_000L) : run(test);
            long elapsedMillis = (System.nanoTime() - startedNanos) / 1_000_000L;
            System.out.println("DONE ROAD AUDIT " + test.name + " elapsedMs=" + elapsedMillis
                    + " setupMs=" + m.setupMs + " preflightMs=" + m.preflightMs
                    + " planReadMs=" + m.planReadMs + " preMorphAuditMs=" + m.preMorphAuditMs
                    + " morphomosMs=" + m.morphomosMs + " roadShapeAuditMs=" + m.roadShapeAuditMs
                    + " productionCriticalMs=" + (m.setupMs + m.preflightMs + m.planReadMs + m.morphomosMs)
                    + " roadFailures=" + m.roadFailures() + " failedDomains=" + m.failedDomains);
            totalFailures += m.roadFailures();
            report.append(test.name).append(" seed=").append(test.seed)
                    .append(" centre=").append(test.centreX).append(',').append(test.centreZ)
                    .append(" size=").append(test.size).append(" water=").append(test.water)
                    .append(" elapsedMs=").append(elapsedMillis).append('\n');
            report.append("  timingMs setup=").append(m.setupMs)
                    .append(" preflight=").append(m.preflightMs)
                    .append(" planRead=").append(m.planReadMs)
                    .append(" preMorphAudit=").append(m.preMorphAuditMs)
                    .append(" morphomos=").append(m.morphomosMs)
                    .append(" roadShapeAudit=").append(m.roadShapeAuditMs)
                    .append(" productionCritical=")
                    .append(m.setupMs + m.preflightMs + m.planReadMs + m.morphomosMs)
                    .append(" totalInRun=").append(m.totalMs).append('\n');
            report.append("  roadFailures=").append(m.roadFailures())
                    .append(" morphomosVisited=").append(m.morphomosVisitedCells)
                    .append(" morphomosRegionOwners=").append(m.morphomosRegionOwners)
                    .append(" coverageWarnings=").append(m.coverageWarnings())
                    .append(" unclaimed=").append(m.unclaimed)
                    .append(" failedDomains=").append(m.failedDomains)
                    .append(" badBlockSize=").append(m.badBlockSize)
                    .append(" blockCoverageMissing=").append(m.uncoveredBlockCells)
                    .append(" blockCoverageOverlap=").append(m.overlappingBlockCells)
                    .append(" rectanglesOverNonBlocks=").append(m.rectanglesOverNonBlocks)
                    .append(" incompleteFrames=").append(m.incompleteFrameCells)
                    .append(" blocksTouchingWater=").append(m.blocksTouchingWater).append('\n');
            report.append("  rawPlan: double2x2=").append(m.rawDoubleWindows)
                    .append(" parallelStreetBesideHighway=").append(m.rawParallelBesideHighway)
                    .append(" deadEnds=").append(m.rawDeadEnds).append(" isolates=").append(m.rawIsolates).append('\n');
            report.append("  survivingGraph: missingStreetShapes=").append(m.missingSurvivingStreetShapes)
                    .append(" missingLaneShapes=").append(m.missingHighwayLaneShapes)
                    .append(" invalidMasks=").append(m.invalidShapeMasks)
                    .append(" nonReciprocalEdges=").append(m.nonReciprocalOpenEdges)
                    .append(" isolatedRoads=").append(m.isolatedSurvivingRoads)
                    .append(" invalidDeadEndShapes=").append(m.invalidDeadEndShapes)
                    .append(" double2x2=").append(m.finalDoubleWindows)
                    .append(" parallelStreetBesideHighway=").append(m.finalParallelBesideHighway)
                    .append(" graphComponents=").append(m.graphComponents)
                    .append(" singletonComponents=").append(m.singletonComponents).append('\n');
            for (String example : m.examples) report.append("  example: ").append(example).append('\n');
            if (m.roadFailures() == 0) {
                report.append("  ROAD GRAPH: PASS");
                if (m.coverageWarnings() > 0) {
                    report.append(" (failed domains=").append(m.failedDomains)
                            .append("; raw street patterns retired before rendering=")
                            .append(m.rawDoubleWindows + m.rawParallelBesideHighway).append(')');
                }
                report.append("\n\n");
            } else {
                report.append("  ROAD GRAPH: FAIL\n\n");
            }
        }
        report.append("TOTAL ROAD GRAPH: ").append(totalFailures == 0 ? "PASS" : "FAIL")
                .append(" (").append(totalFailures).append(" surviving-road/layout-invariant violations across ")
                .append(cases.size()).append(" deterministic cases)\n");
        report.append("SEPARATE COVERAGE WARNINGS: failed domains are exact-carve fallbacks to ground; raw patterns are counted separately and are not counted as rendered roads.\n");
        System.out.print(report);
        if (args.length > 0) {
            Path path = Path.of(args[0]);
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            Files.writeString(path, report, StandardCharsets.UTF_8);
            System.out.println("Road audit report written to " + path);
        }
        if (totalFailures != 0) throw new IllegalStateException(
                "Road-network self-audit found " + totalFailures + " violations");
    }

    /**
     * Focused diagnostic for the first failed R105 three-cluster domain.
     * It uses the exact R105 seed, lattice, highway and zoning policy, but
     * materializes only the domain that failed in the full 768x768 audit.
     */
    private static void probeR105Domain(TestCase test, int x, int z) {
        System.setProperty("metropolis.debugroadcellnogood", "true");
        WorldLayout.Mask water = test.water ? new WaterRibbon(test.seed, LATTICE) : null;
        HighwayNetwork highway = new HighwayNetwork(test.seed, SPACING, RADIUS,
                0.50, 1.0, 0.0, 20, null, LATTICE);
        int offX = (int) Math.floorMod(mix(test.seed ^ 0x57A11E5L), (long) PITCH);
        int offZ = (int) Math.floorMod(mix(test.seed ^ 0x2B1D0F3L), (long) PITCH);
        WorldLayout layout = new WorldLayout(highway, test.seed, MIN_BLOCK, MAX_BLOCK,
                PITCH, offX, offZ, water);
        layout.setBlockSlack(BLOCK_SLACK);
        layout.setZoner((bx, bz, sx, sz, minX, minZ, maxX, maxZ) -> {
            ContextType[] out = new ContextType[bx.length];
            for (int i = 0; i < bx.length; i++)
                out[i] = contextFor(bx[i] + sx[i] / 2, bz[i] + sz[i] / 2);
            return out;
        });
        long started = System.nanoTime();
        WorldLayout.Domain d = layout.domainForDiagnostic(x, z);
        long elapsed = (System.nanoTime() - started) / 1_000_000L;
        System.out.println("R115 R105 DOMAIN PROBE seed=" + test.seed
                + " point=" + x + "," + z
                + " bounds=[" + d.minX + ".." + d.maxX + "," + d.minZ + ".." + d.maxZ + "]"
                + " superCells=" + d.superCells
                + " dimensions=" + d.kind.length + "x" + d.kind[0].length
                + " solved=" + d.solved
                + " failedDomains=" + layout.failedDomains
                + " blocks=" + d.blocks.size()
                + " elapsedMs=" + elapsed
                + " failNote=" + d.failNote);
    }

    private static Metrics run(TestCase test) {
        final long totalStarted = System.nanoTime();
        long phaseStarted = totalStarted;
        Metrics m = new Metrics();
        boolean crashSeed = "R109-watchdog-crash-seed".equals(test.name);
        WorldLayout layout;
        HighwayNetwork highway;
        if (crashSeed) {
            // Recreate the user server's ocean and river config. WorldLayouts
            // and HighwayNetworks then build the exact production pitch,
            // offsets, shared WaterField and city highway network.
            configureCrashSeed();
            OceanConfig.setOceanEnabled(true);
            OceanConfig.setOceanSizeTiles(3.3);
            OceanConfig.setOceanMaxDistanceFromSpawn(30);
            OceanConfig.setOceanBankMargin(3);
            OceanConfig.setOceanEnvelopeMargin(2);
            OceanConfig.setOceanDepth(1);
            OceanConfig.setOceanStretch(5.0);
            OceanConfig.setOceanWarpFraction(0.25);
            OceanConfig.setOceanBayFraction(0.26);
            OceanConfig.setOceanInletFraction(0.14);
            OceanConfig.setOceanIslandFraction(0.42);
            OceanConfig.setOceanEdgeNoiseAmplitudeFraction(0.15);
            OceanConfig.setOceanEdgeNoiseFrequency(3.0);
            OceanConfig.setOceanEdgeNoiseOctaves(4);
            OceanConfig.setOceanCoastJitterBlocks(7.0);
            OceanConfig.setOceanCoastJitterFrequency(0.02);
            RiverConfig.setRiverEnabled(true);
            RiverConfig.setRiverStraight(false);
            RiverConfig.setRiverConvergeOnOcean(true);
            RiverConfig.setRiverZBoundEnabled(true);
            RiverConfig.setRiverBankMargin(2);
            RiverConfig.setRiverWidthNarrow(2);
            RiverConfig.setRiverWidthMedium(3);
            RiverConfig.setRiverWidthWide(4);
            RiverConfig.setRiverMeanderSlowFrequency(0.015);
            RiverConfig.setRiverMeanderSlowAmplitude(34.0);
            RiverConfig.setRiverMeanderFastFrequency(0.0135);
            RiverConfig.setRiverMeanderFastAmplitude(7.0);
            RiverConfig.setBoundedMaxLengthChunks(192);
            RiverConfig.setCreekSiteChancePercent(20);
            RiverConfig.setCreekSiteAttempts(24);

            layout = WorldLayouts.forSeed(test.seed);
            if (layout == null) {
                throw new IllegalStateException("Production WorldLayouts.forSeed rejected the R109 crash-seed config");
            }
            highway = HighwayNetworks.forSeed(test.seed);
            ContextProviderSimplex zoning = new ContextProviderSimplex(test.seed, loadUploadedContextConfig());
            DistrictContextAssigner assigner = zoning.getDistrictAssigner();
            if (assigner == null || !assigner.isUsable()) {
                throw new IllegalStateException("Production DistrictContextAssigner is not usable for the R109 crash-seed config");
            }
            DistrictContextAssigner.TierLookup noPriorTile = (x, z) -> -1;
            layout.setZoner((bx, bz, sx, sz, minX, minZ, maxX, maxZ) ->
                    assigner.assign(bx, bz, sx, sz, minX, minZ, maxX, maxZ, noPriorTile, null).contexts);
            // Production prepareWorldPlan installs this shared hydrology layer
            // before the tile's wilderness preflight. The uploaded schematic
            // archive is not present in this QA checkout, so its
            // LandmarkPlans/CreekOrigin clipboard candidates are intentionally
            // not fabricated here.
            WildernessFeatures.install(test.seed);
        } else {
            WorldLayout.Mask water = test.water ? new WaterRibbon(test.seed, LATTICE) : null;
            highway = new HighwayNetwork(test.seed, SPACING, RADIUS,
                    0.50, 1.0, 0.0, 20, null, LATTICE);
            int offX = (int) Math.floorMod(mix(test.seed ^ 0x57A11E5L), (long) PITCH);
            int offZ = (int) Math.floorMod(mix(test.seed ^ 0x2B1D0F3L), (long) PITCH);
            layout = new WorldLayout(highway, test.seed, MIN_BLOCK, MAX_BLOCK,
                    PITCH, offX, offZ, water);
            layout.setBlockSlack(BLOCK_SLACK);
            layout.setZoner((bx, bz, sx, sz, minX, minZ, maxX, maxZ) -> {
                ContextType[] out = new ContextType[bx.length];
                for (int i = 0; i < bx.length; i++) out[i] = contextFor(
                        bx[i] + sx[i] / 2, bz[i] + sz[i] / 2);
                return out;
            });
        }

        m.setupMs = (System.nanoTime() - phaseStarted) / 1_000_000L;
        phaseStarted = System.nanoTime();
        int size = test.size, x0 = test.centreX - size / 2, z0 = test.centreZ - size / 2;
        int x1 = x0 + size - 1, z1 = z0 + size - 1;
        if (crashSeed) {
            WildernessFeatures.prepareForTile(test.seed, x0, z0);
            // Same tile-level domain preflight performed before the production
            // UrbanGrid Morphomos dissolution pass.
            layout.requireCompleteArea(x0, z0, x1, z1);
        }
        m.preflightMs = (System.nanoTime() - phaseStarted) / 1_000_000L;
        phaseStarted = System.nanoTime();
        int[][] kind = new int[size + 2][size + 2];
        for (int x = -1; x <= size; x++) for (int z = -1; z <= size; z++)
            kind[x + 1][z + 1] = layout.kindAt(x0 + x, z0 + z);
        m.planReadMs = (System.nanoTime() - phaseStarted) / 1_000_000L;
        phaseStarted = System.nanoTime();
        m.failedDomains = layout.failedDomains;
        for (WorldLayout.Domain d : layout.failures()) m.example(
                "failed domain " + d.id + " bounds=[" + d.minX + ".." + d.maxX + ","
                        + d.minZ + ".." + d.maxZ + "] " + d.failNote);

        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++)
            if (kind[x + 1][z + 1] == WorldLayout.UNCLAIMED) m.unclaimed++;

        List<WorldLayout.Rect> blocks = layout.blocksIn(x0, z0, x1, z1);
        int[][] covered = new int[size][size];
        for (WorldLayout.Rect block : blocks) {
            if (block.width() < MIN_ALLOWED_BLOCK || block.width() > MAX_ALLOWED_BLOCK
                    || block.depth() < MIN_ALLOWED_BLOCK || block.depth() > MAX_ALLOWED_BLOCK) {
                m.badBlockSize++; m.example("block outside configured size " + block);
            }
            for (int x = Math.max(block.minX, x0); x <= Math.min(block.maxX, x1); x++)
                for (int z = Math.max(block.minZ, z0); z <= Math.min(block.maxZ, z1); z++)
                    covered[x - x0][z - z0]++;
            WorldLayout.Domain blockOwner = layout.domainOf(block.minX, block.minZ);
            for (int z = block.minZ - 1; z <= block.maxZ + 1; z++) {
                for (int x = block.minX - 1; x <= block.maxX + 1; x++) {
                    if (x != block.minX - 1 && x != block.maxX + 1
                            && z != block.minZ - 1 && z != block.maxZ + 1) continue;
                    if (x < x0 || x > x1 || z < z0 || z > z1) continue;
                    // A neighbouring solved domain may own the continuing ring itself.
                    if (layout.domainOf(x, z) != blockOwner) continue;
                    int k = kind[x - x0 + 1][z - z0 + 1];
                    if (k != WorldLayout.STREET && k != WorldLayout.LANE) {
                        m.incompleteFrameCells++;
                        m.example("missing block-frame road block=" + block + " at " + x + "," + z + " kind=" + k);
                    }
                }
            }
        }
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            int k = kind[x + 1][z + 1];
            if (k == WorldLayout.BLOCK) {
                if (covered[x][z] == 0) m.uncoveredBlockCells++;
                if (covered[x][z] > 1) m.overlappingBlockCells++;
                for (int side = 0; side < 4; side++) {
                    int nx = x + DX[side], nz = z + DZ[side];
                    if (kind[nx + 1][nz + 1] == WorldLayout.ZONE
                            && layout.isWater(x0 + nx, z0 + nz)) {
                        m.blocksTouchingWater++; break;
                    }
                }
            } else if (covered[x][z] > 0) m.rectanglesOverNonBlocks++;
        }

        for (int x = 0; x <= size; x++) for (int z = 0; z <= size; z++) {
            int a = kind[x][z], b = kind[x + 1][z], c = kind[x][z + 1], d = kind[x + 1][z + 1];
            if (road(a) && road(b) && road(c) && road(d)
                    && (a == WorldLayout.STREET || b == WorldLayout.STREET
                        || c == WorldLayout.STREET || d == WorldLayout.STREET)) {
                m.rawDoubleWindows++;
                if (m.rawDoubleWindows <= 4) m.example("raw double 2x2 near " + (x0 + x - 1) + "," + (z0 + z - 1));
            }
        }

        for (int x = 1; x <= size; x++) for (int z = 1; z <= size; z++) {
            if (kind[x][z] != WorldLayout.STREET) continue;
            int degree = rawDegree(kind, x, z);
            boolean nearWater = false;
            for (int side = 0; side < 4; side++) {
                if (kind[x + DX[side]][z + DZ[side]] == WorldLayout.ZONE
                        && layout.isWater(x0 + x - 1 + DX[side], z0 + z - 1 + DZ[side])) nearWater = true;
            }
            if (degree == 0) m.rawIsolates++;
            else if (degree == 1 && !nearWater) m.rawDeadEnds++;
        }
        m.rawParallelBesideHighway = countParallelStreetRuns(kind, size);
        m.preMorphAuditMs = (System.nanoTime() - phaseStarted) / 1_000_000L;
        phaseStarted = System.nanoTime();

        RoadShapes shapes = new RoadShapes(layout, highway);
        if (crashSeed) {
            // Mirror UrbanGrid.dissolveMorphomosRoads() over the failed (0,0)
            // 64x64 tile. This forces PlanRegions.dissolvedAt()/regionFor(),
            // including waterfront protection and region-root traversal, not
            // only the lower-level WorldLayout solve.
            long morphStarted = System.nanoTime();
            PlanRegions morphomos = shapes.regions();
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    int planKind = layout.kindAt(x, z);
                    boolean street = planKind == WorldLayout.STREET && morphomos.dissolvedAt(x, z);
                    if (planKind != WorldLayout.BLOCK && !street) continue;
                    m.morphomosVisitedCells++;
                    if (morphomos.regionFor(x, z) != null) m.morphomosRegionOwners++;
                }
            }
            m.morphomosElapsedMs = (System.nanoTime() - morphStarted) / 1_000_000L;
        }
        RoadType[][] pieces = new RoadType[size + 2][size + 2];
        for (int x = -1; x <= size; x++) for (int z = -1; z <= size; z++)
            pieces[x + 1][z + 1] = shapes.roadTypeAt(x0 + x, z0 + z);

        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            int k = kind[x + 1][z + 1];
            RoadType piece = pieces[x + 1][z + 1];
            if (k == WorldLayout.STREET && piece == null) {
                if (!shapes.regions().dissolvedAt(x0 + x, z0 + z)) {
                    m.missingSurvivingStreetShapes++;
                    m.example("surviving street has no shape at " + (x0 + x) + "," + (z0 + z));
                }
                continue;
            }
            if (k == WorldLayout.LANE && piece == null) {
                m.missingHighwayLaneShapes++;
                m.example("highway lane has no shape at " + (x0 + x) + "," + (z0 + z));
                continue;
            }
            if (piece == null) continue;
            int mask = PieceOpenness.sides(piece);
            if (mask == 0) {
                m.invalidShapeMasks++;
                m.example("empty openness mask at " + (x0 + x) + "," + (z0 + z) + " piece=" + piece);
                continue;
            }
            int degree = 0;
            for (int side = 0; side < 4; side++) if ((mask & SIDE[side]) != 0) {
                RoadType neighbour = pieces[x + 1 + DX[side]][z + 1 + DZ[side]];
                int back = PieceOpenness.opposite(SIDE[side]);
                if (neighbour == null || (PieceOpenness.sides(neighbour) & back) == 0) {
                    m.nonReciprocalOpenEdges++;
                    m.example("non-reciprocal edge at " + (x0 + x) + "," + (z0 + z)
                            + " piece=" + piece + " side=" + SIDE[side]);
                } else degree++;
            }
            if (degree == 0) {
                m.isolatedSurvivingRoads++;
                m.example("isolated road at " + (x0 + x) + "," + (z0 + z) + " piece=" + piece);
            }
            if (piece.name().startsWith("STREET_D_")) {
                if (degree != 1) {
                    m.invalidDeadEndShapes++;
                    m.example("STREET_D degree " + degree + " at " + (x0 + x) + "," + (z0 + z) + " piece=" + piece);
                }
            } else if (k == WorldLayout.STREET && degree == 1) {
                m.invalidDeadEndShapes++;
                m.example("non-dead-end street has one connection at " + (x0 + x) + "," + (z0 + z) + " piece=" + piece);
            }
        }

        for (int x = 0; x <= size; x++) for (int z = 0; z <= size; z++) {
            RoadType a = pieces[x][z], b = pieces[x + 1][z], c = pieces[x][z + 1], d = pieces[x + 1][z + 1];
            if (a != null && b != null && c != null && d != null
                    && (isStreet(a) || isStreet(b) || isStreet(c) || isStreet(d))) m.finalDoubleWindows++;
        }
        m.finalParallelBesideHighway = countParallelStreetRunsFinal(pieces, size);
        int[] graph = graphComponents(pieces, size);
        m.graphComponents = graph[0];
        m.singletonComponents = graph[1];
        m.morphomosMs = crashSeed ? (m.morphomosVisitedCells == 0 ? 0L : m.morphomosElapsedMs) : 0L;
        m.roadShapeAuditMs = (System.nanoTime() - phaseStarted) / 1_000_000L;
        m.totalMs = (System.nanoTime() - totalStarted) / 1_000_000L;
        return m;
    }

    private static ContextType contextFor(int x, int z) {
        int band = Math.floorDiv(x + 4 * SPACING, SPACING);
        int phase = Math.floorMod(band, 8);
        int rung = phase <= 4 ? phase : 8 - phase;
        int variant = Math.floorMod(band + Math.floorDiv(z, SPACING), 2);
        return switch (rung) {
            case 0 -> ContextType.HIGHRISE;
            case 1 -> ContextType.MIDRISE;
            case 2 -> variant == 0 ? ContextType.LOWRISE : ContextType.INDUSTRIAL;
            case 3 -> variant == 0 ? ContextType.RESIDENTIAL : ContextType.DENSERESIDENTIAL;
            default -> variant == 0 ? ContextType.FARM : ContextType.FOREST;
        };
    }

    private static int rawDegree(int[][] kind, int x, int z) {
        int degree = 0;
        for (int side = 0; side < 4; side++)
            if (road(kind[x + DX[side]][z + DZ[side]])) degree++;
        return degree;
    }
    private static boolean road(int kind) {
        return kind == WorldLayout.STREET || kind == WorldLayout.LANE;
    }
    private static boolean isStreet(RoadType type) {
        return type != null && type.name().startsWith("STREET_");
    }

    private static int countParallelStreetRuns(int[][] kind, int size) {
        int count = 0;
        int[][] dir = {{1,0},{-1,0},{0,1},{0,-1}};
        for (int x = 1; x <= size; x++) for (int z = 1; z <= size; z++) {
            if (kind[x][z] != WorldLayout.STREET) continue;
            boolean beside = false;
            for (int side = 0; side < 4 && !beside; side++) {
                if (kind[x + dir[side][0]][z + dir[side][1]] != WorldLayout.LANE) continue;
                int start = side < 2 ? 2 : 0;
                for (int along = start; along <= start + 1; along++) {
                    int nx = x + dir[along][0], nz = z + dir[along][1];
                    if (nx >= 1 && nx <= size && nz >= 1 && nz <= size
                            && kind[nx][nz] == WorldLayout.STREET
                            && kind[nx + dir[side][0]][nz + dir[side][1]] == WorldLayout.LANE) {
                        beside = true; break;
                    }
                }
            }
            if (beside) count++;
        }
        return count;
    }

    private static int countParallelStreetRunsFinal(RoadType[][] pieces, int size) {
        int count = 0;
        int[][] dir = {{1,0},{-1,0},{0,1},{0,-1}};
        for (int x = 1; x <= size; x++) for (int z = 1; z <= size; z++) {
            if (!isStreet(pieces[x][z])) continue;
            boolean beside = false;
            for (int side = 0; side < 4 && !beside; side++) {
                RoadType adjacent = pieces[x + dir[side][0]][z + dir[side][1]];
                if (adjacent == null || !adjacent.name().startsWith("HIGHWAY_")) continue;
                int start = side < 2 ? 2 : 0;
                for (int along = start; along <= start + 1; along++) {
                    int nx = x + dir[along][0], nz = z + dir[along][1];
                    RoadType next = pieces[nx][nz];
                    RoadType besideNext = pieces[nx + dir[side][0]][nz + dir[side][1]];
                    if (isStreet(next) && besideNext != null && besideNext.name().startsWith("HIGHWAY_")) {
                        beside = true; break;
                    }
                }
            }
            if (beside) count++;
        }
        return count;
    }

    /** Components are reported; only one-node components are forbidden. */
    private static int[] graphComponents(RoadType[][] pieces, int size) {
        boolean[][] seen = new boolean[size + 2][size + 2];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int components = 0, singletons = 0, stride = size + 2;
        for (int x = 1; x <= size; x++) for (int z = 1; z <= size; z++) {
            if (pieces[x][z] == null || seen[x][z]) continue;
            components++;
            int nodes = 0;
            seen[x][z] = true;
            queue.add(x * stride + z);
            while (!queue.isEmpty()) {
                int value = queue.removeFirst();
                int cx = value / stride, cz = value % stride;
                nodes++;
                int mask = PieceOpenness.sides(pieces[cx][cz]);
                for (int side = 0; side < 4; side++) {
                    if ((mask & SIDE[side]) == 0) continue;
                    int nx = cx + DX[side], nz = cz + DZ[side];
                    // The padded ring is used by reciprocal-edge checks, but
                    // components are counted only for cells inside this sample.
                    if (nx < 1 || nx > size || nz < 1 || nz > size) continue;
                    RoadType neighbour = pieces[nx][nz];
                    if (neighbour == null || (PieceOpenness.sides(neighbour)
                            & PieceOpenness.opposite(SIDE[side])) == 0 || seen[nx][nz]) continue;
                    seen[nx][nz] = true;
                    queue.add(nx * stride + nz);
                }
            }
            if (nodes == 1) singletons++;
        }
        return new int[]{components, singletons};
    }

    private static long mix(long value) {
        value += 0x9E3779B97F4A7C15L;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
