package ch.k42.metropolis.grid.urbanGrid.forest;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Full-voxel connectivity, world-height and GodTree scaffold/foliage regression for R22. */
public final class MotherWillowGodTreeProbe {
    private static final long MASK=0x1fffffL;
    private static long key(int x,int y,int z) {
        return ((((long)x+1048576)&MASK)<<42)
                |(((((long)z+1048576)&MASK)<<21))
                |(((long)y+1048576)&MASK);
    }
    private static int decodeX(long k){return (int)((k>>>42)&MASK)-1048576;}
    private static int decodeZ(long k){return (int)((k>>>21)&MASK)-1048576;}
    private static int decodeY(long k){return (int)(k&MASK)-1048576;}
    private static long chunkDistanceSquared(long key) {
        long x=(int)(key>>32),z=(int)key;
        return x*x+z*z;
    }

    private static int components(Map<Long,Byte> blocks,boolean woodOnly) {
        Set<Long> remaining=new HashSet<>(blocks.size());
        for(Map.Entry<Long,Byte> e:blocks.entrySet())
            if(!woodOnly||(e.getValue()&1)!=0)remaining.add(e.getKey());
        int count=0;
        ArrayDeque<Long> queue=new ArrayDeque<>();
        while(!remaining.isEmpty()){
            long first=remaining.iterator().next();
            remaining.remove(first);
            queue.add(first);
            count++;
            while(!queue.isEmpty()){
                long k=queue.removeFirst();
                int x=decodeX(k),y=decodeY(k),z=decodeZ(k);
                long[] near={key(x+1,y,z),key(x-1,y,z),key(x,y+1,z),
                        key(x,y-1,z),key(x,y,z+1),key(x,y,z-1)};
                for(long n:near)if(remaining.remove(n))queue.addLast(n);
            }
        }
        return count;
    }

    public static void main(String[] args) {
        final int groundY=64,maxHeight=320;
        double vertical=MotherWillowGeometry.verticalScaleFor(groundY,maxHeight);
        double horizontal=MotherWillowGeometry.horizontalScaleFor(vertical);
        int target=maxHeight-MotherWillowGeometry.BUILD_CEILING_CLEARANCE;
        double envelopeTop=groundY+1.0+MotherWillowGeometry.NOMINAL_VERTICAL_ENVELOPE*vertical;
        if(Math.abs(envelopeTop-target)>1.0)throw new AssertionError("nominal height target mismatch");
        if(horizontal<1.20)throw new AssertionError("horizontal scale too small");

        int[] boughAttach={2,9};
        for(int n:boughAttach){
            double trunk=MotherWillowGeometry.trunkRadiusAtNode(n);
            double bough=MotherWillowGeometry.boughRootRadius(n,.61);
            if(!(bough>trunk*.30&&bough<=trunk*.66))throw new AssertionError("bough junction ratio "+n);
        }
        int[] leaderAttach={5,11,16};
        for(int n:leaderAttach){
            double trunk=MotherWillowGeometry.trunkRadiusAtNode(n);
            if(!(trunk>8.0))throw new AssertionError("co-dominant leader has no substantial parent bole at "+n);
        }

        MotherWillowGeometry.Terrain land=new MotherWillowGeometry.Terrain(){
            public int groundAt(int x,int z){return groundY;}
            public boolean allows(int x,int z){return true;}
        };
        Map<Long,Byte> blocks=new HashMap<>(1_500_000);
        MotherWillowGeometry.GrowthStats stats=MotherWillowGeometry.growWithStats(
            (x,y,z,state)->{
                long k=key(x,y,z);
                byte kind=(byte)(MotherWillowBlockState.isWood(state)?1:2);
                Byte old=blocks.get(k);
                blocks.put(k,old==null?kind:(byte)(old|kind));
            },land,0,0,-1482741523194359869L,maxHeight);

        System.out.println("DEBUG Y="+stats.minY+".."+stats.maxY+" radial="+stats.maxRadius+" wood="+stats.woodBlocks+" leaves="+stats.leafBlocks+" forks="+stats.primaryForks+"/"+stats.secondaryForks+"/"+stats.terminalForks+" shoots="+stats.foliageShoots);
        if(stats.primaryBoughs!=5)throw new AssertionError("five primary boughs expected");
        if(stats.primaryForks<8)throw new AssertionError("primary boughs/leaders must fork into major branches: "+stats.primaryForks);
        if(stats.secondaryForks<30)throw new AssertionError("secondary scaffold must split into subordinate limbs: "+stats.secondaryForks);
        if(stats.terminalForks<100||stats.terminalBranchlets<200)
            throw new AssertionError("outer branchlets must resolve into fine terminal forks: "
                    +stats.terminalForks+"/"+stats.terminalBranchlets);
        if(Math.abs(stats.maxY-target)>2||stats.maxY>=maxHeight)
            throw new AssertionError("crown top must be "+target+", actual "+stats.maxY);
        if(stats.maxRadius+12>MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS)
            throw new AssertionError("chunk decoration radius too small: treeRadius="
                    +stats.maxRadius+" reach="+MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS);
        if(stats.foliageShoots<24||stats.leafBlocks<100_000)
            throw new AssertionError("GodTree hanging foliage is too sparse: "+stats.leafBlocks);
        if(stats.woodBlocks<500_000)throw new AssertionError("woody scaffold too small: "+stats.woodBlocks);
        if(stats.woodBlocks<=stats.leafBlocks)throw new AssertionError("permanent wood framework must outweigh the leaf tendrils");

        int woodComponents=components(blocks,true);
        if(woodComponents!=1)throw new AssertionError("wood skeleton has "+woodComponents+" disconnected components");
        int allComponents=components(blocks,false);
        if(allComponents!=1)throw new AssertionError("complete tree has "+allComponents+" disconnected components");

        // The production decorator does not write across chunk boundaries:
        // every target chunk independently asks growChunk() for its own
        // slice. Prove those slices are byte-for-byte the corresponding
        // portions of the complete tree, including the scaled voxel envelope.
        Map<Long,Map<Long,Byte>> expectedByChunk=new HashMap<>();
        for(Map.Entry<Long,Byte> entry:blocks.entrySet()) {
            int x=decodeX(entry.getKey()),z=decodeZ(entry.getKey());
            int chunkX=Math.floorDiv(x,16),chunkZ=Math.floorDiv(z,16);
            long chunkKey=((long)chunkX<<32)^(chunkZ&0xffffffffL);
            expectedByChunk.computeIfAbsent(chunkKey,k->new HashMap<>()).put(entry.getKey(),entry.getValue());
        }
        Set<Long> targetChunks=new HashSet<>();
        long centerChunk=((long)Math.floorDiv(0,16)<<32)^(Math.floorDiv(0,16)&0xffffffffL);
        if(expectedByChunk.containsKey(centerChunk))targetChunks.add(centerChunk);
        // Select spatially separated occupied chunks, rather than assuming
        // the irregular crown has blocks at the Cartesian min/max corners.
        java.util.List<Long> candidates=new java.util.ArrayList<>(expectedByChunk.keySet());
        candidates.sort((a,b)->Long.compare(chunkDistanceSquared(b),chunkDistanceSquared(a)));
        for(long candidate:candidates) {
            int cx=(int)(candidate>>32),cz=(int)candidate;
            boolean separated=true;
            for(long selected:targetChunks) {
                int sx=(int)(selected>>32),sz=(int)selected;
                long dx=(long)cx-sx,dz=(long)cz-sz;
                if(dx*dx+dz*dz<64L){separated=false;break;}
            }
            if(separated)targetChunks.add(candidate);
            if(targetChunks.size()>=9)break;
        }
        int checkedSlices=0;
        for(long chunkKey:targetChunks) {
            int chunkX=(int)(chunkKey>>32),chunkZ=(int)chunkKey;
            Map<Long,Byte> expected=expectedByChunk.get(chunkKey);
            if(expected==null || expected.isEmpty())continue;
            Map<Long,Byte> actual=new HashMap<>();
            MotherWillowGeometry.growChunk((x,y,z,state)->{
                long k=key(x,y,z);
                byte kind=(byte)(MotherWillowBlockState.isWood(state)?1:2);
                Byte old=actual.get(k);
                actual.put(k,old==null?kind:(byte)(old|kind));
            },land,0,0,-1482741523194359869L,chunkX,chunkZ,maxHeight);
            if(!actual.equals(expected)) {
                Set<Long> missing=new HashSet<>(expected.keySet());
                missing.removeAll(actual.keySet());
                Set<Long> extra=new HashSet<>(actual.keySet());
                extra.removeAll(expected.keySet());
                throw new AssertionError("chunk slice mismatch at "+chunkX+","+chunkZ
                        +" expected="+expected.size()+" actual="+actual.size()
                        +" missing="+missing.size()+" extra="+extra.size());
            }
            checkedSlices++;
        }
        if(checkedSlices<5)throw new AssertionError("too few occupied representative chunk slices checked: "+checkedSlices);
        System.out.println("PASS chunkSliceParity representativeSlices="+checkedSlices);

        for(int ceiling:new int[]{256,320,384}){
            double scale=MotherWillowGeometry.verticalScaleFor(groundY,ceiling);
            double top=groundY+1+MotherWillowGeometry.NOMINAL_VERTICAL_ENVELOPE*scale;
            if(Math.abs(top-(ceiling-MotherWillowGeometry.BUILD_CEILING_CLEARANCE))>1.0)
                throw new AssertionError("world-relative height target failed for "+ceiling);
        }
        System.out.println("PASS connectedTree componentsWood="+woodComponents+" componentsAll="+allComponents
            +" Y="+stats.minY+".."+stats.maxY+"/"+maxHeight+" target="+target
            +" footprint="+(stats.maxX-stats.minX)+"x"+(stats.maxZ-stats.minZ)
            +" radialExtent="+String.format(java.util.Locale.ROOT,"%.1f",stats.maxRadius)
            +" boughs="+stats.primaryBoughs+" forks="+stats.primaryForks+"/"+stats.secondaryForks
            +"/"+stats.terminalForks+" terminalBranchlets="+stats.terminalBranchlets
            +" foliageCurtains="+stats.foliageShoots
            +" leaves="+stats.leafBlocks+" wood="+stats.woodBlocks);
    }
}
