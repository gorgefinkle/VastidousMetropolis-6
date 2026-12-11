package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

import java.util.HashSet;
import java.util.Set;

/**
 * Unit regression for:
 *   BLOCK | STREET | dry ZONE | HIGHWAY lane | HIGHWAY lane
 *
 * The block expands over the street and dry row only when the complete
 * two-lane highway and both street end-caps remain connected.
 */
public final class HighwayFrontageGapAbsorptionProbe {
    private static final int FACE_LENGTH = 7;
    private static int checks;

    private HighwayFrontageGapAbsorptionProbe() { }

    private static final class Fixture {
        final WorldLayout.Domain domain;
        final WorldLayout.Rect block;
        final int side;
        final Set<Long> laneCells = new HashSet<>();

        Fixture(int side) {
            this.side = side;
            boolean alongX = side < 2;
            this.block = alongX
                    ? new WorldLayout.Rect(0, 0, FACE_LENGTH - 1, 5)
                    : new WorldLayout.Rect(0, 0, 5, FACE_LENGTH - 1);
            this.domain = new WorldLayout.Domain(1, -8, -8, 18, 18, 1);
            this.domain.blocks.add(block);
            this.domain.contexts.put(block, ContextType.RESIDENTIAL);
            fill(block, WorldLayout.BLOCK);

            int first = alongX ? block.minX : block.minZ;
            int last = alongX ? block.maxX : block.maxZ;
            int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
            int dz = side == 0 ? -1 : side == 1 ? 1 : 0;

            for (int at = first; at <= last; at++) {
                int x = alongX ? at : side == 2 ? block.minX : block.maxX;
                int z = alongX ? side == 0 ? block.minZ : block.maxZ : at;
                set(x + dx, z + dz, WorldLayout.STREET);
                set(x + dx * 2, z + dz * 2, WorldLayout.ZONE);
            }

            // Straight, two-lane highway bands continue past both ends so
            // pieceFor() sees the same straight pieces at every face cell.
            for (int at = first - 1; at <= last + 1; at++) {
                int x = alongX ? at : side == 2 ? block.minX : block.maxX;
                int z = alongX ? side == 0 ? block.minZ : block.maxZ : at;
                addLane(x + dx * 3, z + dz * 3);
                addLane(x + dx * 4, z + dz * 4);
            }

            // End streets wrap the original block width. The two frontage
            // rows are also street at the end caps, and the highway continues
            // beyond them rather than ending at the candidate block.
            int a = alongX ? block.minZ : block.minX;
            int b = alongX ? block.maxZ : block.maxX;
            for (int end : new int[]{first - 1, last + 1}) {
                for (int cross = a; cross <= b; cross++) {
                    int x = alongX ? end : cross;
                    int z = alongX ? cross : end;
                    set(x, z, WorldLayout.STREET);
                }
                int x = alongX ? end : side == 2 ? block.minX : block.maxX;
                int z = alongX ? side == 0 ? block.minZ : block.maxZ : end;
                set(x + dx, z + dz, WorldLayout.STREET);
                set(x + dx * 2, z + dz * 2, WorldLayout.STREET);
                addLane(x + dx * 3, z + dz * 3);
                addLane(x + dx * 4, z + dz * 4);
            }
        }

        private void fill(WorldLayout.Rect r, int kind) {
            for (int x = r.minX; x <= r.maxX; x++)
                for (int z = r.minZ; z <= r.maxZ; z++) set(x, z, kind);
        }

        private void set(int x, int z, int kind) {
            if (x < domain.minX || x > domain.maxX || z < domain.minZ || z > domain.maxZ) {
                throw new AssertionError("Fixture coordinate outside domain: " + x + "," + z);
            }
            domain.kind[x - domain.minX][z - domain.minZ] = (byte) kind;
        }

        private void addLane(int x, int z) {
            laneCells.add(key(x, z));
            set(x, z, WorldLayout.LANE);
        }

        HighwayNetwork.Mask highway() {
            return (x, z) -> laneCells.contains(key(x, z));
        }

        WorldLayout.Mask dry() {
            return (x, z) -> false;
        }

        int frontageStreetX() {
            return side == 3 ? block.maxX + 1 : side == 2 ? block.minX - 1 : block.minX;
        }

        int frontageStreetZ() {
            return side == 1 ? block.maxZ + 1 : side == 0 ? block.minZ - 1 : block.minZ;
        }
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    public static void main(String[] args) {
        for (int side = 0; side < 4; side++) testEverySide(side);
        testOriginalSingleRowFrontageStillWorks();
        testUrbanBoundaryHighwayFrontageIsReclaimed();
        testFixedHighwayFrontageIsRetained();
        testValidHighwayBendAlongFrontageIsAccepted();
        testFarmBoundaryCapReframesDryGap();
        testBoundaryCapRejectsUnsafeOwnership();
        testBoundaryCapRejectsParallelExternalStreet();
        testWetGapIsRejected();
        testProtectedFrontageIsRejected();
        testBrokenHighwayIsRejected();
        testMissingEndCapIsRejected();
        testBlockSizeLimitIsHonored();
        testLandmarkIsNotExpanded();
        System.out.println("PASS HighwayFrontageGapAbsorptionProbe checks=" + checks);
    }

    private static void testEverySide(int side) {
        Fixture f = new Fixture(side);
        int changed = HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17);
        require(changed == FACE_LENGTH * 2, "side " + side + " must absorb street + dry row");
        require(f.domain.blocks.size() == 1, "side " + side + " must keep one district");
        WorldLayout.Rect grown = f.domain.blocks.get(0);
        require(grown.width() == (side < 2 ? FACE_LENGTH : 8)
                        && grown.depth() == (side < 2 ? 8 : FACE_LENGTH),
                "side " + side + " must grow by exactly two chunks and remain rectangular: " + grown);
        require(grown.minX == (side == 2 ? -2 : 0)
                        && grown.maxX == (side == 3 ? 7 : side == 2 ? 5 : FACE_LENGTH - 1)
                        && grown.minZ == (side == 0 ? -2 : 0)
                        && grown.maxZ == (side == 1 ? 7 : side < 2 ? 5 : FACE_LENGTH - 1),
                "side " + side + " produced the wrong expanded rectangle: " + grown);
        require(f.domain.contexts.get(grown) == ContextType.RESIDENTIAL,
                "side " + side + " must preserve the district context");
        for (int at = 0; at < FACE_LENGTH; at++) {
            int x = side < 2 ? at : side == 2 ? -1 : 6;
            int z = side < 2 ? side == 0 ? -1 : 6 : at;
            require(f.domain.kindAt(x, z) == WorldLayout.BLOCK,
                    "side " + side + " did not absorb the original frontage street");
            int gx = x + (side == 2 ? -1 : side == 3 ? 1 : 0);
            int gz = z + (side == 0 ? -1 : side == 1 ? 1 : 0);
            require(f.domain.kindAt(gx, gz) == WorldLayout.BLOCK,
                    "side " + side + " did not absorb the intervening dry strip");
        }
        for (long lane : f.laneCells) {
            int x = (int) (lane >> 32);
            int z = (int) lane;
            require(f.domain.kindAt(x, z) == WorldLayout.LANE,
                    "side " + side + " must not alter highway lane ownership");
        }
        require(HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17) == 0,
                "side " + side + " must be idempotent");
    }

    private static void testOriginalSingleRowFrontageStillWorks() {
        Fixture f = new Fixture(3);
        int x = f.block.maxX;
        for (int z = f.block.minZ - 1; z <= f.block.maxZ + 1; z++) {
            int gapX = x + 2;
            int farLaneX = x + 4;
            f.set(gapX, z, WorldLayout.LANE);
            f.laneCells.add(key(gapX,z));
            f.laneCells.remove(key(farLaneX,z));
            f.set(farLaneX, z, WorldLayout.ZONE);
        }
        int changed = HighwayFrontageRoads.prevent(f.domain, f.highway(), 17);
        require(changed == FACE_LENGTH, "legacy direct frontage must still absorb exactly one street row");
        WorldLayout.Rect grown = f.domain.blocks.get(0);
        require(grown.width() == 7 && grown.depth() == FACE_LENGTH,
                "legacy direct frontage must retain its one-row expansion");
        for (int z = f.block.minZ; z <= f.block.maxZ; z++) {
            require(f.domain.kindAt(f.block.maxX + 1,z) == WorldLayout.BLOCK,
                    "legacy direct frontage street must become block");
            require(f.domain.kindAt(f.block.maxX + 2,z) == WorldLayout.LANE
                            && f.domain.kindAt(f.block.maxX + 3,z) == WorldLayout.LANE,
                    "legacy direct frontage highway must remain two lanes");
        }
    }

    private static void testUrbanBoundaryHighwayFrontageIsReclaimed() {
        Fixture f = new Fixture(3);
        int x = f.block.maxX + 1;
        // The original fixture represents BLOCK | STREET | ZONE | LANE | LANE
        // for preventDryGaps(). This direct-frontage case must instead be the
        // audited BLOCK | STREET | LANE | LANE topology, including both end caps.
        for (int z = f.block.minZ - 1; z <= f.block.maxZ + 1; z++) {
            f.laneCells.remove(key(x + 2, z));
            f.laneCells.remove(key(x + 3, z));
            f.set(x + 1, z, WorldLayout.LANE);
            f.laneCells.add(key(x + 1, z));
            f.set(x + 2, z, WorldLayout.LANE);
            f.laneCells.add(key(x + 2, z));
            f.set(x + 3, z, WorldLayout.ZONE);
        }
        for (int z = f.block.minZ; z <= f.block.maxZ; z++) f.domain.urbanBoundaryRoads.add(key(x, z));
        int changed = HighwayFrontageRoads.prevent(f.domain, f.highway(), 17);
        require(changed == FACE_LENGTH, "complete highway should absorb ordinary urban frontage");
        require(f.domain.blocks.get(0).maxX == f.block.maxX + 1, "block should grow one frontage row");
        for (int z = f.block.minZ; z <= f.block.maxZ; z++) {
            require(f.domain.kindAt(x, z) == WorldLayout.BLOCK, "frontage must become block");
            require(!f.domain.urbanBoundaryRoads.contains(key(x, z)), "stale frontage marker must be removed");
            require(f.domain.kindAt(x + 1, z) == WorldLayout.LANE
                    && f.domain.kindAt(x + 2, z) == WorldLayout.LANE, "both highway lanes must remain");
        }
        checks++;
    }
    private static void testFixedHighwayFrontageIsRetained() {
        Fixture f = new Fixture(3);
        f.domain.fixedRoadBeforeCarve = new boolean[f.domain.kind.length][f.domain.kind[0].length];
        int x = f.block.maxX + 1;
        for (int z = f.block.minZ; z <= f.block.maxZ; z++) {
            f.domain.fixedRoadBeforeCarve[x - f.domain.minX][z - f.domain.minZ] = true;
        }
        require(HighwayFrontageRoads.prevent(f.domain, f.highway(), 17) == 0, "fixed frontage must remain");
        require(f.domain.blocks.get(0).maxX == f.block.maxX, "fixed road must prevent expansion");
        checks++;
    }

    private static void testValidHighwayBendAlongFrontageIsAccepted() {
        Fixture f = new Fixture(3);
        int outerX = f.block.maxX + 3;
        int innerX = f.block.maxX + 4;
        int bendZ = f.block.minZ - 1;

        // Construct a real 2x2 HighwayNetwork bend at the north end:
        // outer turn (outerX,bendZ), inner turn (innerX,bendZ+1),
        // with the two associated straight cells.
        f.addLane(innerX + 1, bendZ);
        f.addLane(innerX + 1, f.block.minZ);

        int[] outer = HighwayNetwork.bendInfo(f.highway(), outerX, bendZ);
        int[] straight = HighwayNetwork.bendInfo(f.highway(), outerX, f.block.minZ);
        int[] inner = HighwayNetwork.bendInfo(f.highway(), innerX, f.block.minZ);
        require(outer != null && outer[0] == HighwayNetwork.BEND_OUTER,
                "test fixture must contain a recognized outer highway bend");
        require(straight != null && straight[0] == HighwayNetwork.BEND_STRAIGHT,
                "test fixture must contain the recognized bend's straight");
        require(inner != null && inner[0] == HighwayNetwork.BEND_INNER,
                "test fixture must contain the recognized inner highway bend");

        int changed = HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17);
        require(changed == FACE_LENGTH * 2,
                "a complete two-lane bend at the end of the frontage must not strand the dry gap");
        require(f.domain.blocks.get(0).width() == 8 && f.domain.blocks.get(0).depth() == FACE_LENGTH,
                "curved highway frontage must still produce a legal rectangle");
        for (long lane : f.laneCells) {
            int x = (int) (lane >> 32);
            int z = (int) lane;
            require(f.domain.kindAt(x,z) == WorldLayout.LANE,
                    "the bend's highway cells must remain highway-owned");
        }
    }


    private static final class FarmBoundaryFixture {
        final WorldLayout.Domain domain = new WorldLayout.Domain(1, -40, -205, -20, -190, 1);
        final WorldLayout.Rect block = new WorldLayout.Rect(-35, -197, -30, -190);
        final Set<Long> lanes = new HashSet<>();

        FarmBoundaryFixture() {
            domain.blocks.add(block);
            domain.contexts.put(block, ContextType.FARM);
            for (int x=block.minX;x<=block.maxX;x++)
                for (int z=block.minZ;z<=block.maxZ;z++) set(x,z,WorldLayout.BLOCK);

            // Seven-cell east frontage: ordinary street, dry owned zone,
            // then two continuous N/S highway lanes.
            for (int z=-197;z<=-191;z++) {
                set(-29,z,WorldLayout.STREET);
                set(-28,z,WorldLayout.ZONE);
            }

            // Northern existing road end-cap closes the same seven-cell face.
            for (int x=-36;x<=-28;x++) set(x,-198,WorldLayout.STREET);
            for (int z=-199;z<=-189;z++) {
                addLane(-27,z);
                addLane(-26,z);
            }

            // Southern FARM row is the only proposed donation. Existing
            // streets at both ends and the shore approach already connect it.
            set(-36,-190,WorldLayout.STREET);
            set(-29,-190,WorldLayout.STREET);
            set(-28,-190,WorldLayout.STREET);
            domain.fixedRoadBeforeCarve = new boolean[domain.kind.length][domain.kind[0].length];
            domain.shoreRoad = new boolean[domain.kind.length][domain.kind[0].length];
            domain.fixedRoadBeforeCarve[-36-domain.minX][-190-domain.minZ] = true;
            domain.shoreRoad[-28-domain.minX][-190-domain.minZ] = true;
        }

        void set(int x,int z,int kind) {
            domain.kind[x-domain.minX][z-domain.minZ]=(byte)kind;
        }

        void addLane(int x,int z) {
            lanes.add(key(x,z));
            // Highway masks legitimately extend beyond the owning district
            // domain so road piece classification can inspect continuations.
            if (x>=domain.minX && x<=domain.maxX && z>=domain.minZ && z<=domain.maxZ) {
                set(x,z,WorldLayout.LANE);
            }
        }

        HighwayNetwork.Mask highway() { return (x,z)->lanes.contains(key(x,z)); }
        WorldLayout.Mask dry() { return (x,z)->false; }
    }

    private static void testFarmBoundaryCapReframesDryGap() {
        FarmBoundaryFixture f = new FarmBoundaryFixture();
        int changed = HighwayFrontageRoads.preventDryGaps(
                f.domain, f.dry(), f.highway(), 7, 17);
        require(changed == 20, "FARM boundary-cap reframe must donate six cells and absorb fourteen");
        require(f.domain.blocks.size()==1, "boundary-cap reframe must preserve one FARM rectangle");
        WorldLayout.Rect grown=f.domain.blocks.get(0);
        require(grown.minX==-35 && grown.maxX==-28 && grown.minZ==-197 && grown.maxZ==-191,
                "boundary-cap reframe must create the expected 8x7 FARM rectangle: "+grown);
        require(grown.width()==8 && grown.depth()==7, "reframed FARM rectangle must be 8x7");
        require(f.domain.contexts.get(grown)==ContextType.FARM, "reframe must retain FARM context");
        for(int x=-35;x<=-30;x++) {
            require(f.domain.kindAt(x,-190)==WorldLayout.STREET,
                    "donated southern FARM row must become public street");
            require(f.domain.ruralBoundaryRoads.contains(key(x,-190)),
                    "donated south-street cells must be protected from Morphomos dissolution");
        }
        for(int x=-36;x<=-28;x++) {
            require(f.domain.kindAt(x,-190)==WorldLayout.STREET,
                    "existing southern junction street must remain intact");
            require(f.domain.ruralBoundaryRoads.contains(key(x,-190)),
                    "the complete south junction must be protected");
        }
        for(int z=-197;z<=-191;z++) {
            require(f.domain.kindAt(-29,z)==WorldLayout.BLOCK,
                    "ordinary east frontage street must be absorbed");
            require(f.domain.kindAt(-28,z)==WorldLayout.BLOCK,
                    "owned dry frontage strip must be absorbed");
        }
        require(f.domain.kindAt(-28,-190)==WorldLayout.STREET,
                "fixed shore-road cell must not be absorbed");
        require(f.domain.kindAt(-36,-190)==WorldLayout.STREET,
                "fixed west junction must not be overwritten");
        for(long lane:f.lanes) {
            int x=(int)(lane>>32),z=(int)lane;
            if(x>=f.domain.minX && x<=f.domain.maxX && z>=f.domain.minZ && z<=f.domain.maxZ) {
                require(f.domain.kindAt(x,z)==WorldLayout.LANE,
                        "highway lane must remain highway-owned at ("+x+","+z+") kind="+f.domain.kindAt(x,z));
            }
        }
        require(HighwayFrontageRoads.preventDryGaps(f.domain,f.dry(),f.highway(),7,17)==0,
                "FARM boundary-cap reframe must be idempotent");
    }

    private static void testBoundaryCapRejectsUnsafeOwnership() {
        FarmBoundaryFixture wet=new FarmBoundaryFixture();
        WorldLayout.Mask capWater=(x,z)->x==-32&&z==-190;
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                wet.domain,capWater,wet.highway(),wet.block,3,7,17)==null,
                "water-owned FARM cap cell must reject reframe");

        FarmBoundaryFixture unowned=new FarmBoundaryFixture();
        unowned.domain.owned[-32-unowned.domain.minX][-190-unowned.domain.minZ]=false;
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                unowned.domain,unowned.dry(),unowned.highway(),unowned.block,3,7,17)==null,
                "unowned FARM cap cell must reject reframe");

        FarmBoundaryFixture wrongKind=new FarmBoundaryFixture();
        wrongKind.set(-32,-190,WorldLayout.ZONE);
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                wrongKind.domain,wrongKind.dry(),wrongKind.highway(),wrongKind.block,3,7,17)==null,
                "non-BLOCK cap cell must reject reframe");

        FarmBoundaryFixture wrongContext=new FarmBoundaryFixture();
        wrongContext.domain.contexts.put(wrongContext.block,ContextType.RESIDENTIAL);
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                wrongContext.domain,wrongContext.dry(),wrongContext.highway(),wrongContext.block,3,7,17)==null,
                "non-FARM district must not donate a rural boundary cap");

        FarmBoundaryFixture missingStreet=new FarmBoundaryFixture();
        missingStreet.set(-36,-190,WorldLayout.ZONE);
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                missingStreet.domain,missingStreet.dry(),missingStreet.highway(),missingStreet.block,3,7,17)==null,
                "missing west street connection must reject reframe");

        FarmBoundaryFixture missingShore=new FarmBoundaryFixture();
        missingShore.set(-28,-190,WorldLayout.ZONE);
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                missingShore.domain,missingShore.dry(),missingShore.highway(),missingShore.block,3,7,17)==null,
                "missing east shore-street connection must reject reframe");

        FarmBoundaryFixture missingLane=new FarmBoundaryFixture();
        missingLane.lanes.remove(key(-27,-190));
        missingLane.set(-27,-190,WorldLayout.ZONE);
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                missingLane.domain,missingLane.dry(),missingLane.highway(),missingLane.block,3,7,17)==null,
                "missing highway lane must reject reframe");
    }

    private static void testBoundaryCapRejectsParallelExternalStreet() {
        FarmBoundaryFixture f = new FarmBoundaryFixture();
        // This road is owned by the neighboring domain and therefore does
        // not appear in the local Domain.kind array.
        WorldLayout.Mask outsideParallelRoad = (x,z) -> z == -189 && x >= -35 && x <= -30;
        require(HighwayFrontageRoads.eligibleFarmBoundaryCapCore(
                f.domain,f.dry(),f.highway(),f.block,3,7,17,outsideParallelRoad)==null,
                "an existing two-chunk external street must veto the donated FARM cap");
        require(HighwayFrontageRoads.preventDryGaps(
                f.domain,f.dry(),f.highway(),7,17,outsideParallelRoad)==0,
                "a domain-edge FARM cap must not create a second road beside an external street");
        require(f.domain.blocks.size()==1 && f.domain.blocks.get(0)==f.block,
                "external parallel-road veto must preserve the original FARM rectangle");
        checks++;
    }

    private static void testWetGapIsRejected() {
        Fixture f = new Fixture(3);
        WorldLayout.Mask water = (x, z) -> x == f.block.maxX + 2 && z == 3;
        require(HighwayFrontageRoads.preventDryGaps(f.domain, water, f.highway(), 7, 17) == 0,
                "a water-owned cell in the gap must not become district");
        require(f.domain.blocks.get(0) == f.block,
                "water ownership rejection must leave the original block object untouched");
        checks++;
    }

    private static void testProtectedFrontageIsRejected() {
        Fixture f = new Fixture(3);
        f.domain.ruralBoundaryRoads.add(key(f.block.maxX + 1, 3));
        require(HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17) == 0,
                "a protected frontage street must not be absorbed");
        require(f.domain.blocks.get(0).maxX == f.block.maxX,
                "protected frontage rejection must not resize the district");
    }

    private static void testBrokenHighwayIsRejected() {
        Fixture f = new Fixture(3);
        f.laneCells.remove(key(f.block.maxX + 4, 3));
        f.set(f.block.maxX + 4, 3, WorldLayout.ZONE);
        require(HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17) == 0,
                "a missing lane in the complete face must reject absorption");
    }

    private static void testMissingEndCapIsRejected() {
        Fixture f = new Fixture(3);
        f.set(f.block.maxX + 2, f.block.minZ - 1, WorldLayout.ZONE);
        require(HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17) == 0,
                "a missing second end-cap street must reject absorption");
    }

    private static void testBlockSizeLimitIsHonored() {
        Fixture f = new Fixture(3);
        require(HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 7) == 0,
                "an 8-wide expansion must be refused when the maximum is 7");
    }

    private static void testLandmarkIsNotExpanded() {
        Fixture f = new Fixture(3);
        f.domain.landmarks.put(f.block, null);
        require(HighwayFrontageRoads.preventDryGaps(f.domain, f.dry(), f.highway(), 7, 17) == 0,
                "a landmark footprint must remain immutable");
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
