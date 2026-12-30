package ch.k42.metropolis.grid.urbanGrid;
import java.util.HashSet;
import java.util.Set;
public final class CreekSchematicClearanceProbe {
 private static long key(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}
 private static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
 public static void main(String[] args){
  Set<Long> bank=new HashSet<>(); bank.add(key(10,10));
  CreekFrameCapacity.ProtectedCell cells=(x,z)->bank.contains(key(x,z));
  check(CreekFrameCapacity.touchesProtectedCell(9,10,1,1,cells),"direct adjacency must reject");
  check(CreekFrameCapacity.touchesProtectedCell(10,10,1,1,cells),"overlap must reject");
  check(!CreekFrameCapacity.touchesProtectedCell(8,10,1,1,cells),"one road cell must separate");
  check(CreekFrameCapacity.touchesProtectedCell(9,9,2,2,cells),"inspect full rectangular footprint");
  check(!CreekFrameCapacity.touchesProtectedCell(0,0,0,2,cells),"empty footprint");
  System.out.println("PASS R131: direct creek contact rejected; road-separated schematic allowed.");
 }
}
