package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regression probe for exact structural memo contexts and deep candidate-tree traversal. */
public final class LayoutSearchMemoContextProbe {
    public static void main(String[] args) {
        LayoutSearch.Sol ownerA = new LayoutSearch.Sol();
        ownerA.streets.add(new int[]{5, 6});
        ownerA.rects.add(new WorldLayout.Rect(10, 11, 12, 13));
        ownerA.freezeExternalPlan();

        // Same effective road/block ownership, but arranged in a different
        // Sol tree and insertion order. These plans are interchangeable for
        // RequiredCells lookups and must share the exact memo context.
        LayoutSearch.Sol ownerB = new LayoutSearch.Sol();
        ownerB.streets.add(new int[]{5, 6});
        ownerB.streets.add(new int[]{5, 6}); // duplicate ownership is set-like
        ownerB.rects.add(new WorldLayout.Rect(10, 11, 12, 13));
        ownerB.rects.add(new WorldLayout.Rect(10, 11, 12, 13));
        ownerB.freezeExternalPlan();

        // A different tree grouping is deliberately conservative: it cannot
        // hit ownerA's memo entry even though it currently contributes the
        // same set of world owners. Missing a hit is safe; reusing a result for
        // structurally different parent/sibling contexts is not assumed.
        LayoutSearch.Sol differentlyGrouped = new LayoutSearch.Sol();
        LayoutSearch.Sol groupedChild = new LayoutSearch.Sol();
        groupedChild.streets.add(new int[]{5, 6});
        groupedChild.rects.add(new WorldLayout.Rect(10, 11, 12, 13));
        groupedChild.freezeExternalPlan();
        differentlyGrouped.children.add(groupedChild);
        differentlyGrouped.freezeExternalPlan();

        LayoutSearch.Sol ownerC = new LayoutSearch.Sol();
        ownerC.streets.add(new int[]{5, 7});
        ownerC.rects.add(new WorldLayout.Rect(10, 11, 12, 13));
        ownerC.freezeExternalPlan();

        long carve = 0x123456789ABCDEFL;
        LayoutSearch.MemoKey first = new LayoutSearch.MemoKey(carve, ownerA.externalPlanSignature());
        LayoutSearch.MemoKey sameOwners = new LayoutSearch.MemoKey(carve, ownerB.externalPlanSignature());
        LayoutSearch.MemoKey differentOwners = new LayoutSearch.MemoKey(carve, ownerC.externalPlanSignature());
        Map<LayoutSearch.MemoKey, String> memo = new HashMap<>();
        memo.put(first, "owner-A");

        if (!"owner-A".equals(memo.get(sameOwners)) || !first.equals(sameOwners)) {
            throw new AssertionError("Equivalent same-tree external owners did not reuse their memo entry");
        }
        LayoutSearch.MemoKey differentlyGroupedKey = new LayoutSearch.MemoKey(
                carve, differentlyGrouped.externalPlanSignature());
        if (memo.get(differentlyGroupedKey) != null || first.equals(differentlyGroupedKey)) {
            throw new AssertionError("Different candidate-tree contexts were incorrectly conflated");
        }
        if (memo.get(differentOwners) != null || first.equals(differentOwners)) {
            throw new AssertionError("Different external road owners shared a memo entry");
        }
        if (!LayoutSearch.PlanSignature.EMPTY.equals(LayoutSearch.Sol.EMPTY.externalPlanSignature())) {
            throw new AssertionError("The empty owner plan was not canonicalized");
        }

        // A pathological subdivision tree must not consume one Java stack
        // frame per candidate node while building the frozen owner signature
        // or performing ownership traversal.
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
        // Freeze from the leaf upward so each parent must compose a cached
        // child signature instead of traversing the entire remaining tree.
        tail.freezeExternalPlan();
        halfway.freezeExternalPlan();
        quarter.freezeExternalPlan();
        root.freezeExternalPlan();
        if (root.externalPlanSignature().equals(LayoutSearch.PlanSignature.EMPTY)) {
            throw new AssertionError("Deep external plan signature lost its roads/rectangle");
        }

        // A same-shaped 50,000-level clone must compare iteratively and exactly.
        LayoutSearch.Sol cloneRoot = new LayoutSearch.Sol();
        cloneRoot.streets.add(new int[]{5, 6});
        LayoutSearch.Sol cloneTail = cloneRoot;
        LayoutSearch.Sol cloneQuarter = null, cloneHalfway = null;
        for (int i = 0; i < depth; i++) {
            LayoutSearch.Sol child = new LayoutSearch.Sol();
            cloneTail.children.add(child);
            cloneTail = child;
            if (i == depth / 4) cloneQuarter = child;
            if (i == depth / 2) cloneHalfway = child;
        }
        cloneQuarter.streets.add(new int[]{5, 7});
        cloneHalfway.streets.add(new int[]{6, 6});
        cloneTail.streets.add(new int[]{7, 8});
        cloneTail.streets.add(new int[]{6, 7});
        cloneTail.rects.add(new WorldLayout.Rect(10, 11, 12, 13));
        cloneTail.freezeExternalPlan();
        cloneHalfway.freezeExternalPlan();
        cloneQuarter.freezeExternalPlan();
        cloneRoot.freezeExternalPlan();
        if (!root.externalPlanSignature().equals(cloneRoot.externalPlanSignature())) {
            throw new AssertionError("Deep structurally equal owner trees did not compare equal");
        }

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

        System.out.println("PASS LayoutSearchMemoContextProbe: exact structural memo keys and "
                + depth + "-level iterative candidate traversal.");
    }
}
