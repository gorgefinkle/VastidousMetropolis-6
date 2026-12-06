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
 * Immutable topology plan shared by PlotWorld's direct chunk generator.
 *
 * It records server-reserved plot cells AND the east/south merge edges for
 * each individual schematic slot. The edge maps are deliberately separate:
 * two different assets can touch in the shelf layout without being merged.
 */
final class PlotworldTerrainMask {
    static final String FILE_NAME = "plotworld-topology-v2.bin";

    private static final int MAGIC = 0x4D50544D; // MPTM
    private static final int FORMAT_VERSION = 2;
    private static final int MAX_GRID_CELLS = 250_000;

    private final int widthPlots;
    private final int depthPlots;
    private final BitSet reservedCells;
    private final BitSet mergedEastEdges;
    private final BitSet mergedSouthEdges;

    private PlotworldTerrainMask(int widthPlots, int depthPlots,
                                 BitSet reservedCells,
                                 BitSet mergedEastEdges,
                                 BitSet mergedSouthEdges) {
        this.widthPlots = widthPlots;
        this.depthPlots = depthPlots;
        this.reservedCells = (BitSet) reservedCells.clone();
        this.mergedEastEdges = (BitSet) mergedEastEdges.clone();
        this.mergedSouthEdges = (BitSet) mergedSouthEdges.clone();
    }

    static PlotworldTerrainMask fromPlan(SchematicPlotLayout.Plan plan) throws IOException {
        if (plan == null || plan.widthPlots < 1 || plan.depthPlots < 1) {
            throw new IOException("Cannot create a PlotWorld topology mask from an invalid plan.");
        }
        long cellCount = (long) plan.widthPlots * plan.depthPlots;
        if (cellCount > MAX_GRID_CELLS) {
            throw new IOException("PlotWorld topology exceeds the supported finite grid size: " + cellCount);
        }

        BitSet reserved = new BitSet((int) cellCount);
        BitSet east = new BitSet((int) cellCount);
        BitSet south = new BitSet((int) cellCount);

        for (SchematicPlotLayout.Slot slot : plan.slots) {
            if (slot.plotX < 1 || slot.plotZ < 1
                    || slot.plotWidth < 1 || slot.plotLength < 1
                    || (long) slot.plotX + slot.plotWidth - 1L > plan.widthPlots
                    || (long) slot.plotZ + slot.plotLength - 1L > plan.depthPlots) {
                throw new IOException("Schematic reservation is outside the finite PlotSquared grid: "
                        + slot.request.stableKey);
            }

            for (int z = slot.plotZ; z < slot.plotZ + slot.plotLength; z++) {
                for (int x = slot.plotX; x < slot.plotX + slot.plotWidth; x++) {
                    int index = index(plan.widthPlots, x - 1, z - 1);
                    if (reserved.get(index)) {
                        throw new IOException("Two schematic footprints overlap at PlotSquared cell "
                                + x + ";" + z);
                    }
                    reserved.set(index);

                    // Only join cells that belong to this same asset slot.
                    if (x + 1 < slot.plotX + slot.plotWidth) east.set(index);
                    if (z + 1 < slot.plotZ + slot.plotLength) south.set(index);
                }
            }
        }

        return new PlotworldTerrainMask(plan.widthPlots, plan.depthPlots, reserved, east, south);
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
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(
                Files.newInputStream(file.toPath())))) {
            if (input.readInt() != MAGIC) throw new IOException("PlotWorld topology-mask header is invalid.");
            int version = input.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Unsupported PlotWorld topology-mask version: " + version);
            }
            int width = input.readInt();
            int depth = input.readInt();
            long cellCount = (long) width * depth;
            if (width < 1 || depth < 1 || cellCount > MAX_GRID_CELLS) {
                throw new IOException("PlotWorld topology-mask dimensions are invalid.");
            }

            BitSet reserved = readBits(input, cellCount, "reserved cells");
            BitSet east = readBits(input, cellCount, "east merge edges");
            BitSet south = readBits(input, cellCount, "south merge edges");
            if (input.read() != -1) {
                throw new IOException("PlotWorld topology mask contains unexpected trailing data.");
            }

            if (!subsetOf(east, reserved, width, depth, true)
                    || !subsetOf(south, reserved, width, depth, false)) {
                throw new IOException("PlotWorld topology mask contains a merge edge outside a schematic reservation.");
            }
            return new PlotworldTerrainMask(width, depth, reserved, east, south);
        } catch (java.io.EOFException truncated) {
            throw new IOException("PlotWorld topology-mask file is truncated.", truncated);
        }
    }

    private static void writeBits(DataOutputStream output, BitSet bits) throws IOException {
        long[] words = bits.toLongArray();
        output.writeInt(words.length);
        for (long word : words) output.writeLong(word);
    }

    private static BitSet readBits(DataInputStream input, long cellCount, String label) throws IOException {
        int wordCount = input.readInt();
        int maximumWords = (int) ((cellCount + 63L) / 64L);
        if (wordCount < 0 || wordCount > maximumWords) {
            throw new IOException("PlotWorld topology-mask " + label + " table is invalid.");
        }
        long[] words = new long[wordCount];
        for (int i = 0; i < wordCount; i++) words[i] = input.readLong();
        BitSet bits = BitSet.valueOf(words);
        if (bits.length() > cellCount) {
            throw new IOException("PlotWorld topology-mask " + label + " extend outside the finite grid.");
        }
        return bits;
    }

    private static boolean subsetOf(BitSet edges, BitSet reserved, int width, int depth, boolean east) {
        for (int index = edges.nextSetBit(0); index >= 0; index = edges.nextSetBit(index + 1)) {
            int x = index % width;
            int z = index / width;
            if (!reserved.get(index)) return false;
            if (east && x + 1 >= width) return false;
            if (!east && z + 1 >= depth) return false;
            int neighbor = index + (east ? 1 : width);
            if (!reserved.get(neighbor)) return false;
        }
        return true;
    }

    private static int index(int width, int cellX, int cellZ) {
        return cellZ * width + cellX;
    }

    boolean isReservedCell(int cellX, int cellZ) {
        return contains(cellX, cellZ) && reservedCells.get(index(widthPlots, cellX, cellZ));
    }

    boolean isMergedEastEdge(int cellX, int cellZ) {
        return contains(cellX, cellZ) && mergedEastEdges.get(index(widthPlots, cellX, cellZ));
    }

    boolean isMergedSouthEdge(int cellX, int cellZ) {
        return contains(cellX, cellZ) && mergedSouthEdges.get(index(widthPlots, cellX, cellZ));
    }

    boolean isMergedSouthEastCorner(int cellX, int cellZ) {
        return isMergedEastEdge(cellX, cellZ) && isMergedSouthEdge(cellX, cellZ);
    }

    boolean containsCell(int cellX, int cellZ) {
        return cellX >= 0 && cellZ >= 0 && cellX < widthPlots && cellZ < depthPlots;
    }

    private boolean contains(int cellX, int cellZ) {
        return containsCell(cellX, cellZ);
    }

    /** The persisted plan maps directly to the PlotSquared 16/16 chunk cadence. */
    boolean isOrdinaryPlotChunk(int chunkX, int chunkZ) {
        if (Math.floorMod(chunkX, 2) != 0 || Math.floorMod(chunkZ, 2) != 0) return false;
        return !isReservedCell(Math.floorDiv(chunkX, 2), Math.floorDiv(chunkZ, 2));
    }

    int widthPlots() {
        return widthPlots;
    }

    int depthPlots() {
        return depthPlots;
    }

    int reservedCellCount() {
        return reservedCells.cardinality();
    }

    int eastMergeCount() {
        return mergedEastEdges.cardinality();
    }

    int southMergeCount() {
        return mergedSouthEdges.cardinality();
    }
}
