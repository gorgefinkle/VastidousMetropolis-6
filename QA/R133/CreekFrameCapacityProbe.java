package ch.k42.metropolis.grid.urbanGrid;

public final class CreekFrameCapacityProbe {
    private CreekFrameCapacityProbe() {}
    private static void check(boolean value,String message) {
        if(!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(CreekFrameCapacity.fullyWrapped(true,true,true,true),"complete road ring rejected");
        for(int missing=0;missing<4;missing++) {
            boolean[] side={true,true,true,true};
            side[missing]=false;
            check(!CreekFrameCapacity.fullyWrapped(side[0],side[1],side[2],side[3]),
                    "partial road ring accepted at side "+missing);
        }
        CreekFrameCapacity.ProtectedCell bank=(x,z)->x==2&&z==0;
        check(CreekFrameCapacity.hasUnseparatedProtectedContact(0,0,1,1,bank,(x,z)->false),
                "unseparated two-cell bank contact accepted");
        check(!CreekFrameCapacity.hasUnseparatedProtectedContact(0,0,1,1,bank,(x,z)->x==1&&z==0),
                "real road separator rejected");
        check(CreekFrameCapacity.hasUnseparatedProtectedContact(0,0,1,1,(x,z)->x==1&&z==0,(x,z)->true),
                "direct cardinal bank contact accepted");
        check(CreekFrameCapacity.hasUnseparatedProtectedContact(-1,0,1,1,(x,z)->x==-3&&z==0,(x,z)->false),
                "negative-coordinate seam contact missed");
        check(!CreekFrameCapacity.hasUnseparatedProtectedContact(-1,0,1,1,(x,z)->x==-3&&z==0,(x,z)->x==-2&&z==0),
                "negative-coordinate committed road separator rejected");
        check(!CreekFrameCapacity.hasUnseparatedProtectedContact(0,0,1,1,(x,z)->false,(x,z)->false),
                "empty bank mask rejected a candidate");
        System.out.println("PASS R132 CreekFrameCapacity: direct contact blocked; committed road separator accepted.");
    }
}
