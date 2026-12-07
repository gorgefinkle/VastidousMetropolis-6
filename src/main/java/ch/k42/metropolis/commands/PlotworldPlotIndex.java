package ch.k42.metropolis.commands;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.World;

/** Persistent index of authored schematic plots and reserved future-build lots. */
final class PlotworldPlotIndex {
    // Keep the historic path so an already-created R51 catalogue can still be read.
    private static final String INDEX_FILE = ".metropolis-plot-index-v3.tsv";

    private PlotworldPlotIndex() { }

    static void append(World world, Plot plot) throws IOException {
        appendRecord(world, "ACTIVE", plot.sourceName, plot.schematicFileName, plot.sourceConfigPath,
                plot.minX, plot.minY, plot.minZ, plot.width, plot.height, plot.length);
    }

    static void appendUnclaimed(World world, int number, int minX, int minY, int minZ,
                                int width, int height, int length) throws IOException {
        appendRecord(world, "UNCLAIMED", "Unclaimed Plot #" + number, "", "",
                minX, minY, minZ, width, height, length);
    }

    private static void appendRecord(World world, String kind, String sourceName, String schematicFileName,
                                     String sourceConfigPath, int minX, int minY, int minZ,
                                     int width, int height, int length) throws IOException {
        if (width < 1 || height < 1 || length < 1) {
            throw new IOException("Plot index dimensions must be positive");
        }
        Path index = indexPath(world);
        Files.createDirectories(index.getParent());
        String line = String.join("\t",
                "v5", kind, encode(sourceName), encode(schematicFileName), encode(sourceConfigPath),
                Integer.toString(minX), Integer.toString(minY), Integer.toString(minZ),
                Integer.toString(width), Integer.toString(height), Integer.toString(length))
                + System.lineSeparator();
        Files.writeString(index, line, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
    }

    /** Atomically replace the index after a reserved claim changes size. */
    static void replaceAll(World world, List<Plot> plots) throws IOException {
        Path index = indexPath(world);
        Files.createDirectories(index.getParent());
        Path temp = index.resolveSibling(INDEX_FILE + ".resize-tmp");
        StringBuilder content = new StringBuilder();
        for (Plot plot : plots) {
            if (plot.width < 1 || plot.height < 1 || plot.length < 1) {
                throw new IOException("Plot index dimensions must be positive");
            }
            String kind = plot.unclaimed ? "UNCLAIMED" : "ACTIVE";
            content.append(String.join("\t",
                    "v5", kind, encode(plot.sourceName), encode(plot.schematicFileName),
                    encode(plot.sourceConfigPath), Integer.toString(plot.minX),
                    Integer.toString(plot.minY), Integer.toString(plot.minZ),
                    Integer.toString(plot.width), Integer.toString(plot.height),
                    Integer.toString(plot.length))).append(System.lineSeparator());
        }
        Files.writeString(temp, content, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(temp, index, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, index, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static boolean hasRecords(World world) throws IOException {
        Path index = indexPath(world);
        return Files.isRegularFile(index) && Files.size(index) > 0L
                && Files.readAllLines(index, StandardCharsets.UTF_8).stream().anyMatch(line -> !line.isBlank());
    }

    static List<Plot> read(World world) throws IOException {
        Path index = indexPath(world);
        if (!Files.isRegularFile(index)) return List.of();
        List<Plot> plots = new ArrayList<>();
        int lineNumber = 0;
        for (String line : Files.readAllLines(index, StandardCharsets.UTF_8)) {
            lineNumber++;
            if (line.isBlank()) continue;
            String[] fields = line.split("\t", -1);
            try {
                boolean legacy = fields.length == 10 && "v3".equals(fields[0]);
                boolean previous = fields.length == 11 && "v4".equals(fields[0]);
                boolean current = fields.length == 11 && "v5".equals(fields[0]);
                if (!legacy && !previous && !current) throw new IllegalArgumentException("unknown plot index version");
                String kind = legacy ? "ACTIVE" : fields[1];
                int offset = legacy ? 1 : 2;
                if (!"ACTIVE".equals(kind) && !"UNCLAIMED".equals(kind)) {
                    throw new IllegalArgumentException("unknown plot kind");
                }
                String sourceName = decode(fields[offset]);
                String schematicFileName = decode(fields[offset + 1]);
                String sourceConfigPath = decode(fields[offset + 2]);
                int x = Integer.parseInt(fields[offset + 3]);
                int y = Integer.parseInt(fields[offset + 4]);
                int z = Integer.parseInt(fields[offset + 5]);
                int width = Integer.parseInt(fields[offset + 6]);
                int height = Integer.parseInt(fields[offset + 7]);
                int length = Integer.parseInt(fields[offset + 8]);
                boolean unclaimed = "UNCLAIMED".equals(kind);
                if ((!unclaimed && (sourceName.isBlank() || schematicFileName.isBlank() || sourceConfigPath.isBlank()))
                        || width < 1 || height < 1 || length < 1) {
                    throw new IllegalArgumentException("blank active source path or non-positive dimensions");
                }
                plots.add(new Plot(sourceName, schematicFileName, sourceConfigPath,
                        x, y, z, width, height, length, unclaimed));
            } catch (RuntimeException malformed) {
                throw new IOException("Invalid plot index record at line " + lineNumber, malformed);
            }
        }
        return List.copyOf(plots);
    }

    static Plot at(World world, Location location) throws IOException {
        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        List<Plot> plots = read(world);
        // An exact schematic footprint always takes precedence over its label.
        for (Plot plot : plots) {
            if (x >= plot.minX && x < plot.minX + plot.width
                    && z >= plot.minZ && z < plot.minZ + plot.length
                    && y >= plot.minY - 2 && y <= plot.minY + plot.height + 5) {
                return plot;
            }
        }
        // The visible title is intentionally three blocks north of the source
        // footprint. Treat its narrow standing pad as the same indexed asset,
        // not as the PlotSquared buffer claim between assets.
        int labelFloorY = ch.k42.metropolis.plugin.PluginConfig.getBuildHeight() - 2;
        int labelCeilingY = ch.k42.metropolis.plugin.PluginConfig.getBuildHeight() + 5;
        if (y < labelFloorY || y > labelCeilingY) return null;
        for (Plot plot : plots) {
            if (plot.unclaimed) continue;
            if (x >= plot.minX - 4 && x <= plot.minX + plot.width + 3
                    && z >= plot.minZ - 5 && z <= plot.minZ - 1) return plot;
        }
        return null;
    }

    /** Resolve a right-click on the one-block PlotSquared border around an indexed schematic. */
    static Plot atBorder(World world, Location location) throws IOException {
        int x = location.getBlockX(), y = location.getBlockY(), z = location.getBlockZ();
        int markerY = ch.k42.metropolis.plugin.PluginConfig.getBuildHeight() + 1;
        if (y < markerY - 1 || y > markerY + 1) return null;
        for (Plot plot : read(world)) {
            if (plot.unclaimed) continue;
            int maxX = plot.minX + plot.width - 1;
            int maxZ = plot.minZ + plot.length - 1;
            boolean north = z == plot.minZ - 1 && x >= plot.minX && x <= maxX;
            boolean south = z == maxZ + 1 && x >= plot.minX && x <= maxX;
            boolean west = x == plot.minX - 1 && z >= plot.minZ && z <= maxZ;
            boolean east = x == maxX + 1 && z >= plot.minZ && z <= maxZ;
            if (north || south || west || east) return plot;
        }
        return null;
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static Path indexPath(World world) {
        return world.getWorldFolder().toPath().resolve(INDEX_FILE);
    }

    static final class Plot {
        final String sourceName;
        final String schematicFileName;
        final String sourceConfigPath;
        final int minX;
        final int minY;
        final int minZ;
        final int width;
        final int height;
        final int length;
        final boolean unclaimed;

        Plot(String sourceName, String schematicFileName, String sourceConfigPath,
             int minX, int minY, int minZ, int width, int height, int length) {
            this(sourceName, schematicFileName, sourceConfigPath, minX, minY, minZ,
                    width, height, length, false);
        }

        Plot(String sourceName, String schematicFileName, String sourceConfigPath,
             int minX, int minY, int minZ, int width, int height, int length, boolean unclaimed) {
            this.sourceName = sourceName;
            this.schematicFileName = schematicFileName;
            this.sourceConfigPath = sourceConfigPath;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.width = width;
            this.height = height;
            this.length = length;
            this.unclaimed = unclaimed;
        }
    }
}
