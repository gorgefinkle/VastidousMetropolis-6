package ch.k42.metropolis.grid.urbanGrid.clipboard;

import org.bukkit.Material;

/** Regression probe for both source-authorized spawner placeholder materials. */
public final class SpawnerPlaceholderProbe {
    public static void main(String[] args) {
        require(FileClipboard.isSpawnerPlaceholder(Material.SPONGE),
                "regular sponge must remain a valid spawner marker");
        require(FileClipboard.isSpawnerPlaceholder(Material.WET_SPONGE),
                "wet sponge must be accepted because the clipboard collector records it");
        require(!FileClipboard.isSpawnerPlaceholder(Material.STONE),
                "ordinary building material must not be treated as a spawner marker");
        require(!FileClipboard.isSpawnerPlaceholder(Material.AIR),
                "air must not be treated as a spawner marker");
        System.out.println("R14.6.1 SpawnerPlaceholderProbe: PASS");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
