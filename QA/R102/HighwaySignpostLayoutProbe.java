package ch.k42.metropolis.grid.urbanGrid.signs;

public final class HighwaySignpostLayoutProbe {
    public static void main(String[] args) {
        if (HighwaySignpostLayout.SUPPORT_DEPTH != 1) throw new AssertionError("support is not one block from the edge");
        if (HighwaySignpostLayout.worldY(16) != 63) throw new AssertionError("footing must remain on road surface");
        if (HighwaySignpostLayout.worldY(6) != 73) throw new AssertionError("top must be one block taller");
        if (HighwaySignpostLayout.rightHalfSignLateral() != 10) throw new AssertionError("wrong driver-right sign blade");
        int wallCourses = 0;
        for (HighwaySignpostLayout.Cell cell : HighwaySignpostLayout.cells()) {
            if (cell.kind() == HighwaySignpostLayout.BlockKind.POLISHED_TUFF_WALL
                    && cell.row() >= 10 && cell.row() <= 14) wallCourses++;
            if (cell.kind() == HighwaySignpostLayout.BlockKind.POLISHED_TUFF_WALL
                    && cell.row() == 15) throw new AssertionError("roof/cap row must not be a sixth wall course");
        }
        if (wallCourses != 10) throw new AssertionError("expected five wall courses on both side columns");
        long caps = HighwaySignpostLayout.cells().stream()
                .filter(cell -> cell.row() == 15
                        && cell.kind() == HighwaySignpostLayout.BlockKind.POLISHED_TUFF).count();
        if (caps != 2) throw new AssertionError("both side columns need a polished-tuff cap before the footing");
        for (HighwaySignpostLayout.Cell cell : HighwaySignpostLayout.rightHalfCells()) {
            if (cell.lateral() < 7) throw new AssertionError("left-half cell leaked into half-post");
        }
        int[][] expected = {{10,14},{1,10},{5,1},{14,5}};
        for (int direction = 0; direction < 4; direction++) {
            HighwaySignpostLayout.LocalPosition p =
                    HighwaySignpostLayout.map(direction, HighwaySignpostLayout.rightHalfSignLateral());
            if (p.x() != expected[direction][0] || p.z() != expected[direction][1]) {
                throw new AssertionError("right-side mapping wrong for direction " + direction + ": " + p);
            }
        }
        System.out.println("PASS R102 highway signpost layout probe");
    }
}
