package ch.k42.metropolis.grid.urbanGrid.clipboard;

/** Both legacy sponge marker materials must produce the same spawner restoration behavior. */
public final class SpawnerMarkerPolicyProbe {
    public static void main(String[] args) {
        require(SpawnerMarkerPolicy.isSpawnerMarkerName("SPONGE"), "regular sponge marker accepted");
        require(SpawnerMarkerPolicy.isSpawnerMarkerName("WET_SPONGE"), "wet sponge marker accepted");
        require(SpawnerMarkerPolicy.isSpawnerMarkerName("minecraft:wet_sponge"), "namespaced wet sponge accepted");
        require(SpawnerMarkerPolicy.isSpawnerMarkerName("sponge"), "case-insensitive marker accepted");
        require(!SpawnerMarkerPolicy.isSpawnerMarkerName("STONE"), "ordinary block rejected");
        require(!SpawnerMarkerPolicy.isSpawnerMarkerName(null), "null marker rejected");
        System.out.println("SpawnerMarkerPolicyProbe PASS: SPONGE and WET_SPONGE markers accepted consistently.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
