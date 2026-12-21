package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.Random;

/** Exact equivalence test for reusable-queue connected-component cropping. */
public final class LayoutSearchFloodCropProbe {
    private static int checks;

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static boolean[][] referenceComponent(boolean[][] source, int sx, int sz) {
        int width = source.length, height = source[0].length;
        boolean[][] component = new boolean[width][height];
        int[] queue = new int[width * height];
        int head = 0, tail = 0;
        queue[tail++] = sx * height + sz;
        component[sx][sz] = true;
        while (head < tail) {
            int cell = queue[head++];
            int x = cell / height, z = cell % height;
            if (x > 0 && source[x - 1][z] && !component[x - 1][z]) {
                component[x - 1][z] = true;
                queue[tail++] = (x - 1) * height + z;
            }
            if (x + 1 < width && source[x + 1][z] && !component[x + 1][z]) {
                component[x + 1][z] = true;
                queue[tail++] = (x + 1) * height + z;
            }
            if (z > 0 && source[x][z - 1] && !component[x][z - 1]) {
                component[x][z - 1] = true;
                queue[tail++] = x * height + z - 1;
            }
            if (z + 1 < height && source[x][z + 1] && !component[x][z + 1]) {
                component[x][z + 1] = true;
                queue[tail++] = x * height + z + 1;
            }
        }
        return component;
    }

    private static void samePiece(LayoutSearch.Piece actual, LayoutSearch.Piece expected,
                                  String label) {
        require(actual.offsetX == expected.offsetX && actual.offsetZ == expected.offsetZ,
                label + ": source offsets changed");
        require(actual.mask.length == expected.mask.length
                        && actual.mask[0].length == expected.mask[0].length,
                label + ": padded crop dimensions changed");
        for (int x = 0; x < expected.mask.length; x++) {
            for (int z = 0; z < expected.mask[x].length; z++) {
                require(actual.mask[x][z] == expected.mask[x][z],
                        label + ": cropped cell changed at " + x + "," + z);
            }
        }
    }

    private static void fixedCases() {
        boolean[][] diagonal = new boolean[5][5];
        diagonal[0][0] = true;
        diagonal[1][1] = true;
        boolean[][] seen = new boolean[5][5];
        int[] queue = new int[25];
        LayoutSearch.Piece first = LayoutSearch.floodCrop(diagonal, seen, 0, 0, 5, 5, queue);
        LayoutSearch.Piece second = LayoutSearch.floodCrop(diagonal, seen, 1, 1, 5, 5, queue);
        samePiece(first, LayoutSearch.cropComponent(referenceComponent(diagonal, 0, 0)), "diagonal first");
        samePiece(second, LayoutSearch.cropComponent(referenceComponent(diagonal, 1, 1)), "diagonal second");
        require(first.offsetX != second.offsetX || first.offsetZ != second.offsetZ,
                "diagonal cells were incorrectly merged into one four-connected component");

        boolean[][] full = new boolean[37][29];
        for (int x = 0; x < full.length; x++)
            for (int z = 0; z < full[x].length; z++) full[x][z] = true;
        seen = new boolean[37][29];
        queue = new int[37 * 29];
        LayoutSearch.Piece large = LayoutSearch.floodCrop(full, seen, 0, 0, 37, 29, queue);
        samePiece(large, LayoutSearch.cropComponent(full), "full rectangle");
        require(large.mask.length == 39 && large.mask[0].length == 31,
                "full rectangle did not retain exactly one false border on every side");
    }

    private static void randomizedCases() {
        Random random = new Random(0x7F10C0A5L);
        for (int test = 0; test < 300; test++) {
            int width = 1 + random.nextInt(52);
            int height = 1 + random.nextInt(47);
            boolean[][] source = new boolean[width][height];
            for (int x = 0; x < width; x++)
                for (int z = 0; z < height; z++)
                    source[x][z] = random.nextInt(100) < 43;

            boolean[][] seen = new boolean[width][height];
            int[] queue = new int[Math.multiplyExact(width, height)];
            int components = 0, covered = 0;
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < height; z++) {
                    if (!source[x][z] || seen[x][z]) continue;
                    boolean[][] reference = referenceComponent(source, x, z);
                    LayoutSearch.Piece expected = LayoutSearch.cropComponent(reference);
                    LayoutSearch.Piece actual =
                            LayoutSearch.floodCrop(source, seen, x, z, width, height, queue);
                    samePiece(actual, expected, "random case " + test + " component " + components);
                    for (int rx = 0; rx < width; rx++)
                        for (int rz = 0; rz < height; rz++)
                            if (reference[rx][rz]) covered++;
                    components++;
                }
            }
            int active = 0;
            for (int x = 0; x < width; x++)
                for (int z = 0; z < height; z++) if (source[x][z]) active++;
            require(covered == active, "random case " + test + ": components lost or duplicated cells");
            require(components > 0 || active == 0,
                    "random case " + test + ": active mask reported no components");
        }
    }

    public static void main(String[] args) {
        fixedCases();
        randomizedCases();
        System.out.println("LayoutSearchFloodCropProbe PASS checks=" + checks
                + " randomizedMasks=300 reusableQueue=true");
    }
}
