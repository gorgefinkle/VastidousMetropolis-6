package ch.k42.metropolis.commands;

/** Pure PlotWorld permission rules shared by the live guard and regression probe. */
public final class PlotWorldEditRules {
    private PlotWorldEditRules() { }
    public static boolean mayEditPlot(boolean operator, boolean editModeEnabled,
                                      boolean ownedOrAdded, boolean denied, boolean serverReserved) {
        if (operator) return true;
        return editModeEnabled && ownedOrAdded && !denied && !serverReserved;
    }
    public static boolean mayEditRoad(boolean operator, boolean roadDestructible) {
        return operator && roadDestructible;
    }
}
