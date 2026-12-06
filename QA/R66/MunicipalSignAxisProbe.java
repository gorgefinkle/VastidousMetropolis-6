package ch.k42.metropolis.grid.urbanGrid.signs;

import org.bukkit.block.BlockFace;

public final class MunicipalSignAxisProbe {
    public static void main(String[] args) {
        expect(MunicipalSignAxis.Axis.X, BlockFace.NORTH);
        expect(MunicipalSignAxis.Axis.X, BlockFace.SOUTH);
        expect(MunicipalSignAxis.Axis.Z, BlockFace.EAST);
        expect(MunicipalSignAxis.Axis.Z, BlockFace.WEST);
        expect(MunicipalSignAxis.Axis.X, BlockFace.NORTH_NORTH_EAST);
        expect(MunicipalSignAxis.Axis.Z, BlockFace.EAST_NORTH_EAST);
        if (MunicipalSignAxis.yaw(MunicipalSignAxis.Axis.X) != 0.0f) {
            throw new AssertionError("X-axis signs must use 0 degree yaw");
        }
        if (MunicipalSignAxis.yaw(MunicipalSignAxis.Axis.Z) != 90.0f) {
            throw new AssertionError("Z-axis signs must use 90 degree yaw");
        }
        System.out.println("MunicipalSignAxisProbe PASS: horizontal cardinals and standing-sign diagonals snap to X or Z; no diagonal yaw");
    }

    private static void expect(MunicipalSignAxis.Axis expected, BlockFace input) {
        MunicipalSignAxis.Axis actual = MunicipalSignAxis.fromFacing(input);
        if (actual != expected) throw new AssertionError(input + " -> " + actual + ", expected " + expected);
    }
}
