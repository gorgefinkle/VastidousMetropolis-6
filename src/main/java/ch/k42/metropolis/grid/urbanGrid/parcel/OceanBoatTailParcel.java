package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.minions.Cartesian2D;
import org.bukkit.Chunk;
import org.bukkit.World;

/**
 * A chunk covered by a multi-chunk boat but not its anchor. It is still an
 * OceanParcel (water, depth tier, etc. all work), but it never carves on its
 * own: the anchor's OceanBoatParcel carves it right before pasting, so a
 * later carve of this chunk can't erase part of the boat.
 */
public class OceanBoatTailParcel extends OceanParcel {

    private boolean carved = false;

    public OceanBoatTailParcel(UrbanGrid grid, Cartesian2D base) {
        super(grid, base);
    }

    @Override
    public void populate(MetropolisGenerator generator, Chunk chunk) {
        // Intentionally empty: carved by the anchor boat parcel.
    }

    /** Carves this chunk once, on behalf of the anchor. */
    void carveForBoat(MetropolisGenerator generator) {
        if (this.carved) return;
        World world = generator.getWorld();
        if (world == null) {
            throw new IllegalStateException("Cannot carve reserved boat tail chunk ["
                    + this.chunkX + "," + this.chunkZ + "] without an initialized world");
        }
        // A boat tail is carved before its own normal population callback.
        // Load its chunk once here so every column can use the chunk-local
        // heightmap instead of triggering synchronous world-level chunk lookups.
        Chunk chunk = world.getChunkAt(this.chunkX, this.chunkZ);
        carveChunk(generator, chunk);
        this.carved = true;
    }
}
