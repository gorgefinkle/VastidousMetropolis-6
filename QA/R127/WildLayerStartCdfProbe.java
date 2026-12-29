package ch.k42.metropolis.grid.urbanGrid.wild;

import java.util.Random;

/** Ensures the cached CDF selector is bit-for-bit equivalent to the old linear picker. */
public final class WildLayerStartCdfProbe {
    private WildLayerStartCdfProbe() {}

    public static void main(String[] args) {
        Random random = new Random(0x57494C444C415945L);
        for(int trial=0;trial<10000;trial++) {
            double[] priors=new double[WildBiome.ALL.length];
            for(int i=0;i<priors.length;i++) {
                int choice=random.nextInt(12);
                priors[i]=choice<2?0.0:choice==2?-random.nextDouble():random.nextDouble()*100.0;
            }
            double[] cumulative=WildLayers.cumulativeCommonPriors(priors);
            double total=oldTotal(priors);
            require(Double.doubleToLongBits(cumulative[cumulative.length-1])
                            ==Double.doubleToLongBits(total),
                    "cached cumulative total must preserve original sum and addition order");
            int fallback=WildLayers.commonFallbackBiome(priors);

            for(int sample=0;sample<100;sample++) {
                double unit=random.nextDouble();
                int expected=oldSelect(priors,unit);
                int actual=WildLayers.selectCommonBiome(unit,total,cumulative,fallback);
                require(actual==expected,"CDF mismatch at trial="+trial+" sample="+sample
                        +" expected="+expected+" actual="+actual);
            }
            for(double boundary:cumulative) {
                if(total<=0.0) break;
                double unit=boundary/total;
                unit=Math.max(0.0,Math.min(Math.nextDown(1.0),unit));
                for(double candidate:new double[]{Math.max(0.0,Math.nextDown(unit)),unit,
                        Math.min(Math.nextDown(1.0),Math.nextUp(unit))}) {
                    require(WildLayers.selectCommonBiome(candidate,total,cumulative,fallback)
                                    ==oldSelect(priors,candidate),
                            "CDF mismatch at an exact/adjacent cumulative boundary");
                }
            }
        }

        double[] noCommon=new double[WildBiome.ALL.length];
        noCommon[WildBiome.VOLCANIC_BARRENS.ordinal()]=90;
        noCommon[WildBiome.BLOOMLANDS.ordinal()]=10;
        double[] cumulative=WildLayers.cumulativeCommonPriors(noCommon);
        require(cumulative[cumulative.length-1]==0.0,"rare-only priors must leave the common total empty");
        require(WildLayers.selectCommonBiome(.75,0.0,cumulative,
                        WildLayers.commonFallbackBiome(noCommon))==WildBiome.FOREST.ordinal(),
                "empty common source distribution must preserve the forest fallback");
        System.out.println("WildLayerStartCdfProbe: PASS");
    }

    private static double oldTotal(double[] prior) {
        double total=0.0;
        for(int k=0;k<prior.length;k++) {
            if(k!=WildBiome.VOLCANIC_BARRENS.ordinal()
                    && k!=WildBiome.BLOOMLANDS.ordinal()) total+=Math.max(0.0,prior[k]);
        }
        return total;
    }

    private static int oldSelect(double[] prior,double unit) {
        double total=oldTotal(prior);
        if(total<=0.0)return WildBiome.FOREST.ordinal();
        double threshold=unit*total;
        double accumulated=0.0;
        int last=WildBiome.FOREST.ordinal();
        for(int k=0;k<prior.length;k++) {
            if(k==WildBiome.VOLCANIC_BARRENS.ordinal()
                    ||k==WildBiome.BLOOMLANDS.ordinal())continue;
            if(prior[k]>0.0) {
                last=k;
                accumulated+=prior[k];
                if(threshold<accumulated)return k;
            }
        }
        return last;
    }

    private static void require(boolean value,String message) {
        if(!value)throw new AssertionError(message);
    }
}
