package com.chk.agentbrowser;

import android.content.Context;
import android.webkit.WebView;
import org.json.JSONObject;

/** Legacy screenshots share the guarded renderer, without exporting page text or form fields. */
final class WebPreview {
    private WebPreview(){}
    static void capture(Context app,WebView web,AgentClient.ResultCallback parent){
        if(!parent.isActive())return;
        if(!AgentClient.get(app).isPreviewAllowed()){
            parent.finish(false,"Active le partage des captures dans Réglages.");return;
        }
        try{
            JSONObject request=new JSONObject().put("target","web").put("capture",true);
            AgentVision.execute(app,web,request,new AgentClient.ResultCallback(){
                public boolean isActive(){return parent.isActive();}
                public boolean isLocal2(){return parent.isLocal2();}
                public boolean isLocal3(){return parent.isLocal3();}
                public String inputLease(){return parent.inputLease();}
                public void finish(boolean ok,String response){
                    if(!isActive())return;
                    if(!ok){parent.finish(false,response);return;}
                    JSONObject preview=new JSONObject();
                    try{
                        JSONObject frame=new JSONObject(response);
                        if(!AgentClient.get(app).isPreviewAllowed()||!BrowserWebState.alive(web)
                                ||PrivateWebCapture.protectedWindow(web)||frame.optString("jpeg_base64").isEmpty()
                                ||"cached".equals(frame.optString("capture_status"))){
                            parent.finish(false,"Aucun aperçu actuel disponible pour cet onglet.");return;
                        }
                        for(String key:new String[]{"url","jpeg_base64","image_width","image_height",
                                "capture_source","capture_status","captured_at","capture_current","visual_verified",
                                "capture_limitation","width","height","image_coordinate_space"})
                            if(frame.has(key))preview.put(key,frame.get(key));
                    }catch(Exception e){parent.finish(false,"Aperçu illisible.");return;}
                    parent.finish(true,preview.toString());
                }
            });
        }catch(Exception e){parent.finish(false,"Aperçu indisponible.");}
    }
}
