package ch.k42.metropolis.commands;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Non-physical, glowing POS1/POS2 selection points stored inside each schematic
 * footprint. A small BlockDisplay is purely visual; an invisible Interaction
 * entity supplies the right-click target and persists the same plot metadata.
 */
final class PlotworldSelectionMarkerService {
    private static final String OWNER = "metropolis-plotworld-selection-marker-v1";
    private final Plugin plugin;
    private final NamespacedKey ownerKey;
    private final NamespacedKey roleKey;
    private final NamespacedKey identityKey;
    private final NamespacedKey visualIdKey;
    private final NamespacedKey savedNameKey;
    private final NamespacedKey minXKey;
    private final NamespacedKey minYKey;
    private final NamespacedKey minZKey;
    private final NamespacedKey maxXKey;
    private final NamespacedKey maxYKey;
    private final NamespacedKey maxZKey;

    PlotworldSelectionMarkerService(Plugin plugin) {
        this.plugin = plugin;
        ownerKey = new NamespacedKey(plugin, "plot_selection_marker_owner");
        roleKey = new NamespacedKey(plugin, "plot_selection_marker_role");
        identityKey = new NamespacedKey(plugin, "plot_selection_marker_plot");
        visualIdKey = new NamespacedKey(plugin, "plot_selection_marker_visual");
        savedNameKey = new NamespacedKey(plugin, "plot_selection_marker_saved_name");
        minXKey = new NamespacedKey(plugin, "plot_selection_marker_min_x");
        minYKey = new NamespacedKey(plugin, "plot_selection_marker_min_y");
        minZKey = new NamespacedKey(plugin, "plot_selection_marker_min_z");
        maxXKey = new NamespacedKey(plugin, "plot_selection_marker_max_x");
        maxYKey = new NamespacedKey(plugin, "plot_selection_marker_max_y");
        maxZKey = new NamespacedKey(plugin, "plot_selection_marker_max_z");
    }

    void ensureForPlacedSchematic(World world, PlotworldPlotIndex.Plot plot) {
        if (plot == null || plot.unclaimed) return;
        int maxX = Math.addExact(plot.minX, plot.width - 1);
        int maxY = Math.addExact(plot.minY, plot.height - 1);
        int maxZ = Math.addExact(plot.minZ, plot.length - 1);
        ensure(world, plot.minX, plot.minY, plot.minZ, maxX, maxY, maxZ);
    }

    void ensure(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        ensureAt(world, minX, minY, minZ, maxX, maxY, maxZ,
                new Position(minX, minY, minZ), new Position(maxX, maxY, maxZ));
    }

    void ensureAt(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                  Position pos1, Position pos2) {
        validateBounds(world, minX, minY, minZ, maxX, maxY, maxZ);
        ensureRole(world, minX, minY, minZ, maxX, maxY, maxZ, "pos1", pos1);
        ensureRole(world, minX, minY, minZ, maxX, maxY, maxZ, "pos2", pos2);
    }

    private void ensureRole(World world, int minX, int minY, int minZ,
                            int maxX, int maxY, int maxZ, String role, Position fallback) {
        MarkerRef existing = find(world, minX, minY, minZ, maxX, maxY, maxZ, role);
        if (existing != null) return;
        spawn(world, minX, minY, minZ, maxX, maxY, maxZ, role, fallback, null);
    }

    MarkerRef find(World world, int minX, int minY, int minZ,
                   int maxX, int maxY, int maxZ, String role) {
        String identity = identity(world, minX, minY, minZ, maxX, maxY, maxZ);
        Chunk anchor = world.getChunkAt(minX >> 4, minZ >> 4);
        PersistentDataContainer registry = anchor.getPersistentDataContainer();
        String storedIdentity = registry.get(registryKey(identity, role, "identity"), PersistentDataType.STRING);
        String storedId = registry.get(registryKey(identity, role, "entity"), PersistentDataType.STRING);
        String storedPosition = registry.get(registryKey(identity, role, "position"), PersistentDataType.STRING);
        if (identity.equals(storedIdentity) && storedId != null && storedPosition != null) {
            try {
                String[] xyz = storedPosition.split(",", -1);
                int x = Integer.parseInt(xyz[0]);
                int y = Integer.parseInt(xyz[1]);
                int z = Integer.parseInt(xyz[2]);
                world.getChunkAt(x >> 4, z >> 4);
                Entity entity = Bukkit.getEntity(UUID.fromString(storedId));
                if (entity instanceof Interaction interaction && owned(interaction)) {
                    MarkerRef marker = markerRef(interaction);
                    if (marker != null && identity.equals(marker.identity) && role.equals(marker.role)) return marker;
                }
            } catch (RuntimeException staleRegistry) {
                // A missing/corrupt entry is repaired from the marker entities below.
            }
        }

        // Normally the registry is authoritative. This fallback is limited to
        // the two original plot-corner chunks; it never loads every chunk in a
        // large schematic footprint merely to find two marker entities.
        int[][] cornerChunks = {
            {minX >> 4, minZ >> 4},
            {maxX >> 4, maxZ >> 4}
        };
        for (int[] coordinate : cornerChunks) {
            Chunk chunk = world.getChunkAt(coordinate[0], coordinate[1]);
            for (Entity entity : chunk.getEntities()) {
                if (!(entity instanceof Interaction interaction) || !owned(interaction)) continue;
                PersistentDataContainer data = interaction.getPersistentDataContainer();
                if (!identity.equals(data.get(identityKey, PersistentDataType.STRING))
                        || !role.equals(data.get(roleKey, PersistentDataType.STRING))) continue;
                MarkerRef marker = markerRef(interaction);
                if (marker != null) {
                    saveRegistry(marker);
                    return marker;
                }
            }
        }
        return null;
    }

    MarkerRef fromEntity(Entity entity) {
        if (!(entity instanceof Interaction interaction) || !owned(interaction)) return null;
        return markerRef(interaction);
    }

    private MarkerRef markerRef(Interaction interaction) {
        PersistentDataContainer data = interaction.getPersistentDataContainer();
        String rawVisual = data.get(visualIdKey, PersistentDataType.STRING);
        if (rawVisual == null) return null;
        UUID visualId;
        try {
            visualId = UUID.fromString(rawVisual);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
        Entity entity = Bukkit.getEntity(visualId);
        if (!(entity instanceof BlockDisplay visual) || !owned(visual)) return null;
        // Both entities are anchored at the selected block's centre. Reapply
        // the centred display transform when resolving legacy markers too.
        Location selectedBlock = interaction.getLocation();
        Location visualCenter = new Location(interaction.getWorld(),
                selectedBlock.getBlockX() + 0.5d, selectedBlock.getBlockY() + 0.5d,
                selectedBlock.getBlockZ() + 0.5d);
        if (visual.getLocation().distanceSquared(visualCenter) > 1.0e-8d) {
            visual.teleport(visualCenter);
        }
        final float displayScale = 0.36f;
        visual.setTransformation(new Transformation(new Vector3f(-displayScale / 2f,
                -displayScale / 2f, -displayScale / 2f), new Quaternionf(),
                new Vector3f(displayScale, displayScale, displayScale), new Quaternionf()));
        Integer minX = data.get(minXKey, PersistentDataType.INTEGER);
        Integer minY = data.get(minYKey, PersistentDataType.INTEGER);
        Integer minZ = data.get(minZKey, PersistentDataType.INTEGER);
        Integer maxX = data.get(maxXKey, PersistentDataType.INTEGER);
        Integer maxY = data.get(maxYKey, PersistentDataType.INTEGER);
        Integer maxZ = data.get(maxZKey, PersistentDataType.INTEGER);
        String role = data.get(roleKey, PersistentDataType.STRING);
        String identity = data.get(identityKey, PersistentDataType.STRING);
        if (minX == null || minY == null || minZ == null || maxX == null || maxY == null
                || maxZ == null || role == null || identity == null) return null;
        return new MarkerRef(interaction, visual, role, identity,
                minX, minY, minZ, maxX, maxY, maxZ,
                data.get(savedNameKey, PersistentDataType.STRING));
    }

    void move(MarkerRef marker, int x, int y, int z) {
        if (marker == null) throw new IllegalArgumentException("No POS marker is selected.");
        World world = marker.interaction.getWorld();
        if (x < marker.minX || x > marker.maxX || z < marker.minZ || z > marker.maxZ) {
            throw new IllegalArgumentException("POS markers must remain inside the schematic plot's X/Z footprint.");
        }
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            throw new IllegalArgumentException("POS marker Y must remain inside the world's build-height limits.");
        }
        Location hitboxCenter = new Location(world, x + 0.5d, y + 0.5d, z + 0.5d);
        marker.interaction.teleport(hitboxCenter);
        marker.visual.teleport(hitboxCenter);
        final float displayScale = 0.36f;
        marker.visual.setTransformation(new Transformation(new Vector3f(-displayScale / 2f,
                -displayScale / 2f, -displayScale / 2f), new Quaternionf(),
                new Vector3f(displayScale, displayScale, displayScale), new Quaternionf()));
        saveRegistry(marker);
    }

    Bounds bounds(World world, int minX, int minY, int minZ,
                  int maxX, int maxY, int maxZ) {
        MarkerRef one = find(world, minX, minY, minZ, maxX, maxY, maxZ, "pos1");
        MarkerRef two = find(world, minX, minY, minZ, maxX, maxY, maxZ, "pos2");
        if (one == null || two == null) return null;
        Position a = position(one.interaction.getLocation());
        Position b = position(two.interaction.getLocation());
        return new Bounds(new Position(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z)),
                new Position(Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z)));
    }

    String savedName(World world, int minX, int minY, int minZ,
                     int maxX, int maxY, int maxZ) {
        for (String role : List.of("pos1", "pos2")) {
            MarkerRef marker = find(world, minX, minY, minZ, maxX, maxY, maxZ, role);
            if (marker != null && marker.savedName != null && !marker.savedName.isBlank()) {
                return marker.savedName;
            }
        }
        return null;
    }

    void setSavedName(World world, int minX, int minY, int minZ,
                      int maxX, int maxY, int maxZ, String name) {
        boolean found = false;
        for (String role : List.of("pos1", "pos2")) {
            MarkerRef marker = find(world, minX, minY, minZ, maxX, maxY, maxZ, role);
            if (marker == null) continue;
            found = true;
            PersistentDataContainer data = marker.interaction.getPersistentDataContainer();
            if (name == null || name.isBlank()) data.remove(savedNameKey);
            else data.set(savedNameKey, PersistentDataType.STRING, name);
        }
        if (!found) throw new IllegalStateException("No POS1/POS2 markers exist for the selected schematic plot.");
    }

    void rebind(World world, int oldMinX, int oldMinY, int oldMinZ,
                int oldMaxX, int oldMaxY, int oldMaxZ,
                int newMinX, int newMinY, int newMinZ,
                int newMaxX, int newMaxY, int newMaxZ) {
        validateBounds(world, newMinX, newMinY, newMinZ, newMaxX, newMaxY, newMaxZ);
        for (String role : List.of("pos1", "pos2")) {
            MarkerRef old = find(world, oldMinX, oldMinY, oldMinZ, oldMaxX, oldMaxY, oldMaxZ, role);
            Position fallback = "pos1".equals(role)
                    ? new Position(newMinX, newMinY, newMinZ)
                    : new Position(newMaxX, newMaxY, newMaxZ);
            if (old == null) {
                spawn(world, newMinX, newMinY, newMinZ, newMaxX, newMaxY, newMaxZ, role, fallback, null);
                continue;
            }
            Position was = position(old.interaction.getLocation());
            int x = clamp(was.x, newMinX, newMaxX);
            int y = Math.max(world.getMinHeight(), Math.min(world.getMaxHeight() - 1, was.y));
            int z = clamp(was.z, newMinZ, newMaxZ);
            String savedName = old.savedName;
            remove(old);
            spawn(world, newMinX, newMinY, newMinZ, newMaxX, newMaxY, newMaxZ,
                    role, new Position(x, y, z), savedName);
        }
    }

    private MarkerRef spawn(World world, int minX, int minY, int minZ,
                            int maxX, int maxY, int maxZ, String role,
                            Position position, String savedName) {
        validateBounds(world, minX, minY, minZ, maxX, maxY, maxZ);
        if (position.x < minX || position.x > maxX || position.z < minZ || position.z > maxZ
                || position.y < world.getMinHeight() || position.y >= world.getMaxHeight()) {
            throw new IllegalArgumentException(role.toUpperCase() + " marker position must be inside the plot footprint and world height.");
        }
        String identity = identity(world, minX, minY, minZ, maxX, maxY, maxZ);
        // The display entity itself is centred in its positional block. The
        // negative half-scale translation centres the visible cube on that origin.
        final float displayScale = 0.36f;
        Location hitboxCenter = new Location(world,
                position.x + 0.5d, position.y + 0.5d, position.z + 0.5d);
        BlockDisplay visual = world.spawn(hitboxCenter, BlockDisplay.class);
        visual.setBlock(("pos1".equals(role) ? Material.EMERALD_BLOCK : Material.AMETHYST_BLOCK).createBlockData());
        visual.setTransformation(new Transformation(new Vector3f(-displayScale / 2f,
                -displayScale / 2f, -displayScale / 2f), new Quaternionf(),
                new Vector3f(displayScale, displayScale, displayScale), new Quaternionf()));
        visual.setGlowing(true);
        visual.setPersistent(true);
        visual.setGravity(false);
        visual.setInvulnerable(true);
        visual.setSilent(true);
        visual.setViewRange(1.0f);
        Interaction hitbox = world.spawn(hitboxCenter, Interaction.class);
        hitbox.setInteractionWidth(0.72f);
        hitbox.setInteractionHeight(0.72f);
        hitbox.setResponsive(true);
        hitbox.setPersistent(true);
        hitbox.setGravity(false);
        hitbox.setInvulnerable(true);
        hitbox.setSilent(true);
        writeMetadata(visual, role, identity, minX, minY, minZ, maxX, maxY, maxZ, null);
        writeMetadata(hitbox, role, identity, minX, minY, minZ, maxX, maxY, maxZ, savedName);
        hitbox.getPersistentDataContainer().set(visualIdKey, PersistentDataType.STRING, visual.getUniqueId().toString());
        MarkerRef created = markerRef(hitbox);
        if (created == null) {
            hitbox.remove();
            visual.remove();
            throw new IllegalStateException("Could not register the new " + role.toUpperCase() + " marker entities.");
        }
        saveRegistry(created);
        return created;
    }

    private void writeMetadata(Entity entity, String role, String identity,
                               int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                               String savedName) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        data.set(ownerKey, PersistentDataType.STRING, OWNER);
        data.set(roleKey, PersistentDataType.STRING, role);
        data.set(identityKey, PersistentDataType.STRING, identity);
        data.set(minXKey, PersistentDataType.INTEGER, minX);
        data.set(minYKey, PersistentDataType.INTEGER, minY);
        data.set(minZKey, PersistentDataType.INTEGER, minZ);
        data.set(maxXKey, PersistentDataType.INTEGER, maxX);
        data.set(maxYKey, PersistentDataType.INTEGER, maxY);
        data.set(maxZKey, PersistentDataType.INTEGER, maxZ);
        if (savedName == null || savedName.isBlank()) data.remove(savedNameKey);
        else data.set(savedNameKey, PersistentDataType.STRING, savedName);
    }

    private void remove(MarkerRef marker) {
        if (marker == null) return;
        World world = marker.interaction.getWorld();
        Chunk anchor = world.getChunkAt(marker.minX >> 4, marker.minZ >> 4);
        PersistentDataContainer registry = anchor.getPersistentDataContainer();
        NamespacedKey idKey = registryKey(marker.identity, marker.role, "identity");
        if (marker.identity.equals(registry.get(idKey, PersistentDataType.STRING))) {
            registry.remove(idKey);
            registry.remove(registryKey(marker.identity, marker.role, "entity"));
            registry.remove(registryKey(marker.identity, marker.role, "position"));
        }
        marker.interaction.remove();
        marker.visual.remove();
    }

    private void saveRegistry(MarkerRef marker) {
        World world = marker.interaction.getWorld();
        Chunk anchor = world.getChunkAt(marker.minX >> 4, marker.minZ >> 4);
        PersistentDataContainer registry = anchor.getPersistentDataContainer();
        Location location = marker.interaction.getLocation();
        registry.set(registryKey(marker.identity, marker.role, "identity"),
                PersistentDataType.STRING, marker.identity);
        registry.set(registryKey(marker.identity, marker.role, "entity"),
                PersistentDataType.STRING, marker.interaction.getUniqueId().toString());
        registry.set(registryKey(marker.identity, marker.role, "position"),
                PersistentDataType.STRING, location.getBlockX() + "," + location.getBlockY() + "," + location.getBlockZ());
    }

    private NamespacedKey registryKey(String identity, String role, String suffix) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < identity.length(); i++) {
            hash ^= identity.charAt(i);
            hash *= 0x100000001b3L;
        }
        return new NamespacedKey(this.plugin,
                "plot_sel_" + Long.toUnsignedString(hash, 36) + "_" + role + "_" + suffix);
    }

    private boolean owned(Entity entity) {
        return OWNER.equals(entity.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
    }

    private static void validateBounds(World world, int minX, int minY, int minZ,
                                       int maxX, int maxY, int maxZ) {
        if (world == null || minX > maxX || minY > maxY || minZ > maxZ
                || minY < world.getMinHeight() || maxY >= world.getMaxHeight()) {
            throw new IllegalArgumentException("Invalid 3D PlotWorld selection bounds.");
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static Position position(Location location) {
        return new Position(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private static String identity(World world, int minX, int minY, int minZ,
                                   int maxX, int maxY, int maxZ) {
        return world.getUID() + ":" + minX + ":" + minY + ":" + minZ + ":"
                + maxX + ":" + maxY + ":" + maxZ;
    }

    record Position(int x, int y, int z) { }
    record Bounds(Position min, Position max) { }
    record MarkerRef(Interaction interaction, BlockDisplay visual, String role, String identity,
                      int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                      String savedName) { }
}
