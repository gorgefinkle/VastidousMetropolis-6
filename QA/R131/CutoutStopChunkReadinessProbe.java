package ch.k42.metropolis.grid.urbanGrid.signs;

public final class CutoutStopChunkReadinessProbe {
    private CutoutStopChunkReadinessProbe() { }

    public static void main(String[] args) {
        check(CutoutStopChunkReadiness.mayActivateDependency(true,true,true),
                "loaded completed chunk must be ready");
        check(!CutoutStopChunkReadiness.mayActivateDependency(true,true,false),
                "loaded incomplete chunk must wait");
        check(CutoutStopChunkReadiness.mayActivateDependency(false,true,false),
                "generated but unloaded chunk must activate for safe reload");
        check(!CutoutStopChunkReadiness.mayActivateDependency(false,false,false),
                "ungenerated chunk must remain waiting");
        check(CutoutStopChunkReadiness.dependenciesSatisfied(true,true,true),
                "road and anchor completion must release the sign");
        check(!CutoutStopChunkReadiness.dependenciesSatisfied(false,true,true),
                "unfinished road must not release the sign");
        check(!CutoutStopChunkReadiness.dependenciesSatisfied(true,false,true),
                "incomplete road chunk must not release the sign");
        check(!CutoutStopChunkReadiness.dependenciesSatisfied(true,true,false),
                "incomplete anchor chunk must not release the sign");
        System.out.println("R131 cutout STOP chunk readiness probe: PASS");
    }

    private static void check(boolean value,String message) {
        if(!value) throw new AssertionError(message);
    }
}
