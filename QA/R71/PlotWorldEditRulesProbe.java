package ch.k42.metropolis.commands;

/** Regression probe for non-op, operator and road edit policy. */
public final class PlotWorldEditRulesProbe {
    public static void main(String[] args) {
        require(!PlotWorldEditRules.mayEditPlot(false, false, true, false, false), "non-op edit mode defaults OFF");
        require(!PlotWorldEditRules.mayEditPlot(false, true, false, false, false), "edit mode cannot grant an unclaimed plot");
        require(PlotWorldEditRules.mayEditPlot(false, true, true, false, false), "owner/member/trusted player may edit after opting in");
        require(!PlotWorldEditRules.mayEditPlot(false, true, true, true, false), "P2 deny list overrides membership");
        require(!PlotWorldEditRules.mayEditPlot(false, true, true, false, true), "server schematics stay unavailable to non-ops");
        require(PlotWorldEditRules.mayEditPlot(true, false, false, true, true), "operators bypass plot restrictions");
        require(!PlotWorldEditRules.mayEditRoad(false, true), "non-ops never edit roads");
        require(!PlotWorldEditRules.mayEditRoad(true, false), "operators cannot edit roads by default");
        require(PlotWorldEditRules.mayEditRoad(true, true), "operators may edit roads only after the toggle");
        System.out.println("PASS R71 PlotWorld policy matrix.");
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
