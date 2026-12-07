package ch.k42.metropolis.commands;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.BitSet;

/**
 * Immutable direct-generator topology for PlotSquared's native 16/16 grid.
 *
 * Plot cells occupy even/even physical chunks. The intervening odd chunk
 * columns and rows are complete 16x16 gray-concrete roads. Each asset's plot
 * cells are server reserved, and only the internal road edges inside that same
 * asset are grass-filled to make its exact merged schematic footprint. Ocean
 * asset cells are water instead of land. All unreserved plot cells remain
 * individual claimable grass plots surrounded by the native concrete roads.
 */
final class PlotworldTerrainMask {
    static final String FILE_NAME = "plotworld-topology-v6.bin";

    private static final int MAGIC = 0x4D50544D; // MPTM
    private static final int FORMAT_VERSION = 6;
    private static final int MAX_GRID_CELLS = 250_000;

    private final int widthPlots;
    private final int depthPlots;
    private final BitSet reservedCells;
    private final BitSet mergedEastEdges;
    private final BitSet mergedSouthEdges;
    private final BitSet waterCells;

    private PlotworldTerrainMask(int widthPlots, int depthPlots,
                                 BitSet reservedCells, BitSet mergedEastEdges,
                                 BitSet mergedSouthEdges, BitSet waterCells) {
        this.widthPlots = widthPlots;
        this.depthPlots = depthPlots;
        this.reservedCells = (BitSet) reservedCells.clone();
        this.mergedEastEdges = (BitSet) mergedEastEdges.clone();
        this.mergedSouthEdges = (BitSet) mergedSouthEdges.clone();
        this.waterCells = (BitSet) waterCells.clone();
    }

    static PlotworldTerrainMask fromPlan(SchematicPlotLayout.Plan plan) throws IOException {
        if (plan == null || plan.widthPlots < 1 || plan.depthPlots < 1) {
            throw new IOException("Cannot create PlotWorld topology from an invalid PlotSquared plan.");
        }
        long count = (long) plan.widthPlots * plan.depthPlots;
        if (count > MAX_GRID_CELLS) throw new IOException("PlotWorld topology exceeds its finite-grid limit: " + count);

        BitSet reserved = new BitSet((int) count);
        BitSet east = new BitSet((int) count);
        BitSet south = new BitSet((int) count);
        BitSet water = new BitSet((int) count);

        for (SchematicPlotLayout.Slot slot : plan.slots) {
            if (slot.plotX < 1 || slot.plotZ < 1 || slot.plotWidth < 1 || slot.plotLength < 1
                    || (long) slot.plotX + slot.plotWidth - 1L > plan.widthPlots
                    || (long) slot.plotZ + slot.plotLength - 1L > plan.depthPlots) {
                throw new IOException("Schematic reservation is outside the finite PlotSquared grid: "
                        + slot.request.stableKey);
            }
            for (int z = slot.plotZ; z < slot.plotZ + slot.plotLength; z++) {
                for (int x = slot.plotX; x < slot.plotX + slot.plotWidth; x++) {
                    int at = index(plan.widthPlots, x - 1, z - 1);
                    if (reserved.get(at)) {
                        throw new IOException("Two schematic footprints overlap at PlotSquared cell " + x + ";" + z);
                    }
                    reserved.set(at);
                    if (SchematicPlotLayout.isWaterSlot(slot.request)) water.set(at);
                    if (x + 1 < slot.plotX + slot.plotWidth) east.set(at);
                    if (z + 1 < slot.plotZ + slot.plotLength) south.set(at);
                }
            }
        }

        return new PlotworldTerrainMask(plan.widthPlots, plan.depthPlots, reserved, east, south, water);
    }

    void save(File file) throws IOException {
        if (file == null) throw new IOException("No destination was supplied for the PlotWorld topology mask.");
        Path destination = file.toPath();
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("The PlotWorld topology-mask destination has no parent folder.");
        Files.createDirectories(parent);
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");

        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(temporary, StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)))) {
            output.writeInt(MAGIC);
            output.writeInt(FORMAT_VERSION);
            output.writeInt(widthPlots);
            output.writeInt(depthPlots);
            writeBits(output, reservedCells);
            writeBits(output, mergedEastEdges);
            writeBits(output, mergedSouthEdges);
            writeBits(output, waterCells);
        }
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static PlotworldTerrainMask load(File file) throws IOException {
        if (file == null || !file.isFile()) return null;
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file.toPath())))) {
            if (input.readInt() != MAGIC) throw new IOException("PlotWorld topology-mask header is invalid.");
            int version = input.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Unsupported PlotWorld topology-mask version " + version
                        + "; create a fresh R79 PlotWorld to use the native PlotSquared road grid.");
            }
            int width = input.readInt();
            int depth = input.readInt();
            long count = (long) width * depth;
            if (width < 1 || depth < 1 || count > MAX_GRID_CELLS) {
                throw new IOException("PlotWorld topology-mask dimensions are invalid.");
            }
            BitSet reserved = readBits(input, count, "reserved plots");
            BitSet east = readBits(input, count, "east merge edges");
            BitSet south = readBits(input, count, "south merge edges");
            BitSet water = readBits(input, count, "water plots");
            if (input.read() != -1) throw new IOException("PlotWorld topology mask contains unexpected trailing data.");
            if (!subsetOf(east, reserved, width, depth, true)
                    || !subsetOf(south, reserved, width, depth, false)
                    || !subsetOf(water, reserved, width, depth, null)) {
                throw new IOException("PlotWorld topology mask contains an edge or water cell outside a schematic reservation.");
            }
            return new PlotworldTerrainMask(width, depth, reserved, east, south, water);
        } catch (java.io.EOFException truncated) {
            throw new IOException("PlotWorld topology-mask file is truncated.", truncated);
        }
    }

    private static void writeBits(DataOutputStream output, BitSet bits) throws IOException {
        long[] words = bits.toLongArray();
        output.writeInt(words.length);
        for (long word : words) output.writeLong(word);
    }

    private static BitSet readBits(DataInputStream input, long count, String label) throws IOException {
        int words = input.readInt();
        int maximum = (int) ((count + 63L) / 64L);
        if (words < 0 || words > maximum) throw new IOException("PlotWorld topology-mask " + label + " table is invalid.");
        long[] data = new long[words];
        for (int i = 0; i < words; i++) data[i] = input.readLong();
        BitSet result = BitSet.valueOf(data);
        if (result.length() > count) throw new IOException("PlotWorld topology-mask " + label + " extend outside the finite grid.");
        return result;
    }

    private static boolean subsetOf(BitSet values, BitSet reserved, int width, int depth, Boolean east) {
        for (int at = values.nextSetBit(0); at >= 0; at = values.nextSetBit(at + 1)) {
            if (!reserved.get(at)) return false;
            if (east == null) continue;
            int x = at % width;
            int z = at / width;
            if (east && (x + 1 >= width || !reserved.get(at + 1))) return false;
            if (!east && (z + 1 >= depth || !reserved.get(at + width))) return false;
        }
        return true;
    }

    private static int index(int width, int x, int z) {
        return z * width + x;
    }

    boolean containsCell(int x, int z) {
        return x >= 0 && z >= 0 && x < widthPlots && z < depthPlots;
    }

    boolean isReservedCell(int x, int z) {
        return containsCell(x, z) && reservedCells.get(index(widthPlots, x, z));
    }

    boolean isWaterCell(int x, int z) {
        return containsCell(x, z) && waterCells.get(index(widthPlots, x, z));
    }

    boolean isMergedEastEdge(int x, int z) {
        return containsCell(x, z) && mergedEastEdges.get(index(widthPlots, x, z));
    }

    boolean isMergedSouthEdge(int x, int z) {
        return containsCell(x, z) && mergedSouthEdges.get(index(widthPlots, x, z));
    }

    boolean isMergedSouthEastCorner(int x, int z) {
        return isMergedEastEdge(x, z) && isMergedSouthEdge(x, z);
    }

    boolean isPlotChunk(int chunkX, int chunkZ) {
        return Math.floorMod(chunkX, 2) == 0 && Math.floorMod(chunkZ, 2) == 0
                && containsCell(Math.floorDiv(chunkX, 2), Math.floorDiv(chunkZ, 2));
    }

    boolean isOrdinaryPlotChunk(int chunkX, int chunkZ) {
        return isPlotChunk(chunkX, chunkZ)
                && !isReservedCell(Math.floorDiv(chunkX, 2), Math.floorDiv(chunkZ, 2));
    }

    int widthPlots() { return widthPlots; }
    int depthPlots() { return depthPlots; }
    int reservedCellCount() { return reservedCells.cardinality(); }
    int waterCellCount() { return waterCells.cardinality(); }
    int eastMergeCount() { return mergedEastEdges.cardinality(); }
    int southMergeCount() { return mergedSouthEdges.cardinality(); }
}
