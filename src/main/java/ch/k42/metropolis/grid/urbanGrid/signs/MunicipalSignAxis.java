package ch.k42.metropolis.grid.urbanGrid.signs;

import org.bukkit.block.BlockFace;

/**
 * Municipal sign boards are deliberately constrained to the two horizontal
 * axes. A north/south-facing source marker produces an X-long board; an
 * east/west-facing source marker produces a Z-long board.
 */
public final class MunicipalSignAxis {
    public enum Axis {
        X("x"),
        Z("z");

        private final String propertyValue;

        Axis(String propertyValue) {
            this.propertyValue = propertyValue;
        }

        public String propertyValue() {
            return this.propertyValue;
        }
    }

    private MunicipalSignAxis() {
    }

    public static Axis fromFacing(BlockFace facing) {
        if (facing == null) return Axis.X;
        return Math.abs(facing.getModZ()) >= Math.abs(facing.getModX()) ? Axis.X : Axis.Z;
    }

    public static Axis fromProperties(String properties) {
        if (properties != null) {
            for (String property : properties.split(",")) {
                String trimmed = property.trim();
                if ("axis=z".equalsIgnoreCase(trimmed)) return Axis.Z;
            }
        }
        return Axis.X;
    }
}
