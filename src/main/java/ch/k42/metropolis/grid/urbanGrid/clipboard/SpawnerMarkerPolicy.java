package ch.k42.metropolis.grid.urbanGrid.clipboard;

import java.util.Locale;

/** Shared acceptance rule for source-authored sponge placeholders used by spawners. */
final class SpawnerMarkerPolicy {
    private SpawnerMarkerPolicy() { }

    static boolean isSpawnerMarkerName(String materialName) {
        if (materialName == null || materialName.isBlank()) return false;
        String normalized = materialName.toUpperCase(Locale.ROOT);
        int namespaceSeparator = normalized.lastIndexOf(':');
        if (namespaceSeparator >= 0) normalized = normalized.substring(namespaceSeparator + 1);
        return normalized.equals("SPONGE") || normalized.equals("WET_SPONGE");
    }
}
