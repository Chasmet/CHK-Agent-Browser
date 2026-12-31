package com.chk.agentbrowser;

public final class DesktopGeometryChecks {
    private static void check(boolean value){if(!value)throw new AssertionError("Desktop viewport regression");}
    public static void main(String[] args){
        DesktopGeometry cold=DesktopGeometry.resolve(4440,2496,0,0,null);
        check(cold.height==2496);
        DesktopGeometry desktop=DesktopGeometry.resolve(4440,2496,1080,1734,cold);
        check(desktop.width==4440&&Math.round(desktop.height*desktop.scale)==1734);
        for(int i=0;i<100;i++){
            check(DesktopGeometry.resolve(4440,2496,0,0,desktop)==desktop);
            check(DesktopGeometry.resolve(4440,2496,1080,1734,desktop)==desktop);
        }
        DesktopGeometry landscape=DesktopGeometry.resolve(6240,3510,2270,750,desktop);
        check(landscape.height<3510&&Math.round(landscape.height*landscape.scale)==750);
        check(DesktopGeometry.resolve(6240,3510,0,0,desktop).height==3510);
        // Reproduces the phone's PC dimensions and the small private surface.
        check(DesktopGeometry.requiresInPlaceCapture(4440,7093,1200,2256,true));
        check(DesktopGeometry.requiresInPlaceCapture(4440,7093,1200,2256,false));
        check(DesktopGeometry.requiresInPlaceCapture(720,1000,1200,2256,true));
        check(DesktopGeometry.requiresInPlaceCapture(900,2000,1200,2256,false));
        check(!DesktopGeometry.requiresInPlaceCapture(360,640,1200,2256,false));
        check(DesktopGeometry.sameViewport(1366.15,2182.46,1366,2182));
        check(!DesktopGeometry.sameViewport(1366.15,2182.46,1366.15,693.85));
        check(!DesktopGeometry.sameViewport(1366,2182,1024,2182));
        check(!DesktopGeometry.sameViewport(1366,2182,1366,Double.NaN));
        float ratio=DesktopGeometry.pixelsPerCss(4440,7130,1366.1538,696.923);
        check(Math.round(40*ratio)==130 && Math.round(680*ratio)==2210);
        check(Math.round(DesktopGeometry.pixelsPerCss(4440,7130,1366.1538,2193.846)*680)==2210);
        check(DesktopGeometry.pixelsPerCss(1080,1800,360,600)==3f);
        check(DesktopGeometry.pixelsPerCss(1080,1800,180,300)==6f);
        try{DesktopGeometry.pixelsPerCss(1080,1800,0,600);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        System.out.println("Desktop viewport, handoff and coordinate checks passed");
    }
}
