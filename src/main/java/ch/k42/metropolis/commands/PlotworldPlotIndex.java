package ch.k42.metropolis.commands;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Persistent source-name and bounds index for the schematic editing world.
 * The index never points into the active import cache as a destination; it only
 * records the cached CONFIG.json source used to locate the matching original.
 */
final class PlotworldPlotIndex {
    private static final String INDEX_FILE = ".metropolis-plot-index-v2.tsv";

    private PlotworldPlotIndex() { }

    static void append(World world, Plot plot) throws IOException {
        Path index = indexPath(world);
        Files.createDirectories(index.getParent());
        String line = String.join("\t",
                "v2", encode(plot.sourceName), encode(plot.schematicFileName), encode(plot.cacheConfigPath),
                Integer.toString(plot.minX), Integer.toString(plot.minY), Integer.toString(plot.minZ),
                Integer.toString(plot.width), Integer.toString(plot.height), Integer.toString(plot.length))
                + System.lineSeparator();
        Files.writeString(index, line, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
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
            if (fields.length != 10 || !"v2".equals(fields[0])) {
                throw new IOException("Invalid plot index record at line " + lineNumber);
            }
            try {
                String sourceName = decode(fields[1]);
                String schematicFileName = decode(fields[2]);
                String cacheConfigPath = decode(fields[3]);
                int x = Integer.parseInt(fields[4]);
                int y = Integer.parseInt(fields[5]);
                int z = Integer.parseInt(fields[6]);
                int width = Integer.parseInt(fields[7]);
                int height = Integer.parseInt(fields[8]);
                int length = Integer.parseInt(fields[9]);
                if (sourceName.isBlank() || schematicFileName.isBlank() || cacheConfigPath.isBlank()
                        || width < 1 || height < 1 || length < 1) {
                    throw new IllegalArgumentException("blank source path or non-positive dimensions");
                }
                plots.add(new Plot(sourceName, schematicFileName, cacheConfigPath,
                        x, y, z, width, height, length));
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
        for (Plot plot : read(world)) {
            if (x >= plot.minX && x < plot.minX + plot.width
                    && z >= plot.minZ && z < plot.minZ + plot.length
                    && y >= plot.minY - 2 && y <= plot.minY + plot.height + 5) {
                return plot;
            }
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
        final String cacheConfigPath;
        final int minX;
        final int minY;
        final int minZ;
        final int width;
        final int height;
        final int length;

        Plot(String sourceName, String schematicFileName, String cacheConfigPath,
             int minX, int minY, int minZ, int width, int height, int length) {
            this.sourceName = sourceName;
            this.schematicFileName = schematicFileName;
            this.cacheConfigPath = cacheConfigPath;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.width = width;
            this.height = height;
            this.length = length;
        }
    }
}
