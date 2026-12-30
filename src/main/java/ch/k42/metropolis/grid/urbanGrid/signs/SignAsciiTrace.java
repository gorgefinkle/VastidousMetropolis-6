package ch.k42.metropolis.grid.urbanGrid.signs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Projects sign placements into a coordinate-aligned layer in the existing
 * UrbanGrid tile ASCII file. The legend is deliberately short: the map carries
 * the spatial information and the legend gives each marker its exact blocks,
 * face, served approach, style and displayed text.
 */
public final class SignAsciiTrace {
    private static final Object FILE_LOCK = new Object();
    private static final String SIGNAGE_MAP_HEADER =
            "---- SIGNAGE MAP (same X/Z coordinates as parcel map): ----";
    private static final String SIGNAGE_LEGEND_HEADER =
            "---- SIGNAGE LEGEND (edit-friendly reference): ----";
    private static final String USER_EDITS_BEGIN =
            "---- USER SIGNAGE EDITS BEGIN (preserved on tile rewrites) ----";
    private static final String USER_EDITS_END =
            "---- USER SIGNAGE EDITS END ----";
    private static final String LEGACY_SIGN_SECTION =
            "---- sign placement trace (same tile as road map): ----";
    private static final int SIGN_CELL_WIDTH = 20;
    private static final int MAX_MARKERS_PER_CELL = 3;
    private static final Map<TileKey, TileRecords> TILES = new HashMap<>();
    private static final Map<String, Pattern> TUPLE_PATTERNS = new ConcurrentHashMap<>();

    private SignAsciiTrace() { }

    /**
     * Accepts the existing placement event stream, but writes only concise,
     * spatially useful sign records. Timestamped event spam is intentionally
     * not copied into the tile file.
     */
    public static void record(Plugin plugin, World world, int chunkX, int chunkZ,
                              String event, String details) {
        if (plugin == null || world == null || event == null) return;
        SignObservation observation = observe(event, details == null ? "" : details);
        if (observation == null) return;

        int anchorChunkX = Math.floorDiv(observation.anchorX(), 16);
        int anchorChunkZ = Math.floorDiv(observation.anchorZ(), 16);
        int tileX = Math.floorDiv(anchorChunkX, 64) * 64;
        int tileZ = Math.floorDiv(anchorChunkZ, 64) * 64;
        TileKey key = new TileKey(tileX, tileZ);
        Path file = tileFile(plugin, tileX, tileZ);

        synchronized (FILE_LOCK) {
            try {
                TileRecords records = TILES.computeIfAbsent(key, ignored -> new TileRecords());
                records.upsert(observation);
                if (Files.exists(file) && Files.size(file) > 0L) {
                    String previous = read(file);
                    String base = stripGeneratedSections(previous);
                    String notes = extractUserEdits(previous);
                    writeRendered(file, base, tileX, tileZ, records, notes);
                } else {
                    String placeholder = "METROPOLIS TILE ASCII DIAGNOSTICS -- tile root=("
                            + tileX + "," + tileZ + ")" + System.lineSeparator()
                            + "ROAD MAP PENDING: the parcel grid will be included when the tile ASCII map is dumped."
                            + System.lineSeparator();
                    writeRendered(file, placeholder, tileX, tileZ, records, defaultUserEdits());
                }
            } catch (IOException | SecurityException failure) {
                warn(plugin, file, failure);
            }
        }
    }

    /**
     * Writes the parcel map while retaining structured sign placements and the
     * user's editable notes. Sign entries may arrive before or after this
     * asynchronous map write; both paths use the same file lock.
     */
    public static void writeTileMap(Plugin plugin, int tileX, int tileZ, String map) {
        if (plugin == null || map == null) return;
        Path file = tileFile(plugin, tileX, tileZ);
        synchronized (FILE_LOCK) {
            try {
                Files.createDirectories(file.getParent());
                String previous = Files.exists(file) ? read(file) : "";
                String notes = extractUserEdits(previous);
                TileRecords records = TILES.computeIfAbsent(new TileKey(tileX, tileZ),
                        ignored -> new TileRecords());
                writeRendered(file, map, tileX, tileZ, records, notes);
            } catch (IOException | SecurityException failure) {
                warn(plugin, file, failure);
            }
        }
    }

    private static void writeRendered(Path file, String baseMap,
                                      int tileX, int tileZ,
                                      TileRecords records, String userEdits) throws IOException {
        Files.createDirectories(file.getParent());
        StringBuilder combined = new StringBuilder(Math.max(1024, baseMap.length() + 4096));
        combined.append(stripGeneratedSections(baseMap).stripTrailing()).append('\n');
        appendSignageMap(combined, tileX, tileZ, records);
        appendSignageLegend(combined, tileX, tileZ, records);
        combined.append('\n').append(USER_EDITS_BEGIN).append('\n');
        combined.append(userEdits == null ? defaultUserEdits() : userEdits);
        if (!userEditsEndsWithNewline(userEdits)) combined.append('\n');
        combined.append(USER_EDITS_END).append('\n');
        Files.write(file, combined.toString().getBytes(StandardCharsets.US_ASCII),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    private static void appendSignageMap(StringBuilder out, int tileX, int tileZ,
                                         TileRecords records) {
        Map<Integer, List<MutableSign>> byCell = new HashMap<>();
        for (MutableSign sign : records.signs.values()) {
            int chunkX = Math.floorDiv(sign.anchorX, 16);
            int chunkZ = Math.floorDiv(sign.anchorZ, 16);
            int localX = chunkX - tileX;
            int localZ = chunkZ - tileZ;
            if (localX < 0 || localX >= 64 || localZ < 0 || localZ >= 64) continue;
            int cell = localZ * 64 + localX;
            byCell.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(sign);
        }
        for (List<MutableSign> cellSigns : byCell.values()) {
            cellSigns.sort(Comparator.comparingInt(sign -> sign.id));
        }

        out.append('\n').append(SIGNAGE_MAP_HEADER).append('\n');
        out.append("Each marker is drawn in the chunk containing its physical post/mount; IDs and exact block coordinates are in the legend.\n");
        out.append("     ");
        for (int localX = 0; localX < 64; localX++) {
            out.append(padCell(Integer.toString(localX), SIGN_CELL_WIDTH));
        }
        out.append('\n');
        for (int localZ = 0; localZ < 64; localZ++) {
            out.append(String.format(Locale.ROOT, "%3d  ", localZ));
            for (int localX = 0; localX < 64; localX++) {
                List<MutableSign> cellSigns = byCell.get(localZ * 64 + localX);
                out.append(renderCellMarkers(cellSigns));
            }
            out.append('\n');
        }
    }

    private static String renderCellMarkers(List<MutableSign> signs) {
        if (signs == null || signs.isEmpty()) return padCell("", SIGN_CELL_WIDTH);
        StringBuilder cell = new StringBuilder(SIGN_CELL_WIDTH);
        int rendered = Math.min(signs.size(), MAX_MARKERS_PER_CELL);
        for (int i = 0; i < rendered; i++) {
            MutableSign sign = signs.get(i);
            cell.append(markerFacing(sign.facing))
                    .append(markerType(sign))
                    .append(markerId(sign.id))
                    .append(markerStatus(sign.status));
        }
        if (signs.size() > rendered) cell.append('+');
        if (cell.length() > SIGN_CELL_WIDTH) cell.setLength(SIGN_CELL_WIDTH);
        return padCell(cell.toString(), SIGN_CELL_WIDTH);
    }

    private static void appendSignageLegend(StringBuilder out, int tileX, int tileZ,
                                             TileRecords records) {
        out.append('\n').append(SIGNAGE_LEGEND_HEADER).append('\n');
        out.append("Map key: ^ north, > east, v south, < west, | both N/S faces, - both E/W faces; H full highway, L half-left, R half-right, N street-name, S STOP.\n");
        out.append("A ? after an ID is queued/unverified; ! is rejected. A + means more than three signs share that chunk cell.\n");
        out.append("The marker is at the post/mount chunk. Exact post/mount and board block coordinates are listed here.\n");
        out.append("ID | status | chunk | post/mount block | board block(s) | face | served approach | type/style | displayed text (line1 / line2)\n");

        List<MutableSign> ordered = new ArrayList<>(records.signs.values());
        ordered.sort(Comparator
                .comparingInt((MutableSign sign) -> Math.floorDiv(sign.anchorZ, 16))
                .thenComparingInt(sign -> Math.floorDiv(sign.anchorX, 16))
                .thenComparingInt(sign -> sign.id));
        int shown = 0;
        for (MutableSign sign : ordered) {
            int chunkX = Math.floorDiv(sign.anchorX, 16);
            int chunkZ = Math.floorDiv(sign.anchorZ, 16);
            if (Math.floorDiv(chunkX, 64) * 64 != tileX
                    || Math.floorDiv(chunkZ, 64) * 64 != tileZ) continue;
            String chunk = "(" + chunkX + "," + chunkZ + ")";
            String post = coordinate(sign.anchorX, sign.anchorY, sign.anchorZ);
            String board = sign.boardBlocks.isEmpty() ? "-" : String.join(";", sign.boardBlocks);
            out.append(markerType(sign)).append(markerId(sign.id)).append(" | ")
                    .append(ascii(sign.status)).append(" | ")
                    .append(chunk).append(" | ")
                    .append(post).append(" | ")
                    .append(board).append(" | ")
                    .append(ascii(defaultDash(sign.facing))).append(" | ")
                    .append(ascii(defaultDash(sign.approach))).append(" | ")
                    .append(ascii(defaultDash(sign.style))).append(" | ")
                    .append(ascii(defaultDash(sign.text))).append('\n');
            shown++;
        }
        if (shown == 0) out.append("No sign placements recorded for this tile yet.\n");
    }

    private static SignObservation observe(String event, String details) {
        if (event.startsWith("HIGHWAY_SIGN_") || event.equals("HIGHWAY_PLACED")
                || event.startsWith("HIGHWAY_WAITING_")) {
            int[] mount = tuple(details, "mount");
            int[] board = firstTuple(details, "board", "block", "at");
            int[] anchor = mount != null ? mount : board;
            if (anchor == null) return null;
            String facing = firstNonBlank(field(details, "facing"),
                    field(details, "face"), field(details, "wantedFacing"));
            String incoming = field(details, "incomingTravel");
            String role = field(details, "role");
            String approach = joinNonBlank(" / ", incoming, role);
            String text = firstNonBlank(field(details, "route"), field(details, "text"));
            String style = field(details, "signStyle");
            String key = "H:" + anchor[0] + ":" + anchor[1] + ":" + anchor[2];
            return new SignObservation(key, 'H', anchor, board, facing, approach,
                    style, text, statusFor(event));
        }

        if (event.equals("STREET_NAME_POST_INTENT") || event.equals("STREET_NAME_PLACED")
                || event.equals("STREET_NAME_REJECTED")) {
            int[] post = event.equals("STREET_NAME_POST_INTENT")
                    ? tuple(details, "support") : null;
            int[] board = firstTuple(details, "block", "board");
            int[] anchor = post != null ? post : board;
            if (anchor == null) return null;
            String axis = field(details, "axis");
            String facing = firstNonBlank(field(details, "facing"),
                    "X".equalsIgnoreCase(axis) ? "N/S" : "Z".equalsIgnoreCase(axis) ? "E/W" : null);
            String approach = field(details, "routeDirection");
            String text = event.equals("STREET_NAME_POST_INTENT") ? null : field(details, "route");
            String key = "R:" + anchor[0] + ":" + anchor[2];
            return new SignObservation(key, 'R', anchor, board, facing, approach,
                    "STREET", text, statusFor(event));
        }

        if (event.startsWith("STOP_") && isSpatialStopEvent(event)) {
            int[] board = tuple(details, "board");
            int[] anchor = firstTuple(details, "support", "post", "board", "block");
            if (anchor == null) anchor = board;
            if (anchor == null) return null;
            if (board == null) board = anchor;
            String facing = firstNonBlank(field(details, "textFacing"),
                    field(details, "traffic"), field(details, "modelFacing"));
            String approach = field(details, "traffic");
            String text = firstNonBlank(field(details, "text"), "STOP");
            String style = "cutout=true".equalsIgnoreCase(field(details, "cutout"))
                    ? "CUTOUT" : "STOP";
            String key = "S:" + board[0] + ":" + board[1] + ":" + board[2];
            return new SignObservation(key, 'S', anchor, board, facing, approach,
                    style, text, statusFor(event));
        }
        return null;
    }

    private static boolean isSpatialStopEvent(String event) {
        return event.equals("STOP_CANDIDATE") || event.equals("STOP_ATTEMPT")
                || event.equals("STOP_PLACED") || event.equals("STOP_REPAIRED")
                || event.equals("STOP_REJECTED") || event.startsWith("STOP_CUTOUT_");
    }

    private static String statusFor(String event) {
        if (event.endsWith("_PLACED")) return "PLACED";
        if (event.endsWith("_REPAIRED")) return "REPAIRED";
        if (event.endsWith("_REJECTED")) return "REJECTED";
        if (event.contains("WAITING") || event.contains("INCOMPLETE")) return "WAITING";
        if (event.contains("QUEUED") || event.contains("DEPENDENCY_READY")) return "QUEUED";
        if (event.contains("ATTEMPT") || event.contains("CANDIDATE")
                || event.contains("INTENT")) return "INTENT";
        if (event.endsWith("_TEXT_PENDING")) return "TEXT_PENDING";
        return "RECORDED";
    }

    private static int[] firstTuple(String details, String... keys) {
        for (String key : keys) {
            int[] value = tuple(details, key);
            if (value != null) return value;
        }
        return null;
    }

    private static int[] tuple(String details, String key) {
        Pattern pattern = TUPLE_PATTERNS.computeIfAbsent(key,
                value -> Pattern.compile("\\b" + Pattern.quote(value)
                        + "=\\((-?\\d+),\\s*(-?\\d+),\\s*(-?\\d+)\\)"));
        Matcher matcher = pattern.matcher(details);
        if (!matcher.find()) return null;
        try {
            return new int[] {
                    Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3))
            };
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Reads one key/value field up to the next diagnostic key, preserving spaces and line breaks. */
    private static String field(String details, String key) {
        String token = key + "=";
        int start = details.indexOf(token);
        if (start < 0) return null;
        start += token.length();
        Matcher next = Pattern.compile("\\s+[A-Za-z][A-Za-z0-9_-]*=").matcher(details);
        next.region(start, details.length());
        int end = next.find() ? next.start() : details.length();
        String value = details.substring(start, end).trim();
        return value.isEmpty() ? null : value;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }

    private static String joinNonBlank(String separator, String... values) {
        List<String> parts = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) parts.add(value.trim());
        }
        return parts.isEmpty() ? null : String.join(separator, parts);
    }

    private static String markerFacing(String facing) {
        if (facing == null) return "?";
        return switch (facing.trim().toUpperCase(Locale.ROOT)) {
            case "N", "NORTH" -> "^";
            case "E", "EAST" -> ">";
            case "S", "SOUTH" -> "v";
            case "W", "WEST" -> "<";
            case "N/S", "NS", "X" -> "|";
            case "E/W", "EW", "Z" -> "-";
            default -> "?";
        };
    }

    private static char markerType(MutableSign sign) {
        if (sign.type == 'H') {
            return switch (sign.style == null ? "FULL" : sign.style.toUpperCase(Locale.ROOT)) {
                case "HALF-LEFT" -> 'L';
                case "HALF-RIGHT" -> 'R';
                default -> 'H';
            };
        }
        return sign.type == 'R' ? 'N' : sign.type;
    }

    private static String markerStatus(String status) {
        if (status == null) return "?";
        return switch (status) {
            case "PLACED", "REPAIRED" -> "";
            case "REJECTED" -> "!";
            default -> "?";
        };
    }

    private static String markerId(int id) {
        String value = Integer.toString(Math.max(0, id), 36).toUpperCase(Locale.ROOT);
        if (value.length() >= 3) return value.substring(value.length() - 3);
        return "0".repeat(3 - value.length()) + value;
    }

    private static String coordinate(int x, int y, int z) {
        return "(" + x + "," + y + "," + z + ")";
    }

    private static String defaultDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static String padCell(String value, int width) {
        StringBuilder padded = new StringBuilder(value == null ? "" : value);
        while (padded.length() < width) padded.append(' ');
        if (padded.length() > width) padded.setLength(width);
        return padded.toString();
    }

    private static String stripGeneratedSections(String text) {
        if (text == null || text.isEmpty()) return "";
        int cut = text.length();
        for (String marker : List.of(SIGNAGE_MAP_HEADER, SIGNAGE_LEGEND_HEADER,
                USER_EDITS_BEGIN, LEGACY_SIGN_SECTION)) {
            int index = text.indexOf(marker);
            if (index >= 0 && index < cut) cut = index;
        }
        return text.substring(0, cut);
    }

    private static String extractUserEdits(String previous) {
        if (previous == null) return defaultUserEdits();
        int begin = previous.indexOf(USER_EDITS_BEGIN);
        if (begin < 0) return defaultUserEdits();
        int contentStart = previous.indexOf('\n', begin);
        if (contentStart < 0) return defaultUserEdits();
        contentStart++;
        int end = previous.indexOf(USER_EDITS_END, contentStart);
        if (end < 0) return previous.substring(contentStart);
        return previous.substring(contentStart, end);
    }

    private static String defaultUserEdits() {
        return "# Add or edit sign markups below; this block survives future writes of this tile.\n"
                + "# Suggested format: ID | desired chunk (x,z) | post block (x,y,z) | facing | served approach"
                + " | type/style | text line 1 | text line 2 | notes\n"
                + "# Example: H00A | (chunkX,chunkZ) | (blockX,blockY,blockZ) | N | incoming S | HALF-LEFT"
                + " | Route name | ^ | move post to road verge\n";
    }

    private static boolean userEditsEndsWithNewline(String value) {
        return value == null || value.isEmpty() || value.endsWith("\n") || value.endsWith("\r");
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.US_ASCII);
    }

    private static Path tileFile(Plugin plugin, int tileX, int tileZ) {
        return plugin.getDataFolder().toPath().resolve("ascii")
                .resolve("tile_" + tileX + "_" + tileZ + ".txt");
    }

    private static void warn(Plugin plugin, Path file, Exception failure) {
        plugin.getLogger().warning("[SIGN-ASCII] Could not update " + file + ": "
                + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
    }

    private static String ascii(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            String replacement = switch (c) {
                case '\n', '\r' -> " / ";
                case '↑' -> "^";
                case '→' -> ">";
                case '↓' -> "v";
                case '←' -> "<";
                case '↕' -> "|";
                case '↔' -> "-";
                default -> c >= 32 && c <= 126 ? String.valueOf(c) : "?";
            };
            result.append(replacement);
        }
        return result.toString().replaceAll("\\s+", " ").trim();
    }

    private record TileKey(int tileX, int tileZ) { }

    private record SignObservation(String key, char type, int[] anchor, int[] board,
                                   String facing, String approach, String style,
                                   String text, String status) {
        int anchorX() { return anchor[0]; }
        int anchorY() { return anchor[1]; }
        int anchorZ() { return anchor[2]; }
    }

    private static final class TileRecords {
        private final Map<String, MutableSign> signs = new LinkedHashMap<>();
        private int nextId;

        private void upsert(SignObservation observation) {
            MutableSign sign = signs.get(observation.key());
            if (sign == null) {
                sign = new MutableSign(observation.key(), nextId++, observation.type(),
                        observation.anchorX(), observation.anchorY(), observation.anchorZ());
                signs.put(observation.key(), sign);
            }
            sign.merge(observation);
        }
    }

    private static final class MutableSign {
        private final String key;
        private final int id;
        private final char type;
        private int anchorX;
        private int anchorY;
        private int anchorZ;
        private final List<String> boardBlocks = new ArrayList<>();
        private String facing;
        private String approach;
        private String style;
        private String text;
        private String status = "INTENT";

        private MutableSign(String key, int id, char type, int anchorX, int anchorY, int anchorZ) {
            this.key = key;
            this.id = id;
            this.type = type;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
        }

        private void merge(SignObservation observation) {
            if (this.type != 'R') {
                this.anchorX = observation.anchorX();
                this.anchorY = observation.anchorY();
                this.anchorZ = observation.anchorZ();
            }
            if (observation.board() != null) {
                String board = coordinate(observation.board()[0],
                        observation.board()[1], observation.board()[2]);
                if (!this.boardBlocks.contains(board)) this.boardBlocks.add(board);
            }
            if (observation.facing() != null) this.facing = observation.facing();
            if (observation.approach() != null) this.approach = observation.approach();
            if (observation.style() != null) this.style = observation.style();
            if (observation.text() != null) {
                String nextText = ascii(observation.text());
                if (this.type == 'R' && this.text != null && !this.text.contains(nextText)) {
                    this.text = this.text + " ; " + nextText;
                } else {
                    this.text = nextText;
                }
            }
            if (observation.status() != null) this.status = observation.status();
        }
    }
}