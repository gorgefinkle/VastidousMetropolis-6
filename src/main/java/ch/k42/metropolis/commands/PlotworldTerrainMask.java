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
 * Immutable, persisted column mask for the PlotWorld substrate generator.
 *
 * PlotSquared's configured 16-block plot / 16-block road cadence is aligned
 * to Minecraft's 16-block chunks: even chunk coordinates are plot interiors,
 * odd chunk coordinates are roads. The first plot begins at block 0 because
 * the configured PlotSquared road offset is -8.
 *
 * Only ordinary, unreserved plot cells receive the full 3D stone/dirt
 * substrate. Roads and every cell merged into a schematic asset footprint
 * are intentionally left to PlotSquared's surface populator / schematic paste.
 */
final class PlotworldTerrainMask {
    static final String FILE_NAME = "plotworld-terrain-mask-v1.bin";

    private static final int MAGIC = 0x4D50544D; // MPTM
    private static final int FORMAT_VERSION = 1;
    private static final int MAX_GRID_CELLS = 250_000;

    private final int widthPlots;
    private final int depthPlots;
    private final BitSet schematicCells;

    private PlotworldTerrainMask(int widthPlots, int depthPlots, BitSet schematicCells) {
        this.widthPlots = widthPlots;
        this.depthPlots = depthPlots;
        this.schematicCells = (BitSet) schematicCells.clone();
    }

    static PlotworldTerrainMask fromPlan(SchematicPlotLayout.Plan plan) throws IOException {
        if (plan == null || plan.widthPlots < 1 || plan.depthPlots < 1) {
            throw new IOException("Cannot create a terrain mask from an invalid PlotSquared plan.");
        }
        long cellCount = (long) plan.widthPlots * plan.depthPlots;
        if (cellCount > MAX_GRID_CELLS) {
            throw new IOException("Plotworld terrain mask exceeds the supported finite grid size: " + cellCount);
        }

        BitSet reserved = new BitSet((int) cellCount);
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
                    int index = (z - 1) * plan.widthPlots + (x - 1);
                    if (reserved.get(index)) {
                        throw new IOException("Two schematic footprints overlap at PlotSquared cell "
                                + x + ";" + z);
                    }
                    reserved.set(index);
                }
            }
        }
        return new PlotworldTerrainMask(plan.widthPlots, plan.depthPlots, reserved);
    }

    void save(File file) throws IOException {
        if (file == null) throw new IOException("No destination was supplied for the PlotWorld terrain mask.");
        Path destination = file.toPath();
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("The PlotWorld terrain-mask destination has no parent folder.");
        Files.createDirectories(parent);
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");

        long[] words = schematicCells.toLongArray();
        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(temporary, StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)))) {
            output.writeInt(MAGIC);
            output.writeInt(FORMAT_VERSION);
            output.writeInt(widthPlots);
            output.writeInt(depthPlots);
            output.writeInt(words.length);
            for (long word : words) output.writeLong(word);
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
            if (input.readInt() != MAGIC) throw new IOException("PlotWorld terrain-mask header is invalid.");
            int version = input.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Unsupported PlotWorld terrain-mask version: " + version);
            }
            int width = input.readInt();
            int depth = input.readInt();
            long cellCount = (long) width * depth;
            if (width < 1 || depth < 1 || cellCount > MAX_GRID_CELLS) {
                throw new IOException("PlotWorld terrain-mask dimensions are invalid.");
            }
            int wordCount = input.readInt();
            int maximumWords = (int) ((cellCount + 63L) / 64L);
            if (wordCount < 0 || wordCount > maximumWords) {
                throw new IOException("PlotWorld terrain-mask reservation table is invalid.");
            }
            long[] words = new long[wordCount];
            for (int i = 0; i < wordCount; i++) words[i] = input.readLong();
            BitSet reserved = BitSet.valueOf(words);
            if (reserved.length() > cellCount) {
                throw new IOException("PlotWorld terrain-mask contains a reservation outside the finite grid.");
            }
            if (input.read() != -1) {
                throw new IOException("PlotWorld terrain-mask contains unexpected trailing data.");
            }
            return new PlotworldTerrainMask(width, depth, reserved);
        } catch (java.io.EOFException truncated) {
            throw new IOException("PlotWorld terrain-mask file is truncated.", truncated);
        }
    }

    /**
     * Returns true only when this complete 16x16 chunk is the interior of an
     * ordinary PlotSquared plot cell. With the 32-block repeating grid,
     * chunks alternate plot / road on each axis.
     */
    boolean isOrdinaryPlotChunk(int chunkX, int chunkZ) {
        if (chunkX < 0 || chunkZ < 0
                || Math.floorMod(chunkX, 2) != 0
                || Math.floorMod(chunkZ, 2) != 0) {
            return false;
        }
        int plotX = Math.floorDiv(chunkX, 2) + 1;
        int plotZ = Math.floorDiv(chunkZ, 2) + 1;
        if (plotX < 1 || plotX > widthPlots || plotZ < 1 || plotZ > depthPlots) {
            return false;
        }
        int index = (plotZ - 1) * widthPlots + (plotX - 1);
        return !schematicCells.get(index);
    }

    int widthPlots() {
        return widthPlots;
    }

    int depthPlots() {
        return depthPlots;
    }
}
