package ch.k42.metropolis.grid.urbanGrid.forest;
public final class MotherWillowGodTreeFormProbe {
  public static void main(String[] args) {
    int groundY=64,maxHeight=320;
    double vertical=MotherWillowGeometry.verticalScaleFor(groundY,maxHeight);
    double horizontal=MotherWillowGeometry.horizontalScaleFor(vertical);
    double expectedTop=maxHeight-MotherWillowGeometry.BUILD_CEILING_CLEARANCE;
    double envelopeTop=groundY+1.0+MotherWillowGeometry.NOMINAL_VERTICAL_ENVELOPE*vertical;
    if(Math.abs(envelopeTop-expectedTop)>1.0)throw new AssertionError("nominal envelope misses ceiling target");
    if(horizontal<1.20)throw new AssertionError("lateral scale compressed");
    int[] attach={4,7,10,13,15};
    for(int n:attach){
      double tr=MotherWillowGeometry.trunkRadiusAtNode(n);
      double b=MotherWillowGeometry.boughRootRadius(n,.42);
      if(!(b>tr*.30&&b<=tr*.52))throw new AssertionError("bough not sized to parent node "+n);
    }
    double previous=Double.POSITIVE_INFINITY;
    for(int i=0;i<4;i++){
      int n=7+i*3;
      double tr=MotherWillowGeometry.trunkRadiusAtNode(n);
      double leader=MotherWillowGeometry.leaderRootRadius(i,n);
      if(leader<=0||leader>tr*.480001||leader>previous)throw new AssertionError("leader taper mismatch "+n);
      previous=leader;
    }
    MotherWillowGeometry.Terrain land=new MotherWillowGeometry.Terrain(){
      public int groundAt(int x,int z){return groundY;}
      public boolean allows(int x,int z){return true;}
    };
    MotherWillowGeometry.GrowthStats stats=MotherWillowGeometry.growWithStats(
      (x,y,z,state)->{},land,0,0,-1482741523194359869L,maxHeight);
    if(stats.primaryBoughs!=5)throw new AssertionError("expected five main boughs");
    int targetTop=maxHeight-MotherWillowGeometry.BUILD_CEILING_CLEARANCE;
    if(Math.abs(stats.maxY-targetTop)>2)throw new AssertionError("crown must finish within two blocks of ceiling target "+targetTop+": "+stats.maxY);
    if(stats.maxY>=maxHeight)throw new AssertionError("crown clipped into build ceiling: "+stats.maxY);
    int width=stats.maxX-stats.minX,depth=stats.maxZ-stats.minZ;
    if(width<500||depth<500)throw new AssertionError("reference scale footprint too small "+width+"x"+depth);
    if(stats.foliageShoots<24||stats.leafBlocks<600000)throw new AssertionError("GodTree layered foliage canopy too sparse: "+stats.leafBlocks);
    if(stats.woodBlocks<500000)throw new AssertionError("GodTree woody scaffold too small: "+stats.woodBlocks);
    if(MotherWillowGeometry.verticalScaleFor(groundY,384)<=vertical)throw new AssertionError("no scale increase for taller world");
    for(int ceiling:new int[]{256,320,384}) {
      double scale=MotherWillowGeometry.verticalScaleFor(groundY,ceiling);
      double top=groundY+1+MotherWillowGeometry.NOMINAL_VERTICAL_ENVELOPE*scale;
      if(Math.abs(top-(ceiling-MotherWillowGeometry.BUILD_CEILING_CLEARANCE))>1.0)
        throw new AssertionError("world-relative height target failed for ceiling "+ceiling);
    }
    System.out.println("PASS Y="+stats.minY+".."+stats.maxY+"/"+maxHeight+" target="+targetTop
      +" footprint="+width+"x"+depth+" boughs="+stats.primaryBoughs
      +" foliageCurtains="+stats.foliageShoots+" leaves="+stats.leafBlocks+" wood="+stats.woodBlocks);
  }
}