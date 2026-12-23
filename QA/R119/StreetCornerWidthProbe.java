package ch.k42.metropolis.grid.urbanGrid.layout;

/** R119 regression probe for dry district-frame corner reservation. */
public final class StreetCornerWidthProbe {
    private StreetCornerWidthProbe() { }

    public static void main(String[] args) {
        boolean[][] threeOfFour = new boolean[3][3];
        threeOfFour[0][0] = true;
        threeOfFour[1][0] = true;
        threeOfFour[0][1] = true;
        check(WorldLayout.completesWideStreetSquare(threeOfFour, 1, 1),
                "the final corner must be rejected when it completes a 2x2 street slab");

        boolean[][] onlyTwo = new boolean[3][3];
        onlyTwo[0][0] = true;
        onlyTwo[1][0] = true;
        check(!WorldLayout.completesWideStreetSquare(onlyTwo, 1, 1),
                "a normal single-width right-angle join must remain eligible");

        boolean[][] oppositeCorner = new boolean[3][3];
        oppositeCorner[1][0] = true;
        oppositeCorner[0][1] = true;
        oppositeCorner[1][1] = true;
        check(WorldLayout.completesWideStreetSquare(oppositeCorner, 0, 0),
                "the guard must work at a domain corner as well as an interior cell");

        boolean[][] noDiagonal = new boolean[3][3];
        noDiagonal[0][0] = true;
        noDiagonal[1][1] = true;
        check(!WorldLayout.completesWideStreetSquare(noDiagonal, 1, 0),
                "diagonal-only neighbors must not be mistaken for a wide street");

        System.out.println("R119 street-corner width guard: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
