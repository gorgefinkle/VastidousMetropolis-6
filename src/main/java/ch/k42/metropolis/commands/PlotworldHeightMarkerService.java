package ch.k42.metropolis.commands;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Slime;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

/**
 * PlotWorld-owned, persistent vertical-bound markers for placed schematics.
 * These are entities in the PlotWorld only: they are never part of a source
 * schematic or its CONFIG.json. Existing marker Y positions are preserved;
 * missing markers are reconstructed from the placed schematic's bounds.
 */
final class PlotworldHeightMarkerService {
    private final NamespacedKey roleKey;
    private final NamespacedKey plotKey;
    private final NamespacedKey savedNameKey;

    PlotworldHeightMarkerService(Plugin plugin) {
        this.roleKey = new NamespacedKey(plugin, "plot_height_marker_role");
        this.plotKey = new NamespacedKey(plugin, "plot_height_marker_plot");
        this.savedNameKey = new NamespacedKey(plugin, "plot_height_marker_saved_name");
    }

    void ensureForPlacedSchematic(World world, PlotworldPlotIndex.Plot plot) {
        if (plot == null || plot.unclaimed) return;
        int maxY;
        try {
            maxY = Math.addExact(plot.minY, plot.height - 1);
        } catch (ArithmeticException overflow) {
            throw new IllegalStateException("Placed schematic height overflows the world coordinate range", overflow);
        }
        ensure(world, plot.minX, plot.minZ,
                Math.addExact(plot.minX, plot.width - 1),
                Math.addExact(plot.minZ, plot.length - 1), plot.minY, maxY);
    }

    void ensure(World world, int minX, int minZ, int maxX, int maxZ,
                int lowerY, int upperY) {
        if (lowerY > upperY) {
            throw new IllegalArgumentException("LOWER height marker cannot be above UPPER height marker");
        }
        if (find(world, minX, minZ, maxX, maxZ, "lower") == null) {
            placeOrMove(world, minX, minZ, maxX, maxZ, "lower", lowerY);
        }
        if (find(world, minX, minZ, maxX, maxZ, "upper") == null) {
            placeOrMove(world, minX, minZ, maxX, maxZ, "upper", upperY);
        }
    }

    Integer findY(World world, int minX, int minZ, int maxX, int maxZ, String role) {
        Slime marker = find(world, minX, minZ, maxX, maxZ, role);
        return marker == null ? null : marker.getLocation().getBlockY();
    }

    void placeOrMove(World world, int minX, int minZ, int maxX, int maxZ,
                     String role, int y) {
        if (!"lower".equals(role) && !"upper".equals(role)) {
            throw new IllegalArgumentException("Unknown PlotWorld height marker role: " + role);
        }
        if (y < world.getMinHeight() || y >= world.getMaxHeight() - 1) {
            throw new IllegalArgumentException("Height marker Y is outside PlotWorld build limits: " + y);
        }
        Location destination = markerLocation(world, minX, minZ, maxX, maxZ, y);
        Slime marker = find(world, minX, minZ, maxX, maxZ, role);
        if (marker == null) marker = world.spawn(destination, Slime.class);
        else if (!marker.teleport(destination)) {
            throw new IllegalStateException("Could not reposition the existing " + role + " height marker");
        }

        // Size 1 is the smallest normal Slime cube. It is static, harmless,
        // invulnerable and persistent, while its colored name distinguishes
        // LOWER from UPPER when both occupy the same X/Z position.
        marker.setSize(1);
        marker.setAI(false);
        marker.setGravity(false);
        marker.setInvulnerable(true);
        marker.setSilent(true);
        marker.setPersistent(true);
        marker.setRemoveWhenFarAway(false);
        marker.setCollidable(false);
        marker.setCanPickupItems(false);
        configure(marker, world, minX, minZ, maxX, maxZ, role, y, null);
    }

    String savedName(World world, int minX, int minZ, int maxX, int maxZ) {
        for (String role : new String[] {"lower", "upper"}) {
            Slime marker = find(world, minX, minZ, maxX, maxZ, role);
            if (marker == null) continue;
            String value = marker.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    void setSavedName(World world, int minX, int minZ, int maxX, int maxZ, String savedName) {
        String value = savedName == null || savedName.isBlank() ? null : savedName;
        boolean found = false;
        for (String role : new String[] {"lower", "upper"}) {
            Slime marker = find(world, minX, minZ, maxX, maxZ, role);
            if (marker == null) continue;
            found = true;
            if (value == null) marker.getPersistentDataContainer().remove(savedNameKey);
            else marker.getPersistentDataContainer().set(savedNameKey, PersistentDataType.STRING, value);
        }
        if (!found) throw new IllegalStateException("No PlotWorld height marker entities exist for the selected plot");
    }

    /** Carry existing PlotWorld-only markers through a pre-build PlotSquared resize. */
    void rebind(World world, int oldMinX, int oldMinZ, int oldMaxX, int oldMaxZ,
                int newMinX, int newMinZ, int newMaxX, int newMaxZ) {
        for (String role : new String[] {"lower", "upper"}) {
            Slime marker = find(world, oldMinX, oldMinZ, oldMaxX, oldMaxZ, role);
            if (marker == null) continue;
            int y = marker.getLocation().getBlockY();
            String savedName = marker.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
            Location destination = markerLocation(world, newMinX, newMinZ, newMaxX, newMaxZ, y);
            if (!marker.teleport(destination)) {
                throw new IllegalStateException("Could not preserve the " + role + " height marker during claim resize");
            }
            configure(marker, world, newMinX, newMinZ, newMaxX, newMaxZ, role, y, savedName);
        }
    }

    private void configure(Slime marker, World world, int minX, int minZ, int maxX, int maxZ,
                           String role, int y, String savedName) {
        marker.setSize(1);
        marker.setAI(false);
        marker.setGravity(false);
        marker.setInvulnerable(true);
        marker.setSilent(true);
        marker.setPersistent(true);
        marker.setRemoveWhenFarAway(false);
        marker.setCollidable(false);
        marker.setCanPickupItems(false);
        marker.setVelocity(new Vector(0, 0, 0));
        marker.setCustomName("lower".equals(role) ? "§aLOWER BOUND" : "§bUPPER BOUND");
        marker.setCustomNameVisible(true);
        marker.getPersistentDataContainer().set(roleKey, PersistentDataType.STRING, role);
        marker.getPersistentDataContainer().set(plotKey, PersistentDataType.STRING,
                identity(world, minX, minZ, maxX, maxZ));
        if (savedName == null || savedName.isBlank()) marker.getPersistentDataContainer().remove(savedNameKey);
        else marker.getPersistentDataContainer().set(savedNameKey, PersistentDataType.STRING, savedName);
    }

    private Slime find(World world, int minX, int minZ, int maxX, int maxZ, String role) {
        Location center = markerLocation(world, minX, minZ, maxX, maxZ, world.getMinHeight());
        Chunk chunk = world.getChunkAt(center.getBlockX() >> 4, center.getBlockZ() >> 4);
        String identity = identity(world, minX, minZ, maxX, maxZ);
        Slime found = null;
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof Slime slime)) continue;
            String storedIdentity = slime.getPersistentDataContainer().get(plotKey, PersistentDataType.STRING);
            String storedRole = slime.getPersistentDataContainer().get(roleKey, PersistentDataType.STRING);
            if (!identity.equals(storedIdentity) || !role.equals(storedRole)) continue;
            if (found == null) found = slime;
            else slime.remove(); // Repair duplicates after interrupted or older authoring runs.
        }
        return found;
    }

    private static Location markerLocation(World world, int minX, int minZ,
                                           int maxX, int maxZ, int y) {
        double centerX = minX + (maxX - minX + 1) / 2.0;
        double centerZ = minZ + (maxZ - minZ + 1) / 2.0;
        return new Location(world, centerX, y, centerZ);
    }

    private static String identity(World world, int minX, int minZ, int maxX, int maxZ) {
        return world.getUID() + ":" + minX + ":" + minZ + ":" + maxX + ":" + maxZ;
    }
}
