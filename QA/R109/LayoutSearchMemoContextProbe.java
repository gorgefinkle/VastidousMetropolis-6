package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regression probe for exact structural memo contexts and deep candidate-tree traversal. */
public final class LayoutSearchMemoContextProbe {
    private static LayoutSearch.Sol combine(LayoutSearch.Sol first, LayoutSearch.Sol second) {
        LayoutSearch.Sol combined = new LayoutSearch.Sol();
        combined.children.add(first);
        combined.children.add(second);
        return combined;
    }

    private static boolean referenceCompatible(LayoutSearch.Sol accepted,
                                                LayoutSearch.Sol candidate,
                                                int originX, int originZ) {
        List<WorldLayout.Rect> acceptedBlocks = new ArrayList<>();
        List<WorldLayout.Rect> candidateBlocks = new ArrayList<>();
        Set<Long> acceptedRoads = new HashSet<>();
        Set<Long> candidateRoads = new HashSet<>();
        LayoutSearch.flatten(accepted, acceptedBlocks, acceptedRoads);
        LayoutSearch.flatten(candidate, candidateBlocks, candidateRoads);
        for (WorldLayout.Rect block : candidateBlocks) {
            for (long packed : acceptedRoads) {
                int x = originX + (int)(packed >> 32);
                int z = originZ + (int)packed;
                if (x >= block.minX && x <= block.maxX
                        && z >= block.minZ && z <= block.maxZ) return false;
            }
        }
        for (WorldLayout.Rect block : acceptedBlocks) {
            for (long packed : candidateRoads) {
                int x = originX + (int)(packed >> 32);
                int z = originZ + (int)packed;
                if (x >= block.minX && x <= block.maxX
                        && z >= block.minZ && z <= block.maxZ) return false;
            }
        }
        for (WorldLayout.Rect a : acceptedBlocks) {
            for (WorldLayout.Rect b : candidateBlocks) {
                if (a.minX <= b.maxX && a.maxX >= b.minX
                        && a.minZ <= b.maxZ && a.maxZ >= b.minZ) return false;
            }
        }
        return true;
    }

    private static void verifyCompatibility(LayoutSearch.Sol accepted,
                                            LayoutSearch.Sol candidate,
                                            int originX, int originZ,
                                            String label) {
        boolean expected = referenceCompatible(accepted, candidate, originX, originZ);
        LayoutSearch.CompatibilityIndex index =
                new LayoutSearch.CompatibilityIndex(accepted, originX, originZ, 256, 256);
        boolean actual = index.tryAdd(candidate);
        if (actual != expected) {
            throw new AssertionError("Incremental compatibility differs from flatten reference: " + label
                    + " expected=" + expected + " actual=" + actual);
        }
    }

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

        // The incremental sibling-compatibility index must match the old
        // exact flatten/reference predicate for each cross-owner conflict.
        LayoutSearch.Sol compatibilityBase = new LayoutSearch.Sol();
        compatibilityBase.streets.add(new int[]{6, 7}); // world (106,207)
        compatibilityBase.rects.add(new WorldLayout.Rect(110, 210, 112, 212));
        LayoutSearch.Sol compatibilityChild = new LayoutSearch.Sol();
        compatibilityChild.streets.add(new int[]{40, 41});
        compatibilityChild.rects.add(new WorldLayout.Rect(130, 230, 132, 232));
        compatibilityBase.children.add(compatibilityChild);

        LayoutSearch.Sol blockHitsRoad = LayoutSearch.Sol.block(
                new WorldLayout.Rect(105, 206, 107, 208));
        verifyCompatibility(compatibilityBase, blockHitsRoad, 100, 200, "candidate block hits accepted road");

        LayoutSearch.Sol roadHitsBlock = new LayoutSearch.Sol();
        roadHitsBlock.streets.add(new int[]{10, 10}); // world (110,210)
        verifyCompatibility(compatibilityBase, roadHitsBlock, 100, 200, "candidate road hits accepted block");

        LayoutSearch.Sol overlappingBlock = LayoutSearch.Sol.block(
                new WorldLayout.Rect(111, 211, 113, 213));
        verifyCompatibility(compatibilityBase, overlappingBlock, 100, 200, "block rectangles overlap");

        LayoutSearch.Sol disjointPlan = new LayoutSearch.Sol();
        disjointPlan.rects.add(new WorldLayout.Rect(150, 250, 153, 253));
        disjointPlan.streets.add(new int[]{55, 55});
        verifyCompatibility(compatibilityBase, disjointPlan, 100, 200, "disjoint candidate plan");

        LayoutSearch.CompatibilityIndex incremental =
                new LayoutSearch.CompatibilityIndex(compatibilityBase, 100, 200, 256, 256);
        LayoutSearch.Sol firstSibling = LayoutSearch.Sol.block(
                new WorldLayout.Rect(160, 260, 164, 264));
        if (!incremental.tryAdd(firstSibling)) {
            throw new AssertionError("Incremental index rejected a disjoint first sibling");
        }
        LayoutSearch.Sol secondSibling = new LayoutSearch.Sol();
        secondSibling.streets.add(new int[]{60, 60});
        if (incremental.tryAdd(secondSibling) != referenceCompatible(
                combine(compatibilityBase, firstSibling), secondSibling, 100, 200)) {
            throw new AssertionError("Incremental index changed after accepting a first sibling");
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

        // Component constraint projection must reuse the exact cached owner
        // answers above rather than traverse each external Sol tree per cell.
        boolean[][] requiredComponent = new boolean[12][12];
        requiredComponent[5][6] = true;
        if (requirements.forComponent(requiredComponent, ownerA, 0, 0, 100, 200).dryCellCount() != 0) {
            throw new AssertionError("An external road owner was not reused by cropped-component projection");
        }
        if (requirements.forComponent(requiredComponent, ownerB, 0, 0, 100, 200).dryCellCount() != 0) {
            throw new AssertionError("An external block frame was not reused by cropped-component projection");
        }
        if (requirements.forComponent(requiredComponent, ownerC, 0, 0, 100, 200).dryCellCount() != 1) {
            throw new AssertionError("A required dry cell without an external owner was incorrectly removed");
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

        // Large immutable owner trees use exact persistent point-query caching.
        // Road coordinates remain local; block envelopes use world coordinates
        // and therefore the cache key must also include the layout origin.
        LayoutSearch.Sol indexedOwner = new LayoutSearch.Sol();
        indexedOwner.streets.add(new int[]{5, 6});
        for (int i = 0; i < 300; i++) indexedOwner.streets.add(new int[]{1000 + i, 1000});
        LayoutSearch.Sol indexedBlockChild = new LayoutSearch.Sol();
        indexedBlockChild.rects.add(new WorldLayout.Rect(106, 205, 107, 207));
        indexedOwner.children.add(indexedBlockChild);
        indexedOwner.freezeExternalPlan();
        LayoutSearch.PlanSignature indexedSignature = indexedOwner.externalPlanSignature();
        if (indexedSignature.ownerRecordCount < 256) {
            throw new AssertionError("Large external owner tree was not classified for indexed lookup");
        }
        if (!indexedSignature.potentiallyOwns(5, 6, 105, 206, 100, 200)) {
            throw new AssertionError("Indexed external-owner lookup missed an exact road cell");
        }
        if (!indexedSignature.potentiallyOwns(8, 7, 108, 207, 100, 200)) {
            throw new AssertionError("Indexed external-owner lookup missed a one-cell block envelope");
        }
        if (indexedSignature.potentiallyOwns(20, 20, 120, 220, 100, 200)) {
            throw new AssertionError("Indexed external-owner lookup claimed an unrelated coordinate");
        }
        if (indexedSignature.potentiallyOwns(8, 7, 208, 407, 200, 400)) {
            throw new AssertionError("Indexed owner cache conflated two different world origins");
        }
        for (int i = 0; i < 180; i++) {
            indexedSignature.potentiallyOwns(2000 + i, 2000, 2100 + i, 2200, 100, 200);
        }
        if (indexedSignature.potentialCacheSize() > 128) {
            throw new AssertionError("Persistent external-owner query cache exceeded its 128-entry bound");
        }

        // A new parent signature must reuse the previous immutable subtree's
        // cached negative answer instead of rescanning all of its descendants.
        LayoutSearch.Sol reusableSubtree = new LayoutSearch.Sol();
        for (int i = 0; i < 16; i++) reusableSubtree.streets.add(new int[]{3000 + i, 3000});
        reusableSubtree.freezeExternalPlan();
        LayoutSearch.Sol firstWrapper = new LayoutSearch.Sol();
        firstWrapper.children.add(reusableSubtree);
        firstWrapper.freezeExternalPlan();
        LayoutSearch.PlanSignature firstWrapperSignature = firstWrapper.externalPlanSignature();
        if (firstWrapperSignature.potentiallyOwns(9, 9, 109, 209, 100, 200)) {
            throw new AssertionError("A negative external-owner point query returned true");
        }
        LayoutSearch.Sol secondWrapper = new LayoutSearch.Sol();
        secondWrapper.children.add(firstWrapper);
        secondWrapper.freezeExternalPlan();
        if (secondWrapper.externalPlanSignature().potentiallyOwns(9, 9, 109, 209, 100, 200)) {
            throw new AssertionError("A wrapped subtree changed its cached negative owner result");
        }
        if (firstWrapperSignature.potentialCacheHits() == 0) {
            throw new AssertionError("A new parent did not reuse its immutable child's cached owner answer");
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
