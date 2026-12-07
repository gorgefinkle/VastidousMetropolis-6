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

/** Immutable one-chunk-per-cell topology shared by PlotWorld generation and protection. */
final class PlotworldTerrainMask {
    static final String FILE_NAME = "plotworld-topology-v5.bin";
    private static final int MAGIC = 0x4D50544D; // MPTM
    private static final int FORMAT_VERSION = 5;
    private static final int MAX_GRID_CELLS = 250_000;

    private final int widthPlots;
    private final int depthPlots;
    private final BitSet assetCells;
    private final BitSet separatorCells;
    private final BitSet waterCells;

    private PlotworldTerrainMask(int widthPlots, int depthPlots,
                                 BitSet assetCells, BitSet separatorCells, BitSet waterCells) {
        this.widthPlots = widthPlots;
        this.depthPlots = depthPlots;
        this.assetCells = (BitSet) assetCells.clone();
        this.separatorCells = (BitSet) separatorCells.clone();
        this.waterCells = (BitSet) waterCells.clone();
    }

    static PlotworldTerrainMask fromPlan(SchematicPlotLayout.Plan plan) throws IOException {
        if (plan == null || plan.widthPlots < 1 || plan.depthPlots < 1) {
            throw new IOException("Cannot create a PlotWorld topology mask from an invalid plan.");
        }
        long cellCount = (long) plan.widthPlots * plan.depthPlots;
        if (cellCount > MAX_GRID_CELLS) {
            throw new IOException("PlotWorld topology exceeds the supported finite grid size: " + cellCount);
        }

        BitSet assets = new BitSet((int) cellCount);
        BitSet separators = new BitSet((int) cellCount);
        BitSet water = new BitSet((int) cellCount);
        for (SchematicPlotLayout.Slot slot : plan.slots) {
            if (slot.plotX < 1 || slot.plotZ < 1 || slot.plotWidth < 1 || slot.plotLength < 1
                    || (long) slot.plotX + slot.plotWidth - 1L > plan.widthPlots
                    || (long) slot.plotZ + slot.plotLength - 1L > plan.depthPlots) {
                throw new IOException("Schematic reservation is outside the finite PlotSquared grid: "
                        + slot.request.stableKey);
            }
            for (int z = slot.plotZ; z < slot.plotZ + slot.plotLength; z++) {
                for (int x = slot.plotX; x < slot.plotX + slot.plotWidth; x++) {
                    int index = index(plan.widthPlots, x - 1, z - 1);
                    if (assets.get(index)) {
                        throw new IOException("Two schematic footprints overlap at PlotSquared cell " + x + ";" + z);
                    }
                    assets.set(index);
                    if (SchematicPlotLayout.isWaterSlot(slot.request)) {
                        water.set(index);
                    }
                }
            }
        }

        for (SchematicPlotLayout.Cell cell : plan.separatorCells) {
            if (cell.x() < 0 || cell.z() < 0
                    || cell.x() >= plan.widthPlots || cell.z() >= plan.depthPlots) {
                throw new IOException("A concrete separator is outside the finite PlotSquared grid: "
                        + cell.x() + ";" + cell.z());
            }
            int index = index(plan.widthPlots, cell.x(), cell.z());
            if (assets.get(index) || separators.get(index)) {
                throw new IOException("A separator overlaps an asset or another separator at "
                        + cell.x() + ";" + cell.z());
            }
            separators.set(index);
        }

        BitSet claimable = new BitSet((int) cellCount);
        for (SchematicPlotLayout.Cell cell : plan.unclaimedCells) {
            if (cell.x() < 0 || cell.z() < 0
                    || cell.x() >= plan.widthPlots || cell.z() >= plan.depthPlots) {
                throw new IOException("A claimable plot is outside the finite PlotSquared grid: "
                        + cell.x() + ";" + cell.z());
            }
            int index = index(plan.widthPlots, cell.x(), cell.z());
            if (assets.get(index) || separators.get(index) || claimable.get(index)) {
                throw new IOException("A claimable plot overlaps another topology role at "
                        + cell.x() + ";" + cell.z());
            }
            claimable.set(index);
        }
        if ((long) assets.cardinality() + separators.cardinality() + claimable.cardinality() != cellCount) {
            throw new IOException("PlotWorld topology does not classify every cell as asset, plotfloor, or claimable grass.");
        }

        return new PlotworldTerrainMask(plan.widthPlots, plan.depthPlots, assets, separators, water);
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
            writeBits(output, assetCells);
            writeBits(output, separatorCells);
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
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(
                Files.newInputStream(file.toPath())))) {
            if (input.readInt() != MAGIC) throw new IOException("PlotWorld topology-mask header is invalid.");
            int version = input.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Unsupported PlotWorld topology-mask version: " + version
                        + "; a fresh R79 PlotWorld must be generated before this grid can load.");
            }
            int width = input.readInt();
            int depth = input.readInt();
            long cellCount = (long) width * depth;
            if (width < 1 || depth < 1 || cellCount > MAX_GRID_CELLS) {
                throw new IOException("PlotWorld topology-mask dimensions are invalid.");
            }

            BitSet assets = readBits(input, cellCount, "asset cells");
            BitSet separators = readBits(input, cellCount, "separator cells");
            BitSet water = readBits(input, cellCount, "water asset cells");
            if (assets.intersects(separators)) {
                throw new IOException("PlotWorld topology contains cells marked as both assets and separators.");
            }
            BitSet invalidWater = (BitSet) water.clone();
            invalidWater.andNot(assets);
            if (!invalidWater.isEmpty()) {
                throw new IOException("PlotWorld topology marks non-asset cells as boat water.");
            }
            if (input.read() != -1) {
                throw new IOException("PlotWorld topology mask contains unexpected trailing data.");
            }
            return new PlotworldTerrainMask(width, depth, assets, separators, water);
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

    private static int index(int width, int cellX, int cellZ) {
        return cellZ * width + cellX;
    }

    boolean containsCell(int cellX, int cellZ) {
        return cellX >= 0 && cellZ >= 0 && cellX < widthPlots && cellZ < depthPlots;
    }

    boolean isReservedCell(int cellX, int cellZ) {
        return containsCell(cellX, cellZ) && assetCells.get(index(widthPlots, cellX, cellZ));
    }

    boolean isSeparatorCell(int cellX, int cellZ) {
        return containsCell(cellX, cellZ) && separatorCells.get(index(widthPlots, cellX, cellZ));
    }

    boolean isWaterCell(int cellX, int cellZ) {
        return containsCell(cellX, cellZ) && waterCells.get(index(widthPlots, cellX, cellZ));
    }

    /** Every non-separator cell is a real grass plot: schematic or claimable. */
    boolean isPlotCell(int cellX, int cellZ) {
        return containsCell(cellX, cellZ) && !isSeparatorCell(cellX, cellZ);
    }

    boolean isOrdinaryPlotChunk(int chunkX, int chunkZ) {
        return isPlotCell(chunkX, chunkZ) && !isReservedCell(chunkX, chunkZ);
    }

    int widthPlots() { return widthPlots; }
    int depthPlots() { return depthPlots; }
    int reservedCellCount() { return assetCells.cardinality(); }
    int separatorCellCount() { return separatorCells.cardinality(); }
    int waterCellCount() { return waterCells.cardinality(); }
}
