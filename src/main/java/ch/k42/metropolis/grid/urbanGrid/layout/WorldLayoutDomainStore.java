package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Crash-safe, versioned disk snapshots for completed WorldLayout domains.
 *
 * A snapshot is an acceleration of the deterministic plan, not its authority:
 * the super-cell component is rediscovered or validated before use and a bad,
 * stale, or missing record is treated as a cache miss. Files are written to a
 * sibling temporary file, forced to disk, and atomically renamed where the file
 * system supports it. Domains containing planner-owned landmark identities are
 * intentionally not stored; they are deterministically re-solved on eviction.
 */
final class WorldLayoutDomainStore {
    private static final int MAGIC = 0x4D4C4431; // MLD1
    private static final int FORMAT = 1;
    private static final int MAX_COMPRESSED_BYTES = 64 * 1024 * 1024;
    private static final int MAX_CELLS = 8 * 1024 * 1024;
    private static final int MAX_BLOCKS = 1_000_000;
    private static final int MAX_SET_ENTRIES = 4_000_000;

    private final Path directory;
    private final long seed;
    private final int pitch, offX, offZ, minBlock, maxBlock, blockSlack;
    private final String configFingerprint;

    WorldLayoutDomainStore(Path directory, long seed, int pitch, int offX, int offZ,
                           int minBlock, int maxBlock, int blockSlack, String configFingerprint) {
        this.directory = directory;
        this.seed = seed;
        this.pitch = pitch;
        this.offX = offX;
        this.offZ = offZ;
        this.minBlock = minBlock;
        this.maxBlock = maxBlock;
        this.blockSlack = blockSlack;
        this.configFingerprint = configFingerprint == null ? "" : configFingerprint;
    }

    WorldLayout.Domain load(long stableKey, int expectedPitch, int expectedOffX, int expectedOffZ,
                            int expectedMinBlock, int expectedMaxBlock, int expectedBlockSlack) {
        return load(stableKey, expectedPitch, expectedOffX, expectedOffZ,
                expectedMinBlock, expectedMaxBlock, expectedBlockSlack, null);
    }

    WorldLayout.Domain load(long stableKey, int expectedPitch, int expectedOffX, int expectedOffZ,
                            int expectedMinBlock, int expectedMaxBlock, int expectedBlockSlack,
                            Set<Long> expectedMembers) {
        Path file = fileFor(stableKey);
        if (!Files.isRegularFile(file)) return null;
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != MAGIC || in.readInt() != FORMAT) return invalidate(file);
            long fileSeed = in.readLong();
            int filePitch = in.readInt(), fileOffX = in.readInt(), fileOffZ = in.readInt();
            int fileMin = in.readInt(), fileMax = in.readInt(), fileSlack = in.readInt();
            String fileFingerprint = in.readUTF();
            int anchorA = in.readInt(), anchorB = in.readInt();
            int compressedLength = in.readInt();
            long expectedCrc = in.readLong();
            if (fileSeed != seed || filePitch != pitch || fileOffX != offX || fileOffZ != offZ
                    || fileMin != minBlock || fileMax != maxBlock || fileSlack != blockSlack
                    || !fileFingerprint.equals(configFingerprint)
                    || expectedPitch != pitch || expectedOffX != offX || expectedOffZ != offZ
                    || expectedMinBlock != minBlock || expectedMaxBlock != maxBlock
                    || expectedBlockSlack != blockSlack
                    || pack(anchorA, anchorB) != stableKey
                    || compressedLength < 0 || compressedLength > MAX_COMPRESSED_BYTES) {
                return invalidate(file);
            }
            byte[] compressed = in.readNBytes(compressedLength);
            if (compressed.length != compressedLength || in.read() != -1) return invalidate(file);
            CRC32 crc = new CRC32();
            crc.update(compressed);
            if (crc.getValue() != expectedCrc) return invalidate(file);
            return decode(compressed, anchorA, anchorB, expectedMembers);
        } catch (Throwable ignored) {
            return invalidate(file);
        }
    }

    boolean save(WorldLayout.Domain d, int currentPitch, int currentOffX, int currentOffZ,
                 int currentMinBlock, int currentMaxBlock, int currentBlockSlack) {
        long cells = (long) (d.maxX - d.minX + 1) * (long) (d.maxZ - d.minZ + 1);
        if (!d.solved || !d.planBuildComplete || !d.bendFringeFinalized || !d.coverageAudited
                || cells <= 0 || cells > MAX_CELLS
                || !d.landmarks.isEmpty() || !d.creekOutletRing.isEmpty()) return false;
        Path target = fileFor(d.stableKey);
        Path temp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        try {
            Files.createDirectories(target.getParent());
            byte[] compressed = encode(d);
            if (compressed.length > MAX_COMPRESSED_BYTES) return false;
            CRC32 crc = new CRC32();
            crc.update(compressed);
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                 DataOutputStream out = new DataOutputStream(java.nio.channels.Channels.newOutputStream(channel))) {
                out.writeInt(MAGIC);
                out.writeInt(FORMAT);
                out.writeLong(seed);
                out.writeInt(currentPitch);
                out.writeInt(currentOffX);
                out.writeInt(currentOffZ);
                out.writeInt(currentMinBlock);
                out.writeInt(currentMaxBlock);
                out.writeInt(currentBlockSlack);
                out.writeUTF(configFingerprint);
                out.writeInt(d.anchorCellX);
                out.writeInt(d.anchorCellZ);
                out.writeInt(compressed.length);
                out.writeLong(crc.getValue());
                out.write(compressed);
                out.flush();
                channel.force(true);
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Throwable ignored) {
            try { Files.deleteIfExists(temp); } catch (IOException ignoredAgain) { }
            return false;
        }
    }

    void delete(long stableKey) {
        try { Files.deleteIfExists(fileFor(stableKey)); } catch (IOException ignored) { }
    }

    void clear() {
        if (!Files.isDirectory(directory)) return;
        try (java.util.stream.Stream<Path> files = Files.walk(directory)) {
            files.filter(path -> Files.isRegularFile(path)
                            && path.getFileName().toString().endsWith(".mld"))
                    .forEach(path -> { try { Files.deleteIfExists(path); } catch (IOException ignored) { } });
        } catch (IOException ignored) { }
    }


    private byte[] encode(WorldLayout.Domain d) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(raw))) {
            out.writeInt(d.minX); out.writeInt(d.minZ); out.writeInt(d.maxX); out.writeInt(d.maxZ);
            out.writeInt(d.superCells);
            out.writeBoolean(d.solved);
            out.writeBoolean(d.planBuildComplete);
            out.writeBoolean(d.bendFringeFinalized);
            out.writeBoolean(d.coverageAudited);
            out.writeBoolean(d.preCoverageSolved);
            out.writeBoolean(d.coverageFailureAdded);
            out.writeUTF(d.preCoverageFailNote == null ? "" : d.preCoverageFailNote);
            out.writeUTF(d.failNote == null ? "" : d.failNote);
            out.writeInt(d.attempts);
            out.writeInt(d.unresolvedDryCells);
            out.writeInt(d.dryRemainderFallbackFailures);
            out.writeInt(d.naturalRemainderCells);
            out.writeInt(d.shoreRemainderCells);
            out.writeInt(d.creekReclaimBlocks);
            out.writeInt(d.creekReclaimBuildings);
            out.writeInt(d.creekReclaimRoads);
            out.writeInt(d.creekReclaimUnassignedDry);
            out.writeInt(d.ringSkipped);

            int width = d.maxX - d.minX + 1, height = d.maxZ - d.minZ + 1;
            out.writeInt(width); out.writeInt(height);
            writeBytes2D(out, d.kind, width, height);
            writeBooleans2D(out, d.owned, width, height);
            writeBytes2D(out, d.diagnosticZoneOrigin, width, height);
            writeBooleans2DNullable(out, d.shoreRoad, width, height);
            writeBooleans2DNullable(out, d.noRing, width, height);
            writeBooleans2DNullable(out, d.fixedRoadBeforeCarve, width, height);

            out.writeInt(d.blocks.size());
            for (WorldLayout.Rect r : d.blocks) {
                out.writeInt(r.minX); out.writeInt(r.minZ); out.writeInt(r.maxX); out.writeInt(r.maxZ);
                ContextType context = d.contexts.get(r);
                out.writeInt(context == null ? -1 : context.ordinal());
            }
            writeLongSet(out, d.urbanBoundaryRoads);
            writeLongSet(out, d.ruralBoundaryRoads);
            writeLongSet(out, d.provisionalRecoveredFrameRoads);
        }
        return raw.toByteArray();
    }

    private WorldLayout.Domain decode(byte[] compressed, int anchorA, int anchorB,
                                      Set<Long> expectedMembers) throws IOException {
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(compressed)))) {
            int minX = in.readInt(), minZ = in.readInt(), maxX = in.readInt(), maxZ = in.readInt();
            int superCells = in.readInt();
            int width = maxX - minX + 1, height = maxZ - minZ + 1;
            long cells = (long) width * height;
            if (width <= 0 || height <= 0 || cells > MAX_CELLS || superCells <= 0 || superCells > MAX_CELLS)
                throw new IOException("invalid domain dimensions");
            int stableId = (int) (pack(anchorA, anchorB) ^ (pack(anchorA, anchorB) >>> 32));
            WorldLayout.Domain d = new WorldLayout.Domain(stableId, anchorA, anchorB,
                    minX, minZ, maxX, maxZ, superCells);
            d.solved = in.readBoolean();
            d.planBuildComplete = in.readBoolean();
            d.bendFringeFinalized = in.readBoolean();
            d.coverageAudited = in.readBoolean();
            d.preCoverageSolved = in.readBoolean();
            d.coverageFailureAdded = in.readBoolean();
            d.preCoverageFailNote = in.readUTF();
            d.failNote = in.readUTF();
            d.attempts = in.readInt();
            d.unresolvedDryCells = in.readInt();
            d.dryRemainderFallbackFailures = in.readInt();
            d.naturalRemainderCells = in.readInt();
            d.shoreRemainderCells = in.readInt();
            d.creekReclaimBlocks = in.readInt();
            d.creekReclaimBuildings = in.readInt();
            d.creekReclaimRoads = in.readInt();
            d.creekReclaimUnassignedDry = in.readInt();
            d.ringSkipped = in.readInt();
            if (!d.solved || !d.planBuildComplete || !d.bendFringeFinalized)
                throw new IOException("snapshot is not finalized");
            if (in.readInt() != width || in.readInt() != height) throw new IOException("dimension mismatch");
            readBytes2D(in, d.kind, width, height);
            readBooleans2D(in, d.owned, width, height);
            readBytes2D(in, d.diagnosticZoneOrigin, width, height);
            d.shoreRoad = readBooleans2DNullable(in, width, height);
            d.noRing = readBooleans2DNullable(in, width, height);
            d.fixedRoadBeforeCarve = readBooleans2DNullable(in, width, height);

            int blockCount = in.readInt();
            if (blockCount < 0 || blockCount > MAX_BLOCKS) throw new IOException("invalid block count");
            for (int i = 0; i < blockCount; i++) {
                WorldLayout.Rect r = new WorldLayout.Rect(in.readInt(), in.readInt(), in.readInt(), in.readInt());
                int context = in.readInt();
                if (r.minX < minX || r.minZ < minZ || r.maxX > maxX || r.maxZ > maxZ
                        || r.minX > r.maxX || r.minZ > r.maxZ) throw new IOException("invalid block rectangle");
                d.blocks.add(r);
                if (context >= 0) {
                    if (context >= ContextType.values().length) throw new IOException("invalid block context");
                    d.contexts.put(r, ContextType.values()[context]);
                }
            }
            readLongSet(in, d.urbanBoundaryRoads);
            readLongSet(in, d.ruralBoundaryRoads);
            readLongSet(in, d.provisionalRecoveredFrameRoads);
            if (!d.landmarks.isEmpty() || !d.creekOutletRing.isEmpty()) throw new IOException("unsupported planner state");
            if (in.read() != -1) throw new IOException("trailing domain snapshot data");

            Set<Long> reconstructedMembers = new HashSet<Long>();
            int a0 = Math.floorDiv(minX - offX, pitch), a1 = Math.floorDiv(maxX - offX, pitch);
            int b0 = Math.floorDiv(minZ - offZ, pitch), b1 = Math.floorDiv(maxZ - offZ, pitch);
            for (int a = a0; a <= a1; a++) for (int b = b0; b <= b1; b++) {
                int x = a * pitch + offX, z = b * pitch + offZ;
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ
                        && d.owned[x - minX][z - minZ]) reconstructedMembers.add(pack(a, b));
            }
            if (reconstructedMembers.size() != superCells
                    || (expectedMembers != null && !reconstructedMembers.equals(expectedMembers)))
                throw new IOException("super-cell membership mismatch");
            int anchorCellX = Integer.MAX_VALUE, anchorCellZ = Integer.MAX_VALUE;
            for (Long cell : reconstructedMembers) {
                int ax = (int) (cell >> 32), az = (int) cell.longValue();
                if (ax < anchorCellX || (ax == anchorCellX && az < anchorCellZ)) {
                    anchorCellX = ax; anchorCellZ = az;
                }
            }
            if (anchorCellX != anchorA || anchorCellZ != anchorB)
                throw new IOException("non-canonical domain anchor");
            d.snapshotPersisted = true;
            d.snapshotAttempted = true;
            return d;
        }
    }

    private static void writeBytes2D(DataOutputStream out, byte[][] values, int width, int height) throws IOException {
        if (values == null || values.length != width) throw new IOException("bad byte array width");
        for (int x = 0; x < width; x++) {
            if (values[x] == null || values[x].length != height) throw new IOException("bad byte array height");
            out.write(values[x]);
        }
    }

    private static void readBytes2D(DataInputStream in, byte[][] values, int width, int height) throws IOException {
        for (int x = 0; x < width; x++) {
            in.readFully(values[x], 0, height);
        }
    }

    private static void writeBooleans2D(DataOutputStream out, boolean[][] values, int width, int height) throws IOException {
        if (values == null || values.length != width) throw new IOException("bad boolean array width");
        for (int x = 0; x < width; x++) {
            if (values[x] == null || values[x].length != height) throw new IOException("bad boolean array height");
            for (int z = 0; z < height; z++) out.writeBoolean(values[x][z]);
        }
    }

    private static void readBooleans2D(DataInputStream in, boolean[][] values, int width, int height) throws IOException {
        for (int x = 0; x < width; x++) for (int z = 0; z < height; z++) values[x][z] = in.readBoolean();
    }

    private static void writeBooleans2DNullable(DataOutputStream out, boolean[][] values,
                                                 int width, int height) throws IOException {
        out.writeBoolean(values != null);
        if (values != null) writeBooleans2D(out, values, width, height);
    }

    private static boolean[][] readBooleans2DNullable(DataInputStream in, int width, int height) throws IOException {
        if (!in.readBoolean()) return null;
        boolean[][] out = new boolean[width][height];
        readBooleans2D(in, out, width, height);
        return out;
    }

    private static void writeLongSet(DataOutputStream out, Set<Long> values) throws IOException {
        out.writeInt(values.size());
        for (Long value : values) out.writeLong(value);
    }

    private static void readLongSet(DataInputStream in, Set<Long> target) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > MAX_SET_ENTRIES) throw new IOException("invalid coordinate set size");
        for (int i = 0; i < size; i++) target.add(in.readLong());
    }

    private Path fileFor(long stableKey) {
        int a = (int) (stableKey >> 32), b = (int) stableKey;
        int shard = (int) (stableKey ^ (stableKey >>> 32)) & 0xff;
        String bucket = String.format(java.util.Locale.ROOT, "%02x", shard);
        return directory.resolve(bucket).resolve("domain_" + a + "_" + b + ".mld");
    }

    private static long pack(int a, int b) {
        return ((long) a << 32) ^ (b & 0xffffffffL);
    }

    private static WorldLayout.Domain invalidate(Path file) {
        try { Files.deleteIfExists(file); } catch (IOException ignored) { }
        return null;
    }
}
