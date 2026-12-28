package ch.k42.metropolis.grid.urbanGrid.river;

public final class CreekSitePlacementPolicyProbe {
    private CreekSitePlacementPolicyProbe() {}

    public static void main(String[] args) {
        require(CreekSitePlacementPolicy.requiredParallelDistrictClearance(4)==5,
                "minimum block plus one frontage-road chunk is required");
        require(!CreekSitePlacementPolicy.hasParallelDistrictClearance(4,5),
                "a short route-side gap must be rejected");
        require(CreekSitePlacementPolicy.hasParallelDistrictClearance(5,5),
                "an exactly complete district berth must pass");

        require(!CreekSitePlacementPolicy.hasMinimumParkHighwayClearance(19,20),
                "a park below its 20-chunk highway setback must be rejected");
        require(CreekSitePlacementPolicy.hasMinimumParkHighwayClearance(20,20),
                "a park exactly at its hard highway setback must pass");
        require(CreekSitePlacementPolicy.hasMinimumParkHighwayClearance(0,0),
                "zero must disable the park setback requirement");

        long weakRoute=CreekSitePlacementPolicy.qualityRank(5,5,20,20,4,20);
        long strongRoute=CreekSitePlacementPolicy.qualityRank(7,5,20,20,2,80);
        require(strongRoute>weakRoute,
                "complete route-side district room must outrank origin-park setback");

        long parkedAtPreference=CreekSitePlacementPolicy.qualityRank(7,5,20,20,4,20);
        long fartherThanNeeded=CreekSitePlacementPolicy.qualityRank(7,5,31,20,4,20);
        require(parkedAtPreference==fartherThanNeeded,
                "park clearance beyond the configured minimum must not keep pushing placement");

        require(CreekCityOriginPolicy.acceptsCity(1234L,5678L,45)
                        ==CreekCityOriginPolicy.acceptsCity(1234L,5678L,45),
                "city chance must be seed-stable");
        require(!CreekCityOriginPolicy.acceptsCity(1234L,5678L,0),
                "zero-percent city chance must always reject");
        require(CreekCityOriginPolicy.acceptsCity(1234L,5678L,100),
                "100-percent city chance must always accept");
        int accepted=0;
        for(int i=0;i<10000;i++)
            if(CreekCityOriginPolicy.acceptsCity(0x4D4554524F504F4CL,i,45)) accepted++;
        require(accepted>=4400&&accepted<=4600,
                "45% city chance distribution drifted: "+accepted+"/10000");

        long target=11L;
        long[] cities={target,target,22L,target};
        long[] quality={100L,300L,90L,300L};
        long[] ranks={9L,5L,1L,2L};
        long[] keys={4L,3L,2L,1L};
        long expected=CreekCityOriginPolicy.winnerTileKey(target,cities,quality,ranks,keys);
        require(expected==keys[3],
                "best route-fit quality must win, then unsigned stable rank");
        long[] reversedCities=new long[4],reversedQuality=new long[4],
                reversedRanks=new long[4],reversedKeys=new long[4];
        for(int i=0;i<4;i++){
            int j=3-i;
            reversedCities[i]=cities[j];reversedQuality[i]=quality[j];
            reversedRanks[i]=ranks[j];reversedKeys[i]=keys[j];
        }
        require(CreekCityOriginPolicy.winnerTileKey(target,reversedCities,reversedQuality,
                        reversedRanks,reversedKeys)==expected,
                "city winner must not depend on tile enumeration order");
        System.out.println("CreekSitePlacementPolicyProbe: PASS");
    }

    private static void require(boolean value,String message) {
        if(!value) throw new AssertionError(message);
    }
}
