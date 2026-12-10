package ch.k42.metropolis.grid.urbanGrid.signs;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
/** Provisional real-block cantilever highway lightpost. Only lettering uses a TextDisplay. */
public final class HighwayOverheadSignPlacer {
 private static final int ROAD_Y=65;
 private static final String OWNER="metropolis_highway_overhead_sign", PREFIX="highway-overhead:";
 private static final int[] DX={0,1,0,-1}, DZ={-1,0,1,0};
 private static final String[] ARROWS={"↑","→","↓","←"};
 private HighwayOverheadSignPlacer(){}
 public static int placeIfJunction(Plugin plugin,UrbanGrid grid,Chunk chunk,RoadType piece,boolean streetJoins){
  if(plugin==null||grid==null||chunk==null||piece==null||!Bukkit.isPrimaryThread())return 0;
  World world=chunk.getWorld();int cx=chunk.getX(),cz=chunk.getZ();
  HighwayNetwork.Snapshot mask=HighwayNetworks.forSeed(world.getSeed()).snapshot(cx-2,cz-2,cx+2,cz+2);
  HighwayNetwork.Shape shape=HighwayNetwork.shapeAt(mask,cx,cz);
  if(!HighwayOverheadSignPolicy.isCandidate(piece,streetJoins,shape))return 0;
  HighwayOverheadSignPolicy.Axis axis=HighwayOverheadSignPolicy.axis(mask,cx,cz,piece,shape);
  if(shape==HighwayNetwork.Shape.X){if(piece!=RoadType.HIGHWAY_C_NE)return 0;}
  else if(shape==HighwayNetwork.Shape.T){if(!HighwayOverheadSignPolicy.canonicalT(mask,cx,cz))return 0;}
  else if(streetJoins&&!HighwayOverheadSignPolicy.canonicalStreetLane(mask,cx,cz,axis))return 0;
  int bx=cx<<4,bz=cz<<4,side=HighwayOverheadSignPolicy.poleSide(mask,cx,cz,axis);
  int poleX=axis==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH?bx+(side<0?1:14):bx+8;
  int poleZ=axis==HighwayOverheadSignPolicy.Axis.EAST_WEST?bz+(side<0?1:14):bz+8;
  List<String> labels=routeLines(world,mask,cx,cz);if(labels.isEmpty())return 0;
  LightAnchor old=findExistingLight(chunk,poleX,poleZ);
  if(old!=null){clearOldLight(world,old);if(axis==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH)poleZ=old.z();else poleX=old.x();}
  String assembly=PREFIX+world.getUID()+":"+cx+":"+cz;
  buildStructure(world,bx,bz,axis,poleX,poleZ);buildPanel(world,bx,bz,axis,poleX,poleZ);
  writeText(plugin,chunk,axis,poleX,poleZ,labels,assembly);
  plugin.getLogger().fine("[HIGHWAY-SIGNS] "+assembly+(old==null?" added an overhead lightpost.":" replaced an existing overhead light."));
  return 1;
 }
 private static List<String> routeLines(World world,HighwayNetwork.Mask mask,int x,int z){
  List<String> out=new ArrayList<>();for(int d=0;d<4;d++){if(!mask.at(x+DX[d],z+DZ[d]))continue;
   HighwayRouteNames.Route r=HighwayRouteNames.routeAt(world,x,z,d);if(r!=null)out.add(ARROWS[d]+" "+r.name());}
  return List.copyOf(out);
 }
 private static LightAnchor findExistingLight(Chunk c,int tx,int tz){
  World w=c.getWorld();int mx=c.getX()<<4,mz=c.getZ()<<4,best=Integer.MAX_VALUE;LightAnchor found=null;
  for(int x=mx;x<mx+16;x++)for(int z=mz;z<mz+16;z++)for(int y=ROAD_Y+3;y<=ROAD_Y+20;y++){
   if(!isLamp(w.getBlockAt(x,y,z).getType()))continue;int d=Math.abs(x-tx)+Math.abs(z-tz);
   if(d<best){best=d;found=new LightAnchor(x,y,z);}
  }return best<=8?found:null;
 }
 private static boolean isLamp(Material m){return m==Material.SEA_LANTERN||m==Material.GLOWSTONE||m==Material.LANTERN
  ||m==Material.SOUL_LANTERN||m==Material.REDSTONE_LAMP||m==Material.SHROOMLIGHT||m==Material.END_ROD;}
 /** Removes only the connected old lamp/support cluster. Smooth-stone slabs are deliberately excluded. */
 private static void clearOldLight(World w,LightAnchor start){
  ArrayDeque<LightAnchor> q=new ArrayDeque<>();Set<String> seen=new HashSet<>();q.add(start);
  int[][] ds={{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
  int mx=(start.x()>>4)<<4,mz=(start.z()>>4)<<4;
  while(!q.isEmpty()&&seen.size()<96){LightAnchor p=q.removeFirst();
   if(p.x()<mx||p.x()>=mx+16||p.z()<mz||p.z()>=mz+16||p.y()<ROAD_Y+1||p.y()>start.y()+3)continue;
   if(!seen.add(p.x()+":"+p.y()+":"+p.z()))continue;
   Block b=w.getBlockAt(p.x(),p.y(),p.z());Material m=b.getType();if(!legacyPart(m))continue;
   b.setType(Material.AIR,false);for(int[] d:ds)q.addLast(new LightAnchor(p.x()+d[0],p.y()+d[1],p.z()+d[2]));
  }
 }
 private static boolean legacyPart(Material m){return isLamp(m)||m==Material.IRON_BARS||m==Material.IRON_BARS
  ||m==Material.IRON_BLOCK||m==Material.POLISHED_ANDESITE||m==Material.SMOOTH_STONE;}
 private static void buildStructure(World w,int bx,int bz,HighwayOverheadSignPolicy.Axis axis,int px,int pz){
  Block foot=w.getBlockAt(px,ROAD_Y-1,pz);
  if(foot.getType()!=Material.SMOOTH_STONE_SLAB){org.bukkit.block.data.type.Slab slab=(org.bukkit.block.data.type.Slab)Material.SMOOTH_STONE_SLAB.createBlockData();slab.setType(org.bukkit.block.data.type.Slab.Type.DOUBLE);foot.setBlockData(slab,false);}
  for(int y=ROAD_Y;y<=ROAD_Y+11;y++)w.getBlockAt(px,y,pz).setType(Material.POLISHED_ANDESITE,false);
  if(axis==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH){
   int center=bx+8,step=Integer.compare(center,px);for(int x=px;x!=center+step;x+=step)w.getBlockAt(x,ROAD_Y+11,pz).setType(Material.IRON_BLOCK,false);
   w.getBlockAt(center,ROAD_Y+11,pz).setType(Material.SEA_LANTERN,false);
   for(int dx:new int[]{-3,3}){w.getBlockAt(center+dx,ROAD_Y+10,pz).setType(Material.IRON_BARS,false);w.getBlockAt(center+dx,ROAD_Y+9,pz).setType(Material.IRON_BARS,false);}
  }else{
   int center=bz+8,step=Integer.compare(center,pz);for(int z=pz;z!=center+step;z+=step)w.getBlockAt(px,ROAD_Y+11,z).setType(Material.IRON_BLOCK,false);
   w.getBlockAt(px,ROAD_Y+11,center).setType(Material.SEA_LANTERN,false);
   for(int dz:new int[]{-3,3}){w.getBlockAt(px,ROAD_Y+10,center+dz).setType(Material.IRON_BARS,false);w.getBlockAt(px,ROAD_Y+9,center+dz).setType(Material.IRON_BARS,false);}
  }
 }
 private static void buildPanel(World w,int bx,int bz,HighwayOverheadSignPolicy.Axis axis,int px,int pz){
  if(axis==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH){int c=bx+8;
   for(int dx=-3;dx<=3;dx++)for(int dy=-1;dy<=1;dy++)w.getBlockAt(c+dx,ROAD_Y+7+dy,pz).setType(Math.abs(dx)==3||Math.abs(dy)==1?Material.WHITE_CONCRETE:Material.GREEN_CONCRETE,false);
  }else{int c=bz+8;for(int dz=-3;dz<=3;dz++)for(int dy=-1;dy<=1;dy++)w.getBlockAt(px,ROAD_Y+7+dy,c+dz).setType(Math.abs(dz)==3||Math.abs(dy)==1?Material.WHITE_CONCRETE:Material.GREEN_CONCRETE,false);}
 }
 private static void writeText(Plugin plugin,Chunk chunk,HighwayOverheadSignPolicy.Axis axis,int px,int pz,List<String> labels,String assembly){
  World w=chunk.getWorld();String text=String.join("\n",labels);
  float[] yaws=axis==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH?new float[]{0,180}:new float[]{90,-90};
  double x=axis==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH?(chunk.getX()<<4)+8.5:px+0.5;
  double z=axis==HighwayOverheadSignPolicy.Axis.EAST_WEST?(chunk.getZ()<<4)+8.5:pz+0.5;
  Location loc=new Location(w,x,ROAD_Y+7.46,z);
  NamespacedKey owner=new NamespacedKey(plugin,"highway_overhead_owner"),key=new NamespacedKey(plugin,"highway_overhead_assembly");
  List<TextDisplay> found=new ArrayList<>();
  for(Entity e:chunk.getEntities())if(e instanceof TextDisplay td){PersistentDataContainer p=td.getPersistentDataContainer();
   if(OWNER.equals(p.get(owner,PersistentDataType.STRING))&&assembly.equals(p.get(key,PersistentDataType.STRING)))found.add(td);}
  for(int i=0;i<2;i++){TextDisplay td=i<found.size()?found.get(i):w.spawn(loc,TextDisplay.class);
   td.text(Component.text(text).color(NamedTextColor.WHITE).decoration(TextDecoration.BOLD,true).decoration(TextDecoration.ITALIC,false));
   td.setAlignment(TextDisplay.TextAlignment.CENTER);td.setLineWidth(2048);td.setBillboard(Display.Billboard.FIXED);td.setRotation(yaws[i],0);
   td.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.30f,.30f,.30f),new Quaternionf()));
   td.setPersistent(true);td.setGravity(false);td.setInvulnerable(true);td.setSilent(true);td.setViewRange(1.0f);
   td.getPersistentDataContainer().set(owner,PersistentDataType.STRING,OWNER);td.getPersistentDataContainer().set(key,PersistentDataType.STRING,assembly);
  }for(int i=2;i<found.size();i++)found.get(i).remove();
 }
 private record LightAnchor(int x,int y,int z){}
}
