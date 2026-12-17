package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.ocean.OceanConfig;
import ch.k42.metropolis.grid.urbanGrid.river.RiverConfig;

/**
 * A temporary creek planning lattice contains dry cells by design. If the
 * creek reclaim solver cannot fit a framed parcel, an interior leftover must
 * fail closed as UNCLAIMED rather than being mistaken for physical shoreline.
 */
public final class CreekReclaimOwnershipProbe {
    private static int checks;

    private static void ok(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        boolean oldRiver = RiverConfig.isRiverEnabled();
        boolean oldOcean = OceanConfig.isOceanEnabled();
        try {
            // Keep the test WaterField's only physical water source in the
            // synthetic creek reservation below.
            RiverConfig.setRiverEnabled(false);
            OceanConfig.setOceanEnabled(false);

            WaterField water = new WaterField(null, null, null, 64);
            water.setCreeks(new WaterField.CreekSource() {
                @Override public boolean waterOrBank(int x, int z) {
                    return x == 8 && z == 8;
                }
                @Override public boolean reservedBankAt(int x, int z) {
                    return x == 8 && z == 8;
                }
                @Override public boolean hasExactBankReservation() { return true; }
                @Override public boolean useRiverPlanningLattice() { return true; }
            });

            int targetX = 27, targetZ = 27;
            int bankX = 8, bankZ = 8;
            ok(water.kindAt(targetX, targetZ) == WaterField.Kind.NONE,
                    "the test cell is not physical creek water or bank");
            ok(water.zoneKind(targetX, targetZ) == WaterField.Kind.CREEK,
                    "the broad creek planning zone still reserves the cell during carving");
            ok(water.at(targetX, targetZ),
                    "the temporary creek lattice remains in the carve-exclusion mask");
            ok(water.isCreekPlanningOnlyDryAt(targetX, targetZ),
                    "the target is explicitly identified as temporary creek-planning dry ground");
            ok(!PlannedShoreOwnership.shoreOwns(water, targetX, targetZ),
                    "temporary creek-planning dry ground is not treated as real shore");
            ok(PlannedShoreOwnership.shoreOwns(water, bankX, bankZ),
                    "the actual reserved creek bank remains a legitimate shore owner");

            // This six-by-six interior has no legal 7x7 minimum CreekReclaim
            // rectangle. It therefore exercises the exact leftover path rather
            // than a hand-written ZONE cell which the reclaim pass might own.
            WorldLayout.Domain domain = new WorldLayout.Domain(91, 24, 24, 29, 29, 1);
            for (int x = 0; x < domain.kind.length; x++) {
                java.util.Arrays.fill(domain.kind[x], (byte)WorldLayout.ZONE);
            }
            CreekReclaim.Result reclaim = CreekReclaim.apply(domain, water, 7, 14, 0x109L);
            ok(reclaim.blocks == 0, "too-small creek envelope accepts no fake district");
            ok(reclaim.leftoverDryCells == 36,
                    "the complete 6x6 temporary dry envelope is reported as leftover");

            PlannedShoreOwnership.Prepared shore = new PlannedShoreOwnership.Prepared(
                    water, domain.minX, domain.minZ, domain.maxX, domain.maxZ);
            ok(!shore.owns(targetX, targetZ),
                    "prepared shore ownership excludes the dry planning envelope");
            ok(shore.owns(bankX, bankZ),
                    "prepared ownership still recognizes the actual creek bank");
            DryRemainderOwnership.Result ownership = DryRemainderOwnership.commit(domain, water, shore);
            ok(domain.kind[targetX - domain.minX][targetZ - domain.minZ] == WorldLayout.UNCLAIMED,
                    "an unfillable interior creek-planning remainder stays UNCLAIMED");
            ok(ownership.unresolved > 0,
                    "the unfillable interior creek-planning remainder increments unresolved ownership");

            System.out.println("CreekReclaimOwnershipProbe PASS checks=" + checks
                    + " reclaimLeftover=" + reclaim.leftoverDryCells
                    + " unresolved=" + ownership.unresolved);
        } finally {
            RiverConfig.setRiverEnabled(oldRiver);
            OceanConfig.setOceanEnabled(oldOcean);
        }
    }
}
