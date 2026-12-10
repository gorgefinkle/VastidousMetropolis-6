package ch.k42.metropolis.grid.urbanGrid.signs;

public final class HighwaySignpostLayoutProbe {
    private HighwaySignpostLayoutProbe() { }

    public static void main(String[] args) {
        require(HighwaySignpostLayout.cells().size() == 64, "support block count");
        require(HighwaySignpostLayout.worldY(15) == 63, "bottom slab at road level");
        require(HighwaySignpostLayout.worldY(14) == 64, "first wall block above road");
        require(HighwaySignpostLayout.worldY(8) == 70, "lower quartz row height");
        require(HighwaySignpostLayout.worldY(7) == 71, "upper quartz row height");
        require(HighwaySignpostLayout.worldY(6) == 72, "lower trapdoor row height");
        require(HighwaySignpostLayout.worldY(9) == 69, "upper trapdoor row height");

        int[] anchors = HighwaySignpostLayout.signLaterals();
        require(anchors.length == 2 && anchors[0] == 4 && anchors[1] == 10,
                "two lower-centre quartz anchors");
        for (int direction = 0; direction < 4; direction++) {
            HighwaySignpostLayout.LocalPosition first =
                    HighwaySignpostLayout.map(direction, anchors[0]);
            HighwaySignpostLayout.LocalPosition second =
                    HighwaySignpostLayout.map(direction, anchors[1]);
            inside(first);
            inside(second);
            require(manhattan(first, second) == 6, "signs remain six blocks apart");
            require(depth(direction, first) == 2 && depth(direction, second) == 2,
                    "support is two blocks into each incoming chunk");
            require(quartzAt(HighwaySignpostLayout.SIGN_ROW, anchors[0]),
                    "left sign attaches to quartz");
            require(quartzAt(HighwaySignpostLayout.SIGN_ROW, anchors[1]),
                    "right sign attaches to quartz");
        }

        require(count(HighwaySignpostLayout.BlockKind.LOWER_IRON_TRAPDOOR) == 13,
                "lower trapdoor row width");
        require(count(HighwaySignpostLayout.BlockKind.UPPER_IRON_TRAPDOOR) == 11,
                "upper trapdoor row width");
        require(count(HighwaySignpostLayout.BlockKind.SMOOTH_QUARTZ) == 20,
                "two 2x5 quartz mounting panels");
        require(count(HighwaySignpostLayout.BlockKind.POLISHED_TUFF_WALL) == 16,
                "side walls and central divider");
        require(count(HighwaySignpostLayout.BlockKind.POLISHED_TUFF) == 2,
                "lower end blocks");
        require(count(HighwaySignpostLayout.BlockKind.DOUBLE_SMOOTH_STONE_SLAB) == 2,
                "double smooth-stone slab feet");

        System.out.println("PASS R101 highway signpost layout: exact 16-block profile, two quartz anchors, four cardinal transforms.");
    }

    private static long count(HighwaySignpostLayout.BlockKind kind) {
        return HighwaySignpostLayout.cells().stream().filter(cell -> cell.kind() == kind).count();
    }

    private static boolean quartzAt(int row, int lateral) {
        return HighwaySignpostLayout.cells().stream().anyMatch(cell ->
                cell.row() == row && cell.lateral() == lateral
                        && cell.kind() == HighwaySignpostLayout.BlockKind.SMOOTH_QUARTZ);
    }

    private static int depth(int direction, HighwaySignpostLayout.LocalPosition p) {
        return switch (direction) {
            case HighwaySignpostLayout.NORTH -> p.z() == 13 ? 2 : -1;
            case HighwaySignpostLayout.EAST -> p.x() == 2 ? 2 : -1;
            case HighwaySignpostLayout.SOUTH -> p.z() == 2 ? 2 : -1;
            case HighwaySignpostLayout.WEST -> p.x() == 13 ? 2 : -1;
            default -> -1;
        };
    }

    private static int manhattan(HighwaySignpostLayout.LocalPosition a,
                                 HighwaySignpostLayout.LocalPosition b) {
        return Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z());
    }

    private static void inside(HighwaySignpostLayout.LocalPosition p) {
        require(p.x() >= 0 && p.x() < 16 && p.z() >= 0 && p.z() < 16,
                "support cell must remain in owning chunk");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("FAIL R101 highway signpost: " + message);
    }
}
