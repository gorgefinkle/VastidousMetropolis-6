package ch.k42.metropolis.generator;

import ch.k42.metropolis.grid.common.Grid;
import ch.k42.metropolis.grid.urbanGrid.districts.District;
import ch.k42.metropolis.grid.urbanGrid.parcel.ClipboardParcel;
import ch.k42.metropolis.grid.urbanGrid.parcel.HighwayParcel;
import ch.k42.metropolis.grid.urbanGrid.parcel.OceanBoatParcel;
import ch.k42.metropolis.grid.urbanGrid.parcel.Parcel;
import ch.k42.metropolis.grid.urbanGrid.parcel.RoadParcel;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Uploadable population diagnostics, kept out of the live server console.
 *
 * The file is plugins/Metropolis/population-failures.log. Repeated identical
 * failures are counted in memory and written on the first and every twentieth
 * occurrence so a permanently failing retry does not grow the file without
 * bound. The first report includes the full stack trace.
 */
public final class PopulationFailureLog {
    private static final long MAX_LOG_BYTES = 8L * 1024L * 1024L;
    private static final long REPEAT_REPORT_INTERVAL = 20L;
    private static final Object WRITE_LOCK = new Object();
    private static final int MAX_OCCURRENCE_KEYS = 16_384;
    private static final ConcurrentHashMap<String, AtomicLong> OCCURRENCES = new ConcurrentHashMap<>();

    /** Occurrence counters affect log throttling only; old signatures are safe to recount. */
    public static void clearOccurrenceCounts() {
        OCCURRENCES.clear();
    }

    private PopulationFailureLog() { }

    /** Creates the uploadable log on every plugin start, even before the first failure. */
    public static void initialize(Plugin plugin) {
        if (plugin == null) return;
        Path log = plugin.getDataFolder().toPath().resolve("population-failures.log");
        Path previous = plugin.getDataFolder().toPath().resolve("population-failures.previous.log");
        String session = "====================================================================\n"
                + "METROPOLIS POPULATION LOG SESSION\n"
                + "started: " + Instant.now() + "\n"
                + "No population failures have been recorded in this session yet.\n\n";
        try {
            synchronized (WRITE_LOCK) {
                Files.createDirectories(log.getParent());
                if (Files.exists(log) && Files.size(log) > MAX_LOG_BYTES) {
                    try {
                        Files.move(log, previous, StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING);
                    } catch (AtomicMoveNotSupportedException unsupported) {
                        Files.move(log, previous, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                Files.writeString(log, session, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
            }
        } catch (Exception failure) {
            ch.k42.metropolis.minions.Minions.w(
                    "[POPULATION-FAILURE-LOG] Could not initialize %s: %s",
                    log, failure.toString());
        }
    }

    public static long recordFailure(Plugin plugin, World world, int chunkX, int chunkZ,
                                     String stage, Grid grid, Parcel parcel,
                                     Throwable failure, String retryStatus) {
        if (failure == null) return 0L;
        String key = fingerprint(world, chunkX, chunkZ, stage, parcel, failure);
        long occurrence = OCCURRENCES.computeIfAbsent(key, ignored -> new AtomicLong())
                .incrementAndGet();
        if (OCCURRENCES.size() > MAX_OCCURRENCE_KEYS) {
            ch.k42.metropolis.grid.urbanGrid.wild.SpatialCache.prune(
                    OCCURRENCES, MAX_OCCURRENCE_KEYS, MAX_OCCURRENCE_KEYS * 3 / 4);
        }
        if (occurrence == 1L || occurrence % REPEAT_REPORT_INTERVAL == 0L) {
            write(plugin, "ERROR", world, chunkX, chunkZ, stage, grid, parcel,
                    failure, retryStatus, occurrence);
        }
        return occurrence;
    }

    /** Records a best-effort subtask failure that did not invalidate the whole chunk. */
    public static void recordWarning(Plugin plugin, World world, int chunkX, int chunkZ,
                                     String stage, Grid grid, Parcel parcel,
                                     Throwable failure, String outcome) {
        if (failure != null) {
            write(plugin, "WARNING", world, chunkX, chunkZ, stage, grid, parcel,
                    failure, outcome, 1L);
        }
    }

    private static String fingerprint(World world, int chunkX, int chunkZ,
                                      String stage, Parcel parcel, Throwable failure) {
        Throwable root = rootCause(failure);
        String worldId = world == null ? "unknown-world" : world.getUID().toString();
        String parcelType = parcel == null ? "unknown-parcel" : parcel.getClass().getName();
        return worldId + "|" + chunkX + "|" + chunkZ + "|" + stage + "|"
                + parcelType + "|" + root.getClass().getName() + "|" + String.valueOf(root.getMessage());
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        int depth = 0;
        while (current.getCause() != null && current.getCause() != current && depth++ < 32) {
            current = current.getCause();
        }
        return current;
    }

    private static void write(Plugin plugin, String severity, World world,
                              int chunkX, int chunkZ, String stage, Grid grid,
                              Parcel parcel, Throwable failure, String outcome,
                              long occurrence) {
        if (plugin == null) return;
        Path log = plugin.getDataFolder().toPath().resolve("population-failures.log");
        Path previous = plugin.getDataFolder().toPath().resolve("population-failures.previous.log");
        String entry;
        try {
            entry = format(severity, world, chunkX, chunkZ, stage, grid,
                    parcel, failure, outcome, occurrence);
        } catch (Throwable formattingFailure) {
            // Diagnostics must never replace or mask the population failure that triggered them.
            StringWriter trace = new StringWriter();
            if (failure != null) failure.printStackTrace(new PrintWriter(trace));
            entry = "====================================================================\n"
                    + "METROPOLIS POPULATION " + severity + " (PARTIAL DIAGNOSTICS)\n"
                    + "time: " + Instant.now() + "\n"
                    + "stage: " + value(stage) + "\n"
                    + "world: " + (world == null ? "<unavailable>" : value(world.getName())) + "\n"
                    + "chunk: [" + chunkX + "," + chunkZ + "]\n"
                    + "parcel-class: " + (parcel == null ? "<unresolved>" : parcel.getClass().getName()) + "\n"
                    + "diagnostic-format-failure: " + formattingFailure + "\n"
                    + "original-stack-trace:\n" + trace + "\n";
        }

        try {
            synchronized (WRITE_LOCK) {
                Files.createDirectories(log.getParent());
                if (Files.exists(log) && Files.size(log) + entry.getBytes(StandardCharsets.UTF_8).length > MAX_LOG_BYTES) {
                    try {
                        Files.move(log, previous, StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING);
                    } catch (AtomicMoveNotSupportedException unsupported) {
                        Files.move(log, previous, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                Files.writeString(log, entry, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
            }
        } catch (Exception writeFailure) {
            // This fallback is deliberately one line: do not hide the original failure
            // behind a second multiline stack trace or recurse back into this logger.
            ch.k42.metropolis.minions.Minions.w(
                    "[POPULATION-FAILURE-LOG] Could not append %s: %s (original stage=%s chunk=[%d,%d])",
                    log, writeFailure.toString(), stage, chunkX, chunkZ);
        }
    }

    private static String format(String severity, World world, int chunkX, int chunkZ,
                                 String stage, Grid grid, Parcel parcel,
                                 Throwable failure, String outcome, long occurrence) {
        StringBuilder out = new StringBuilder(4096);
        out.append("====================================================================\n");
        out.append("METROPOLIS POPULATION ").append(severity).append('\n');
        out.append("time: ").append(Instant.now()).append('\n');
        out.append("occurrence: ").append(occurrence).append('\n');
        out.append("thread: ").append(Thread.currentThread().getName()).append('\n');
        out.append("stage: ").append(value(stage)).append('\n');
        out.append("outcome: ").append(value(outcome)).append('\n');
        if (world == null) {
            out.append("world: <unavailable>\n");
        } else {
            out.append("world: ").append(world.getName()).append('\n');
            out.append("world-uuid: ").append(world.getUID()).append('\n');
            out.append("world-seed: ").append(world.getSeed()).append('\n');
            out.append("environment: ").append(world.getEnvironment()).append('\n');
        }
        out.append("chunk: [").append(chunkX).append(',').append(chunkZ).append("]\n");
        out.append("block-origin: [").append(((long) chunkX) * 16L).append(',')
                .append(((long) chunkZ) * 16L).append("]\n");
        out.append("grid: ").append(grid == null ? "<not resolved>" : grid.getClass().getName()).append('\n');
        appendParcel(out, parcel);
        if (failure != null) {
            Throwable root = rootCause(failure);
            out.append("exception: ").append(failure.getClass().getName()).append(": ")
                    .append(value(failure.getMessage())).append('\n');
            out.append("root-cause: ").append(root.getClass().getName()).append(": ")
                    .append(value(root.getMessage())).append('\n');
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            out.append("stack-trace:\n").append(trace);
            if (!trace.toString().endsWith("\n")) out.append('\n');
        }
        out.append('\n');
        return out.toString();
    }

    private static void appendParcel(StringBuilder out, Parcel parcel) {
        if (parcel == null) {
            out.append("parcel: <not resolved>\n");
            return;
        }
        out.append("parcel-class: ").append(parcel.getClass().getName()).append('\n');
        out.append("parcel-anchor: [").append(parcel.getChunkX()).append(',')
                .append(parcel.getChunkZ()).append("]\n");
        out.append("parcel-footprint-chunks: ").append(parcel.getChunkSizeX()).append('x')
                .append(parcel.getChunkSizeZ()).append('\n');
        out.append("parcel-context: ").append(parcel.getContextType()).append('\n');
        out.append("parcel-schematic-type: ").append(parcel.getSchematicType()).append('\n');
        out.append("parcel-is-populated: ").append(parcel.isPopulated()).append('\n');

        District district = parcel.getDistrict();
        if (district != null) {
            out.append("district-context: ").append(district.getContext()).append('\n');
            out.append("district-forced: ").append(district.isForced()).append('\n');
        }

        if (parcel instanceof ClipboardParcel building) {
            var clipboard = building.getClipboard();
            if (clipboard != null) {
                out.append("schematic-group: ").append(clipboard.getGroupId()).append('\n');
                out.append("schematic-size-blocks: ").append(clipboard.getSize().X).append('x')
                        .append(clipboard.getSize().Y).append('x')
                        .append(clipboard.getSize().Z).append('\n');
            } else {
                out.append("schematic-group: <no clipboard assigned>\n");
            }
        } else if (parcel instanceof RoadParcel road) {
            try {
                out.append("resolved-road-piece: ").append(road.resolveRoadType()).append('\n');
            } catch (Throwable diagnosticFailure) {
                out.append("resolved-road-piece: <diagnostic lookup failed: ")
                        .append(diagnosticFailure.getClass().getSimpleName()).append(">\n");
            }
        } else if (parcel instanceof HighwayParcel highway) {
            try {
                out.append("resolved-highway-piece: ").append(highway.resolveRoadType()).append('\n');
                out.append("base-highway-piece: ").append(highway.baseRoadType()).append('\n');
            } catch (Throwable diagnosticFailure) {
                out.append("resolved-highway-piece: <diagnostic lookup failed: ")
                        .append(diagnosticFailure.getClass().getSimpleName()).append(">\n");
            }
        } else if (parcel instanceof OceanBoatParcel boat) {
            var clipboard = boat.getBoat();
            out.append("boat-schematic-group: ")
                    .append(clipboard == null ? "<null>" : clipboard.getGroupId()).append('\n');
        }
    }

    private static String value(String value) {
        if (value == null) return "<null>";
        return value.replace('\r', ' ').replace('\n', ' ');
    }
}
