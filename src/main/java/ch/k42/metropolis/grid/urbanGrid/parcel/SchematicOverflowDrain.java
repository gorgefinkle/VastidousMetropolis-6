package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.MetropolisGenerator;

/**
 * Compatibility shim. Content outside a ClipboardParcel's declared chunk
 * rectangle is not part of that parcel and is never scheduled or persisted.
 */
public final class SchematicOverflowDrain {
    private SchematicOverflowDrain() { }

    public static void resume() { }
    public static synchronized void restore(MetropolisGenerator generator) { }
    public static synchronized void shutdownNow() { }

    /** Overflow is intentionally discarded as temporary, overwritable content. */
    public static synchronized int register(ClipboardParcel building, MetropolisGenerator generator) {
        return 0;
    }
}
