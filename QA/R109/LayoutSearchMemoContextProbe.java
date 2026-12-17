package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regression probe for exact memo-owner identity and deep candidate-tree traversal. */
public final class LayoutSearchMemoContextProbe {
    public static void main(String[] args) {
        LayoutSearch.Sol ownerA = new LayoutSearch.Sol();
        LayoutSearch.Sol ownerB = new LayoutSearch.Sol();
        if (ownerA.identity == ownerB.identity) {
            throw new AssertionError("Distinct external owner snapshots received the same identity");
        }

        LayoutSearch.MemoKey first = new LayoutSearch.MemoKey(0x123456789ABCDEFL, ownerA.identity);
        LayoutSearch.MemoKey sameOwner = new LayoutSearch.MemoKey(0x123456789ABCDEFL, ownerA.identity);
        LayoutSearch.MemoKey differentOwner = new LayoutSearch.MemoKey(0x123456789ABCDEFL, ownerB.identity);
        Map<LayoutSearch.MemoKey, String> memo = new HashMap<>();
        memo.put(first, "owner-A");

        if (!"owner-A".equals(memo.get(sameOwner))) {
            throw new AssertionError("The same owner snapshot did not reuse its memo entry");
        }
        if (memo.get(differentOwner) != null || first.equals(differentOwner)) {
            throw new AssertionError("Different parent/sibling owner snapshots shared a memo entry");
        }

        // A pathological subdivision tree must not consume one Java stack
        // frame per candidate node during compatibility/ownership traversal.
        final int depth = 50000;
        LayoutSearch.Sol root = new LayoutSearch.Sol();
        root.streets.add(new int[]{5, 6});
        LayoutSearch.Sol tail = root;
        LayoutSearch.Sol quarter = null, halfway = null;
        for (int i = 0; i < depth; i++) {
            LayoutSearch.Sol child = new LayoutSearch.Sol();
            tail.children.add(child);
            tail = child;
            if (i == depth / 4) quarter = child;
            if (i == depth / 2) halfway = child;
        }
        quarter.streets.add(new int[]{5, 7});
        halfway.streets.add(new int[]{6, 6});
        tail.streets.add(new int[]{6, 7});
        tail.streets.add(new int[]{7, 8});
        tail.rects.add(new WorldLayout.Rect(10, 11, 12, 13));

        List<WorldLayout.Rect> blocks = new ArrayList<>();
        Set<Long> roads = new HashSet<>();
        LayoutSearch.flatten(root, blocks, roads);

        long firstRoad = ((long) 5 << 32) ^ 6L;
        long lastRoad = ((long) 7 << 32) ^ 8L;
        if (blocks.size() != 1 || !roads.contains(firstRoad) || !roads.contains(lastRoad)) {
            throw new AssertionError("Deep candidate-tree traversal lost its block or road ownership");
        }

        // The other recursive ownership helpers must also survive the same
        // depth: required dry-cell potential, rejected rectangle no-goods,
        // and parent/sibling 2x2 road-window ownership.
        LayoutSearch.RequiredCells requirements = new LayoutSearch.RequiredCells();
        requirements.addLocal(7, 8);
        requirements.addRejectedBlockLocal(10, 11, 12, 13);
        requirements.addRejectedWindowLocal(5, 6);
        if (requirements.firstMissingPotential(LayoutSearch.Sol.EMPTY, root, 0, 0) != null) {
            throw new AssertionError("Deep candidate tree lost required-cell road potential");
        }
        if (!requirements.containsRejectedBlock(root, 0, 0)) {
            throw new AssertionError("Deep candidate tree lost rejected-block ownership");
        }
        if (!requirements.hasRejectedRoadWindow(LayoutSearch.Sol.EMPTY, root, null, 0, 0)) {
            throw new AssertionError("Deep candidate tree lost external 2x2 road-window ownership");
        }

        System.out.println("PASS LayoutSearchMemoContextProbe: exact owner-context memo keys and "
                + depth + "-level iterative candidate traversal.");
    }
}
