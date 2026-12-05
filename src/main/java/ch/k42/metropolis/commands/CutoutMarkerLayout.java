package ch.k42.metropolis.commands;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Converts authored edge-marker indices into CONFIG cutout spans.
 *
 * Metropolis's existing cutout implementation counts NORTH/EAST offsets
 * backwards from the high-coordinate edge, and SOUTH/WEST offsets forwards
 * from the low-coordinate edge. This helper deliberately matches those
 * exact formulas so saved markers have the same meaning as hand-authored JSON.
 */
public final class CutoutMarkerLayout {
    private CutoutMarkerLayout() {
    }

    public enum Side {
        NORTH(true),
        EAST(true),
        SOUTH(false),
        WEST(false);

        private final boolean reverse;

        Side(boolean reverse) {
            this.reverse = reverse;
        }
    }

    public record Span(int startPoint, int length) {
        public Span {
            if (startPoint < 1) throw new IllegalArgumentException("startPoint must be positive");
            if (length < 1) throw new IllegalArgumentException("length must be positive");
        }
    }

    /**
     * @param extent edge length in blocks
     * @param markerIndices zero-based indices from the low-coordinate end of the edge
     */
    public static List<Span> spans(Side side, int extent, Collection<Integer> markerIndices) {
        if (side == null) throw new IllegalArgumentException("side is required");
        if (extent < 1) throw new IllegalArgumentException("edge extent must be positive");
        if (markerIndices == null || markerIndices.isEmpty()) return List.of();

        TreeSet<Integer> sorted = new TreeSet<>();
        for (Integer index : markerIndices) {
            if (index == null || index < 0 || index >= extent) {
                throw new IllegalArgumentException("marker index is outside the edge: " + index);
            }
            sorted.add(index);
        }

        List<Integer> ordered = new ArrayList<>(sorted);
        if (side.reverse) Collections.reverse(ordered);
        List<Span> result = new ArrayList<>();
        int runStart = -1;
        int runEnd = -1;
        for (int index : ordered) {
            if (runStart < 0) {
                runStart = runEnd = index;
            } else if (Math.abs(index - runEnd) == 1) {
                runEnd = index;
            } else {
                result.add(toSpan(side, extent, runStart, runEnd));
                runStart = runEnd = index;
            }
        }
        if (runStart >= 0) result.add(toSpan(side, extent, runStart, runEnd));
        return List.copyOf(result);
    }

    private static Span toSpan(Side side, int extent, int firstIndex, int lastIndex) {
        int lowIndex = Math.min(firstIndex, lastIndex);
        int highIndex = Math.max(firstIndex, lastIndex);
        int startPoint = side.reverse ? extent - highIndex : lowIndex + 1;
        return new Span(startPoint, highIndex - lowIndex + 1);
    }
}
