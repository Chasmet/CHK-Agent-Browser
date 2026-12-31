package com.chk.agentbrowser;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.webkit.WebView;
import java.nio.ByteBuffer;
import org.json.JSONObject;

/** Best-effort preview of the existing renderer without any window attachment.
 * Some Chromium/device combinations do not draw detached GPU content. In that
 * case we explicitly return no preview and retain the original DOM viewport. */
@TargetApi(29)
final class InPlaceWebRenderer {
    private final WebView web;
    private final JSONObject info;
    private final AgentClient.ResultCallback owner;
    private final PrivateWebCapture.Result result;
    private ImageReader reader;
    private HardwareRenderer renderer;
    private RenderNode node;
    private boolean ended;
    private final Runnable timeout=()->finish(null,"Rendu hors écran indisponible. Contrôles DOM conservés.");
    private InPlaceWebRenderer(WebView web,JSONObject info,AgentClient.ResultCallback owner,PrivateWebCapture.Result result){
        this.web=web;this.info=info;this.owner=owner;this.result=result;
    }
    static void capture(WebView web,JSONObject info,AgentClient.ResultCallback owner,PrivateWebCapture.Result result){
        new InPlaceWebRenderer(web,info,owner,result).start();
    }
    private boolean valid(){
        return owner.isActive()&&BrowserWebState.alive(web)&&!PrivateWebCapture.protectedWindow(web)
                &&!AgentVision.visibleWindow(web)&&!BrowserRecording.owns(web)
                &&AgentVision.context(web).equals(info.optString("context"));
    }
    private void start(){
        try{
            if(!valid())throw new IllegalStateException("Onglet modifié.");
            int w=info.getInt("image_width"),h=info.getInt("image_height");
            if(w<1||w>720||h<1||h>960||web.getWidth()<1||web.getHeight()<1)
                throw new IllegalArgumentException("Dimensions de rendu incorrectes.");
            // The output surface is preview-sized. The document is never resized.
            reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2,
                    HardwareBuffer.USAGE_GPU_COLOR_OUTPUT|HardwareBuffer.USAGE_CPU_READ_OFTEN);
            reader.setOnImageAvailableListener(this::receive,WorkspaceCommands.UI);
            renderer=new HardwareRenderer();
            renderer.setOpaque(true);
            renderer.setSurface(reader.getSurface());
            node=new RenderNode("CHK in-place web preview");
            node.setPosition(0,0,w,h);
            RecordingCanvas canvas=node.beginRecording(w,h);
            try{
                canvas.drawColor(Color.WHITE);
                canvas.scale(w/(float)web.getWidth(),h/(float)web.getHeight());
                canvas.translate(-web.getScrollX(),-web.getScrollY());
                web.draw(canvas);
            }finally{node.endRecording();}
            renderer.setContentRoot(node);
            WorkspaceCommands.UI.postDelayed(timeout,1500L);
            int status=renderer.createRenderRequest().setWaitForPresent(false).syncAndDraw();
            if((status&(HardwareRenderer.SYNC_CONTEXT_IS_STOPPED|HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND|HardwareRenderer.SYNC_FRAME_DROPPED))!=0)
                finish(null,"Moteur matériel indisponible pour cet onglet.");
        }catch(Exception|LinkageError|OutOfMemoryError e){
            finish(null,"Rendu matériel non disponible. Contrôles DOM conservés.");
        }
    }
    private void receive(ImageReader source){
        if(ended)return;
        Bitmap image=null;
        try(Image frame=source.acquireLatestImage()){
            if(frame==null)return;
            if(!valid())throw new IllegalStateException("Onglet modifié.");
            int w=frame.getWidth(),h=frame.getHeight();
            if(w!=info.optInt("image_width")||h!=info.optInt("image_height"))throw new IllegalStateException("Image inattendue.");
            Image.Plane plane=frame.getPlanes()[0];
            ByteBuffer buffer=plane.getBuffer();
            int pixel=plane.getPixelStride(),stride=plane.getRowStride(),base=buffer.position();
            if(pixel<4||stride<(w-1)*pixel+4||((long)(h-1)*stride+(long)(w-1)*pixel+4)>buffer.remaining())
                throw new IllegalStateException("Tampon incomplet.");
            image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            int[] row=new int[w];int first=-1;boolean detail=false;
            for(int y=0;y<h;y++){
                for(int x=0;x<w;x++){
                    int i=base+y*stride+x*pixel;
                    int c=Color.rgb(buffer.get(i)&255,buffer.get(i+1)&255,buffer.get(i+2)&255);
                    if(x==0&&y==0)first=c;
                    else if(c!=first)detail=true;
                    row[x]=c;
                }
                image.setPixels(row,0,w,0,y,w,1);
            }
            if(!detail)throw new IllegalStateException("Aperçu uniforme.");
        }catch(Exception|OutOfMemoryError e){
            if(image!=null)image.recycle();
            finish(null,"Aperçu hors écran indisponible ou uniforme. Contrôles DOM conservés.");
            return;
        }
        finish(image,null);
    }
    private void finish(Bitmap image,String reason){
        if(ended){if(image!=null)image.recycle();return;}
        ended=true;
        WorkspaceCommands.UI.removeCallbacks(timeout);
        // Release the display list before the reader, and stop accepting frames.
        try{if(renderer!=null){renderer.setContentRoot(null);renderer.destroy();}}catch(RuntimeException ignored){}
        try{if(node!=null)node.discardDisplayList();}catch(RuntimeException ignored){}
        try{if(reader!=null){reader.setOnImageAvailableListener(null,null);reader.close();}}catch(RuntimeException ignored){}
        if(image!=null)result.ready(image);else result.unavailable(reason);
    }
}
