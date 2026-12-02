package ch.k42.metropolis.grid.urbanGrid.farm;

import java.util.HashMap;
import java.util.Map;

/** Deterministic, orientation, flood and chunk-slice probe for the rebuilt silo. */
public final class AbandonedSiloGeometryProbe {
    private record Pos(int x, int y, int z) {}
    private record State(int id, int data) {}

    private static final class Capture implements FarmAbandonedSiloGeometry.Sink {
        final Map<Pos, State> blocks = new HashMap<>();
        final int chunkX, chunkZ;
        final boolean clipped;

        Capture() { this(0, 0, false); }
        Capture(int chunkX, int chunkZ, boolean clipped) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.clipped = clipped;
        }

        @Override public void set(int x, int y, int z, int id, int data) {
            if (clipped && (Math.floorDiv(x, 16) != chunkX || Math.floorDiv(z, 16) != chunkZ)) return;
            blocks.put(new Pos(x, y, z), new State(id, data));
        }

        @Override public void chest(int x, int y, int z, int facing, int salt, int tier) {
            set(x, y, z, 54, facing);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static Capture render(int cx, int cz, int ground, int minY, long seed,
                                  int orientation, int hatch, int facility, boolean flooded) {
        Capture capture = new Capture();
        FarmAbandonedSiloGeometry.paint(capture, cx, cz, ground, minY, seed,
                orientation, hatch, facility, flooded);
        return capture;
    }

    public static void main(String[] args) {
        final int cx = 1024, cz = -512, ground = 72, minY = -64;
        final long seed = 0x6A09E667F3BCC909L;
        int states = 0;
        for (int orientation = 0; orientation < 4; orientation++) {
            for (int hatch = 0; hatch < 4; hatch++) {
                for (int facility = 0; facility < 3; facility++) {
                    for (boolean flooded : new boolean[]{false, true}) {
                        Capture full = render(cx, cz, ground, minY, seed,
                                orientation, hatch, facility, flooded);
                        require(!full.blocks.isEmpty(), "empty geometry");
                        require(full.blocks.containsKey(new Pos(cx, ground, cz)) || hatch != 0,
                                "sealed hatch did not cover the shaft centre");
                        boolean bed = false, book = false, door = false;
                        for (Map.Entry<Pos, State> entry : full.blocks.entrySet()) {
                            Pos p = entry.getKey();
                            State s = entry.getValue();
                            require(Math.abs(p.x - cx) <= FarmAbandonedSiloGeometry.EXTENT,
                                    "x extent escaped reservation: " + p);
                            require(Math.abs(p.z - cz) <= FarmAbandonedSiloGeometry.EXTENT,
                                    "z extent escaped reservation: " + p);
                            require(p.y >= minY && p.y < 320, "y outside build range: " + p);
                            bed |= s.id == 26;
                            book |= s.id == 47;
                            door |= s.id == 71;

                        }
                        if (facility < 2) {
                            require(bed && book && door, "facility lacks beds/books/security doors");
                        } else {
                            require(!bed && !book, "NONE facility roll still painted occupied rooms");
                        }
                        // A road-free hatch surrounds the surface; no driveway,
                        // gate, road material or ladder reaches the exterior.
                        for (Map.Entry<Pos, State> entry : full.blocks.entrySet()) {
                            Pos p = entry.getKey();
                            State block = entry.getValue();
                            if (p.y >= ground - 1) {
                                require(block.id != 13 && block.id != 208 && block.id != 107,
                                        "surface road / path / vehicle gate found: " + p);
                                require(block.id != 85, "surface fence found: " + p);
                                require(block.id != 65, "ladder reaches the surface: " + p);
                            }
                        }
                        int facilityBase = Math.max(minY + 12, ground - 64);
                        int shaftBottom = Math.max(minY + 8, facilityBase - 2);
                        State shaftWater = full.blocks.get(new Pos(cx, shaftBottom + 10, cz));
                        require((shaftWater != null && shaftWater.id == 9) == flooded,
                                "flood state did not match the shaft waterline");
                        Capture repeat = render(cx, cz, ground, minY, seed,
                                orientation, hatch, facility, flooded);
                        require(full.blocks.equals(repeat.blocks), "generation is not deterministic");
                        states++;
                    }
                }
            }
        }

        // A no-facility roll still retains the shaft but leaves the detached
        // building's blast-door position untouched.
        int facilityBase = Math.max(minY + 12, ground - 64);
        Capture noFacility = render(cx, cz, ground, minY, seed, 0, 0, 2, false);
        require(!noFacility.blocks.containsKey(new Pos(cx + 28, facilityBase + 11, cz)),
                "optional NONE roll still constructed the lower facility entrance");

        // Surface aperture states must materially differ: sealed covers the
        // shaft centre, half-open exposes it.
        Capture sealed = render(cx, cz, ground, minY, seed, 0, 0, 0, false);
        Capture open = render(cx, cz, ground, minY, seed, 0, 2, 0, false);
        State sealedCentre = sealed.blocks.get(new Pos(cx, ground, cz));
        State openCentre = open.blocks.get(new Pos(cx, ground, cz));
        require(sealedCentre != null && sealedCentre.id != 0, "sealed hatch centre is open");
        require(openCentre != null && openCentre.id == 0, "half-open hatch does not expose the shaft");

        // Full geometry and a representative chunk slice must be identical.
        int chunkX = Math.floorDiv(cx + 20, 16);
        int chunkZ = Math.floorDiv(cz + 4, 16);
        Capture full = render(cx, cz, ground, minY, seed, 1, 1, 1, true);
        Capture slice = new Capture(chunkX, chunkZ, true);
        FarmAbandonedSiloGeometry.paint(slice, cx, cz, ground, minY, seed, 1, 1, 1, true);
        Map<Pos, State> expected = new HashMap<>();
        for (Map.Entry<Pos, State> e : full.blocks.entrySet()) {
            Pos p = e.getKey();
            if (Math.floorDiv(p.x, 16) == chunkX && Math.floorDiv(p.z, 16) == chunkZ) {
                expected.put(p, e.getValue());
            }
        }
        require(expected.equals(slice.blocks), "chunk-slice replay differs from full render");
        System.out.println("PASS silo variants=" + states
                + " hatch=4 facilityTypes=2 optionalFacility=true floodStates=2 orientations=4");
        System.out.println("PASS sealed/half-open aperture, full facility furnishings and door states");
        System.out.println("PASS deterministic render, bounds, flood state, chunk-slice parity");
    }
}
