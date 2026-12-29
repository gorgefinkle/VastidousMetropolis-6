package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Places the user's block-built, chunk-sized highway signpost and its two
 * dedicated Blockbench highway signs. Road intersections continue to be
 * handled separately by MunicipalSignPlacer / RoadParcel.
 */
public final class HighwayOverheadSignPlacer {
    private static final String ITEM_ID = "metropolis:highway_sign";
    private static final String OWNER = "metropolis_highway_signpost_v1";
    private static final float LETTER_SCALE = 0.60f;
    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DZ = {-1, 0, 1, 0};
    private static final NamespacedKey OWNER_KEY = key("highway_signpost_owner");
    private static final NamespacedKey ASSEMBLY_KEY = key("highway_signpost_assembly");
    private static final NamespacedKey SLOT_KEY = key("highway_signpost_slot");

    private HighwayOverheadSignPlacer() { }

    private static NamespacedKey key(String name) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
        if (plugin == null) throw new IllegalStateException("Metropolis plugin is not registered");
        return new NamespacedKey(plugin, name);
    }

    /** Returns the number of exact sign jobs accepted into the shared placement queue. */
    public static int placeIfJunction(Plugin plugin, UrbanGrid grid, Chunk chunk,
                                      RoadType piece, boolean streetJoins) {
        if (plugin == null || grid == null || chunk == null || piece == null
                || !plugin.isEnabled() || !Bukkit.isPrimaryThread()) return 0;

        World world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        removeLegacyOverheadAssemblies(plugin, chunk);
        HighwayNetwork.Snapshot mask = HighwayNetworks.forSeed(world.getSeed())
                .snapshot(chunkX - 3, chunkZ - 3, chunkX + 3, chunkZ + 3);
        HighwayNetwork.Shape shape = HighwayNetwork.shapeAt(mask, chunkX, chunkZ);

        // A bend is one four-cell junction. Classify its straight arms and
        // outer turn from the lane mask, then ask RoadShapes for actual
        // non-parallel street joins. A resolved TIN/TURNOUT schematic alone
        // is not evidence of an intersection.
        int[] bendInfo = HighwayNetwork.bendInfo(mask, chunkX, chunkZ);
        boolean bendCell = bendInfo != null;
        SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_SCAN",
                "piece=" + piece + " shape=" + shape + " streetJoins=" + streetJoins
                        + " bendInfo=" + java.util.Arrays.toString(bendInfo));
        int streetJoinMask = 0;
        RoadShapes roadShapes = grid.roadShapes();
        if (bendCell && roadShapes != null) {
            // Restrict bend joins to exactly the outward sides accepted by the
            // bend schematic resolver.
            streetJoinMask = roadShapes.highwayBendStreetJoinMaskAt(
                    chunkX, chunkZ, bendInfo);
        } else if (roadShapes != null) {
            // A changed schematic type is not proof of a street connection:
            // HIGHWAY_TIN_* can result from the neighboring highway C core.
            for (int side = 0; side < 4; side++) {
                if (roadShapes.isStreetJoinAt(chunkX, chunkZ, side)) {
                    streetJoinMask |= 1 << side;
                }
            }
        }
        HighwayOverheadSignPolicy.TApproach pureTApproach = bendCell ? null
                : HighwayOverheadSignPolicy.pureHighwayTApproachForChunk(mask, chunkX, chunkZ);
        boolean pureTCoreCell = !bendCell
                && HighwayOverheadSignPolicy.isPureHighwayTCoreCell(mask, chunkX, chunkZ);
        SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_TOPOLOGY",
                "piece=" + piece + " bend=" + bendCell
                        + " pureTApproach=" + pureTApproach
                        + " pureTCoreCell=" + pureTCoreCell
                        + " streetJoinMask=" + streetJoinMask
                        + " streetJoinSides=" + joinDirections(streetJoinMask));

        if (pureTCoreCell) {
            SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_CORE_SUPPRESSED",
                    "signType=HIGHWAY reason=pure-T-intersection-core"
                            + " piece=" + piece + " noSupportOrBoardsInCore=true");
            return 0;
        }

        List<HighwayOverheadSignPolicy.Approach> approaches;
        if (bendCell) {
            RoadType baseLanePiece = HighwayNetwork.pieceOrFallback(mask, chunkX, chunkZ);
            approaches = HighwayOverheadSignPolicy.bendApproaches(
                    bendInfo, chunkX, chunkZ, streetJoinMask, baseLanePiece);
            if (approaches.isEmpty()) {
                SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_SKIPPED",
                        "reason=bend-has-no-eligible-approaches role=" + bendInfo[0]
                                + " streetJoinMask=" + streetJoinMask);
                return 0;
            }
        } else if (pureTApproach != null) {
            // The approach chunk immediately outside the 2x2 T core owns the
            // gantry. This keeps its complete support/board footprint out of
            // the intersection center while preserving the entering lane.
            approaches = HighwayOverheadSignPolicy.tCoreApproaches(
                    pureTApproach.incomingDirection(), streetJoinMask);
            SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_T_APPROACH",
                    "signType=HIGHWAY core=(" + pureTApproach.coreX() + "," + pureTApproach.coreZ() + ")"
                            + " missingArm=" + directionName(pureTApproach.missingArm())
                            + " approachArm=" + directionName(pureTApproach.armSide())
                            + " incomingTravel=" + directionName(pureTApproach.incomingDirection())
                            + " anchorChunk=(" + chunkX + "," + chunkZ + ")"
                            + " signStyles=" + approaches.stream()
                                    .map(value -> signStyleName(value.signStyle())).toList());
        } else {
            if (!HighwayOverheadSignPolicy.isCandidate(piece, streetJoinMask != 0, shape)) {
                SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_SKIPPED",
                        "reason=not-candidate piece=" + piece + " shape=" + shape
                                + " streetJoins=" + (streetJoinMask != 0)
                                + " streetJoinMask=" + streetJoinMask);
                return 0;
            }
            HighwayOverheadSignPolicy.Axis axis =
                    HighwayOverheadSignPolicy.axis(mask, chunkX, chunkZ, piece, shape);
            if (shape == HighwayNetwork.Shape.X) {
                // Preserve the proven X-quadrant path verbatim. The new T
                // anchor/suppression rule must never relocate or multiply X
                // signs; each C quadrant continues to own its established
                // incoming direction only.
                List<Integer> existingApproaches = HighwayOverheadSignPolicy.incomingTrafficDirections(
                        piece, axis, streetJoins);
                List<HighwayOverheadSignPolicy.Approach> unchanged =
                        new ArrayList<>(existingApproaches.size());
                for (int i = 0; i < existingApproaches.size(); i++) {
                    unchanged.add(new HighwayOverheadSignPolicy.Approach(
                            existingApproaches.get(i), i > 0));
                }
                approaches = List.copyOf(unchanged);
            } else {
                approaches = HighwayOverheadSignPolicy.approachesForChunk(
                        piece, axis, streetJoinMask);
            }
            if (approaches.isEmpty()) {
                SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_SKIPPED",
                        "reason=no-owned-approach piece=" + piece + " shape=" + shape);
                return 0;
            }
        }

        if (!(plugin instanceof MetropolisPlugin)) {
            SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_REJECTED",
                    "reason=plugin-instance-not-MetropolisPlugin piece=" + piece);
            warnOnce(plugin, "missing-metropolis-plugin",
                    "The active plugin instance is not MetropolisPlugin; highway sign requests cannot be placed.");
            return 0;
        }
        MetropolisPlugin metropolis = (MetropolisPlugin) plugin;
        if (metropolis.getMunicipalSignPlacer() == null) {
            SignAsciiTrace.record(plugin, world, chunkX, chunkZ, "HIGHWAY_REJECTED",
                    "reason=municipal-sign-handler-null piece=" + piece);
            warnOnce(plugin, "missing-municipal-sign-handler",
                    "The municipal CraftEngine sign handler is unavailable; highway sign requests cannot be retained.");
            return 0;
        }

        // Each eligible approach owns its sign assembly in this chunk. Pure
        // T anchors have already been moved to the upstream chunks; core chunks
        // return above without writing supports, boards, or text entities.
        int queued = 0;
        for (int approachIndex = 0; approachIndex < approaches.size(); approachIndex++) {
            HighwayOverheadSignPolicy.Approach approach = approaches.get(approachIndex);
            int incomingDirection = approach.incomingDirection();
            int approachChunkX = chunkX + approach.anchorOffsetX();
            int approachChunkZ = chunkZ + approach.anchorOffsetZ();
            Chunk approachChunk = approachChunkX == chunkX && approachChunkZ == chunkZ
                    ? chunk : world.getChunkAt(approachChunkX, approachChunkZ);
            boolean intersectionFacingPlacement = pureTApproach != null || approach.streetApproach();
            String assembly = OWNER + ":" + world.getUID() + ":" + approachChunkX + ":" + approachChunkZ
                    + ":" + incomingDirection;
            removePreviousDisplays(approachChunk, assembly);
            HighwayOverheadSignPolicy.SignStyle signStyle = approach.signStyle();
            String signStyleName = signStyleName(signStyle);
            List<HighwaySignpostLayout.Cell> supportCells = switch (signStyle) {
                case FULL -> HighwaySignpostLayout.cells();
                case HALF_LEFT -> HighwaySignpostLayout.leftHalfCells();
                case HALF_RIGHT -> HighwaySignpostLayout.rightHalfCells();
            };
            placeSupportCells(world, approachChunkX, approachChunkZ, incomingDirection,
                    supportCells, intersectionFacingPlacement);
            List<String> labels = approach.streetApproach()
                    ? joiningStreetDestinationLabels(world, mask,
                            chunkX, chunkZ, incomingDirection)
                    : destinationLabels(world, roadShapes, mask,
                            chunkX, chunkZ, incomingDirection, streetJoinMask != 0);
            int faceDirection = HighwayOverheadSignPolicy.facingDirection(incomingDirection);
            int[] laterals = switch (signStyle) {
                case FULL -> HighwaySignpostLayout.signLaterals();
                case HALF_LEFT -> new int[]{HighwaySignpostLayout.leftHalfSignLateral()};
                case HALF_RIGHT -> new int[]{HighwaySignpostLayout.rightHalfSignLateral()};
            };
            int[] labelIndexes = HighwayOverheadSignPolicy.labelIndexesForApproach(
                    approach.streetApproach(), signStyle);
            SignAsciiTrace.record(plugin, world, approachChunkX, approachChunkZ, "HIGHWAY_APPROACH",
                    "signType=HIGHWAY signStyle=" + signStyleName
                            + " ownerChunk=(" + approachChunkX + "," + approachChunkZ + ")"
                            + " anchorOffset=(" + approach.anchorOffsetX() + "," + approach.anchorOffsetZ() + ")"
                            + " coreFacingEdge=" + intersectionFacingPlacement
                            + " role=" + (approach.streetApproach() ? "joining-street" : "through-highway")
                            + " incomingTravel=" + directionName(incomingDirection)
                            + " facing=" + directionName(faceDirection)
                            + " laterals=" + java.util.Arrays.toString(laterals)
                            + " labelIndexes=" + java.util.Arrays.toString(labelIndexes)
                            + " labels=" + labels);
            for (int later = 0; later < laterals.length; later++) {
                HighwaySignpostLayout.LocalPosition local = intersectionFacingPlacement
                        ? HighwaySignpostLayout.mapAtIntersectionEdge(incomingDirection, laterals[later])
                        : HighwaySignpostLayout.map(incomingDirection, laterals[later]);
                int worldX = (approachChunkX << 4) + local.x();
                int worldZ = (approachChunkZ << 4) + local.z();
                int worldY = HighwaySignpostLayout.worldY(HighwaySignpostLayout.SIGN_ROW);
                Block mount = world.getBlockAt(worldX, worldY, worldZ);
                int targetDx = faceDirection == HighwaySignpostLayout.EAST ? 1
                        : faceDirection == HighwaySignpostLayout.WEST ? -1 : 0;
                int targetDz = faceDirection == HighwaySignpostLayout.SOUTH ? 1
                        : faceDirection == HighwaySignpostLayout.NORTH ? -1 : 0;
                int targetX = worldX + targetDx;
                int targetZ = worldZ + targetDz;
                if (mount.getType() != Material.SMOOTH_QUARTZ && !isHighwaySignBlock(mount)) {
                    SignAsciiTrace.record(plugin, world, approachChunkX, approachChunkZ, "HIGHWAY_SIGN_REJECTED",
                            "signType=HIGHWAY signStyle=" + signStyleName
                                    + " reason=mount-not-quartz type=" + mount.getType()
                                    + " incomingTravel=" + directionName(incomingDirection)
                                    + " facing=" + directionName(faceDirection)
                                    + " lateral=" + laterals[later]
                                    + " mount=(" + worldX + "," + worldY + "," + worldZ + ")"
                                    + " board=(" + targetX + "," + worldY + "," + targetZ + ")");
                    plugin.getLogger().warning("[HIGHWAY-SIGNS] Expected smooth-quartz mount or existing highway sign at "
                            + world.getName() + " " + worldX + "," + worldY + "," + worldZ
                            + " but found " + mount.getType() + ".");
                    continue;
                }
                String routeText = labels.get(labelIndexes[later]);
                SignAsciiTrace.record(plugin, world,
                        Math.floorDiv(targetX, 16), Math.floorDiv(targetZ, 16),
                        "HIGHWAY_SIGN_INTENT", "signType=HIGHWAY signStyle=" + signStyleName
                                + " role=" + (approach.streetApproach() ? "joining-street" : "through-highway")
                                + " incomingTravel=" + directionName(incomingDirection)
                                + " facing=" + directionName(faceDirection)
                                + " lateral=" + laterals[later]
                                + " mount=(" + worldX + "," + worldY + "," + worldZ + ")"
                                + " board=(" + targetX + "," + worldY + "," + targetZ + ")"
                                + " route=" + routeText + " mountType=" + mount.getType());
                int accepted = metropolis.getMunicipalSignPlacer().placeGeneratedHighwaySign(
                        mount, faceDirection, routeText, signStyleName);
                SignAsciiTrace.record(plugin, world,
                        Math.floorDiv(targetX, 16), Math.floorDiv(targetZ, 16),
                        accepted > 0 ? "HIGHWAY_SIGN_QUEUED" : "HIGHWAY_SIGN_NOT_QUEUED",
                        "signType=HIGHWAY signStyle=" + signStyleName
                                + " incomingTravel=" + directionName(incomingDirection)
                                + " facing=" + directionName(faceDirection)
                                + " mount=(" + worldX + "," + worldY + "," + worldZ + ")"
                                + " board=(" + targetX + "," + worldY + "," + targetZ + ")"
                                + " requestCount=" + accepted);
                queued += accepted;
            }
        }
        return queued;
    }


    private static String signStyleName(HighwayOverheadSignPolicy.SignStyle style) {
        return switch (style) {
            case FULL -> "FULL";
            case HALF_LEFT -> "HALF-LEFT";
            case HALF_RIGHT -> "HALF-RIGHT";
        };
    }

    private static String joinDirections(int mask) {
        List<String> directions = new ArrayList<>(4);
        for (int direction = 0; direction < 4; direction++) {
            if ((mask & (1 << direction)) != 0) directions.add(directionName(direction));
        }
        return directions.toString();
    }

    private static String directionName(int direction) {
        return switch (direction) {
            case HighwaySignpostLayout.NORTH -> "N";
            case HighwaySignpostLayout.EAST -> "E";
            case HighwaySignpostLayout.SOUTH -> "S";
            case HighwaySignpostLayout.WEST -> "W";
            default -> "INVALID(" + direction + ")";
        };
    }

    /**
     * R99/R100 tagged their provisional overhead panels with a dedicated
     * TextDisplay owner marker. Use only that marker to find and remove the
     * old exact geometry; never discover or erase ordinary highway lighting.
     */
    private static void removeLegacyOverheadAssemblies(Plugin plugin, Chunk chunk) {
        NamespacedKey legacyOwnerKey = new NamespacedKey(plugin, "highway_overhead_owner");
        String legacyOwner = "metropolis_highway_overhead_sign";
        World world = chunk.getWorld();
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof TextDisplay display)) continue;
            PersistentDataContainer data = display.getPersistentDataContainer();
            if (!legacyOwner.equals(data.get(legacyOwnerKey, PersistentDataType.STRING))) continue;

            float yaw = Math.abs(display.getLocation().getYaw());
            boolean northSouth = yaw < 45.0f || Math.abs(yaw - 180.0f) < 45.0f;
            if (northSouth) {
                int panelZ = display.getLocation().getBlockZ();
                int centerX = baseX + 8;
                for (int poleX : new int[]{baseX + 1, baseX + 14}) {
                    if (verticalLegacyPole(world, poleX, panelZ)) {
                        clearLegacyNorthSouth(world, poleX, centerX, panelZ);
                    }
                }
            } else {
                int panelX = display.getLocation().getBlockX();
                int centerZ = baseZ + 8;
                for (int poleZ : new int[]{baseZ + 1, baseZ + 14}) {
                    if (verticalLegacyPole(world, panelX, poleZ)) {
                        clearLegacyEastWest(world, panelX, poleZ, centerZ);
                    }
                }
            }
            entity.remove();
        }
    }

    private static boolean verticalLegacyPole(World world, int x, int z) {
        int count = 0;
        for (int y = 65; y <= 76; y++) {
            if (world.getBlockAt(x, y, z).getType() == Material.POLISHED_ANDESITE) count++;
        }
        return count >= 8;
    }

    private static void clearLegacyNorthSouth(World world, int poleX, int centerX, int panelZ) {
        clearLegacyBlock(world, poleX, 64, panelZ, Material.SMOOTH_STONE_SLAB);
        for (int y = 65; y <= 76; y++) {
            clearLegacyBlock(world, poleX, y, panelZ, Material.POLISHED_ANDESITE);
        }
        int step = Integer.compare(centerX, poleX);
        for (int x = poleX; x != centerX + step; x += step) {
            clearLegacyBlock(world, x, 76, panelZ, Material.IRON_BLOCK);
        }
        clearLegacyBlock(world, centerX, 76, panelZ, Material.SEA_LANTERN);
        for (int dx : new int[]{-3, 3}) {
            clearLegacyBlock(world, centerX + dx, 74, panelZ, Material.IRON_BARS);
            clearLegacyBlock(world, centerX + dx, 75, panelZ, Material.IRON_BARS);
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                clearLegacyBlock(world, centerX + dx, 72 + dy, panelZ,
                        Math.abs(dx) == 3 || Math.abs(dy) == 1
                                ? Material.WHITE_CONCRETE : Material.GREEN_CONCRETE);
            }
        }
    }

    private static void clearLegacyEastWest(World world, int panelX, int poleZ, int centerZ) {
        clearLegacyBlock(world, panelX, 64, poleZ, Material.SMOOTH_STONE_SLAB);
        for (int y = 65; y <= 76; y++) {
            clearLegacyBlock(world, panelX, y, poleZ, Material.POLISHED_ANDESITE);
        }
        int step = Integer.compare(centerZ, poleZ);
        for (int z = poleZ; z != centerZ + step; z += step) {
            clearLegacyBlock(world, panelX, 76, z, Material.IRON_BLOCK);
        }
        clearLegacyBlock(world, panelX, 76, centerZ, Material.SEA_LANTERN);
        for (int dz : new int[]{-3, 3}) {
            clearLegacyBlock(world, panelX, 74, centerZ + dz, Material.IRON_BARS);
            clearLegacyBlock(world, panelX, 75, centerZ + dz, Material.IRON_BARS);
        }
        for (int dz = -3; dz <= 3; dz++) {
            for (int dy = -1; dy <= 1; dy++) {
                clearLegacyBlock(world, panelX, 72 + dy, centerZ + dz,
                        Math.abs(dz) == 3 || Math.abs(dy) == 1
                                ? Material.WHITE_CONCRETE : Material.GREEN_CONCRETE);
            }
        }
    }

    private static void clearLegacyBlock(World world, int x, int y, int z, Material expected) {
        Block block = world.getBlockAt(x, y, z);
        if (block.getType() == expected) block.setType(Material.AIR, false);
    }

    private static void placeSupport(World world, int chunkX, int chunkZ, int incoming) {
        placeSupportCells(world, chunkX, chunkZ, incoming, HighwaySignpostLayout.cells());
    }    private static void placeSupportCells(World world, int chunkX, int chunkZ, int incoming,
                                          List<HighwaySignpostLayout.Cell> cells,
                                          boolean intersectionFacingPlacement) {
        for (HighwaySignpostLayout.Cell cell : cells) {
            HighwaySignpostLayout.LocalPosition local = intersectionFacingPlacement
                    ? HighwaySignpostLayout.mapAtIntersectionEdge(incoming, cell.lateral())
                    : HighwaySignpostLayout.map(incoming, cell.lateral());
            int x = (chunkX << 4) + local.x();
            int z = (chunkZ << 4) + local.z();
            int y = HighwaySignpostLayout.worldY(cell.row());
            Block block = world.getBlockAt(x, y, z);
            // A generated custom highway board occupies one of the quartz
            // mounts. Re-population may rebuild support around it, never over it.
            if (isHighwaySignBlock(block)) continue;
            switch (cell.kind()) {
                case LOWER_IRON_TRAPDOOR -> setTrapdoor(block, TrapDoor.Half.BOTTOM);
                case UPPER_IRON_TRAPDOOR -> setTrapdoor(block, TrapDoor.Half.TOP);
                case POLISHED_TUFF_WALL -> block.setType(Material.POLISHED_TUFF_WALL, false);
                case SMOOTH_QUARTZ -> block.setType(Material.SMOOTH_QUARTZ, false);
                case POLISHED_TUFF -> block.setType(Material.POLISHED_TUFF, false);
                case DOUBLE_SMOOTH_STONE_SLAB -> setDoubleSlab(block);
            }
        }
    }

    private static void setTrapdoor(Block block, TrapDoor.Half half) {
        TrapDoor data = (TrapDoor) Material.IRON_TRAPDOOR.createBlockData();
        data.setHalf(half);
        data.setFacing(BlockFace.NORTH);
        data.setOpen(false);
        data.setPowered(false);
        block.setBlockData(data, false);
    }

    private static void setDoubleSlab(Block block) {
        Slab slab = (Slab) Material.SMOOTH_STONE_SLAB.createBlockData();
        slab.setType(Slab.Type.DOUBLE);
        block.setBlockData(slab, false);
    }

    /**
     * The road-facing sign names the highway exits to the driver's left and
     * right, rather than pointing back down the street the driver came from.
     */
    private static List<String> joiningStreetDestinationLabels(World world,
                                                                HighwayNetwork.Mask mask,
                                                                int chunkX, int chunkZ,
                                                                int incomingDirection) {
        int leftDirection = (incomingDirection + 3) & 3;
        int rightDirection = (incomingDirection + 1) & 3;
        String fallback = null;
        for (int direction = 0; direction < 4 && fallback == null; direction++) {
            if (!mask.at(chunkX + DX[direction], chunkZ + DZ[direction])) continue;
            HighwayRouteNames.Route route = HighwayRouteNames.routeAt(world, chunkX, chunkZ, direction);
            if (route != null) fallback = route.name();
        }
        if (fallback == null) fallback = "Highway";
        String left = routeNameAt(world, mask, chunkX, chunkZ, leftDirection);
        String right = routeNameAt(world, mask, chunkX, chunkZ, rightDirection);
        if (left == null) left = fallback;
        if (right == null) right = fallback;
        return List.of("← " + left, "→ " + right);
    }

    private static String routeNameAt(World world, HighwayNetwork.Mask mask,
                                      int chunkX, int chunkZ, int direction) {
        if (!mask.at(chunkX + DX[direction], chunkZ + DZ[direction])) return null;
        HighwayRouteNames.Route route = HighwayRouteNames.routeAt(world, chunkX, chunkZ, direction);
        return route == null ? null : route.name();
    }

    private static List<String> destinationLabels(World world, RoadShapes shapes,
                                                   HighwayNetwork.Mask mask,
                                                   int chunkX, int chunkZ, int incomingDirection,
                                                   boolean streetJoins) {
        List<String> highwayNames = new ArrayList<>();
        String streetName = null;
        for (int direction = 0; direction < 4; direction++) {
            int nx = chunkX + DX[direction];
            int nz = chunkZ + DZ[direction];

            if (mask.at(nx, nz)) {
                HighwayRouteNames.Route highway = HighwayRouteNames.routeAt(
                        world, chunkX, chunkZ, direction);
                if (highway != null && !highwayNames.contains(highway.name())) {
                    highwayNames.add(highway.name());
                }
            }

            if (streetName == null && shapes != null) {
                RoadType adjacent = shapes.roadTypeAt(nx, nz);
                if (adjacent != null && adjacent.name().startsWith("STREET_")) {
                    CityStreetRouteIndex index = CityStreetRouteIndex.forChunk(world, nx, nz);
                    CityStreetRouteIndex.Route route = index == null ? null
                            : index.routeAt(nx, nz, (direction + 2) & 3);
                    if (route == null) {
                        route = CityStreetRouteIndex.fallbackRouteAt(
                                world, nx, nz, (direction + 2) & 3);
                    }
                    if (route != null) streetName = route.name();
                }
            }
        }

        HighwayRouteNames.Route through = HighwayRouteNames.routeAt(
                world, chunkX, chunkZ, incomingDirection);
        String highwayName = through != null ? through.name()
                : (highwayNames.isEmpty() ? "Highway" : highwayNames.get(0));
        // The joining street is not a fictional left-turn highway branch.
        // Its through blade explicitly names the current route and points straight.
        String left = streetJoins ? "↑ Continue on " + highwayName : "← " + highwayName;
        String right;
        if (streetName != null) {
            right = streetName + " →";
        } else {
            String second = highwayNames.size() > 1 ? highwayNames.get(1) : highwayName;
            right = "→ " + second;
        }
        if (streetJoins && streetName == null) right = "ROAD →";
        return List.of(left, right);
    }

    private static boolean isHighwaySignBlock(Block block) {
        var state = CraftEngineBlocks.getCustomBlockState(block);
        return state != null
                && "metropolis:highway_sign_block".equals(state.owner().value().id().toString());
    }

    private static void removePreviousDisplays(Chunk chunk, String assembly) {
        for (Entity entity : chunk.getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (OWNER.equals(data.get(OWNER_KEY, PersistentDataType.STRING))
                    && assembly.equals(data.get(ASSEMBLY_KEY, PersistentDataType.STRING))) {
                entity.remove();
            }
        }
    }

    private static void warnOnce(Plugin plugin, String key, String message) {
        String fullKey = "metropolis:highway-sign:" + key;
        if (WARNED.add(fullKey)) plugin.getLogger().warning("[HIGHWAY-SIGNS] " + message);
    }

    private static final java.util.Set<String> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();
}
