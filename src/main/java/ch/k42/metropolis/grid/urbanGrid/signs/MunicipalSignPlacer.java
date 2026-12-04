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
import org.bukkit.Axis;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Chain;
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
 * Places seed-stable municipal signs after road painting. The post is made from real vanilla
 * world blocks (one stone-brick footing and two vertical iron-chain blocks); only the sign boards
 * use custom item models. Each board has two ordinary TextDisplay faces for readable lettering.
 * Existing terrain and non-Metropolis entities are never replaced.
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
        if (chunk == null || grid == null || !this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)
                || !this.customModelsAvailable)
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
        int baseY = surfaceY + 1;
        boolean ourPost = this.postBlocksMatch(world, x, baseY, z);
        if (!ourPost && !this.postSpaceClear(world, x, baseY, z)) return true;

        Location check = new Location(world, x + 0.5, baseY + 1.0, z + 0.5);
        for (Entity entity : world.getNearbyEntities(check, 0.45, 5.0, 0.45)) {
            if (!(entity instanceof Display)) continue;
            String owner = entity.getPersistentDataContainer().get(this.ownerKey, PersistentDataType.STRING);
            if (!OWNER_VALUE.equals(owner)) return true; // leave foreign display-based signs untouched
        }
        return false;
    }

    private boolean postBlocksMatch(World world, int x, int baseY, int z) {
        if (world.getBlockAt(x, baseY, z).getType() != Material.STONE_BRICKS
                || world.getBlockAt(x, baseY + 1, z).getType() != Material.IRON_CHAIN
                || world.getBlockAt(x, baseY + 2, z).getType() != Material.IRON_CHAIN) return false;
        org.bukkit.block.data.BlockData first = world.getBlockAt(x, baseY + 1, z).getBlockData();
        org.bukkit.block.data.BlockData second = world.getBlockAt(x, baseY + 2, z).getBlockData();
        return first instanceof Chain firstChain && second instanceof Chain secondChain
                && firstChain.getAxis() == Axis.Y && secondChain.getAxis() == Axis.Y;
    }

    private boolean postSpaceClear(World world, int x, int baseY, int z) {
        for (int y = baseY; y <= baseY + 2; y++) {
            if (!world.getBlockAt(x, y, z).isPassable()) return false;
        }
        return true;
    }

    private void placePostBlocks(World world, int x, int baseY, int z) {
        world.getBlockAt(x, baseY, z).setType(Material.STONE_BRICKS, false);
        Chain chain = (Chain) Material.IRON_CHAIN.createBlockData();
        chain.setAxis(Axis.Y);
        world.getBlockAt(x, baseY + 1, z).setBlockData(chain, false);
        world.getBlockAt(x, baseY + 2, z).setBlockData(chain, false);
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
        int expected = labels.size() * 3; // one custom-model board and two readable text faces per route
        boolean postMatches = this.postBlocksMatch(chunk.getWorld(), blockX, baseY, blockZ);
        boolean postPlaceable = this.postSpaceClear(chunk.getWorld(), blockX, baseY, blockZ);
        String revision = this.revisionSignature(labels, highway);
        boolean current = postMatches && owned.size() == expected && owned.stream().allMatch(entity ->
                revision.equals(entity.getPersistentDataContainer().get(this.revisionKey, PersistentDataType.STRING)));
        if (current) return false;
        if (!postMatches && !postPlaceable) return false; // never replace a block placed by a player or another generator

        // Remove only entities bearing this exact Metropolis assembly identity. The ordinary
        // world blocks are either already this assembly's post or an empty, verified space.
        for (Entity entity : owned) entity.remove();

        List<Entity> created = new ArrayList<>();
        boolean placedPost = false;
        try {
            Location anchor = new Location(chunk.getWorld(), blockX, baseY, blockZ);
            if (!postMatches) {
                this.placePostBlocks(chunk.getWorld(), blockX, baseY, blockZ);
                placedPost = true;
            }

            float boardCenterY = baseY + (float) this.configDouble("boardHeight", 2.45, 2.20, 3.50);
            float tallestPlate = labels.values().stream()
                    .map(label -> this.layoutText(label.name).plateHeight)
                    .max(Float::compare)
                    .orElse(0.52f);
            float bladeOffset = labels.size() > 1 ? tallestPlate / 2f + 0.03f : 0f;
            for (RouteLabel label : labels.values()) {
                float bladeY = boardCenterY + (label.axisX ? bladeOffset : -bladeOffset);
                this.spawnBoard(created, anchor, bladeY, assembly, label);
            }
            for (Entity entity : created) {
                entity.getPersistentDataContainer().set(this.revisionKey, PersistentDataType.STRING, revision);
            }
            return true;
        } catch (RuntimeException failure) {
            for (Entity entity : created) if (entity.isValid()) entity.remove();
            if (placedPost) {
                for (int y = baseY; y <= baseY + 2; y++) {
                    chunk.getWorld().getBlockAt(blockX, y, blockZ).setType(Material.AIR, false);
                }
            }
            this.plugin.getLogger().log(Level.WARNING,
                    "Could not place municipal sign assembly " + assembly + "; newly spawned entities and post blocks rolled back", failure);
            return false;
        }
    }

    /** Fingerprint names and visual settings so a repopulate refreshes only our own outdated assemblies. */
    private String revisionSignature(Map<String, RouteLabel> labels, boolean highway) {
        StringBuilder value = new StringBuilder(highway ? "highway" : "street");
        labels.values().stream().sorted(java.util.Comparator.comparing(label -> label.id))
                .forEach(label -> value.append('|').append(label.id).append('=').append(label.name));
        for (String key : List.of("font", "textColor", "textScale", "minimumPlateLength", "maximumPlateLength",
                "plateHeight", "multilinePlateHeight", "plateThickness", "boardHeight", "viewRange")) {
            value.append('|').append(key).append('=')
                    .append(this.plugin.getConfig().getString("generator.streetSigns." + key, ""));
        }
        value.append("|customModels=").append(this.customModelsAvailable);
        value.append("|assembly=real-stone-chain-post-custom-boards-two-sided-text-v3");
        return Integer.toUnsignedString(value.toString().hashCode(), 36);
    }

    // No BlockDisplay is used for the pole: its footing and both chain segments are actual
    // world blocks with native block states, collision, lighting and physics.

    private void spawnBoard(List<Entity> created, Location anchor, float bladeCenterY, String assembly,
                            RouteLabel label) {
        TextLayout text = layoutText(label.name);
        float plateWidth = text.plateWidth;
        float plateHeight = text.plateHeight;
        float plateThickness = text.plateThickness;
        float yaw = facingYaw(label.direction);
        float yRotation = (float) Math.toRadians(yaw);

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

        // Real font rendering replaces tiny concrete proxy cuboids. Two text faces point
        // in opposite directions so the same route name is readable from either side.
        this.spawnTextFaces(created, anchor, bladeCenterY, yaw, text, assembly, label);
    }

    private void spawnTextFaces(List<Entity> created, Location anchor, float centerY, float yaw,
                                TextLayout layout, String assembly, RouteLabel label) {
        String[] lines = layout.text.split("\\n", -1);
        int maxWidth = 1;
        for (String line : lines) maxWidth = Math.max(maxWidth, measurePixels(line));
        float measuredWidth = maxWidth / 16f;
        float widthFit = (layout.plateWidth - 0.24f) / Math.max(0.1f, measuredWidth);
        float heightFit = (layout.plateHeight - 0.08f) / (lines.length * 0.48f);
        float preferred = (float) this.configDouble("textScale", 0.96, 0.70, 1.25);
        float scale = Math.max(0.55f, Math.min(preferred, Math.min(widthFit, heightFit)));

        String configuredColor = this.plugin.getConfig().getString("generator.streetSigns.textColor", "#FFFFFF");
        TextColor color = TextColor.fromHexString(configuredColor == null ? "#FFFFFF" : configuredColor);
        if (color == null) color = TextColor.color(0xFFFFFF);
        String configuredFont = this.plugin.getConfig().getString("generator.streetSigns.font", "minecraft:default");
        Key font;
        try {
            font = Key.key(configuredFont == null || configuredFont.isBlank() ? "minecraft:default" : configuredFont);
        } catch (IllegalArgumentException invalidFont) {
            font = Key.key("minecraft:default");
        }
        Component component = Component.text(layout.text).color(color).font(font);

        float normalOffset = layout.plateThickness / 2f + 0.012f;
        float normalX = -(float) Math.sin(Math.toRadians(yaw));
        float normalZ = (float) Math.cos(Math.toRadians(yaw));
        for (int face = 0; face < 2; face++) {
            float side = face == 0 ? 1f : -1f;
            float faceYaw = yaw + (face == 0 ? 0f : 180f);
            Location position = new Location(anchor.getWorld(),
                    anchor.getX() + 0.5 + normalX * normalOffset * side,
                    centerY,
                    anchor.getZ() + 0.5 + normalZ * normalOffset * side);
            TextDisplay textDisplay = anchor.getWorld().spawn(position, TextDisplay.class);
            created.add(textDisplay);
            textDisplay.text(component);
            textDisplay.setAlignment(TextDisplay.TextAlignment.CENTER);
            textDisplay.setLineWidth(Math.max(1, Math.round(layout.plateWidth * 16f)));
            textDisplay.setDefaultBackground(false);
            textDisplay.setTextOpacity((byte) 255);
            textDisplay.setShadowed(true);
            textDisplay.setSeeThrough(false);
            textDisplay.setBillboard(Display.Billboard.FIXED);
            textDisplay.setRotation(faceYaw, 0f);
            textDisplay.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));
            this.configureDisplay(textDisplay, assembly, "text-" + label.id + "-face-" + face);
        }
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

    private void spawnGlyphs(List<Entity> created, Location anchor, float centerY, float yaw,
                              TextLayout layout, String assembly, RouteLabel label) {
        String[] lines = layout.text.toUpperCase(java.util.Locale.ROOT).split("\\n", -1);
        int maxColumns = 1;
        for (String line : lines) maxColumns = Math.max(maxColumns, line.length() * 6 - 1);
        int totalRows = lines.length * 7 + Math.max(0, lines.length - 1) * 2;
        float cell = Math.min((layout.plateWidth - 0.30f) / maxColumns,
                (layout.plateHeight * 0.68f) / totalRows);
        cell = Math.max(0.018f, cell);
        float totalHeight = totalRows * cell;
        float rightX = (float) Math.cos(Math.toRadians(yaw));
        float rightZ = -(float) Math.sin(Math.toRadians(yaw));
        float normalX = -(float) Math.sin(Math.toRadians(yaw));
        float normalZ = (float) Math.cos(Math.toRadians(yaw));
        float depth = Math.max(0.025f, Math.min(0.055f, layout.plateThickness * 0.45f));
        int glyphIndex = 0;

        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String line = lines[lineIndex];
            float lineWidth = (line.length() * 6 - 1) * cell;
            float left = -lineWidth / 2f;
            for (int charIndex = 0; charIndex < line.length(); charIndex++) {
                char character = line.charAt(charIndex);
                List<GlyphRect> rectangles = glyphRectangles(character);
                for (GlyphRect rectangle : rectangles) {
                    float localX = left + (charIndex * 6 + rectangle.x + rectangle.width / 2f) * cell;
                    float localY = totalHeight / 2f
                            - (lineIndex * 9 + rectangle.y + rectangle.height / 2f) * cell;
                    double worldX = anchor.getX() + 0.5 + rightX * localX + normalX * 0.085;
                    double worldZ = anchor.getZ() + 0.5 + rightZ * localX + normalZ * 0.085;
                    double worldY = centerY + localY;
                    BlockDisplay pixel = anchor.getWorld().spawn(
                            new Location(anchor.getWorld(), worldX, worldY, worldZ), BlockDisplay.class);
                    created.add(pixel);
                    pixel.setBlock(Material.WHITE_CONCRETE.createBlockData());
                    pixel.setTransformation(new Transformation(
                            new Vector3f(-rectangle.width * cell / 2f, -rectangle.height * cell / 2f, -depth / 2f),
                            new Quaternionf().rotateY((float) Math.toRadians(yaw)),
                            new Vector3f(rectangle.width * cell, rectangle.height * cell, depth),
                            new Quaternionf()));
                    this.configureDisplay(pixel, assembly, "glyph-" + label.id + "-" + glyphIndex++);
                }
            }
        }
    }

    /** Greedy rectangle decomposition keeps the voxel lettering readable without one entity per lit pixel. */
    private static List<GlyphRect> glyphRectangles(char input) {
        String[] rows = glyphRows(Character.toUpperCase(input));
        boolean[][] used = new boolean[7][5];
        List<GlyphRect> out = new ArrayList<>();
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 5; x++) {
                if (used[y][x] || rows[y].charAt(x) != '1') continue;
                int width = 1;
                while (x + width < 5 && !used[y][x + width] && rows[y].charAt(x + width) == '1') width++;
                int height = 1;
                boolean extend = true;
                while (y + height < 7 && extend) {
                    for (int xx = x; xx < x + width; xx++) {
                        if (used[y + height][xx] || rows[y + height].charAt(xx) != '1') {
                            extend = false;
                            break;
                        }
                    }
                    if (extend) height++;
                }
                for (int yy = y; yy < y + height; yy++)
                    for (int xx = x; xx < x + width; xx++) used[yy][xx] = true;
                out.add(new GlyphRect(x, y, width, height));
            }
        }
        return out;
    }

    private static int glyphRectangleCount(String value) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\n' && c != ' ') count += glyphRectangles(c).size();
        }
        return count;
    }

    private static String[] glyphRows(char c) {
        return switch (c) {
            case 'A' -> new String[]{"01110","10001","10001","11111","10001","10001","10001"};
            case 'B' -> new String[]{"11110","10001","10001","11110","10001","10001","11110"};
            case 'C' -> new String[]{"01111","10000","10000","10000","10000","10000","01111"};
            case 'D' -> new String[]{"11110","10001","10001","10001","10001","10001","11110"};
            case 'E' -> new String[]{"11111","10000","10000","11110","10000","10000","11111"};
            case 'F' -> new String[]{"11111","10000","10000","11110","10000","10000","10000"};
            case 'G' -> new String[]{"01111","10000","10000","10111","10001","10001","01111"};
            case 'H' -> new String[]{"10001","10001","10001","11111","10001","10001","10001"};
            case 'I' -> new String[]{"11111","00100","00100","00100","00100","00100","11111"};
            case 'J' -> new String[]{"00111","00010","00010","00010","10010","10010","01100"};
            case 'K' -> new String[]{"10001","10010","10100","11000","10100","10010","10001"};
            case 'L' -> new String[]{"10000","10000","10000","10000","10000","10000","11111"};
            case 'M' -> new String[]{"10001","11011","10101","10101","10001","10001","10001"};
            case 'N' -> new String[]{"10001","11001","10101","10011","10001","10001","10001"};
            case 'O' -> new String[]{"01110","10001","10001","10001","10001","10001","01110"};
            case 'P' -> new String[]{"11110","10001","10001","11110","10000","10000","10000"};
            case 'Q' -> new String[]{"01110","10001","10001","10001","10101","10010","01101"};
            case 'R' -> new String[]{"11110","10001","10001","11110","10100","10010","10001"};
            case 'S' -> new String[]{"01111","10000","10000","01110","00001","00001","11110"};
            case 'T' -> new String[]{"11111","00100","00100","00100","00100","00100","00100"};
            case 'U' -> new String[]{"10001","10001","10001","10001","10001","10001","01110"};
            case 'V' -> new String[]{"10001","10001","10001","10001","10001","01010","00100"};
            case 'W' -> new String[]{"10001","10001","10001","10101","10101","10101","01010"};
            case 'X' -> new String[]{"10001","10001","01010","00100","01010","10001","10001"};
            case 'Y' -> new String[]{"10001","10001","01010","00100","00100","00100","00100"};
            case 'Z' -> new String[]{"11111","00001","00010","00100","01000","10000","11111"};
            case '0' -> new String[]{"01110","10001","10011","10101","11001","10001","01110"};
            case '1' -> new String[]{"00100","01100","00100","00100","00100","00100","01110"};
            case '2' -> new String[]{"01110","10001","00001","00010","00100","01000","11111"};
            case '3' -> new String[]{"11110","00001","00001","01110","00001","00001","11110"};
            case '4' -> new String[]{"00010","00110","01010","10010","11111","00010","00010"};
            case '5' -> new String[]{"11111","10000","10000","11110","00001","00001","11110"};
            case '6' -> new String[]{"01110","10000","10000","11110","10001","10001","01110"};
            case '7' -> new String[]{"11111","00001","00010","00100","01000","01000","01000"};
            case '8' -> new String[]{"01110","10001","10001","01110","10001","10001","01110"};
            case '9' -> new String[]{"01110","10001","10001","01111","00001","00001","01110"};
            case ' ' -> new String[]{"00000","00000","00000","00000","00000","00000","00000"};
            case '-' -> new String[]{"00000","00000","00000","11111","00000","00000","00000"};
            case '.' -> new String[]{"00000","00000","00000","00000","00000","00100","00100"};
            case '\'' -> new String[]{"00100","00100","00010","00000","00000","00000","00000"};
            default -> new String[]{"11111","00001","00010","00100","00100","00000","00100"};
        };
    }

    private static final class GlyphRect {
        final int x, y, width, height;
        GlyphRect(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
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
        double plateHeight = this.configDouble(multiline ? "multilinePlateHeight" : "plateHeight", multiline ? 0.82 : 0.52, multiline ? 0.55 : 0.35, multiline ? 1.2 : 0.9);
        double plateThickness = this.configDouble("plateThickness", 0.12, 0.05, 0.30);
        return new TextLayout(rendered, (float) plateWidth, (float) plateHeight, (float) plateThickness, multiline);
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
        final float plateHeight;
        final float plateThickness;
        final boolean multiline;
        TextLayout(String text, float plateWidth, float plateHeight, float plateThickness, boolean multiline) {
            this.text = text;
            this.plateWidth = plateWidth;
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
