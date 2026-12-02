package ch.k42.metropolis.grid.urbanGrid.forest;

import java.util.*;

/**
 * Mother Willow: deterministic reiterating sympodial branching model.
 * The existing biome owns seed, placement, terrain clearance and chunk ownership;
 * this class only grows one accepted tree. Its internal poplar state vocabulary
 * is normalized by the live painter to one OAK_LOG skeleton and OAK_LEAVES canopy.
 * Branch diameter follows a pipe-model power taper; major limbs sweep outward,
 * while terminal sprays form layered hanging sprays.
 */
public final class MotherWillowGeometry {
  public interface Sink { void set(int x,int y,int z,String blockState); }
  public interface Terrain { int groundAt(int x,int z); boolean allows(int x,int z); }
  private MotherWillowGeometry() {}
  private static long mix(long z){z=(z^(z>>>30))*0xbf58476d1ce4e5b9L;z=(z^(z>>>27))*0x94d049bb133111ebL;return z^(z>>>31);}
  private static long hash(long s,long n){return mix(s+0x9e3779b97f4a7c15L*(n+1));}
  private static double rand(long s){return (mix(s)>>>11)*0x1.0p-53;}
  static final class P {
    final double x,y,z;
    P(double x,double y,double z){this.x=x;this.y=y;this.z=z;}
    P add(double a,double b,double c){return new P(x+a,y+b,z+c);}
  }
  private static P p(double x,double y,double z){return new P(x,y,z);}
  private static P lerp(P a,P b,double t){return p(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t,a.z+(b.z-a.z)*t);}

  static final double NOMINAL_VERTICAL_ENVELOPE = 275.0;
  static final int BUILD_CEILING_CLEARANCE = 12;
  /** Furthest chunk distance needed to draw the fully scaled GodTree crown. */
  static final int MAX_HORIZONTAL_REACH_BLOCKS = 416;
  static double verticalScaleFor(int groundY,int buildMaxHeight) {
    double available = buildMaxHeight - BUILD_CEILING_CLEARANCE - (groundY + 1.0);
    if (available <= 0.0) return 0.0;
    return Math.min(1.80, available / NOMINAL_VERTICAL_ENVELOPE);
  }
  static double horizontalScaleFor(double verticalScale) {
    return clamp(1.25 + Math.max(0.0, verticalScale - 1.0) * 0.22, 1.20, 1.48);
  }
  /** Conservative world-space radius of the transformed willow envelope. */
  static int horizontalReachFor(int groundY,int buildMaxHeight) {
    double vertical=verticalScaleFor(groundY,buildMaxHeight);
    if(vertical<=0.0)return 0;
    return (int)Math.ceil(208.0*horizontalScaleFor(vertical)+12.0);
  }
  static double trunkRadiusAtNode(int node) {
    return trunkRadiusAtFraction(node / 19.0);
  }
  static double trunkRadiusAtFraction(double t) {
    t=clamp(t,0.0,1.0);
    // A willow's crown, not its bole, carries the visual mass. Keep a modest
    // old trunk at ground level and taper quickly into a light upper framework.
    double core=12.8*Math.pow(1.0-t,1.24)+1.35;
    double rootFlare=1.0+.13*Math.exp(-t*7.0);
    double lowerShoulder=1.0+.045*Math.exp(-Math.pow((t-.18)/.16,2.0));
    return core*rootFlare*lowerShoulder;
  }
  static double pipeRadiusAt(double rootRadius,double tipRadius,double t) {
    t = clamp(t, 0.0, 1.0);
    return Math.pow((1.0 - t) * Math.pow(rootRadius, 2.35)
            + t * Math.pow(tipRadius, 2.35), 1.0 / 2.35);
  }
  static double boughRootRadius(int attachNode,double areaShare) {
    return trunkRadiusAtNode(attachNode) * clamp(areaShare, 0.24, 0.52);
  }
  /**
   * Curved take-off for the highest reiterated leader. Its initial tangent
   * blends the main bole with the outward azimuth, making the branch emerge
   * visibly from the trunk while preserving the existing mid point and crown.
   */
  static P leaderJunctionPoint(P start,P end,P trunkBefore,P trunkAfter,double t) {
    t=clamp(t,0.0,1.0);
    double tx=trunkAfter.x-trunkBefore.x,ty=trunkAfter.y-trunkBefore.y,tz=trunkAfter.z-trunkBefore.z;
    double length=Math.sqrt(tx*tx+ty*ty+tz*tz);
    if(length<1.0e-9){tx=0;ty=1;tz=0;length=1;}
    tx/=length;ty/=length;tz/=length;
    // The leader must leave the side of the bole, not travel up its centreline
    // where the first several blocks are completely hidden inside the trunk.
    // Blend the local bole tangent with the leader's outward azimuth so the
    // first visible section grows as a fused, oblique branch junction.
    double ox=end.x-start.x,oz=end.z-start.z;
    double outward=Math.hypot(ox,oz);
    if(outward>1.0e-9){ox/=outward;oz/=outward;} else {ox=0;oz=0;}
    double jx=tx*.78+ox*.62,jy=ty*.78,jz=tz*.78+oz*.62;
    double jl=Math.sqrt(jx*jx+jy*jy+jz*jz);
    if(jl>1.0e-9){jx/=jl;jy/=jl;jz/=jl;}
    double chord=Math.sqrt((end.x-start.x)*(end.x-start.x)
                         +(end.y-start.y)*(end.y-start.y)
                         +(end.z-start.z)*(end.z-start.z));
    double handle=Math.min(5.5,chord*.22);
    P c1=start.add(jx*handle,jy*handle,jz*handle);
    P c2=p(end.x-(end.x-start.x)*.24,
           end.y-(end.y-start.y)*.24,
           end.z-(end.z-start.z)*.24);
    double u=1.0-t;
    return p(u*u*u*start.x+3*u*u*t*c1.x+3*u*t*t*c2.x+t*t*t*end.x,
             u*u*u*start.y+3*u*u*t*c1.y+3*u*t*t*c2.y+t*t*t*end.y,
             u*u*u*start.z+3*u*u*t*c1.z+3*u*t*t*c2.z+t*t*t*end.z);
  }
  static P leaderSurfaceStart(P boleCenter,P end,double branchRadius) {
    double ox=end.x-boleCenter.x,oz=end.z-boleCenter.z;
    double outward=Math.hypot(ox,oz);
    if(outward<1.0e-9)return boleCenter;
    double offset=Math.max(1.0,branchRadius*.78);
    return boleCenter.add(ox/outward*offset,0.0,oz/outward*offset);
  }
  /**
   * Keep each reiterated leader subordinate to the local bole diameter.
   * The upper three leaders are deliberately reduced against the trunk's
   * own taper, rather than retaining the same near-constant branch radius.
   */
  static double leaderRootRadius(int leaderIndex,int attachNode) {
    double nominal = 5.8 - leaderIndex * 0.28;
    double parentRadius = trunkRadiusAtNode(attachNode);
    double areaShare = leaderIndex >= 2 ? 0.34 : 0.42;
    return Math.min(nominal, parentRadius * areaShare);
  }
  private static double clamp(double x,double a,double b){return Math.max(a,Math.min(b,x));}
  static final class GrowthStats {
    int primaryBoughs,primaryForks,secondaryForks,terminalForks,terminalBranchlets,foliageShoots;
    long leafBlocks,woodBlocks;
    int minX=Integer.MAX_VALUE,maxX=Integer.MIN_VALUE,minY=Integer.MAX_VALUE,maxY=Integer.MIN_VALUE;
    int minZ=Integer.MAX_VALUE,maxZ=Integer.MIN_VALUE;
    double horizontalScale,verticalScale,maxRadius;
    int targetTopY;
  }
  private static class Maker {
    final Sink out;final Terrain land;final long seed;final GrowthStats stats;
    final int x0,x1,z0,z1,centerX,centerZ,anchorY,buildMaxHeight;
    final double horizontalScale,verticalScale;
    /** Safe source-space ceiling for branch centre-lines, leaving room for woody radii. */
    final double sourceTopY;
    final int scanX0,scanX1,scanZ0,scanZ1;
    final int[] surfaceCache;
    final boolean[] surfaceKnown;
    final HashMap<Long,String> blocks=new HashMap<>();
    Maker(Sink out,Terrain land,long seed,int x0,int x1,int z0,int z1,GrowthStats stats,
          int centerX,int centerZ,int anchorY,int buildMaxHeight,double horizontalScale,double verticalScale) {
      this.out=out;this.land=land;this.seed=seed;this.x0=x0;this.x1=x1;this.z0=z0;this.z1=z1;this.stats=stats;
      this.centerX=centerX;this.centerZ=centerZ;this.anchorY=anchorY;this.buildMaxHeight=buildMaxHeight;
      this.sourceTopY=anchorY+(buildMaxHeight-BUILD_CEILING_CLEARANCE-anchorY)/verticalScale-10.0;
      this.horizontalScale=horizontalScale;this.verticalScale=verticalScale;
      // Invert the transformed voxel footprint, not just its center.
      double half=(horizontalScale+1.0)*.5;
      this.scanX0=x0==Integer.MIN_VALUE?x0:(int)Math.ceil(centerX+((double)x0-half-centerX)/horizontalScale)-1;
      this.scanX1=x1==Integer.MAX_VALUE?x1:(int)Math.floor(centerX+((double)x1+half-centerX)/horizontalScale)+1;
      this.scanZ0=z0==Integer.MIN_VALUE?z0:(int)Math.ceil(centerZ+((double)z0-half-centerZ)/horizontalScale)-1;
      this.scanZ1=z1==Integer.MAX_VALUE?z1:(int)Math.floor(centerZ+((double)z1+half-centerZ)/horizontalScale)+1;
      if(x0!=Integer.MIN_VALUE && z0!=Integer.MIN_VALUE && x1-x0>=0 && x1-x0<16 && z1-z0>=0 && z1-z0<16) {
        this.surfaceCache=new int[(x1-x0+1)*(z1-z0+1)];
        this.surfaceKnown=new boolean[this.surfaceCache.length];
      } else {
        this.surfaceCache=null;
        this.surfaceKnown=null;
      }
      if(stats!=null){stats.horizontalScale=horizontalScale;stats.verticalScale=verticalScale;stats.targetTopY=buildMaxHeight-BUILD_CEILING_CLEARANCE;}
    }
    boolean sourceAabbIntersects(double minX,double maxX,double minZ,double maxZ) {
      return maxX>=scanX0 && minX<=scanX1 && maxZ>=scanZ0 && minZ<=scanZ1;
    }
    boolean sourceCircleIntersects(double x,double z,double radius) {
      double dx=x<scanX0?scanX0-x:(x>scanX1?x-scanX1:0.0);
      double dz=z<scanZ0?scanZ0-z:(z>scanZ1?z-scanZ1:0.0);
      return dx*dx+dz*dz<=radius*radius;
    }
    int surfaceAt(int x,int z) {
      if(surfaceCache!=null && x>=x0 && x<=x1 && z>=z0 && z<=z1) {
        int width=x1-x0+1;
        int index=(z-z0)*width+(x-x0);
        if(!surfaceKnown[index]) {
          surfaceCache[index]=land.groundAt(x,z);
          surfaceKnown[index]=true;
        }
        return surfaceCache[index];
      }
      return land.groundAt(x,z);
    }
    static long key(int x,int y,int z){return ((((long)x+1048576)&0x1fffffL)<<42)|(((((long)z+1048576)&0x1fffffL)<<21))|(((long)y+1048576)&0x1fffffL);}
    void putState(int x,int y,int z,String state,boolean priority,boolean root) {
      if(x<scanX0||x>scanX1||z<scanZ0||z>scanZ1)return;
      // Transform the full source voxel volume. Rounding each voxel center
      // after horizontal enlargement leaves regular gaps in every log and
      // leaf surface. Coverage rasterization fills every target block cube
      // intersected by the scaled source cube, preserving face connectivity.
      double tx=centerX+(x-centerX)*horizontalScale;
      double tz=centerZ+(z-centerZ)*horizontalScale;
      double ty=anchorY+(y-anchorY)*verticalScale;
      double hx=(horizontalScale+1.0)*.5;
      double hy=(verticalScale+1.0)*.5;
      int minX=(int)Math.ceil(tx-hx-1.0e-9),maxX=(int)Math.floor(tx+hx+1.0e-9);
      int minY=(int)Math.ceil(ty-hy-1.0e-9),maxY=(int)Math.floor(ty+hy+1.0e-9);
      int minZ=(int)Math.ceil(tz-hx-1.0e-9),maxZ=(int)Math.floor(tz+hx+1.0e-9);
      minX=Math.max(minX,x0);maxX=Math.min(maxX,x1);
      minZ=Math.max(minZ,z0);maxZ=Math.min(maxZ,z1);
      if(minX>maxX||minZ>maxZ)return;
      for(int wx=minX;wx<=maxX;wx++) {
        for(int wz=minZ;wz<=maxZ;wz++) {
          if(!land.allows(wx,wz))continue;
          int surface=surfaceAt(wx,wz);
          for(int wy=minY;wy<=maxY;wy++) {
            if(wy< -1048576||wy>1048576)continue;
            if(buildMaxHeight>0 && wy>=buildMaxHeight)continue;
            if(wy<=surface && (!root || wy<surface-24))continue;
            long k=key(wx,wy,wz);
            if(priority||!blocks.containsKey(k))blocks.put(k,state);
          }
        }
      }
    }
    void put(int x,int y,int z,boolean wood,String axis,boolean root) {
      putState(x,y,z,wood?(axis.equals("none")?"minecraft:poplar_wood":"minecraft:poplar_log[axis="+axis+"]"):"minecraft:yellow_poplar_leaves[persistent=true]",wood,root);
    }
    void bulb(P c,double r,boolean wood,long salt,String axis) {bulb(c,r,wood,salt,axis,false);}
    void bulb(P c,double r,boolean wood,long salt,String axis,boolean root) {
      int ax=Math.max(scanX0,(int)Math.floor(c.x-r)),bx=Math.min(scanX1,(int)Math.ceil(c.x+r));
      int az=Math.max(scanZ0,(int)Math.floor(c.z-r)),bz=Math.min(scanZ1,(int)Math.ceil(c.z+r));
      if(ax>bx||az>bz)return;
      double rr=r*r;
      for(int x=ax;x<=bx;x++)for(int z=az;z<=bz;z++){
        double xx=x-c.x,zz=z-c.z;
        if(xx*xx+zz*zz>rr)continue;
        int yr=(int)Math.floor(Math.sqrt(rr-xx*xx-zz*zz));
        for(int y=(int)Math.round(c.y)-yr;y<=(int)Math.round(c.y)+yr;y++){
          // Leaf volumes stay continuous; voxel dropout creates a dithered,
          // disconnected silhouette instead of a dense hanging canopy.
          put(x,y,z,wood,axis,root);
        }
      }
    }
    void segment(P a,P b,double radA,double radB){segmentInternal(a,b,radA,radB,false,false);}
    void branchSegment(P a,P b,double radA,double radB){segmentInternal(a,b,radA,radB,false,true);}
    void rootSegment(P a,P b,double radA,double radB){segmentInternal(a,b,radA,radB,true,false);}
    void segmentInternal(P a,P b,double radA,double radB,boolean root){
      segmentInternal(a,b,radA,radB,root,false);
    }
    void segmentInternal(P a,P b,double radA,double radB,boolean root,boolean directionless){
      double reach=Math.max(radA,radB)+1.5;
      if(!sourceAabbIntersects(Math.min(a.x,b.x)-reach,Math.max(a.x,b.x)+reach,
              Math.min(a.z,b.z)-reach,Math.max(a.z,b.z)+reach))return;
      double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
      double distance=Math.sqrt(dx*dx+dy*dy+dz*dz);
      double minimumRadius=Math.max(.48,Math.min(radA,radB));
      double sampleSpacing=Math.max(.85,Math.min(3.0,.75+Math.sqrt(minimumRadius)*.55));
      int steps=Math.max(1,(int)Math.ceil(distance/sampleSpacing));
      String axis=directionless?"none":Math.abs(b.y-a.y)>=Math.max(Math.abs(b.x-a.x),Math.abs(b.z-a.z))?"y":Math.abs(b.x-a.x)>=Math.abs(b.z-a.z)?"x":"z";
      int ax=(int)Math.round(a.x),ay=(int)Math.round(a.y),az=(int)Math.round(a.z);
      for(int i=0;i<=steps;i++){
        double t=i/(double)steps;
        P q=lerp(a,b,t);
        // A deterministic axis-stepped spine guarantees face connectivity
        // even for the finest branchlets; overlapping bulbs widen it into a limb.
        int bx=(int)Math.round(q.x),by=(int)Math.round(q.y),bz=(int)Math.round(q.z);
        while(ax!=bx){ax+=Integer.signum(bx-ax);put(ax,ay,az,true,axis,root);}
        while(az!=bz){az+=Integer.signum(bz-az);put(ax,ay,az,true,axis,root);}
        while(ay!=by){ay+=Integer.signum(by-ay);put(ax,ay,az,true,axis,root);}
        double r=Math.pow((1.0-t)*Math.pow(radA,2.35)+t*Math.pow(radB,2.35),1.0/2.35);
        bulb(q,Math.max(.48,r),true,0,axis,root);
      }
    }
    /**
     * The bole is rendered as an overlapping chain of large, slightly
     * asymmetric volumes along a curved centreline. Bulges at the node
     * junctions create a fused, old-growth trunk rather than stacked rings.
      */
    static P catmull(P p0,P p1,P p2,P p3,double t) {
      double t2=t*t,t3=t2*t;
      double x=.5*((2*p1.x)+(-p0.x+p2.x)*t+(2*p0.x-5*p1.x+4*p2.x-p3.x)*t2+(-p0.x+3*p1.x-3*p2.x+p3.x)*t3);
      double y=.5*((2*p1.y)+(-p0.y+p2.y)*t+(2*p0.y-5*p1.y+4*p2.y-p3.y)*t2+(-p0.y+3*p1.y-3*p2.y+p3.y)*t3);
      double z=.5*((2*p1.z)+(-p0.z+p2.z)*t+(2*p0.z-5*p1.z+4*p2.z-p3.z)*t2+(-p0.z+3*p1.z-3*p2.z+p3.z)*t3);
      return p(x,y,z);
    }
    private static P trunkPathPoint(P[] path,double u) {
      double clamped=clamp(u,0.0,path.length-1.0);
      int seg=Math.min(path.length-2,(int)Math.floor(clamped));
      double t=clamped-seg;
      P p0=path[Math.max(0,seg-1)],p1=path[seg],p2=path[seg+1],p3=path[Math.min(path.length-1,seg+2)];
      return catmull(p0,p1,p2,p3,t);
    }

    /**
     * Rasterizes one complete curved leader as a continuously swept, tapered
     * cross-section. This avoids the visible joints made by joining several
     * independent cylindrical trunk segments at the main fork.
     */
    void trunkPath(P[] path,double[] radii,long salt) {
      double maxRadius=0.0,minX=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY;
      double minZ=Double.POSITIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY;
      for(int i=0;i<path.length;i++) {
        maxRadius=Math.max(maxRadius,radii[Math.min(i,radii.length-1)]);
        minX=Math.min(minX,path[i].x);maxX=Math.max(maxX,path[i].x);
        minZ=Math.min(minZ,path[i].z);maxZ=Math.max(maxZ,path[i].z);
      }
      if(!sourceAabbIntersects(minX-maxRadius-2.0,maxX+maxRadius+2.0,
              minZ-maxRadius-2.0,maxZ+maxRadius+2.0))return;
      double firstY=path[0].y,lastY=path[path.length-1].y;
      int y0=(int)Math.floor(firstY),y1=(int)Math.ceil(lastY);
      int intervals=path.length-1;
      for(int y=y0;y<=y1;y++) {
        double lo=0.0,hi=intervals;
        for(int it=0;it<24;it++) {
          double mid=(lo+hi)*.5;
          if(trunkPathPoint(path,mid).y<y)lo=mid;else hi=mid;
        }
        double u=(lo+hi)*.5;
        double t=clamp(u/intervals,0.0,1.0);
        P center=trunkPathPoint(path,u);
        P before=trunkPathPoint(path,Math.max(0.0,u-.003));
        P after=trunkPathPoint(path,Math.min(intervals,u+.003));
        double tx=after.x-before.x,ty=after.y-before.y,tz=after.z-before.z;
        double tl=Math.sqrt(tx*tx+ty*ty+tz*tz);
        if(tl<1.0e-8){tx=0;ty=1;tz=0;tl=1;}
        tx/=tl;ty/=tl;tz/=tl;
        double nx=-tz,nz=tx,nl=Math.hypot(nx,nz);
        if(nl<1.0e-8){nx=1;nz=0;nl=1;}
        nx/=nl;nz/=nl;
        double bx=ty*nz,bz=-ty*nx,by=tz*nx-tx*nz;
        double bl=Math.sqrt(bx*bx+by*by+bz*bz);
        if(bl<1.0e-8){bx=0;by=1;bz=0;bl=1;}
        bx/=bl;by/=bl;bz/=bl;
        double scaled=t*(radii.length-1);
        int ri=Math.min(radii.length-2,(int)Math.floor(scaled));
        double rt=scaled-ri;
        double radius=radii[ri]+(radii[ri+1]-radii[ri])*rt;
        double twist=rand(hash(salt,9))*6.283185307179586+t*7.8;
        double longitudinal=1.0+.018*Math.sin(t*7.1+twist*.4)+.012*Math.sin(t*13.0+twist);
        int extent=(int)Math.ceil(radius*1.22+2.0);
        for(int x=(int)Math.floor(center.x-extent);x<=(int)Math.ceil(center.x+extent);x++) {
          for(int z=(int)Math.floor(center.z-extent);z<=(int)Math.ceil(center.z+extent);z++) {
            double dx=x-center.x,dz=z-center.z;
            double n=dx*nx+dz*nz;
            double b=dx*bx+dz*bz;
            double angle=Math.atan2(b,n);
            double lobe=1.0+.075*Math.cos(5.0*angle+twist)
                    +.032*Math.sin(3.0*angle-twist*.7);
            double edge=radius*longitudinal*lobe;
            if(n*n+b*b<=edge*edge)put(x,y,z,true,"none",false);
          }
        }
        put((int)Math.round(center.x),y,(int)Math.round(center.z),true,"none",false);
      }
    }

    void trunkSegment(P a,P b,double radA,double radB,long salt,int node) {
      // Continuous tapered swept volume. Its cross-section is sampled along
      // a Catmull-Rom centreline, so adjacent sections meet with a shared
      // tangent instead of creating a stack of straight, ringed log sections.
      double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
      double length2=dx*dx+dy*dy+dz*dz;
      double length=Math.sqrt(length2);
      if(length<1.0e-8)return;
      double bound=Math.max(radA,radB)*1.30+1.0;
      int minX=(int)Math.floor(Math.min(a.x,b.x)-bound),maxX=(int)Math.ceil(Math.max(a.x,b.x)+bound);
      int minY=(int)Math.floor(Math.min(a.y,b.y)-bound),maxY=(int)Math.ceil(Math.max(a.y,b.y)+bound);
      int minZ=(int)Math.floor(Math.min(a.z,b.z)-bound),maxZ=(int)Math.ceil(Math.max(a.z,b.z)+bound);
      for(int x=minX;x<=maxX;x++)for(int y=minY;y<=maxY;y++)for(int z=minZ;z<=maxZ;z++){
        double vx=x-a.x,vy=y-a.y,vz=z-a.z;
        double t=clamp((vx*dx+vy*dy+vz*dz)/length2,0.0,1.0);
        double cx=a.x+dx*t,cy=a.y+dy*t,cz=a.z+dz*t;
        double radius=radA+(radB-radA)*t;
        double rx=x-cx,ry=y-cy,rz=z-cz;
        if(rx*rx+ry*ry+rz*rz<=radius*radius)put(x,y,z,true,"none",false);
      }
      int steps=Math.max(1,(int)Math.ceil(length*1.25));
      int ax=(int)Math.round(a.x),ay=(int)Math.round(a.y),az=(int)Math.round(a.z);
      for(int i=0;i<=steps;i++){
        P q=lerp(a,b,i/(double)steps);
        int bx=(int)Math.round(q.x),by=(int)Math.round(q.y),bz=(int)Math.round(q.z);
        while(ax!=bx){ax+=Integer.signum(bx-ax);put(ax,ay,az,true,"none",false);}
        while(az!=bz){az+=Integer.signum(bz-az);put(ax,ay,az,true,"none",false);}
        while(ay!=by){ay+=Integer.signum(by-ay);put(ax,ay,az,true,"none",false);}
      }
    }

    /**
     * A true co-dominant leader grows as a continuation of the bole: thick,
     * curved wood rises from its parent junction, then breaks into ascending
     * crown limbs. It is not a thin spike or a drooping branchlet.
     */
    void leaderStem(P start,double azimuth,double height,double lean,double radius,long salt) {
      if(!sourceCircleIntersects(start.x,start.z,lean+height*.30+105.0))return;
      // Reserve enough headroom for the terminal crown fork. Tall leaders
      // shorten naturally as they approach the world-relative canopy ceiling.
      height=Math.min(height,Math.max(8.0,sourceTopY-start.y-34.0));
      double side=(rand(hash(salt,11))-.5)*.50;
      double phase=rand(hash(salt,12))*Math.PI*2.0;
      // Emerge from the outer half of the bole, not its centreline. This keeps
      // each co-dominant stem visibly fused while preventing the upper junction
      // from collapsing into one central knot.
      double rootOffset=radius*1.00;
      double rootX=start.x+Math.cos(azimuth)*rootOffset;
      double rootZ=start.z+Math.sin(azimuth)*rootOffset;
      P lower=p(rootX+Math.cos(azimuth+side)*lean*.28,
                start.y+height*.32,
                rootZ+Math.sin(azimuth+side)*lean*.25);
      P middle=p(rootX+Math.cos(azimuth+side*.55)*lean*.64,
                 start.y+height*.64,
                 rootZ+Math.sin(azimuth+side*.55)*lean*.57);
      P upper=p(rootX+Math.cos(azimuth-side*.25)*lean*.94,
                start.y+height*.87,
                rootZ+Math.sin(azimuth-side*.25)*lean*.88);
      P top=p(rootX+Math.cos(azimuth+side*.35)*lean,
              start.y+height,
              rootZ+Math.sin(azimuth+side*.35)*lean);
      // A single swept volume keeps the root collar, rising stem and upper taper
      // continuous. It grows out of the parent bole instead of meeting it as a
      // stack of overlapping round-ended segments.
      P[] leaderPath={start,lower,middle,upper,top};
      double[] leaderRadii={radius*1.10,radius*.98,radius*.82,radius*.63,radius*.42};
      trunkPath(leaderPath,leaderRadii,salt);
      // Two substantial daughters leave the upper half of each leader. They
      // grow as ascending boughs, then divide into ordinary scaffold twigs.
      P branchStart=lerp(lower,middle,.70);
      long child=hash(salt,31);
      double sideSign=(rand(hash(salt,32))<.5?-1.0:1.0);
      double bearing=azimuth+sideSign*(.88+rand(hash(child,4))*.34)
              +Math.sin(phase+sideSign)*.15;
      double childLength=52.0+rand(hash(child,5))*16.0;
      double childRadius=Math.max(1.9,radius*.42);
      branch(branchStart,bearing,1.02+rand(hash(child,6))*.12,
             childLength,childRadius,0,child);
      // The leader itself continues into a split crown rather than ending in
      // a bare peg. The final split is asymmetric so no two tips line up.
      branch(top,azimuth+(.5-rand(hash(salt,51)))*.52,.58,
              34+rand(hash(salt,52))*14,Math.max(1.8,radius*.30),0,hash(salt,53));
    }

    /**
     * Hanging foliage uses a connected leaf strand, not logwood. The strand
     * is face-adjacent after scaling and complete leaf clusters attach along
     * it. All downward motion belongs to the canopy, never to the skeleton.
     */
    void leafSegment(P a,P b) {
      if(!sourceAabbIntersects(Math.min(a.x,b.x)-2.0,Math.max(a.x,b.x)+2.0,
              Math.min(a.z,b.z)-2.0,Math.max(a.z,b.z)+2.0))return;
      double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
      double length=Math.sqrt(dx*dx+dy*dy+dz*dz);
      int steps=Math.max(1,(int)Math.ceil(length*Math.max(horizontalScale,verticalScale)*1.25));
      int px=0,py=0,pz=0;
      for(int i=0;i<=steps;i++) {
        double t=i/(double)steps;
        P q=lerp(a,b,t);
        int tx=(int)Math.round(centerX+(q.x-centerX)*horizontalScale);
        int ty=(int)Math.round(anchorY+(q.y-anchorY)*verticalScale);
        int tz=(int)Math.round(centerZ+(q.z-centerZ)*horizontalScale);
        if(i==0){px=tx;py=ty;pz=tz;putThinLeaf(px,py,pz);continue;}
        while(px!=tx){px+=Integer.signum(tx-px);putThinLeaf(px,py,pz);}
        while(pz!=tz){pz+=Integer.signum(tz-pz);putThinLeaf(px,py,pz);}
        while(py!=ty){py+=Integer.signum(ty-py);putThinLeaf(px,py,pz);}
      }
    }

    private void putThinLeaf(int x,int y,int z) {
      if(x<x0||x>x1||z<z0||z>z1||y< -1048576||y>1048576)return;
      if(buildMaxHeight>0&&y>=buildMaxHeight)return;
      if(!land.allows(x,z)||y<=surfaceAt(x,z))return;
      blocks.putIfAbsent(key(x,y,z),"minecraft:yellow_poplar_leaves[persistent=true]");
    }

    void leafCluster(P center,double radius,long salt) {
      // A cluster is a complete, rotated ellipsoid. Low-frequency angular
      // lobes make its outline irregular without deleting random voxels or
      // producing a dithered, disconnected leaf mass.
      double width=radius*(.78+rand(hash(salt,1))*.42);
      double height=radius*(.62+rand(hash(salt,2))*.38);
      double depth=radius*(.76+rand(hash(salt,3))*.44);
      double yaw=rand(hash(salt,4))*Math.PI;
      double cs=Math.cos(yaw),sn=Math.sin(yaw);
      double phase=rand(hash(salt,5))*Math.PI*2.0;
      int reach=(int)Math.ceil(Math.max(width,depth)*1.24);
      int yReach=(int)Math.ceil(height);
      for(int x=(int)Math.floor(center.x)-reach;x<=(int)Math.ceil(center.x)+reach;x++) {
        for(int z=(int)Math.floor(center.z)-reach;z<=(int)Math.ceil(center.z)+reach;z++) {
          double dx=x-center.x,dz=z-center.z;
          double rx=cs*dx+sn*dz,rz=-sn*dx+cs*dz;
          double angle=Math.atan2(rz/Math.max(.01,depth),rx/Math.max(.01,width));
          double lobe=1.0+.075*Math.sin(angle*3.0+phase)+.045*Math.cos(angle*5.0-phase*.7)
                  +.025*Math.sin(angle*2.0+phase*1.3);
          double second=1.0+.045*Math.sin(angle*4.0-phase*.5);
          for(int y=(int)Math.round(center.y)-yReach;y<=(int)Math.round(center.y)+yReach;y++) {
            double dy=y-center.y;
            double nx=rx/(width*lobe),nz=rz/(depth*second),ny=dy/height;
            if(nx*nx+nz*nz+ny*ny<=1.0) put(x,y,z,false,"y",false);
          }
        }
      }
    }

    void foliage(P from,long salt,double maturity) {
      if(!sourceCircleIntersects(from.x,from.z,25.0))return;
      // Willow foliage is carried by many overlapping sprays, not a few thin
      // strings. Every spray has a complete leaf spine and close-set clusters;
      // varying drop, fan and cluster size makes an irregular hanging curtain.
      int strands=1+(int)(rand(hash(salt,1))*2);
      if(stats!=null)stats.foliageShoots+=strands;
      leafCluster(from,1.7+rand(hash(salt,9))*.7,hash(salt,10));
      for(int j=0;j<strands;j++) {
        long sh=hash(salt,71+j);
        double az=rand(hash(sh,2))*Math.PI*2.0;
        double outward=2.5+rand(hash(sh,3))*8.0*maturity;
        double drop=78.0+rand(hash(sh,4))*62.0*maturity;
        double sway=rand(hash(sh,5))*Math.PI*2.0;
        double sweep=(rand(hash(sh,6))-.5)*.30;
        double fanBias=(rand(hash(sh,7))-.5)*.9;
        P prev=from;
        int samples=Math.max(40,(int)Math.ceil(drop/2.1));
        int nextCluster=3+(int)(rand(hash(sh,8))*5);
        for(int k=1;k<=samples;k++) {
          double t=k/(double)samples;
          double side=Math.sin(sway+t*5.4)*(.35+2.7*t)
                  +Math.sin(sway*.63+t*10.2)*.55;
          double fan=Math.cos(sway+t*4.1+fanBias)*(.35+2.0*t);
          double arc=Math.sin(Math.PI*t)*sweep*outward;
          P cur=p(from.x+Math.cos(az)*(outward*t+side+arc)-Math.sin(az)*fan,
                  from.y-drop*(.70*t+.30*t*t),
                  from.z+Math.sin(az)*(outward*t+side+arc)+Math.cos(az)*fan);
          leafSegment(prev,cur);
          if(k>=nextCluster) {
            double cluster=1.45+rand(hash(sh,k+101))*.86*maturity;
            leafCluster(cur,cluster,hash(sh,k+201));
            nextCluster=k+3+(int)(rand(hash(sh,k+202))*5);
          }
          if(k%14==0 && rand(hash(sh,k+301))<.48) {
            double sideLen=.9+rand(hash(sh,k+302))*2.2;
            double sign=rand(hash(sh,k+303))<.5?-1.0:1.0;
            P bud=cur.add(-Math.sin(az)*sideLen*sign,
                    -.8-rand(hash(sh,k+304))*2.2,
                    Math.cos(az)*sideLen*sign);
            leafSegment(cur,bud);
            leafCluster(bud,1.25+rand(hash(sh,k+305))*.75,hash(sh,k+306));
          }
          prev=cur;
        }
        leafCluster(prev,1.45+rand(hash(sh,602))*.65,hash(sh,603));
      }
    }
    /**
     * Structural branch hierarchy. Primary and secondary limbs are thick,
     * arched, irregular and upward/outward. Only the leaf strands hang below
     * them. Terminal order-3 wood remains a short living twig, not a finger.
     */
    void branch(P origin,double azimuth,double initialSlope,double length,double radius,int order,long tag) {
      double recursiveReach=order==0?1.82:order==1?1.62:order==2?1.34:1.14;
      if(!sourceCircleIntersects(origin.x,origin.z,length*recursiveReach+radius+26.0))return;
      int steps=Math.max(12,(int)Math.ceil(length/4.8));
      P[] pts=new P[steps+1];
      pts[0]=origin;
      double bend=(rand(hash(tag,19))-.5)*.78;
      double drift=(rand(hash(tag,20))-.5)*.88;
      double phase=rand(hash(tag,21))*Math.PI*2.0;
      double riseFraction;
      if(order==0)riseFraction=.52+rand(hash(tag,23))*.13;
      else if(order==1)riseFraction=.42+rand(hash(tag,24))*.12;
      else if(order==2)riseFraction=.31+rand(hash(tag,25))*.10;
      else riseFraction=.20+rand(hash(tag,26))*.10;
      riseFraction=Math.max(riseFraction,Math.max(0.0,initialSlope)*.24);
      double archFraction=order==0?.075+rand(hash(tag,27))*.025
              :order==1?.062+rand(hash(tag,28))*.023
              :order==2?.050+rand(hash(tag,29))*.020
              :.036+rand(hash(tag,30))*.015;
      // Prevent stacked branch orders from growing above the intended top.
      // This changes branch elevation before voxelization; it is not a crop
      // or a post-generation cleanup pass.
      double radialOffset=Math.hypot(origin.x-centerX,origin.z-centerZ);
      double domeDrop=Math.min(30.0,radialOffset*.16);
      double heightBudget=Math.max(0.0,sourceTopY-origin.y-1.0-domeDrop);
      double maxFraction=Math.min(1.0,heightBudget/Math.max(1.0,length));
      riseFraction=Math.min(riseFraction,maxFraction*.94);
      archFraction=Math.min(archFraction,Math.max(0.0,maxFraction-riseFraction*.67));
      double lateralSpan=length*(order==0?.055:order==1?.070:order==2?.080:.085);
      P last=origin;
      for(int k=1;k<=steps;k++) {
        double t=k/(double)steps;
        double bearing=azimuth+bend*t+drift*t*t
                +Math.sin(t*3.1+phase)*.18*t;
        // Limbs bow upward and then ease back into an elevated tip. The
        // lateral S-curve breaks the spoke-like radial pattern.
        double radial=length*(t+.075*Math.sin(Math.PI*t));
        double lateral=lateralSpan*Math.sin(phase+t*2.0*Math.PI)*Math.sin(Math.PI*t);
        double x=origin.x+Math.cos(bearing)*radial-Math.sin(bearing)*lateral;
        double z=origin.z+Math.sin(bearing)*radial+Math.cos(bearing)*lateral;
        // Heavy limbs leave the bole steeply, then level into long elevated
        // arches. This gives them a true upward sweep without a downward wood
        // hook at the tip; only the attached leaf sprays are pendulous.
        double y=origin.y+riseFraction*length*(1.65*t-.65*t*t)
                +archFraction*length*Math.sin(Math.PI*t);
        P next=p(x,y,z);
        double taper=order==0?.75:order==1?.81:order==2?.87:.91;
        double power=order==0?.76:.82;
        double r=Math.max(order>=3?.64:.82,radius*Math.pow(1.0-taper*t,power));
        double t0=(k-1)/(double)steps;
        double r0=Math.max(order>=3?.68:.86,radius*Math.pow(1.0-taper*t0,power));
        branchSegment(last,next,r0,r);
        pts[k]=next;
        last=next;
      }

      if(order>=3) {
        // A few leaf-only pendants hang from outward branchlets. No long log
        // segments descend from the scaffold.
        foliage(pts[Math.max(1,(int)(steps*.52))],hash(tag,302),.88+rand(hash(tag,303))*.18);
        foliage(pts[steps],hash(tag,305),1.02+rand(hash(tag,306))*.18);
        return;
      }

      if(order==2) {
        P fork=pts[steps];
        int branchlets=2+(rand(hash(tag,401))>.88?1:0);
        if(stats!=null){stats.terminalForks++;stats.terminalBranchlets+=branchlets;}
        double parentAtFork=pipeRadiusAt(radius,Math.max(.58,radius*Math.pow(.13,.82)),1.0);
        double share=Math.pow(1.0/branchlets,1.0/2.20)*.96;
        double fan=branchlets==3?.78:.56;
        for(int j=0;j<branchlets;j++) {
          long child=hash(tag,4601+j);
          double centred=j-(branchlets-1)*.5;
          double angle=azimuth+centred*fan+(rand(hash(child,4))-.5)*.24;
          double childLength=length*(.40+rand(hash(child,5))*.13);
          double childRadius=Math.max(.72,parentAtFork*share*(.92+rand(hash(child,6))*.12));
          branch(fork,angle,.18+rand(hash(child,7))*.14,childLength,childRadius,3,child);
        }
        foliage(pts[Math.max(1,(int)(steps*.58))],hash(tag,4701),.78+rand(hash(tag,4702))*.18);
        foliage(pts[steps],hash(tag,4703),.92+rand(hash(tag,4704))*.18);
        return;
      }

      // Irregular lateral branches are born at different points along the
      // outer half of a parent limb. They emerge as upward arcs, not fingers.
      int daughters=order==0?(rand(hash(tag,12))<.68?2:1)
              :(rand(hash(tag,13))<.35?2:1);
      for(int j=0;j<daughters;j++) {
        long child=hash(tag,j+8217);
        double along=daughters==1?.48+rand(hash(child,3))*.16
                :(j==0?.38+rand(hash(child,3))*.08:.66+rand(hash(child,4))*.09);
        int attach=Math.min(steps-3,Math.max(3,(int)Math.round(steps*along)));
        double side=(j%2==0?1.0:-1.0)*(order==0?.62:.86);
        double angle=azimuth+side+(rand(hash(child,5))-.5)*.42;
        double parentRadius=radius*Math.pow(1.0-.78*attach/(double)steps,.78);
        double childRadius=Math.max(1.0,parentRadius*(order==0?.54:.50));
        double childLength=length*(order==0?.44:.42)*(.82+rand(hash(child,7))*.32);
        branch(pts[attach],angle,.30+rand(hash(child,8))*.18,childLength,childRadius,order+1,child);
      }

      // Co-dominant terminal forks give each major limb a branching crown.
      int children=order==0?2+(rand(hash(tag,901))>.86?1:0):2+(rand(hash(tag,902))>.90?1:0);
      if(stats!=null) {
        if(order==0)stats.primaryForks++;
        else stats.secondaryForks++;
      }
      double fan=order==0?.66:.78;
      double parentTip=pipeRadiusAt(radius,Math.max(.58,radius*Math.pow(.13,.82)),1.0);
      double share=Math.pow(1.0/children,1.0/2.20)*.92;
      for(int j=0;j<children;j++) {
        long child=hash(tag,9301+j);
        double centred=j-(children-1)*.5;
        double angle=azimuth+centred*fan+(rand(hash(child,4))-.5)*.30;
        double childLength=length*(order==0?.32:.30)*(.82+rand(hash(child,5))*.30);
        double childRadius=Math.max(.78,parentTip*share*(.90+rand(hash(child,6))*.16));
        branch(pts[steps],angle,.12+rand(hash(child,7))*.17,childLength,childRadius,order+1,child);
      }
      if(order<=1) {
        foliage(pts[Math.max(1,(int)(steps*.48))],hash(tag,9601),.76+rand(hash(tag,9602))*.16);
        foliage(pts[Math.max(1,(int)(steps*.78))],hash(tag,9603),.88+rand(hash(tag,9604))*.16);
      }
    }
    void flush(){
      for(Map.Entry<Long,String> e:blocks.entrySet()){
        long key=e.getKey();int x=(int)((key>>>42)&0x1fffffL)-1048576;
        int z=(int)((key>>>21)&0x1fffffL)-1048576;
        int y=(int)(key&0x1fffffL)-1048576;
        if(stats!=null) {
          stats.minX=Math.min(stats.minX,x);stats.maxX=Math.max(stats.maxX,x);
          stats.minY=Math.min(stats.minY,y);stats.maxY=Math.max(stats.maxY,y);
          stats.minZ=Math.min(stats.minZ,z);stats.maxZ=Math.max(stats.maxZ,z);
          stats.maxRadius=Math.max(stats.maxRadius,Math.hypot(x-centerX,z-centerZ));
          if(e.getValue().contains("_leaves"))stats.leafBlocks++;else stats.woodBlocks++;
        }
        out.set(x,y,z,e.getValue());
      }
    }
  }
  private static P mainBolePoint(P[] nodes,double t) {
    double scaled=clamp(t,0.0,1.0)*(nodes.length-1);
    int seg=Math.min(nodes.length-2,(int)Math.floor(scaled));
    double local=scaled-seg;
    P p0=nodes[Math.max(0,seg-1)],p1=nodes[seg],p2=nodes[seg+1],p3=nodes[Math.min(nodes.length-1,seg+2)];
    return Maker.catmull(p0,p1,p2,p3,local);
  }

  /**
   * Builds the bole from a continuously swept, twisting cross-section. The
   * section is perpendicular to the local trunk tangent, not a stack of
   * horizontal disks. Five broad longitudinal buttress flutes twist slowly
   * around the wood; their strength fades as the trunk tapers into its crown.
   */
  private static void drawMainBole(Maker maker,P[] nodes,double wind) {
    // The bole is narrow and central. Reject the entire swept-surface pass for
    // remote chunks before its expensive per-Y centreline inversion.
    double boleMinX=Double.POSITIVE_INFINITY,boleMaxX=Double.NEGATIVE_INFINITY;
    double boleMinZ=Double.POSITIVE_INFINITY,boleMaxZ=Double.NEGATIVE_INFINITY;
    for(P node:nodes) {
      boleMinX=Math.min(boleMinX,node.x); boleMaxX=Math.max(boleMaxX,node.x);
      boleMinZ=Math.min(boleMinZ,node.z); boleMaxZ=Math.max(boleMaxZ,node.z);
    }
    if(!maker.sourceAabbIntersects(boleMinX-22.0,boleMaxX+22.0,
            boleMinZ-22.0,boleMaxZ+22.0))return;
    int y0=(int)Math.floor(nodes[0].y),y1=(int)Math.ceil(nodes[nodes.length-1].y);
    for(int y=y0;y<=y1;y++) {
      double lo=0.0,hi=1.0;
      for(int it=0;it<24;it++) {
        double mid=(lo+hi)*.5;
        if(mainBolePoint(nodes,mid).y<y)lo=mid;else hi=mid;
      }
      double t=(lo+hi)*.5;
      P center=mainBolePoint(nodes,t);
      P before=mainBolePoint(nodes,Math.max(0.0,t-.0025));
      P after=mainBolePoint(nodes,Math.min(1.0,t+.0025));
      double tx=after.x-before.x,ty=after.y-before.y,tz=after.z-before.z;
      double tl=Math.sqrt(tx*tx+ty*ty+tz*tz);
      if(tl<1.0e-8){tx=0;ty=1;tz=0;tl=1;}
      tx/=tl;ty/=tl;tz/=tl;
      // N is the horizontal perpendicular; B completes a local normal frame.
      double nx=-tz,nz=tx,nl=Math.hypot(nx,nz);
      if(nl<1.0e-8){nx=1;nz=0;nl=1;}
      nx/=nl;nz/=nl;
      double bx=ty*nz,bz=-ty*nx,by=tz*nx-tx*nz;
      double bl=Math.sqrt(bx*bx+by*by+bz*bz);
      if(bl<1.0e-8){bx=0;by=1;bz=0;bl=1;}
      bx/=bl;by/=bl;bz/=bl;

      double radius=trunkRadiusAtFraction(t);
      double twist=wind+t*9.0+.52*Math.sin(t*5.1+wind*.2);
      double buttress=0.25*(1.0-ForestFade(t/.42))+.075*ForestFade(t/.42);
      double longitudinal=1.0+.045*Math.sin(t*4.7+wind)+.022*Math.sin(t*9.3+wind*.7);
      int extent=(int)Math.ceil(radius*1.30+3.0);
      if(!maker.sourceCircleIntersects(center.x,center.z,extent))continue;
      int minX=Math.max(maker.scanX0,(int)Math.floor(center.x-extent));
      int maxX=Math.min(maker.scanX1,(int)Math.ceil(center.x+extent));
      int minZ=Math.max(maker.scanZ0,(int)Math.floor(center.z-extent));
      int maxZ=Math.min(maker.scanZ1,(int)Math.ceil(center.z+extent));
      for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++) {
        double dx=x-center.x,dy=y-center.y,dz=z-center.z;
        double n=dx*nx+dy*0.0+dz*nz;
        double b=dx*bx+dy*by+dz*bz;
        double angle=Math.atan2(b,n);
        // Longitudinal ribs, not periodic horizontal collars. Each rib winds
        // around the bole while staying fused into its solid cross-section.
        double lobe=1.0
                +buttress*Math.cos(5.0*angle+twist)
                +.036*Math.sin(9.0*angle-twist*.63+t*2.2)
                +.022*Math.cos(3.0*angle+twist*.31-t*4.1);
        double edge=radius*longitudinal*lobe;
        if(n*n+b*b<=edge*edge)maker.put(x,y,z,true,"none",false);
      }
      maker.put((int)Math.round(center.x),y,(int)Math.round(center.z),true,"none",false);
    }
  }

  private static double ForestFade(double t) {
    t=clamp(t,0.0,1.0);
    return t*t*(3.0-2.0*t);
  }

  public static void grow(Sink out,Terrain land,int cx,int cz,long worldSeed) {
    grow(out,land,cx,cz,worldSeed,320);
  }
  public static void grow(Sink out,Terrain land,int cx,int cz,long worldSeed,int buildMaxHeight) {
    growBounded(out,land,cx,cz,worldSeed,Integer.MIN_VALUE,Integer.MAX_VALUE,
            Integer.MIN_VALUE,Integer.MAX_VALUE,null,buildMaxHeight);
  }
  public static void growChunk(Sink out,Terrain land,int cx,int cz,long worldSeed,int chunkX,int chunkZ) {
    growChunk(out,land,cx,cz,worldSeed,chunkX,chunkZ,320);
  }
  public static void growChunk(Sink out,Terrain land,int cx,int cz,long worldSeed,
                               int chunkX,int chunkZ,int buildMaxHeight) {
    int x=chunkX<<4,z=chunkZ<<4;
    growBounded(out,land,cx,cz,worldSeed,x,x+15,z,z+15,null,buildMaxHeight);
  }
  static GrowthStats growWithStats(Sink out,Terrain land,int cx,int cz,long worldSeed) {
    return growWithStats(out,land,cx,cz,worldSeed,320);
  }
  static GrowthStats growWithStats(Sink out,Terrain land,int cx,int cz,long worldSeed,int buildMaxHeight) {
    GrowthStats stats=new GrowthStats();
    growBounded(out,land,cx,cz,worldSeed,Integer.MIN_VALUE,Integer.MAX_VALUE,
            Integer.MIN_VALUE,Integer.MAX_VALUE,stats,buildMaxHeight);
    return stats;
  }
  private static void growBounded(Sink out,Terrain land,int cx,int cz,long worldSeed,int x0,int x1,int z0,int z1) {
    growBounded(out,land,cx,cz,worldSeed,x0,x1,z0,z1,null,320);
  }
  private static void growBounded(Sink out,Terrain land,int cx,int cz,long worldSeed,
                                  int x0,int x1,int z0,int z1,GrowthStats stats,int buildMaxHeight) {
    long s=mix(worldSeed^((long)cx*0x9e3779b97f4a7c15L)^((long)cz*0xc2b2ae3d27d4eb4fL));
    int groundY=land.groundAt(cx,cz);
    int anchorY=groundY+1;
    double verticalScale=verticalScaleFor(groundY,buildMaxHeight);
    if(verticalScale<=0.0)return;
    if(x0!=Integer.MIN_VALUE && z0!=Integer.MIN_VALUE) {
      int reach=horizontalReachFor(groundY,buildMaxHeight);
      int nearestX=Math.max(x0,Math.min(x1,cx));
      int nearestZ=Math.max(z0,Math.min(z1,cz));
      long dx=(long)nearestX-cx,dz=(long)nearestZ-cz;
      if(dx*dx+dz*dz>(long)reach*reach)return;
    }
    double horizontalScale=horizontalScaleFor(verticalScale);
    Maker m=new Maker(out,land,s,x0,x1,z0,z1,stats,cx,cz,anchorY,
            buildMaxHeight,horizontalScale,verticalScale);
    double ground=groundY;
    P origin=p(cx,ground+1,cz);
    double wind=rand(hash(s,1))*6.283185307179586;
    // Fused old-growth boles: three reiterating leaders emerge at different
    // ages instead of eight limbs hung from a straight central coat hanger.
    P[] nodes=new P[20];nodes[0]=origin;
    for(int k=1;k<nodes.length;k++){
      double t=k/(double)(nodes.length-1);
      // The bole meanders in three dimensions as it climbs, not as a stack
      // of independently angled log cylinders.
      double swayX=16.0*Math.sin(wind+t*2.45)*Math.sin(Math.PI*t)
              +5.5*Math.sin(k*.31+wind*.7)*t+1.8*Math.sin(k*.67+wind);
      double swayZ=14.0*Math.cos(wind*.8+t*2.75)*Math.sin(Math.PI*t)
              +4.5*Math.cos(k*.28+wind)*t+1.6*Math.cos(k*.59+wind*.4);
      // Keep the final point anchored exactly at the world-relative ceiling;
      // the lateral bole can meander, but vertical noise must die away at the tip.
      double verticalNoise=Math.sin(Math.PI*t);
      double h=272.5*t+(5.0*Math.sin(t*1.75+wind*.15)
              +2.5*Math.sin(t*4.15+wind)*t)*verticalNoise;
      nodes[k]=p(cx+swayX,ground+1+h,cz+swayZ);
    }
    drawMainBole(m,nodes,wind);
    // Willows do NOT make one enormous central taproot. Let the fused bole
    // meet a broad, shallow buttress/root plate; widely separated laterals
    // branch downward into several slim sinkers well AWAY from the trunk.
    // On sloping sites these act as distributed anchors on uphill/downhill
    // sides instead of a straight timber column sunk under the centre.
    // Mature willow root plate: irregular fused buttress webs follow ground
    // instead of eleven identically tapered spokes. Broad proximal flanges
    // split into low wandering anchor roots and short subordinate rootlets.
    // All remain part of one connected living woody skeleton.
    for(int r=0;r<14;r++){
      long rh=hash(s,420+r);
      double a=wind+2.399963*r+(rand(hash(rh,3))-.5)*1.12;
      double reach=26+rand(hash(rh,4))*36;
      double spread=reach*(.22+rand(hash(rh,15))*.11);
      P base=nodes[Math.min(5,1+r%4)];
      int fx=cx+(int)Math.round(Math.cos(a)*spread);
      int fz=cz+(int)Math.round(Math.sin(a)*spread);
      // The flare hugs the LOCAL slope instead of keeping the trunk elevation
      // and floating over downhill ground or vanishing into uphill rock.
      double flareY=land.groundAt(fx,fz)+3.8+rand(hash(rh,16))*2.2;
      P flare=p(cx+Math.cos(a)*spread,flareY,cz+Math.sin(a)*spread);
      double bend=(rand(hash(rh,17))-.5)*.58;
      P toe=p(cx+Math.cos(a+bend)*reach,
              land.groundAt(cx+(int)Math.round(Math.cos(a+bend)*reach),
                            cz+(int)Math.round(Math.sin(a+bend)*reach))-7.0,
              cz+Math.sin(a+bend)*reach);
      double baseRadius=8.2+rand(hash(rh,18))*2.8;
      m.rootSegment(base,flare,baseRadius,5.0+rand(hash(rh,19))*1.6);
      double curve=(rand(hash(rh,23))-.5)*.54;
      double midR=reach*(.61+rand(hash(rh,24))*.12);
      P knee=p(cx+Math.cos(a+curve)*midR,
               land.groundAt(cx+(int)Math.round(Math.cos(a+curve)*midR),
                             cz+(int)Math.round(Math.sin(a+curve)*midR))+2.8,
               cz+Math.sin(a+curve)*midR);
      m.rootSegment(flare,knee,5.0+rand(hash(rh,19))*1.6,2.8);
      m.rootSegment(knee,toe,2.8,.92);
      // Thin, widely spaced sinker roots cross the soil/rock interface 10-18
      // blocks beneath each LOCAL surface; no single centreline taproot.
      int tx=(int)Math.round(toe.x),tz=(int)Math.round(toe.z);
      double sinkDepth=10+rand(hash(rh,52))*8;
      P sinker=p(toe.x+Math.cos(a+bend)*2.5,
                 land.groundAt(tx,tz)-sinkDepth,
                 toe.z+Math.sin(a+bend)*2.5);
      m.rootSegment(knee,sinker,1.05,.42);
      // An independent, slimmer sinker emerges at an intermediate distance.
      // Every sinker is at least a third of the parent lateral reach from the
      // trunk; the deep volume is spread across hillside rock, not piled
      // into a central taproot or a fused subterranean log cylinder.
      double midAngle=a+curve+.14*(rand(hash(rh,59))-.5);
      double midDistance=reach*(.46+rand(hash(rh,60))*.13);
      int mx=cx+(int)Math.round(Math.cos(midAngle)*midDistance);
      int mz=cz+(int)Math.round(Math.sin(midAngle)*midDistance);
      P midSinker=p(mx+Math.cos(midAngle)*1.7,
                    land.groundAt(mx,mz)-(15+rand(hash(rh,61))*8),
                    mz+Math.sin(midAngle)*1.7);
      m.rootSegment(knee,midSinker,1.05,.46);
      // Rough, angled secondary roots grow from the main root wood and return
      // to the actual terrain rather than ending at a common radial radius.
      if(r%3!=2){
        double side=(r%2==0?1:-1)*(.31+rand(hash(rh,20))*.48);
        double sideReach=reach*(.55+rand(hash(rh,21))*.28);
        P foot=p(cx+Math.cos(a+side)*sideReach,
                 land.groundAt(cx+(int)Math.round(Math.cos(a+side)*sideReach),
                               cz+(int)Math.round(Math.sin(a+side)*sideReach))+1.35,
                 cz+Math.sin(a+side)*sideReach);
        m.rootSegment(flare,foot,1.65,.46);
        int sx=(int)Math.round(foot.x),sz=(int)Math.round(foot.z);
        P sideAnchor=p(foot.x+Math.cos(a+side)*2.0,
                       land.groundAt(sx,sz)-(7+rand(hash(rh,53))*8),
                       foot.z+Math.sin(a+side)*2.0);
        m.rootSegment(foot,sideAnchor,.90,.42);
      }
    }
    // Seven elevated, relatively light primary limbs distribute the crown
    // around the bole. Their shallow outward arcs create a broad umbrella frame;
    // the foliage sprays, not the wooden skeleton, supply most of the canopy.
    int[] crownAttachNodes={4,6,8,10,12,14,16};
    double[] crownAzimuths={.18,1.05,1.92,2.79,3.68,4.57,5.43};
    double[] crownLengths={112,106,101,96,91,86,80};
    for(int i=0;i<crownAttachNodes.length;i++){
      long bh=hash(s,0x57494C4C4F5700L+i);
      int attach=crownAttachNodes[i];
      P start=nodes[attach];
      double a=wind+crownAzimuths[i]+(.5-rand(hash(bh,3)))*.34;
      double parentRadius=trunkRadiusAtNode(attach);
      double rootRadius=Math.max(2.5,Math.min(5.8,parentRadius*.43));
      double len=crownLengths[i]+rand(hash(bh,7))*13.0;
      double lift=.34+rand(hash(bh,8))*.18;
      P armStart=start.add(Math.cos(a)*parentRadius*.66,1.0,Math.sin(a)*parentRadius*.66);
      m.bulb(armStart,rootRadius*1.18,true,hash(bh,9),"none");
      m.branch(armStart,a,lift,len,rootRadius,0,bh);
      if(stats!=null)stats.primaryBoughs++;
    }

    // A small number of narrow ascending leaders lift the crown into its
    // rounded top. They are subordinate stems, not trunk-sized wooden forks.
    int[] leaderAttach={4,9,14};
    double[] leaderAzimuths={2.48,5.36,.22};
    double[] leaderHeights={176,130,86};
    double[] leaderLeans={29,24,18};
    for(int i=0;i<leaderAttach.length;i++){
      long sh=hash(s,900+i);
      int attach=leaderAttach[i];
      P start=nodes[attach];
      double a=wind+leaderAzimuths[i]+(.5-rand(hash(sh,3)))*.38;
      double parent=trunkRadiusAtNode(attach);
      double radius=Math.max(2.4,Math.min(6.3,parent*.44));
      double height=leaderHeights[i]+rand(hash(sh,6))*9.0;
      double lean=leaderLeans[i]+rand(hash(sh,7))*6.0;
      m.leaderStem(start,a,height,lean,radius,hash(sh,8));
      if(stats!=null)stats.primaryBoughs++;
    }
    // The fine upper continuation keeps the crown from resolving into a flat
    // ring while remaining slimmer than the surrounding primary limbs.
    // The height-limited terminal bole node feeds foliage, not another
    // horizontal limb; this avoids a flat crown plate at the tree's apex.
    m.foliage(nodes[19],hash(s,0x41504943414CL),.58);
    m.flush();
  }
}
