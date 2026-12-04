package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.parcel.StreetParcel;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.ResourcePackContribution;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Places seed-stable, route-owned municipal sign assemblies after the final road parcel has painted.
 *
 * The feature creates display entities only. It never writes or replaces a world block, a vanilla
 * sign, a schematic, or an entity not bearing this plugin's ownership tag.
 */
public final class MunicipalSignPlacer {
    private static final int[][] CORNER_DIRECTIONS = {
        {PieceOpenness.N, PieceOpenness.W}, // NW
        {PieceOpenness.N, PieceOpenness.E}, // NE
        {PieceOpenness.S, PieceOpenness.E}, // SE
        {PieceOpenness.S, PieceOpenness.W}  // SW
    };
    private static final int[] CORNER_X = {1, 14, 14, 1};
    private static final int[] CORNER_Z = {1, 1, 14, 14};
    private static final String OWNER_VALUE = "metropolis-municipal-sign-v1";

    private final MetropolisPlugin plugin;
    private final NamespacedKey ownerKey;
    private final NamespacedKey assemblyKey;
    private final NamespacedKey partKey;
    private final NamespacedKey revisionKey;
    private final boolean customModelsAvailable;

    public MunicipalSignPlacer(MetropolisPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.ownerKey = new NamespacedKey(plugin, "municipal_sign_owner");
        this.assemblyKey = new NamespacedKey(plugin, "municipal_sign_assembly");
        this.partKey = new NamespacedKey(plugin, "municipal_sign_part");
        this.revisionKey = new NamespacedKey(plugin, "municipal_sign_revision");
        this.customModelsAvailable = ResourcePackContribution.isRegistered();
    }

    /** Called once after the road chunk's populate and postPopulate passes have both completed. */
    public int populate(Chunk chunk, UrbanGrid grid) {
        if (chunk == null || grid == null || !this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true))
            return 0;
        World world = chunk.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) return 0;

        int chunkX = chunk.getX(), chunkZ = chunk.getZ();
        var shapes = grid.roadShapes();
        if (shapes == null) return 0;
        RoadType piece = shapes.roadTypeAt(chunkX, chunkZ);
        if (piece == null) return 0;
        boolean highway = piece.name().startsWith("HIGHWAY_");
        boolean street = piece.name().startsWith("STREET_");
        if (!highway && !street) return 0;

        int open = PieceOpenness.sides(piece);
        if (Integer.bitCount(open) < 1) return 0;
        boolean junction = Integer.bitCount(open) >= 3;
        boolean corner = hasPerpendicularPair(open);
        boolean deadEnd = Integer.bitCount(open) == 1;
        if (!junction && !corner && !deadEnd) return 0;

        List<SignPlan> plans = new ArrayList<>();
        if (deadEnd) {
            int direction = 1 << Integer.numberOfTrailingZeros(open);
            Map<String, RouteLabel> labels = new LinkedHashMap<>();
            RouteLabel label = route(world, chunkX, chunkZ, direction, highway);
            if (label != null) labels.put(label.id, label);
            if (!labels.isEmpty()) {
                int cornerIndex = deadEndCorner(direction);
                plans.add(new SignPlan(cornerIndex, labels));
            }
        } else {
            for (int cornerIndex = 0; cornerIndex < CORNER_DIRECTIONS.length; cornerIndex++) {
                int[] pair = CORNER_DIRECTIONS[cornerIndex];
                if ((open & pair[0]) == 0 || (open & pair[1]) == 0) continue;
                Map<String, RouteLabel> labels = new LinkedHashMap<>();
                for (int direction : pair) {
                    RouteLabel label = route(world, chunkX, chunkZ, direction, highway);
                    if (label != null) labels.putIfAbsent(label.id, label);
                }
                if (!labels.isEmpty()) plans.add(new SignPlan(cornerIndex, labels));
            }
        }

        int placed = 0;
        for (SignPlan plan : plans) {
            int localX = CORNER_X[plan.corner];
            int localZ = CORNER_Z[plan.corner];
            int blockX = (chunkX << 4) + localX;
            int blockZ = (chunkZ << 4) + localZ;
            int surfaceY = findRoadSurface(chunk, localX, localZ);
            if (surfaceY == Integer.MIN_VALUE || hasExistingSignOrObstruction(world, blockX, surfaceY, blockZ))
                continue;

            String assembly = world.getUID() + ":" + (highway ? "highway" : "street") + ":"
                    + chunkX + ":" + chunkZ + ":" + plan.corner;
            if (this.ensureAssembly(chunk, assembly, blockX, surfaceY + 1, blockZ, plan.labels, highway)) placed++;
        }
        return placed;
    }

    private RouteLabel route(World world, int x, int z, int direction, boolean highway) {
        if (highway) {
            HighwayRouteNames.Route route = HighwayRouteNames.routeAt(world, x, z, directionIndex(direction));
            if (route == null) return null;
            return new RouteLabel(route.id(), route.name(), direction == PieceOpenness.E || direction == PieceOpenness.W, direction);
        }
        CityStreetRouteIndex index = CityStreetRouteIndex.forChunk(world, x, z);
        if (index == null) return null;
        CityStreetRouteIndex.Route route = index.routeAt(x, z, directionIndex(direction));
        if (route == null) return null;
        return new RouteLabel(route.id(), route.name(), route.axis() == CityStreetRouteIndex.Axis.X, direction);
    }

    private static int directionIndex(int side) {
        return switch (side) {
            case PieceOpenness.N -> CityStreetRouteIndex.NORTH;
            case PieceOpenness.E -> CityStreetRouteIndex.EAST;
            case PieceOpenness.S -> CityStreetRouteIndex.SOUTH;
            case PieceOpenness.W -> CityStreetRouteIndex.WEST;
            default -> -1;
        };
    }

    private static boolean hasPerpendicularPair(int mask) {
        return ((mask & (PieceOpenness.N | PieceOpenness.E)) == (PieceOpenness.N | PieceOpenness.E))
                || ((mask & (PieceOpenness.E | PieceOpenness.S)) == (PieceOpenness.E | PieceOpenness.S))
                || ((mask & (PieceOpenness.S | PieceOpenness.W)) == (PieceOpenness.S | PieceOpenness.W))
                || ((mask & (PieceOpenness.W | PieceOpenness.N)) == (PieceOpenness.W | PieceOpenness.N));
    }

    private static int deadEndCorner(int direction) {
        return switch (direction) {
            case PieceOpenness.N -> 0;
            case PieceOpenness.E -> 1;
            case PieceOpenness.S -> 2;
            case PieceOpenness.W -> 3;
            default -> 0;
        };
    }

    private static int findRoadSurface(Chunk chunk, int localX, int localZ) {
        int reference = StreetParcel.ROAD_SURFACE_Y;
        for (int y = reference + 3; y >= reference - 3; y--) {
            Block support = chunk.getBlock(localX, y, localZ);
            Block above = chunk.getBlock(localX, y + 1, localZ);
            Block above2 = chunk.getBlock(localX, y + 2, localZ);
            if (support.getType().isSolid() && above.isPassable() && above2.isPassable()) return y;
        }
        return Integer.MIN_VALUE;
    }

    private boolean hasExistingSignOrObstruction(World world, int x, int surfaceY, int z) {
        for (int y = surfaceY + 1; y <= surfaceY + 3; y++) {
            Material material = world.getBlockAt(x, y, z).getType();
            String name = material.name();
            if (name.endsWith("_SIGN") || name.endsWith("_WALL_SIGN")
                    || name.endsWith("_HANGING_SIGN") || name.endsWith("_WALL_HANGING_SIGN"))
                return true;
        }
        Location check = new Location(world, x + 0.5, surfaceY + 1.0, z + 0.5);
        for (Entity entity : world.getNearbyEntities(check, 0.30, 3.0, 0.30)) {
            if (!(entity instanceof Display) && !(entity instanceof ArmorStand)) continue;
            String owner = entity.getPersistentDataContainer().get(this.ownerKey, PersistentDataType.STRING);
            if (!OWNER_VALUE.equals(owner)) return true; // leave all foreign display/armor-stand sign systems untouched
        }
        return false;
    }

    private boolean ensureAssembly(Chunk chunk, String assembly, int blockX, int baseY, int blockZ,
                                   Map<String, RouteLabel> labels, boolean highway) {
        List<Entity> owned = new ArrayList<>();
        for (Entity entity : chunk.getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))
                    && assembly.equals(data.get(this.assemblyKey, PersistentDataType.STRING))) {
                owned.add(entity);
            }
        }
        int expected = 4 + labels.size() * 2; // stone base + two chain blocks + clamp + plate and one face per blade
        String revision = this.revisionSignature(labels, highway);
        boolean current = owned.size() == expected && owned.stream().allMatch(entity ->
                revision.equals(entity.getPersistentDataContainer().get(this.revisionKey, PersistentDataType.STRING)));
        if (current) return false;
        // A prior interrupted or older assembly is replaced only when every entity carries Metropolis' exact assembly key.
        for (Entity entity : owned) entity.remove();

        List<Entity> created = new ArrayList<>();
        try {
            Location anchor = new Location(chunk.getWorld(), blockX, baseY, blockZ);
            this.spawnPole(created, anchor, assembly);
            this.spawnClamp(created, anchor, assembly);

            float boardCenterY = baseY + (float) this.configDouble("boardHeight", 1.35, 1.1, 1.8);
            for (RouteLabel label : labels.values()) {
                this.spawnBoard(created, anchor, boardCenterY, assembly, label, highway);
            }
            for (Entity entity : created) {
                entity.getPersistentDataContainer().set(this.revisionKey, PersistentDataType.STRING, revision);
            }
            return true;
        } catch (RuntimeException failure) {
            for (Entity entity : created) if (entity.isValid()) entity.remove();
            this.plugin.getLogger().log(Level.WARNING,
                    "Could not place municipal sign assembly " + assembly + "; newly spawned Metropolis entities rolled back", failure);
            return false;
        }
    }

    /** Fingerprint names and visual settings so a repopulate refreshes only our own outdated assemblies. */
    private String revisionSignature(Map<String, RouteLabel> labels, boolean highway) {
        StringBuilder value = new StringBuilder(highway ? "highway" : "street");
        labels.values().stream().sorted(java.util.Comparator.comparing(label -> label.id))
                .forEach(label -> value.append('|').append(label.id).append('=').append(label.name));
        for (String key : List.of("font", "textColor", "textScale", "minimumPlateLength", "maximumPlateLength",
                "plateHeight", "multilinePlateHeight", "plateThickness", "poleHeight", "boardHeight", "viewRange")) {
            value.append('|').append(key).append('=')
                    .append(this.plugin.getConfig().getString("generator.streetSigns." + key, ""));
        }
        value.append("|customModels=").append(this.customModelsAvailable);
        value.append("|assembly=stacked-two-blade-one-face-v2");
        return Integer.toUnsignedString(value.toString().hashCode(), 36);
    }

    private void spawnPole(List<Entity> created, Location base, String assembly) {
        // The sketch's footing is a broad stone half-slab, followed by two
        // distinct chain blocks. Keep these as block geometry rather than a
        // stretched iron rod or a custom item silhouette.
        BlockDisplay footing = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(footing);
        footing.setBlock(Material.STONE_SLAB.createBlockData());
        footing.setTransformation(new Transformation(
                new Vector3f(0.125f, 0f, 0.125f), new Quaternionf(),
                new Vector3f(0.75f, 0.5f, 0.75f), new Quaternionf()));
        this.configureDisplay(footing, assembly, "stone-footing");

        for (int segment = 0; segment < 2; segment++) {
            Location chainLocation = base.clone().add(0.0, 0.5 + segment, 0.0);
            BlockDisplay chain = base.getWorld().spawn(chainLocation, BlockDisplay.class);
            created.add(chain);
            chain.setBlock(Material.IRON_CHAIN.createBlockData());
            chain.setTransformation(new Transformation(
                    new Vector3f(0.375f, 0f, 0.375f), new Quaternionf(),
                    new Vector3f(0.25f, 1f, 0.25f), new Quaternionf()));
            this.configureDisplay(chain, assembly, "chain-" + segment);
        }
    }

    private void spawnClamp(List<Entity> created, Location base, String assembly) {
        BlockDisplay clamp = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(clamp);
        clamp.setBlock(Material.BLACKSTONE.createBlockData());
        clamp.setTransformation(new Transformation(
                new Vector3f(0.25f, (float) this.configDouble("boardHeight", 1.35, 1.1, 1.8) - 0.06f, 0.25f), new Quaternionf(),
                new Vector3f(0.5f, 0.12f, 0.5f), new Quaternionf()));
        this.configureDisplay(clamp, assembly, "clamp");
    }

    private void spawnBoard(List<Entity> created, Location anchor, float centerY, String assembly,
                            RouteLabel label, boolean highway) {
        TextLayout text = layoutText(label.name);
        float plateWidth = text.plateWidth;
        float plateHeight = text.plateHeight;
        float plateThickness = text.plateThickness;
        // Each route gets one blade. X-running streets use the north/south
        // blade; Z-running streets use the east/west blade. Stack the two
        // blades vertically so they do not intersect into an X at the post.
        float bladeCenterY = centerY + (label.axisX ? 0.50f : -0.50f);
        float yaw = facingYaw(label.direction);
        float yRotation = (float) Math.toRadians(yaw);

        if (this.customModelsAvailable) {
            ItemDisplay board = anchor.getWorld().spawn(
                    new Location(anchor.getWorld(), anchor.getX() + 0.5, bladeCenterY, anchor.getZ() + 0.5),
                    ItemDisplay.class);
            created.add(board);
            ItemStack stack = new ItemStack(Material.PAPER);
            ItemMeta meta = stack.getItemMeta();
            meta.setItemModel(new NamespacedKey(this.plugin, "street_sign_board"));
            stack.setItemMeta(meta);
            board.setItemStack(stack);
            board.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            board.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf().rotateY(yRotation),
                    new Vector3f(plateWidth, plateHeight * (16f / 6f), plateThickness * 8f), new Quaternionf()));
            board.setBillboard(Display.Billboard.FIXED);
            this.configureDisplay(board, assembly, "plate-" + label.id);
        } else {
            BlockDisplay board = anchor.getWorld().spawn(
                    new Location(anchor.getWorld(), anchor.getX() + 0.5, bladeCenterY, anchor.getZ() + 0.5),
                    BlockDisplay.class);
            created.add(board);
            board.setBlock(Material.GREEN_CONCRETE.createBlockData());
            Vector3f translation = label.axisX
                    ? new Vector3f(-plateThickness / 2f, -plateHeight / 2f, -plateWidth / 2f)
                    : new Vector3f(-plateWidth / 2f, -plateHeight / 2f, -plateThickness / 2f);
            Vector3f scale = label.axisX
                    ? new Vector3f(plateThickness, plateHeight, plateWidth)
                    : new Vector3f(plateWidth, plateHeight, plateThickness);
            board.setTransformation(new Transformation(translation, new Quaternionf(), scale, new Quaternionf()));
            board.setBillboard(Display.Billboard.FIXED);
            this.configureDisplay(board, assembly, "plate-" + label.id);
        }

        float fontScale = text.fontScale;
        float normalX = -(float) Math.sin(yRotation);
        float normalZ = (float) Math.cos(yRotation);
        float facingX = normalX * 0.08f;
        float facingZ = normalZ * 0.08f;
        // One intentional reading face per blade; no duplicate lettering on
        // the reverse side to make each blade look like two opposed signs.
        this.spawnText(created, anchor, bladeCenterY, facingX, facingZ, yaw, text, fontScale, assembly, label, "face");
    }

    private static float facingYaw(int direction) {
        // Face approaching traffic: an eastbound route is read from its west
        // side, a southbound route from its north side, and so on.
        return switch (direction) {
            case PieceOpenness.N -> 0f;
            case PieceOpenness.E -> 90f;
            case PieceOpenness.S -> 180f;
            case PieceOpenness.W -> 270f;
            default -> 0f;
        };
    }

    private void spawnText(List<Entity> created, Location anchor, float centerY, float offsetX, float offsetZ,
                           float yaw, TextLayout text, float scale, String assembly, RouteLabel label, String side) {
        TextDisplay display = anchor.getWorld().spawn(
                new Location(anchor.getWorld(), anchor.getX() + 0.5 + offsetX, centerY, anchor.getZ() + 0.5 + offsetZ),
                TextDisplay.class);
        created.add(display);
        display.text(this.component(text.text));
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(yaw, 0f);
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setLineWidth(2048);
        display.setDefaultBackground(false);
        display.setTextOpacity((byte) 255);
        display.setSeeThrough(false);
        display.setShadowed(false);
        display.setTransformation(new Transformation(
                new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));
        display.setDisplayWidth(text.plateWidth);
        display.setDisplayHeight(text.plateHeight);
        this.configureDisplay(display, assembly, "text-" + label.id + "-" + side);
    }

    private Component component(String text) {
        TextColor color;
        try {
            color = TextColor.fromHexString(this.plugin.getConfig().getString(
                    "generator.streetSigns.textColor", "#FFFFFF"));
        } catch (IllegalArgumentException | NullPointerException invalidColor) {
            color = TextColor.color(0xFFFFFF);
        }
        if (color == null) color = TextColor.color(0xFFFFFF);
        Component component = Component.text(text, color);
        String font = this.plugin.getConfig().getString("generator.streetSigns.font", "minecraft:default");
        try {
            component = component.font(Key.key(font));
        } catch (IllegalArgumentException invalidFont) {
            this.plugin.getLogger().warning("Invalid street-sign font '" + font + "'; using minecraft:default");
            component = component.font(Key.key("minecraft:default"));
        }
        return component;
    }

    private void configureDisplay(Display display, String assembly, String part) {
        display.setBillboard(Display.Billboard.FIXED);
        display.setPersistent(true);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setViewRange((float) this.configDouble("viewRange", 1.0, 0.3, 3.0));
        PersistentDataContainer data = display.getPersistentDataContainer();
        data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        data.set(this.assemblyKey, PersistentDataType.STRING, assembly);
        data.set(this.partKey, PersistentDataType.STRING, part);
    }

    private TextLayout layoutText(String value) {
        String text = value.trim().replace('\n', ' ').replace('\r', ' ');
        if (text.isEmpty()) text = "Unnamed Road";
        double maxPlate = this.configDouble("maximumPlateLength", 5.8, 2.0, 10.0);
        double minPlate = this.configDouble("minimumPlateLength", 1.6, 1.0, 4.0);
        double preferredScale = this.configDouble("textScale", 0.86, 0.55, 1.25);
        int widthPixels = measurePixels(text);
        double naturalWidth = widthPixels / 16.0 * preferredScale;
        boolean multiline = naturalWidth + 0.45 > maxPlate && text.contains(" ");
        String rendered = text;
        double lineWidthPixels = widthPixels;
        if (multiline) {
            String[] split = splitAtBestSpace(text);
            rendered = split[0] + "\n" + split[1];
            lineWidthPixels = Math.max(measurePixels(split[0]), measurePixels(split[1]));
        }
        double natural = lineWidthPixels / 16.0 * preferredScale;
        double plateWidth = Math.max(minPlate, Math.min(maxPlate, natural + 0.45));
        double fitScale = (plateWidth - 0.32) * 16.0 / Math.max(1.0, lineWidthPixels);
        double fontScale = Math.max(0.60, Math.min(preferredScale, fitScale));
        double plateHeight = this.configDouble(multiline ? "multilinePlateHeight" : "plateHeight", multiline ? 0.82 : 0.52, multiline ? 0.55 : 0.35, multiline ? 1.2 : 0.9);
        double plateThickness = this.configDouble("plateThickness", 0.12, 0.05, 0.30);
        return new TextLayout(rendered, (float) plateWidth, (float) fontScale, (float) plateHeight, (float) plateThickness, multiline);
    }

    private static String[] splitAtBestSpace(String text) {
        String[] words = text.split("\\s+");
        if (words.length < 2) return new String[]{text, ""};
        String bestA = words[0], bestB = String.join(" ", java.util.Arrays.copyOfRange(words, 1, words.length));
        int bestDifference = Math.abs(measurePixels(bestA) - measurePixels(bestB));
        StringBuilder left = new StringBuilder();
        for (int i = 1; i < words.length; i++) {
            if (i > 1) left.append(' ');
            left.append(words[i - 1]);
            String a = left.toString();
            String b = String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length));
            int difference = Math.abs(measurePixels(a) - measurePixels(b));
            if (difference < bestDifference) {
                bestDifference = difference;
                bestA = a;
                bestB = b;
            }
        }
        return new String[]{bestA, bestB};
    }

    private static int measurePixels(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') width += 4;
            else if ("ilI!|.,':;".indexOf(c) >= 0) width += 2;
            else if ("frt()[]{}-".indexOf(c) >= 0) width += 4;
            else if ("MW@%&".indexOf(c) >= 0) width += 7;
            else width += 5;
            if (i + 1 < text.length()) width += 1;
        }
        return width;
    }

    private static final class TextLayout {
        final String text;
        final float plateWidth;
        final float fontScale;
        final float plateHeight;
        final float plateThickness;
        final boolean multiline;
        TextLayout(String text, float plateWidth, float fontScale, float plateHeight, float plateThickness, boolean multiline) {
            this.text = text;
            this.plateWidth = plateWidth;
            this.fontScale = fontScale;
            this.plateHeight = plateHeight;
            this.plateThickness = plateThickness;
            this.multiline = multiline;
        }
    }

    private static final class RouteLabel {
        final String id;
        final String name;
        final boolean axisX;
        final int direction;
        RouteLabel(String id, String name, boolean axisX, int direction) {
            this.id = id;
            this.name = name;
            this.axisX = axisX;
            this.direction = direction;
        }
    }

    private static final class SignPlan {
        final int corner;
        final Map<String, RouteLabel> labels;
        SignPlan(int corner, Map<String, RouteLabel> labels) {
            this.corner = corner;
            this.labels = labels;
        }
    }

    private double configDouble(String key, double fallback, double min, double max) {
        double value = this.plugin.getConfig().getDouble("generator.streetSigns." + key, fallback);
        return !Double.isFinite(value) ? fallback : Math.max(min, Math.min(max, value));
    }
}
