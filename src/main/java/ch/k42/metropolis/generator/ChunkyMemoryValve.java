package ch.k42.metropolis.generator;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Main-thread pressure controller for Chunky. It follows the shared placement
 * scheduler's two queues plus the disk-backed deferred-population adapter.
 * WAITING work is diagnostic only; it never blocks the chunk generation that
 * may satisfy its dependencies.
 */
public final class ChunkyMemoryValve {
    private static final int QUEUE_PAUSE = ChunkyBackpressurePolicy.QUEUE_PAUSE;
    private static final int QUEUE_RESUME = ChunkyBackpressurePolicy.QUEUE_RESUME;
    private static final int MIN_STABLE_SAMPLES = ChunkyBackpressurePolicy.MIN_QUEUE_STABLE_SAMPLES;
    private static final long STATUS_NS = 60_000_000_000L;
    private static final long RESUME_CONFIRM_NS = ChunkyBackpressurePolicy.RESUME_CONFIRM_NS;
    private static final long MIN_FREE_RESUME_BYTES = ChunkyBackpressurePolicy.MIN_FREE_RESUME_BYTES;
    private static final long RAPID_REPAUSE_COOLDOWN_NS = ChunkyBackpressurePolicy.RAPID_REPAUSE_COOLDOWN_NS;

    private static final Map<String, Integer> POPULATION_ACTIVE = new ConcurrentHashMap<>();
    private static final Map<String, Integer> POPULATION_WAITING = new ConcurrentHashMap<>();
    private static final Map<String, Long> GROWTH_SUPPORT_HITS = new ConcurrentHashMap<>();
    private static final Map<String, Long> GROWTH_SUPPORT_BYTES = new ConcurrentHashMap<>();
    private static final Map<String, State> STATES = new HashMap<>(); // main thread only
    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private static volatile boolean missingServiceWarned;
    private static volatile long lastIntegrationErrorNs;
    private static volatile long lastDiagnosticNs;
    private static volatile LongSupplier CLOCK = System::nanoTime;

    private static final class State {
        boolean ourPause;
        long pausedAt;
        long stableSince;
        long lastStatusNs;
        long resumeConfirmUntil;
        boolean resumeUnconfirmed;
        int stableSamples;
        boolean hasResumed;
        long lastResumeAt;
        boolean recoveryCooldownActive;
        long recoveryNotBefore;
        int pauseCount;
        int unconfirmedResumes;
    }

    private ChunkyMemoryValve() { }

    /** Drop world-name counters and controller state when Metropolis disables. */
    public static synchronized void shutdownNow() {
        POPULATION_ACTIVE.clear();
        POPULATION_WAITING.clear();
        GROWTH_SUPPORT_HITS.clear();
        GROWTH_SUPPORT_BYTES.clear();
        STATES.clear();
        STARTED.set(false);
        missingServiceWarned = false;
        lastIntegrationErrorNs = 0L;
        lastDiagnosticNs = 0L;
        CLOCK = System::nanoTime;
    }

    public static void startFromPluginEnable() { startMonitorIfNeeded(); }

    /** Compatibility entry point; callers should report the explicit two-queue split. */
    @Deprecated
    public static void pending(World world, int count) {
        populationQueues(world, Math.max(0, count), 0);
    }

    public static void populationQueues(World world, int active, int waiting) {
        if (world == null) return;
        String name = world.getName();
        POPULATION_ACTIVE.put(name, Math.max(0, active));
        POPULATION_WAITING.put(name, Math.max(0, waiting));
    }

    /** Retained-memory diagnostics for branch source buffers; not a queue counter. */
    public static void growthStorage(World world, long candidateCount, long backingBytes) {
        if (world == null) return;
        String name = world.getName();
        GROWTH_SUPPORT_HITS.put(name, Math.max(0L, candidateCount));
        GROWTH_SUPPORT_BYTES.put(name, Math.max(0L, backingBytes));
    }

    private static void startMonitorIfNeeded() {
        if (!STARTED.compareAndSet(false, true)) return;
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
            if (plugin == null || !plugin.isEnabled()) {
                STARTED.set(false);
                return;
            }
            Bukkit.getScheduler().runTaskTimer(plugin, ChunkyMemoryValve::tick, 20L, 20L);
            Bukkit.getLogger().info("[Metropolis] Chunky back-pressure enabled: follows ACTIVE placement/population work only; pause at 1024, resume only at ACTIVE=0 for 10s/10 samples; WAITING dependencies do not block Chunky; heap pause at 92%, resume at <=80% with >=512 MiB free.");
        } catch (RuntimeException | LinkageError ex) {
            STARTED.set(false);
            Bukkit.getLogger().severe("[Metropolis] Chunky queue guard NOT SCHEDULED: " + ex);
        }
    }

    public static void tick() {
        Runtime rt = Runtime.getRuntime();
        check(rt.totalMemory() - rt.freeMemory(), rt.maxMemory());
    }

    static synchronized void check(long used, long max) {
        if (max <= 0 || Bukkit.getServer().isStopping()) return;
        long now = CLOCK.getAsLong();
        try {
            Plugin chunky = Bukkit.getPluginManager().getPlugin("Chunky");
            if (chunky == null || !chunky.isEnabled()) return;
            Class<?> apiClass = Class.forName("org.popcraft.chunky.api.ChunkyAPI", false,
                    ((Object) chunky).getClass().getClassLoader());
            Object api = Bukkit.getServicesManager().load(apiClass);
            if (api == null) {
                if (!missingServiceWarned) {
                    missingServiceWarned = true;
                    Bukkit.getLogger().severe("[Metropolis] No ChunkyAPI service: placement back-pressure cannot operate.");
                }
                return;
            }
            Method isRunning = apiClass.getMethod("isRunning", String.class);
            Method pause = apiClass.getMethod("pauseTask", String.class);
            Method resume = apiClass.getMethod("continueTask", String.class);
            Logger log = Bukkit.getLogger();
            double usage = Math.max(0, used) / (double) max;
            long remaining = Math.max(0, max - used);
            long postGcBytes = postGcHeapBytes();
            double retainedUsage = postGcBytes >= 0L ? postGcBytes / (double) max : usage;

            if (lastDiagnosticNs == 0L || now - lastDiagnosticNs >= 300_000_000_000L) {
                lastDiagnosticNs = now;
                long active = PlacementWorkQueue.activeCountAll();
                long waiting = PlacementWorkQueue.waitingCountAll();
                long populationActive = sum(POPULATION_ACTIVE);
                long populationWaiting = sum(POPULATION_WAITING);
                log.info("[Metropolis] GENERATION HEAP AUDIT: used=" + mib(used)
                        + " MiB, max=" + mib(max) + " MiB (" + pct(usage)
                        + "%), free=" + mib(remaining) + " MiB, activeQueue="
                        + (active + populationActive) + " [placement=" + active
                        + ", population=" + populationActive + "], waitingQueue="
                        + (waiting + populationWaiting) + " [placement=" + waiting
                        + ", population=" + populationWaiting + "]"
                        + ", branchSupportHits=" + sumLong(GROWTH_SUPPORT_HITS)
                        + ", branchSupportBuffer=" + mib(sumLong(GROWTH_SUPPORT_BYTES)) + " MiB"
                        + ", postGcRetained=" + pct(retainedUsage) + "% (diagnostic only), "
                        + gcStats() + ", " + retentionStats());
            }

            for (World world : Bukkit.getWorlds()) {
                String name = world.getName();
                State state = STATES.computeIfAbsent(name, ignored -> new State());
                int placementActive = PlacementWorkQueue.activeCount(world);
                int placementWaiting = PlacementWorkQueue.waitingCount(world);
                int populationActive = POPULATION_ACTIVE.getOrDefault(name, 0);
                int populationWaiting = POPULATION_WAITING.getOrDefault(name, 0);
                int activeQueue = ChunkyBackpressurePolicy.activeQueueSize(
                        placementActive, populationActive, 0);
                int waitingQueue = ChunkyBackpressurePolicy.waitingQueueSize(
                        placementWaiting, populationWaiting);
                int onlinePlayers = Bukkit.getOnlinePlayers().size();
                boolean running = Boolean.TRUE.equals(isRunning.invoke(api, name));

                if (state.resumeUnconfirmed && running) {
                    state.resumeUnconfirmed = false;
                    state.unconfirmedResumes = 0;
                    log.info("[Metropolis] Chunky running confirmed after automatic resume in " + name + ".");
                } else if (state.resumeUnconfirmed && now - state.resumeConfirmUntil >= 0L) {
                    state.resumeUnconfirmed = false;
                    state.unconfirmedResumes++;
                    state.ourPause = true;
                    state.pausedAt = now;
                    state.stableSince = 0L;
                    state.stableSamples = 0;
                    log.severe("[Metropolis] Chunky continueTask returned success but the task never became running in " + name
                            + "; retry budget " + state.unconfirmedResumes + "/3, verify saved task.");
                }

                boolean danger = ChunkyBackpressurePolicy.shouldPauseForPlayers(
                        usage, activeQueue, onlinePlayers);
                if (state.ourPause) {
                    if (state.unconfirmedResumes >= 3 && !running) {
                        status(log, name, world, state, now, usage, retainedUsage, remaining,
                                activeQueue, waitingQueue,
                                "3 continue attempts failed; task stopped and operator investigation required");
                        continue;
                    }

                    if (state.recoveryCooldownActive && now - state.recoveryNotBefore >= 0L) {
                        state.recoveryCooldownActive = false;
                    }

                    boolean queuesLow = ChunkyBackpressurePolicy.queuesLowEnough(activeQueue);
                    if (onlinePlayers > 0 || !queuesLow) {
                        // The ten-second low-pressure window starts only after
                        // the last player has left the world.
                        state.stableSince = 0L;
                        state.stableSamples = 0;
                    } else if (state.stableSamples == 0) {
                        state.stableSince = now;
                        state.stableSamples = 1;
                    } else {
                        state.stableSamples++;
                    }

                    boolean recover = ChunkyBackpressurePolicy.canResumeForPlayers(
                            activeQueue, usage, remaining, state.stableSince, state.stableSamples,
                            state.recoveryCooldownActive, state.recoveryNotBefore, now, onlinePlayers);
                    if (!recover || running) {
                        if (running) pause.invoke(api, name);
                        String reason;
                        if (onlinePlayers > 0) {
                            reason = "waiting for all players to leave the server before resuming bulk pre-generation";
                        } else if (!queuesLow) {
                            reason = "waiting for ACTIVE placement/population queue to drain";
                        } else if (remaining < MIN_FREE_RESUME_BYTES) {
                            reason = "waiting for at least 512 MiB absolute free heap";
                        } else if (usage > ChunkyBackpressurePolicy.RESUME_HEAP) {
                            reason = "waiting for heap use to fall to " + pct(ChunkyBackpressurePolicy.RESUME_HEAP) + "% or lower";
                        } else if (state.recoveryCooldownActive) {
                            reason = "waiting for rapid repeat-pause cooldown";
                        } else if (running) {
                            reason = "waiting for Chunky worker stop/save";
                        } else {
                            reason = "waiting for ten seconds of a completely empty ACTIVE queue";
                        }
                        status(log, name, world, state, now, usage, retainedUsage, remaining,
                                activeQueue, waitingQueue, reason);
                        continue;
                    }

                    if (Boolean.TRUE.equals(resume.invoke(api, name))) {
                        state.ourPause = false;
                        state.hasResumed = true;
                        state.lastResumeAt = now;
                        state.stableSince = 0L;
                        state.stableSamples = 0;
                        state.resumeUnconfirmed = true;
                        state.resumeConfirmUntil = now + RESUME_CONFIRM_NS;
                        log.info("[Metropolis] Chunky resumed after ACTIVE queue/heap recovery in " + name
                                + ": activeQueue=" + activeQueue + " [placement=" + placementActive
                                + ", population=" + populationActive + "]"
                                + ", waitingQueue=" + waitingQueue + " [placement=" + placementWaiting
                                + ", population=" + populationWaiting + "]"
                                + ", heap=" + pct(usage) + "% (resume ceiling "
                                + pct(ChunkyBackpressurePolicy.RESUME_HEAP) + "%), free=" + mib(remaining)
                                + " MiB (post-GC retained " + pct(retainedUsage) + "% is diagnostic only).");
                    } else {
                        status(log, name, world, state, now, usage, retainedUsage, remaining,
                                activeQueue, waitingQueue, "Chunky saved task is not yet resumable");
                    }
                    continue;
                }

                if (danger && running && Boolean.TRUE.equals(pause.invoke(api, name))) {
                    state.ourPause = true;
                    state.pausedAt = now;
                    state.stableSince = 0L;
                    state.stableSamples = 0;
                    state.lastStatusNs = now;
                    state.pauseCount++;
                    boolean rapidRePause = ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                            state.hasResumed, state.lastResumeAt, now);
                    if (rapidRePause) {
                        state.recoveryCooldownActive = true;
                        state.recoveryNotBefore = now + RAPID_REPAUSE_COOLDOWN_NS;
                    }
                    String pauseReason = onlinePlayers > 0
                            ? "a player is online on the server; pausing all bulk pre-generation to protect shared chunk workers"
                            : activeQueue >= QUEUE_PAUSE
                                ? "ACTIVE drainable placement/population work reached its pause limit"
                                : "heap safety threshold reached";
                    log.warning("[Metropolis] Chunky protective pause in " + name
                            + ": " + pauseReason
                            + "; activeQueue=" + activeQueue + " [placement=" + placementActive
                            + ", population=" + populationActive + "]"
                            + ", waitingQueue=" + waitingQueue + " [placement=" + placementWaiting
                            + ", population=" + populationWaiting + "]"
                            + ", onlinePlayers=" + onlinePlayers
                            + ", activeWork=" + PlacementWorkQueue.activeWorkSummary(world)
                            + ", heap=" + pct(usage) + "%, post-GC retained=" + pct(retainedUsage)
                            + "% (diagnostic only), free=" + mib(remaining) + " MiB"
                            + "; resume only after ACTIVE == 0 and heap <= " + pct(ChunkyBackpressurePolicy.RESUME_HEAP)
                            + "% for 10s/10 samples, plus >=512 MiB free; WAITING dependencies do not block Chunky"
                            + (state.recoveryCooldownActive
                                ? ", repeat-pause cooldown "
                                    + Math.max(0L, state.recoveryNotBefore - now) / 1_000_000_000L + "s"
                                : "")
                            + ". GC: " + gcStats() + "; planning: " + retentionStats());
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            if (lastIntegrationErrorNs == 0L || now - lastIntegrationErrorNs >= STATUS_NS) {
                lastIntegrationErrorNs = now;
                Bukkit.getLogger().severe("[Metropolis] Chunky queue guard failed (generation protection NOT assured): " + ex);
            }
        }
    }

    private static long sum(Map<String, Integer> values) {
        long total = 0L;
        for (int count : values.values()) total += Math.max(0, count);
        return total;
    }

    private static long sumLong(Map<String, Long> values) {
        long total = 0L;
        for (long value : values.values()) total += Math.max(0L, value);
        return total;
    }

    private static void status(Logger log, String name, World world, State state, long now,
                               double usage, double retainedUsage, long remaining,
                               int activeQueue, int waitingQueue, String reason) {
        if (now - state.lastStatusNs < STATUS_NS) return;
        state.lastStatusNs = now;
        log.warning("[Metropolis] Chunky paused in " + name + ": " + reason
                + "; activeQueue=" + activeQueue
                + ", waitingQueue=" + waitingQueue
                + ", activeWork=" + PlacementWorkQueue.activeWorkSummary(world)
                + ", heap=" + pct(usage) + "%, post-GC retained=" + pct(retainedUsage)
                + "% (diagnostic only), free=" + mib(remaining) + " MiB"
                + ", paused=" + ((now - state.pausedAt) / 1_000_000_000L)
                + "s, low-queue samples=" + state.stableSamples + "/" + MIN_STABLE_SAMPLES
                + ", recovery cooldown="
                + (state.recoveryCooldownActive
                    ? Math.max(0L, state.recoveryNotBefore - now) / 1_000_000_000L : 0L)
                + "s, GC=" + gcStats() + ", planning=" + retentionStats() + ".");
    }

    private static int pct(double value) { return (int) Math.round(value * 100); }
    private static long mib(long value) { return Math.max(0, value / 1_048_576L); }

    /** Returns the latest post-collection live heap, or -1 when unavailable. */
    private static long postGcHeapBytes() {
        try {
            long afterGc = 0L;
            boolean haveAfterGc = false;
            for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
                if (pool.getType() != java.lang.management.MemoryType.HEAP) continue;
                MemoryUsage usage = pool.getCollectionUsage();
                if (usage != null && usage.getUsed() >= 0L) {
                    afterGc += usage.getUsed();
                    haveAfterGc = true;
                }
            }
            return haveAfterGc ? afterGc : -1L;
        } catch (RuntimeException | LinkageError e) {
            return -1L;
        }
    }

    /** Diagnostics only. CollectionUsage may be unavailable for some collectors. */
    private static String gcStats() {
        try {
            long collections = 0, time = 0, afterGc = 0;
            boolean haveAfterGc = false;
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                if (gc.getCollectionCount() > 0) collections += gc.getCollectionCount();
                if (gc.getCollectionTime() > 0) time += gc.getCollectionTime();
            }
            for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
                if (pool.getType() != java.lang.management.MemoryType.HEAP) continue;
                MemoryUsage u = pool.getCollectionUsage();
                if (u != null && u.getUsed() >= 0) { afterGc += u.getUsed(); haveAfterGc = true; }
            }
            return "collections=" + collections + " gcMs=" + time
                    + " postGcHeapMiB=" + (haveAfterGc ? Long.toString(mib(afterGc)) : "unavailable");
        } catch (RuntimeException | LinkageError e) { return "unavailable(" + e.getClass().getSimpleName() + ")"; }
    }

    /**
     * Read-only map cardinalities. These are counts, NOT retained byte sizes.
     * Report each family independently: one optional subsystem being absent must
     * not suppress diagnostics for the rest of the generator.
     * Do not traverse / evict actual plan entries while async chunk planning is active.
     */
    private static String retentionStats() {
        StringBuilder out = new StringBuilder(320);
        try {
            Map<?,?> layouts = staticMap("ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts", "CACHE");
            out.append("layouts=").append(layouts.size());
            long cells = 0, conflicts = 0, domains = 0;
            for (Object layout : layouts.values()) {
                cells += instanceMap(layout, "byCell").size();
                conflicts += instanceMap(layout, "conflicts").size();
                domains += instanceMap(layout, "byId").size();
            }
            out.append(" layoutCells=").append(cells)
               .append(" layoutConflicts=").append(conflicts)
               .append(" layoutDomains=").append(domains);
            out.append(" roadShapes=")
               .append(staticMap("ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts", "SHAPES").size());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            out.append(" layouts=unavailable(").append(e.getClass().getSimpleName()).append(')');
        }
        try {
            Map<?,?> highways = staticMap("ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks", "CACHE");
            out.append(" highwayNetworks=").append(highways.size());
            long cities = 0, candidateMemos = 0, survives = 0, baseSurvives = 0;
            for (Object highway : highways.values()) {
                cities += instanceMap(highway, "cities").size();
                candidateMemos += instanceMap(highway, "candidateMemo").size();
                survives += instanceMap(highway, "survives").size();
                baseSurvives += instanceMap(highway, "baseSurvives").size();
            }
            out.append(" highwayCities=").append(cities)
               .append(" highwayCandidateMemos=").append(candidateMemos)
               .append(" highwaySurvivingChecks=").append(survives)
               .append(" highwayBaseChecks=").append(baseSurvives);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            out.append(" highway=unavailable(").append(e.getClass().getSimpleName()).append(')');
        }
        // The completion registry now stores bounded coordinate descriptors;
        // deferred work stores coordinates rather than Parcel/UrbanGrid objects.
        try {
            Map<?,?> worlds = staticMap("ch.k42.metropolis.grid.urbanGrid.parcel.PlacedParcels", "BY_WORLD");
            long markers = 0, cuts = 0, ports = 0, warnings = 0;
            for (Object worldState : worlds.values()) {
                markers += instanceMap(worldState, "finished").size();
                cuts += instanceMap(worldState, "pendingCutoutWork").size();
                ports += instanceMap(worldState, "pendingPortWork").size();
                warnings += collectionSize(instanceField(worldState, "warnedRegistrations"));
            }
            out.append(" parcelWorlds=").append(worlds.size())
               .append(" parcelMarkers=").append(markers)
               .append(" pendingCutouts=").append(cuts)
               .append(" pendingPorts=").append(ports)
               .append(" registrationWarnings=").append(warnings);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            out.append(" parcels=unavailable(").append(e.getClass().getSimpleName()).append(')');
        }
        // Track the bounded caches as controls: their counts should plateau.
        appendStaticCount(out, "blockPlans", "ch.k42.metropolis.grid.urbanGrid.districts.BlockPlans", "CACHE");
        appendStaticCount(out, "farmPlans", "ch.k42.metropolis.grid.urbanGrid.farm.FarmLayout", "CACHE");
        appendStaticCount(out, "windPlans", "ch.k42.metropolis.grid.urbanGrid.forest.WildDecor", "WIND_PLANS");
        appendStaticCount(out, "cityRouteIndexes", "ch.k42.metropolis.grid.urbanGrid.signs.CityStreetRouteIndex", "CACHE");
        appendStaticCount(out, "waterFields", "ch.k42.metropolis.grid.urbanGrid.layout.WaterFields", "CACHE");
        appendStaticCount(out, "wildernessFeaturePlans", "ch.k42.metropolis.grid.urbanGrid.wild.WildernessFeatures", "CACHE");
        appendStaticCount(out, "populationFailureKeys", "ch.k42.metropolis.generator.PopulationFailureLog", "OCCURRENCES");
        try {
            String clips = "ch.k42.metropolis.grid.urbanGrid.clipboard.FileClipboard";
            out.append(" schematicClipboards=").append(staticMap(clips, "schematicCache").size())
               .append(" deferredSources=").append(staticMap(clips, "deferredSources").size());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            out.append(" schematics=unavailable(").append(e.getClass().getSimpleName()).append(')');
        }
        try {
            Map<?,?> scopes = staticMap("ch.k42.metropolis.grid.urbanGrid.clipboard.DeferredSchematicMetadata", "scopes");
            long registered = 0;
            long diskLoads = 0;
            for (Object scope : scopes.values()) {
                registered += collectionSize(instanceField(scope, "registered"));
                diskLoads += instanceMap(scope, "chunkLoads").size();
            }
            out.append(" metadataScopes=").append(scopes.size())
               .append(" metadataRegistered=").append(registered)
               .append(" metadataChunkLoads=").append(diskLoads)
               .append(" placementActive=").append(PlacementWorkQueue.activeCountAll())
               .append(" placementWaiting=").append(PlacementWorkQueue.waitingCountAll());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            out.append(" metadata=unavailable(").append(e.getClass().getSimpleName()).append(')');
        }
        return out.toString().trim();
    }

    private static int collectionSize(Object obj) {
        return obj instanceof java.util.Collection<?> ? ((java.util.Collection<?>)obj).size() : 0;
    }
    private static void appendStaticCount(StringBuilder out, String label, String classname, String fieldname) {
        try {
            out.append(' ').append(label).append('=').append(staticMap(classname, fieldname).size());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            out.append(' ').append(label).append("=unavailable(").append(e.getClass().getSimpleName()).append(')');
        }
    }
    private static Map<?,?> staticMap(String classname, String fieldname) throws ReflectiveOperationException {
        Field field = Class.forName(classname).getDeclaredField(fieldname);
        field.setAccessible(true);
        return (Map<?,?>) field.get(null);
    }
    private static Object instanceField(Object instance, String fieldname) throws ReflectiveOperationException {
        Field field = instance.getClass().getDeclaredField(fieldname);
        field.setAccessible(true);
        return field.get(instance);
    }
    private static Map<?,?> instanceMap(Object instance, String fieldname) throws ReflectiveOperationException {
        return (Map<?,?>) instanceField(instance, fieldname);
    }
}
