package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.lang.reflect.Method;

/** Verifies the supported CraftChunk handle signatures without loading CraftBukkit. */
public final class OceanBlockEntityCleanupProbe {
    private enum FakeChunkStatus { FULL }

    public static final class LegacyCraftChunk {
        public String getHandle() { return "legacy"; }
    }

    public static final class Paper262CraftChunk {
        public String getHandle(FakeChunkStatus status) { return status == FakeChunkStatus.FULL ? "full" : "other"; }
    }

    public static void main(String[] args) throws Exception {
        Method legacy = OceanBlockEntityCleanup.resolveChunkHandleMethod(LegacyCraftChunk.class, null);
        require(legacy.getParameterCount() == 0, "legacy no-argument CraftChunk handle remains supported");
        require("legacy".equals(legacy.invoke(new LegacyCraftChunk())), "legacy handle method resolves");

        Method paper262 = OceanBlockEntityCleanup.resolveChunkHandleMethod(
                Paper262CraftChunk.class, FakeChunkStatus.class);
        require(paper262.getParameterCount() == 1, "Paper 26.2 ChunkStatus overload is selected");
        require(paper262.getParameterTypes()[0] == FakeChunkStatus.class,
                "Paper 26.2 method parameter type is exact");
        require("full".equals(paper262.invoke(new Paper262CraftChunk(), FakeChunkStatus.FULL)),
                "Paper 26.2 full-status handle resolves");

        require(OceanBlockEntityCleanup.highestReplacedY(65, 65) == 67,
                "column clears through the same buildHeight+2 ceiling used by the water painter");
        require(OceanBlockEntityCleanup.highestReplacedY(92, 65) == 92,
                "a taller pre-carve terrain column is fully cleared");
        require(OceanBlockEntityCleanup.highestReplacedY(1, 65) == 67,
                "short terrain still clears through the configured water ceiling");
        System.out.println("OceanBlockEntityCleanupProbe PASS: legacy and Paper 26.2 handles plus water-column bounds.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
