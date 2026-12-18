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
        // Cropping a child component must preserve every cell and its parent
        // origin, while discarding the full-size empty margins that used to
        // remain live in recursive DFS frames.
        boolean[][] parentMask = new boolean[16][12];
        parentMask[3][4] = true;
        parentMask[3][5] = true;
        parentMask[4][5] = true;
        LayoutSearch.Piece cropped = LayoutSearch.cropComponent(parentMask);
        if (cropped.offsetX != 2 || cropped.offsetZ != 3
                || cropped.mask.length != 4 || cropped.mask[0].length != 4
                || !cropped.mask[1][1] || !cropped.mask[1][2]
                || cropped.mask[2][1] || !cropped.mask[2][2]
                || cropped.mask[0][0] || cropped.mask[3][3]) {
            throw new AssertionError("Recursive component crop changed cell geometry or parent offsets");
        }
        LayoutSearch.Piece emptyCrop = LayoutSearch.cropComponent(new boolean[4][6]);
        if (emptyCrop.mask.length != 0) {
            throw new AssertionError("Empty component crop should allocate no domain-sized mask");
        }

        // The memo context records only exact external facts that affect
        // RequiredCells: dry-cell road/block-envelope potential and the four
        // road bits in each rejected 2x2 window.
        LayoutSearch.RequiredCells requirements = new LayoutSearch.RequiredCells();
        requirements.addLocal(5, 6);
        requirements.addRejectedWindowLocal(7, 8);
        requirements.addRejectedBlockLocal(2, 3, 4, 5);
        LayoutSearch.RequiredSignature required = requirements.signature(100, 200);

        LayoutSearch.Sol ownerA = new LayoutSearch.Sol();
        ownerA.streets.add(new int[]{5, 6}); // required dry-cell owner
        ownerA.streets.add(new int[]{7, 8}); // first road bit in the rejected window
        ownerA.streets.add(new int[]{8, 8}); // second road bit
        ownerA.streets.add(new int[]{900, 900}); // unrelated external owner
        ownerA.rects.add(new WorldLayout.Rect(500, 500, 510, 510)); // unrelated block
        ownerA.freezeExternalPlan();

        // A different candidate-tree grouping and different physical owner
        // representation still has the exact same observable projection:
        // the required dry cell is covered by the expanded block envelope,
        // and the rejected window has the same two occupied road bits.
        LayoutSearch.Sol ownerB = new LayoutSearch.Sol();
        LayoutSearch.Sol ownerBChild = new LayoutSearch.Sol();
        ownerBChild.streets.add(new int[]{7, 8});
        ownerBChild.streets.add(new int[]{8, 8});
        ownerBChild.streets.add(new int[]{-900, -900}); // also unrelated
        ownerBChild.rects.add(new WorldLayout.Rect(106, 205, 107, 207));
        ownerB.children.add(ownerBChild);
        ownerB.freezeExternalPlan();

        LayoutSearch.Sol ownerC = new LayoutSearch.Sol();
        ownerC.streets.add(new int[]{7, 8}); // one road bit; dry cell not owned
        ownerC.streets.add(new int[]{900, 900});
        ownerC.freezeExternalPlan();

        LayoutSearch.OwnerProjection projectionA =
                ownerA.externalPlanSignature().projection(required);
        LayoutSearch.OwnerProjection projectionB =
                ownerB.externalPlanSignature().projection(required);
        LayoutSearch.OwnerProjection projectionC =
                ownerC.externalPlanSignature().projection(required);
        if (!java.util.Arrays.equals(projectionA.dryPotential, new boolean[]{true})
                || !java.util.Arrays.equals(projectionA.roadWindowMasks, new int[]{3})) {
            throw new AssertionError("Required-owner projection did not encode dry ownership and 2x2 road bits");
        }
        if (!projectionA.equals(projectionB)) {
            throw new AssertionError("Equivalent required-owner projections did not share memo eligibility");
        }
        if (projectionA.equals(projectionC)) {
            throw new AssertionError("Different required-cell or road-window ownership was conflated");
        }
        if (ownerA.externalPlanSignature().projection(required) != projectionA) {
            throw new AssertionError("Required-owner projection was not cached on its immutable plan");
        }

        long carve = 0x123456789ABCDEFL;
        LayoutSearch.MemoKey first = new LayoutSearch.MemoKey(carve, required, projectionA);
        LayoutSearch.MemoKey sameObservedOwners = new LayoutSearch.MemoKey(carve, required, projectionB);
        LayoutSearch.MemoKey differentOwners = new LayoutSearch.MemoKey(carve, required, projectionC);
        Map<LayoutSearch.MemoKey, String> memo = new HashMap<>();
        memo.put(first, "owner-A");

        if (!"owner-A".equals(memo.get(sameObservedOwners)) || !first.equals(sameObservedOwners)) {
            throw new AssertionError("Equivalent required-owner projections did not reuse their memo entry");
        }
        if (memo.get(differentOwners) != null || first.equals(differentOwners)) {
            throw new AssertionError("Different required external owners shared a memo entry");
        }
        LayoutSearch.RequiredCells otherRequirements = new LayoutSearch.RequiredCells();
        otherRequirements.addLocal(5, 6);
        otherRequirements.addRejectedWindowLocal(7, 8);
        otherRequirements.addRejectedBlockLocal(2, 3, 4, 6);
        LayoutSearch.RequiredSignature otherRequired = otherRequirements.signature(100, 200);
        LayoutSearch.MemoKey differentConstraints = new LayoutSearch.MemoKey(
                carve, otherRequired, projectionA);
        if (memo.get(differentConstraints) != null || first.equals(differentConstraints)) {
            throw new AssertionError("Different exact required-cell constraints shared a memo entry");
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
        LayoutSearch.RequiredCells deepRequirements = new LayoutSearch.RequiredCells();
        deepRequirements.addLocal(7, 8);
        deepRequirements.addRejectedBlockLocal(10, 11, 12, 13);
        deepRequirements.addRejectedWindowLocal(5, 6);
        if (deepRequirements.firstMissingPotential(LayoutSearch.Sol.EMPTY, root, 0, 0) != null) {
            throw new AssertionError("Deep candidate tree lost required-cell road potential");
        }
        if (!deepRequirements.containsRejectedBlock(root, 0, 0)) {
            throw new AssertionError("Deep candidate tree lost rejected-block ownership");
        }
        if (!deepRequirements.hasRejectedRoadWindow(LayoutSearch.Sol.EMPTY, root, null, 0, 0)) {
            throw new AssertionError("Deep candidate tree lost external 2x2 road-window ownership");
        }

        System.out.println("PASS LayoutSearchMemoContextProbe: exact structural memo keys and "
                + depth + "-level iterative candidate traversal.");
    }
}
