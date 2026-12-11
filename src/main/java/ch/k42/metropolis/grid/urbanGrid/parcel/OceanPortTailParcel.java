package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.minions.Cartesian2D;
import org.bukkit.Chunk;
import org.bukkit.World;

/** Reserved water/shore cell of a port. Only the anchor paints it, before constructing anything. */
public final class OceanPortTailParcel extends OceanParcel {
    private boolean carved;

    public OceanPortTailParcel(UrbanGrid grid, Cartesian2D base) {
        super(grid, base);
    }

    @Override
    public void populate(MetropolisGenerator generator, Chunk chunk) {
        // Do not allow a late ocean carve to erase the pier or its supports.
    }

    void carveForPort(MetropolisGenerator generator) {
        if (carved) return;
        World world = generator.getWorld();
        if (world == null) {
            throw new IllegalStateException("Cannot carve reserved port tail chunk ["
                    + this.chunkX + "," + this.chunkZ + "] without an initialized world");
        }
        Chunk chunk = world.getChunkAt(this.chunkX, this.chunkZ);
        super.carveChunk(generator, chunk);
        carved = true;
    }
}
