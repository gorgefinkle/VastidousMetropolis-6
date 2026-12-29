package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.plugin.PluginConfig;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * ASCII-only trace of intended, skipped, rejected, and verified sign placements.
 * Files share the 64x64 tile roots used by UrbanGrid's ascii maps.
 */
public final class SignAsciiTrace {
    private static final Object FILE_LOCK = new Object();
    private static final Set<String> WARNED_FILES = ConcurrentHashMap.newKeySet();

    private SignAsciiTrace() { }

    public static void record(Plugin plugin, World world, int chunkX, int chunkZ,
                              String event, String details) {
        if (plugin == null || world == null || !PluginConfig.isAsciiMapDebugEnabled()) return;
        int tileX = Math.floorDiv(chunkX, 64) * 64;
        int tileZ = Math.floorDiv(chunkZ, 64) * 64;
        Path directory = plugin.getDataFolder().toPath().resolve("ascii");
        Path file = directory.resolve("signs_tile_" + tileX + "_" + tileZ + ".txt");
        String row = "t=" + System.currentTimeMillis()
                + " | chunk=(" + chunkX + "," + chunkZ + ")"
                + " | world=" + ascii(world.getName())
                + " | event=" + ascii(event)
                + " | " + ascii(details == null ? "" : details);
        synchronized (FILE_LOCK) {
            try {
                Files.createDirectories(directory);
                boolean header = !Files.exists(file) || Files.size(file) == 0L;
                try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.US_ASCII,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                    if (header) {
                        writer.write("METROPOLIS SIGN PLACEMENT TRACE (ASCII) -- tile root=("
                                + tileX + "," + tileZ + ")");
                        writer.newLine();
                        writer.write("Coordinates are world block/chunk coordinates; directions are N/E/S/W.");
                        writer.newLine();
                        writer.write("Events include candidate, queued, skipped, rejected, and verified placement.");
                        writer.newLine();
                        writer.write("----------------------------------------------------------------");
                        writer.newLine();
                    }
                    writer.write(row);
                    writer.newLine();
                }
            } catch (IOException failure) {
                String warningKey = file.toAbsolutePath().toString();
                if (WARNED_FILES.add(warningKey)) {
                    plugin.getLogger().warning("[SIGN-ASCII] Could not append " + file + ": "
                            + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
                }
            }
        }
    }

    private static String ascii(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            result.append(c >= 32 && c <= 126 ? c : '?');
        }
        return result.toString();
    }
}
