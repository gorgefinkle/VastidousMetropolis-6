package ch.k42.metropolis.grid.urbanGrid.signs;

import org.bukkit.block.BlockFace;

/** Two-axis orientation rule for every municipal sign panel. */
public final class MunicipalSignAxis {
    public enum Axis { X, Z }

    private MunicipalSignAxis() { }

    /**
     * The sign face normal is snapped to its dominant horizontal component.
     * A north/south normal makes a panel whose long edge runs on X; east/west
     * makes a panel whose long edge runs on Z.
     */
    public static Axis fromFacing(BlockFace facing) {
        if (facing == null) return Axis.X;
        return Math.abs(facing.getModZ()) >= Math.abs(facing.getModX()) ? Axis.X : Axis.Z;
    }

    /** Only 0 and 90 degrees are legal panel rotations. */
    public static float yaw(Axis axis) {
        return axis == Axis.Z ? 90.0f : 0.0f;
    }
}
