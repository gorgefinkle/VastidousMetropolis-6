package ch.k42.metropolis.grid.urbanGrid.signs;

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
 * Appends sign-placement diagnostics to the same per-tile ASCII file as the
 * UrbanGrid road map. If sign work happens before the map dump, a small
 * placeholder is created and the later map write preserves the sign section.
 */
public final class SignAsciiTrace {
    private static final Object FILE_LOCK = new Object();
    private static final String SIGN_SECTION = "---- sign placement trace (same tile as road map): ----";
    private static final Set<String> WARNED_FILES = ConcurrentHashMap.newKeySet();

    private SignAsciiTrace() { }

    public static void record(Plugin plugin, World world, int chunkX, int chunkZ,
                              String event, String details) {
        if (plugin == null || world == null) return;
        int tileX = Math.floorDiv(chunkX, 64) * 64;
        int tileZ = Math.floorDiv(chunkZ, 64) * 64;
        Path file = tileFile(plugin, tileX, tileZ);
        String row = "t=" + System.currentTimeMillis()
                + " | chunk=(" + chunkX + "," + chunkZ + ")"
                + " | world=" + ascii(world.getName())
                + " | event=" + ascii(event)
                + " | " + ascii(details == null ? "" : details);
        synchronized (FILE_LOCK) {
            try {
                Files.createDirectories(file.getParent());
                if (!Files.exists(file) || Files.size(file) == 0L) {
                    String placeholder = "METROPOLIS TILE ASCII DIAGNOSTICS -- tile root=("
                            + tileX + "," + tileZ + ")" + System.lineSeparator()
                            + "ROAD MAP PENDING: the parcel grid will be included when the tile ASCII map is dumped."
                            + System.lineSeparator();
                    Files.write(file, placeholder.getBytes(StandardCharsets.US_ASCII),
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                }
                String existing = new String(Files.readAllBytes(file), StandardCharsets.US_ASCII);
                boolean sectionPresent = existing.contains(SIGN_SECTION);
                StringBuilder append = new StringBuilder();
                if (!sectionPresent) {
                    if (!existing.endsWith("\n")) append.append('\n');
                    append.append('\n').append(SIGN_SECTION).append('\n');
                    append.append("Coordinates are world block/chunk coordinates; directions are N/E/S/W.\n");
                }
                append.append(row).append('\n');
                Files.write(file, append.toString().getBytes(StandardCharsets.US_ASCII),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
            } catch (IOException | SecurityException failure) {
                warn(plugin, file, failure);
            }
        }
    }

    /**
     * Writes the parcel map while retaining sign records that may have been
     * appended before this asynchronous map write, or during an earlier dump.
     */
    public static void writeTileMap(Plugin plugin, int tileX, int tileZ, String map) {
        if (plugin == null || map == null) return;
        Path file = tileFile(plugin, tileX, tileZ);
        synchronized (FILE_LOCK) {
            try {
                Files.createDirectories(file.getParent());
                String previous = Files.exists(file)
                        ? new String(Files.readAllBytes(file), StandardCharsets.US_ASCII) : "";
                int section = previous.indexOf(SIGN_SECTION);
                String retainedSigns = section >= 0 ? previous.substring(section) : "";
                StringBuilder combined = new StringBuilder(map.length() + retainedSigns.length() + 2);
                combined.append(map);
                if (!retainedSigns.isEmpty()) {
                    if (combined.length() > 0 && combined.charAt(combined.length() - 1) != '\n') combined.append('\n');
                    combined.append('\n').append(retainedSigns);
                }
                Files.write(file, combined.toString().getBytes(StandardCharsets.US_ASCII),
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            } catch (IOException | SecurityException failure) {
                warn(plugin, file, failure);
            }
        }
    }

    private static Path tileFile(Plugin plugin, int tileX, int tileZ) {
        return plugin.getDataFolder().toPath().resolve("ascii")
                .resolve("tile_" + tileX + "_" + tileZ + ".txt");
    }

    private static void warn(Plugin plugin, Path file, Exception failure) {
        String warningKey = file.toAbsolutePath().toString();
        if (WARNED_FILES.add(warningKey)) {
            plugin.getLogger().warning("[SIGN-ASCII] Could not update " + file + ": "
                    + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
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
