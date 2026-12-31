package com.chk.agentbrowser;

/** A desktop tab has one layout and one uniform display transform. All sizes in physical pixels. */
final class DesktopGeometry {
    final int width,height;
    final float scale;
    private DesktopGeometry(int width,int height,float scale){
        this.width=width;this.height=height;this.scale=scale;
    }
    static DesktopGeometry resolve(int width,int fallback,int parentWidth,int parentHeight,DesktopGeometry previous){
        if(width<=0||fallback<=0)throw new IllegalArgumentException("Invalid desktop dimensions");
        boolean reusable=previous!=null&&previous.width==width;
        if(parentWidth<=0||parentHeight<=0)
            return reusable?previous:new DesktopGeometry(width,fallback,1f);
        float scale=Math.min(1f,parentWidth/(float)width);
        // Fit both portrait and landscape. A forced 16:9 minimum cuts off short windows.
        int height=Math.max(1,Math.round(parentHeight/scale));
        if(reusable&&previous.height==height&&previous.scale==scale)return previous;
        return new DesktopGeometry(width,height,scale);
    }
    /** Moving a virtual PC viewport into a phone-sized window changes Chromium's
     * compositor viewport; even unchanged View bounds don't protect it. */
    static boolean requiresInPlaceCapture(int width,int height,int screenWidth,int screenHeight,boolean desktop){
        return desktop||width>Math.min(1080,Math.max(1,screenWidth))
                ||height>Math.min(1920,Math.max(1,screenHeight));
    }
    // Allow subpixel rounding, never a keyboard-sized crop or a zoom change.
    static boolean sameViewport(double w,double h,double nextW,double nextH){
        return w>0&&h>0&&nextW>0&&nextH>0&&Math.abs(w-nextW)<1&&Math.abs(h-nextH)<1;
    }
    static float pixelsPerCss(int width,int height,double cssWidth,double cssHeight){
        // A keyboard or an inset can shorten the visual viewport without resizing
        // the WebView. Stretching it to the full height displaces every touch.
        double ratio=Math.min(width/cssWidth,height/cssHeight);
        if(!(width>0&&height>0&&cssWidth>0&&cssHeight>0&&ratio>0&&ratio<=Float.MAX_VALUE))
            throw new IllegalArgumentException("Dimensions de la zone web invalides.");
        return (float)ratio;
    }
}
