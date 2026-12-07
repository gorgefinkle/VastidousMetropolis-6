package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.PluginConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Slime;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * PlotWorld-owned LOWER/UPPER bounds stored in standing-sign block entities.
 *
 * The signs are placed in the explicit one-chunk concrete separator immediately
 * beyond the source schematic's final occupied chunk, at the PlotWorld floor. Their block-entity
 * PDC stores the actual target Y, plot identity, role and saved filename.
 * This keeps marker blocks outside the schematic cuboid and does not depend on
 * monster spawning or world difficulty.
 *
 * R75 used Slimes. Existing R75 Slimes are read and migrated lazily when the
 * corresponding plot is selected, repaired or resized.
 */
final class PlotworldHeightMarkerService {
    private final NamespacedKey roleKey;
    private final NamespacedKey plotKey;
    private final NamespacedKey savedNameKey;
    private final NamespacedKey markerYKey;

    PlotworldHeightMarkerService(Plugin plugin) {
        this.roleKey = new NamespacedKey(plugin, "plot_height_marker_role");
        this.plotKey = new NamespacedKey(plugin, "plot_height_marker_plot");
        this.savedNameKey = new NamespacedKey(plugin, "plot_height_marker_saved_name");
        this.markerYKey = new NamespacedKey(plugin, "plot_height_marker_target_y");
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
        ensureRole(world, minX, minZ, maxX, maxZ, "lower", lowerY);
        ensureRole(world, minX, minZ, maxX, maxZ, "upper", upperY);
    }

    private void ensureRole(World world, int minX, int minZ, int maxX, int maxZ,
                            String role, int defaultY) {
        Sign existing = findSign(world, minX, minZ, maxX, maxZ, role);
        if (existing != null) {
            Integer targetY = existing.getPersistentDataContainer().get(markerYKey, PersistentDataType.INTEGER);
            if (targetY != null) return;
        }
        LegacyMarker legacy = findLegacy(world, minX, minZ, maxX, maxZ, role);
        int targetY = legacy == null ? defaultY : legacy.y;
        String savedName = legacy == null ? null : legacy.savedName;
        if (existing != null) {
            String currentName = existing.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
            if (currentName != null && !currentName.isBlank()) savedName = currentName;
        }
        placeOrMove(world, minX, minZ, maxX, maxZ, role, targetY, savedName);
        if (legacy != null) legacy.entity.remove();
    }

    Integer findY(World world, int minX, int minZ, int maxX, int maxZ, String role) {
        requireRole(role);
        Sign sign = findSign(world, minX, minZ, maxX, maxZ, role);
        if (sign != null) {
            Integer targetY = sign.getPersistentDataContainer().get(markerYKey, PersistentDataType.INTEGER);
            if (targetY != null) return targetY;
        }
        LegacyMarker legacy = findLegacy(world, minX, minZ, maxX, maxZ, role);
        return legacy == null ? null : legacy.y;
    }

    void placeOrMove(World world, int minX, int minZ, int maxX, int maxZ,
                     String role, int y) {
        placeOrMove(world, minX, minZ, maxX, maxZ, role, y, null);
    }

    private void placeOrMove(World world, int minX, int minZ, int maxX, int maxZ,
                             String role, int y, String requestedSavedName) {
        requireRole(role);
        if (minX > maxX || minZ > maxZ) throw new IllegalArgumentException("Invalid PlotWorld marker bounds");
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            throw new IllegalArgumentException("Height marker Y is outside PlotWorld build limits: " + y);
        }

        PlotworldHeightMarkerLayout.Position position = markerPosition(world, minX, minZ, maxX, maxZ, role);
        Block block = world.getBlockAt(position.x(), position.y(), position.z());
        BlockState state = block.getState();
        Sign marker;
        if (state instanceof Sign sign && isThisMarker(sign, world, minX, minZ, maxX, maxZ, role)) {
            marker = sign;
            String storedName = marker.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
            if ((requestedSavedName == null || requestedSavedName.isBlank())
                    && storedName != null && !storedName.isBlank()) {
                requestedSavedName = storedName;
            }
        } else {
            if (!block.getType().isAir()) {
                throw new IllegalStateException("LOWER/UPPER sign block-entity marker position is occupied at "
                        + position.x() + "," + position.y() + "," + position.z()
                        + " by " + block.getType());
            }
            Block support = block.getRelative(BlockFace.DOWN);
            if (!support.getType().isSolid()) {
                throw new IllegalStateException("LOWER/UPPER sign marker is not supported by the reserved concrete gutter at "
                        + support.getX() + "," + support.getY() + "," + support.getZ()
                        + " (found " + support.getType() + "). The marker position must never be placed over a water-backed asset cell.");
            }
            block.setType(Material.OAK_SIGN, false);
            BlockState placed = block.getState();
            if (!(placed instanceof Sign placedSign)) {
                block.setType(Material.AIR, false);
                throw new IllegalStateException("Paper did not create a sign block entity for the PlotWorld marker");
            }
            marker = placedSign;
        }

        configure(marker, world, minX, minZ, maxX, maxZ, role, y, requestedSavedName);
        if (!marker.update(true, false)) {
            throw new IllegalStateException("Could not persist the " + role + " PlotWorld sign block entity");
        }
    }

    String savedName(World world, int minX, int minZ, int maxX, int maxZ) {
        for (String role : new String[] {"lower", "upper"}) {
            Sign sign = findSign(world, minX, minZ, maxX, maxZ, role);
            if (sign != null) {
                String value = sign.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
                if (value != null && !value.isBlank()) return value;
            }
            LegacyMarker legacy = findLegacy(world, minX, minZ, maxX, maxZ, role);
            if (legacy != null && legacy.savedName != null && !legacy.savedName.isBlank()) {
                return legacy.savedName;
            }
        }
        return null;
    }

    void setSavedName(World world, int minX, int minZ, int maxX, int maxZ, String savedName) {
        String value = savedName == null || savedName.isBlank() ? null : savedName;
        boolean found = false;
        for (String role : new String[] {"lower", "upper"}) {
            Sign sign = findSign(world, minX, minZ, maxX, maxZ, role);
            if (sign != null) {
                found = true;
                Integer y = sign.getPersistentDataContainer().get(markerYKey, PersistentDataType.INTEGER);
                if (value == null) sign.getPersistentDataContainer().remove(savedNameKey);
                else sign.getPersistentDataContainer().set(savedNameKey, PersistentDataType.STRING, value);
                renderText(sign, role, y == null ? 0 : y, value);
                if (!sign.update(true, false)) {
                    throw new IllegalStateException("Could not persist the " + role + " marker's saved filename");
                }
                continue;
            }
            LegacyMarker legacy = findLegacy(world, minX, minZ, maxX, maxZ, role);
            if (legacy != null) {
                found = true;
                if (value == null) legacy.entity.getPersistentDataContainer().remove(savedNameKey);
                else legacy.entity.getPersistentDataContainer().set(savedNameKey, PersistentDataType.STRING, value);
            }
        }
        if (!found) throw new IllegalStateException("No PlotWorld height block entities exist for the selected plot");
    }

    /** Carry marker block entities through a pre-build PlotSquared resize. */
    void rebind(World world, int oldMinX, int oldMinZ, int oldMaxX, int oldMaxZ,
                int newMinX, int newMinZ, int newMaxX, int newMaxZ) {
        for (String role : new String[] {"lower", "upper"}) {
            Sign oldSign = findSign(world, oldMinX, oldMinZ, oldMaxX, oldMaxZ, role);
            LegacyMarker legacy = findLegacy(world, oldMinX, oldMinZ, oldMaxX, oldMaxZ, role);
            if (oldSign == null && legacy == null) continue;

            Integer storedY = oldSign == null ? null
                    : oldSign.getPersistentDataContainer().get(markerYKey, PersistentDataType.INTEGER);
            int y = storedY != null ? storedY : legacy != null ? legacy.y : PluginConfig.getBuildHeight();
            String name = oldSign == null ? null
                    : oldSign.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
            if ((name == null || name.isBlank()) && legacy != null) name = legacy.savedName;

            PlotworldHeightMarkerLayout.Position oldPosition =
                    markerPosition(world, oldMinX, oldMinZ, oldMaxX, oldMaxZ, role);
            PlotworldHeightMarkerLayout.Position newPosition =
                    markerPosition(world, newMinX, newMinZ, newMaxX, newMaxZ, role);
            if (oldSign != null && oldPosition.equals(newPosition)) {
                configure(oldSign, world, newMinX, newMinZ, newMaxX, newMaxZ, role, y, name);
                if (!oldSign.update(true, false)) {
                    throw new IllegalStateException("Could not persist the " + role + " marker after claim resize");
                }
            } else {
                placeOrMove(world, newMinX, newMinZ, newMaxX, newMaxZ, role, y, name);
                if (oldSign != null && isThisMarker(oldSign, world, oldMinX, oldMinZ, oldMaxX, oldMaxZ, role)) {
                    oldSign.getBlock().setType(Material.AIR, false);
                }
            }
            if (legacy != null) legacy.entity.remove();
        }
    }

    private void configure(Sign marker, World world, int minX, int minZ, int maxX, int maxZ,
                           String role, int y, String savedName) {
        marker.getPersistentDataContainer().set(roleKey, PersistentDataType.STRING, role);
        marker.getPersistentDataContainer().set(plotKey, PersistentDataType.STRING,
                identity(world, minX, minZ, maxX, maxZ));
        marker.getPersistentDataContainer().set(markerYKey, PersistentDataType.INTEGER, y);
        if (savedName == null || savedName.isBlank()) {
            marker.getPersistentDataContainer().remove(savedNameKey);
        } else {
            marker.getPersistentDataContainer().set(savedNameKey, PersistentDataType.STRING, savedName);
        }
        marker.setWaxed(true);
        renderText(marker, role, y, savedName);
    }

    private static void renderText(Sign marker, String role, int y, String savedName) {
        NamedTextColor color = "lower".equals(role) ? NamedTextColor.GREEN : NamedTextColor.AQUA;
        String title = "lower".equals(role) ? "LOWER BOUND" : "UPPER BOUND";
        String name = savedName == null ? "" : savedName;
        if (name.length() > 15) name = name.substring(0, 15);
        for (Side side : new Side[] {Side.FRONT, Side.BACK}) {
            SignSide text = marker.getSide(side);
            text.line(0, Component.text(title, color));
            text.line(1, Component.text("Y=" + y, NamedTextColor.WHITE));
            text.line(2, Component.text("PLOT BOUND", NamedTextColor.DARK_GRAY));
            text.line(3, Component.text(name, NamedTextColor.GRAY));
        }
    }

    private Sign findSign(World world, int minX, int minZ, int maxX, int maxZ, String role) {
        PlotworldHeightMarkerLayout.Position position = markerPosition(world, minX, minZ, maxX, maxZ, role);
        BlockState state = world.getBlockAt(position.x(), position.y(), position.z()).getState();
        if (!(state instanceof Sign sign)) return null;
        return isThisMarker(sign, world, minX, minZ, maxX, maxZ, role) ? sign : null;
    }

    private boolean isThisMarker(Sign sign, World world, int minX, int minZ,
                                 int maxX, int maxZ, String role) {
        String storedIdentity = sign.getPersistentDataContainer().get(plotKey, PersistentDataType.STRING);
        String storedRole = sign.getPersistentDataContainer().get(roleKey, PersistentDataType.STRING);
        return identity(world, minX, minZ, maxX, maxZ).equals(storedIdentity)
                && role.equals(storedRole);
    }

    private LegacyMarker findLegacy(World world, int minX, int minZ, int maxX, int maxZ, String role) {
        Location center = new Location(world,
                minX + (maxX - minX + 1) / 2.0,
                world.getMinHeight(),
                minZ + (maxZ - minZ + 1) / 2.0);
        Chunk chunk = world.getChunkAt(center.getBlockX() >> 4, center.getBlockZ() >> 4);
        String wantedIdentity = identity(world, minX, minZ, maxX, maxZ);
        LegacyMarker found = null;
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof Slime slime)) continue;
            String storedIdentity = slime.getPersistentDataContainer().get(plotKey, PersistentDataType.STRING);
            String storedRole = slime.getPersistentDataContainer().get(roleKey, PersistentDataType.STRING);
            if (!wantedIdentity.equals(storedIdentity) || !role.equals(storedRole)) continue;
            int y = slime.getLocation().getBlockY();
            String name = slime.getPersistentDataContainer().get(savedNameKey, PersistentDataType.STRING);
            if (found == null) found = new LegacyMarker(slime, y, name);
            else slime.remove();
        }
        return found;
    }

    private PlotworldHeightMarkerLayout.Position markerPosition(World world, int minX, int minZ,
                                                                  int maxX, int maxZ, String role) {
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        int markerY = Math.addExact(floorY, 1);
        if (markerY < world.getMinHeight() || markerY >= world.getMaxHeight()) {
            throw new IllegalStateException("PlotWorld floor sign marker Y is outside build limits: " + markerY);
        }
        return PlotworldHeightMarkerLayout.position(minX, minZ, maxX, maxZ, markerY, role);
    }

    private static void requireRole(String role) {
        if (!"lower".equals(role) && !"upper".equals(role)) {
            throw new IllegalArgumentException("Unknown PlotWorld height marker role: " + role);
        }
    }

    private static String identity(World world, int minX, int minZ, int maxX, int maxZ) {
        return world.getUID() + ":" + minX + ":" + minZ + ":" + maxX + ":" + maxZ;
    }

    private record LegacyMarker(Slime entity, int y, String savedName) {
    }
}
