package com.chk.agentbrowser;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.webkit.WebView;
import org.json.JSONObject;

/** Actual Android touch events: canvas, native controls and WebView use the same input path. */
final class AgentPointer {
    private AgentPointer(){}
    static void execute(Context app,WebView web,JSONObject p,AgentClient.ResultCallback cb){
        try{executeLeased(app,web,p,AgentControl.lease(web,!p.optString("target","native").equals("web"),cb));}
        catch(Exception e){cb.finish(false,e.getMessage());}
    }
    private static void executeLeased(Context app,WebView web,JSONObject p,AgentClient.ResultCallback cb){
        if(p.optString("target","native").equals("web")){
            try{AgentVision.target(p,web);AgentVision.observeWeb(app,web,new AgentVision.Observation(){public void ready(JSONObject info){if(cb.isActive())executeReady(app,web,p,cb,false);}public void failed(String error){if(cb.isActive())cb.finish(false,error);}});}catch(Exception e){cb.finish(false,e.getMessage());}
        }else executeReady(app,web,p,cb,false);
    }
    /** AgentControl calls this synchronously after a fresh revision check under its
     * exclusive input lease. Standalone pointer calls still observe before dispatch. */
    static void executeFromVerifiedControl(Context app,WebView web,JSONObject p,AgentClient.ResultCallback cb){
        executeReady(app,web,p,cb,true);
    }
    private static void executeReady(Context app,WebView web,JSONObject p,AgentClient.ResultCallback cb,boolean controlAfterObservation){
        if(!cb.isActive())return;
        try{
            View root=AgentVision.target(p,web);String revision=AgentVision.guard(root,p);
            String gesture=p.optString("gesture","tap");
            if(!java.util.Arrays.asList("tap","double_tap","long_press","drag","swipe","back").contains(gesture))throw new Exception("Geste tactile inconnu.");
            if(p.optString("expected_revision").isEmpty()&&(revision!=null||gesture.equals("double_tap"))){
                if(revision==null)throw new Exception("Cible indisponible pour le double appui.");
                p=new JSONObject(p.toString()).put("expected_revision",revision);
            }
            if(gesture.equals("back")){
                if(root instanceof WebView){if(!((WebView)root).canGoBack())throw new Exception("Aucune page précédente.");((WebView)root).goBack();}
                else {
                    android.view.Window.Callback receiver=NativeKeyboard.window().getCallback();
                    receiver.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_BACK));
                    receiver.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_BACK));
                }
                cb.finish(true,new JSONObject().put("ok",true).put("gesture_sent",true).put("outcome_confirmed",false).toString());return;
            }
            String space=p.optString("coordinate_space","view");
            float sx=1,sy=1;
            if(imageSpace(space)){
                JSONObject state=AgentVision.inspect(root);
                sx=root.getWidth()/(float)state.getInt("image_width");
                sy=root.getHeight()/(float)state.getInt("image_height");
            }
            float x=point(p,"x",sx,root.getWidth()),y=point(p,"y",sy,root.getHeight());
            boolean move=gesture.equals("drag")||gesture.equals("swipe");float endX=move?point(p,"end_x",sx,root.getWidth()):x,endY=move?point(p,"end_y",sy,root.getHeight()):y;
            int duration=p.optInt("duration_ms",0);
            if(duration==0)duration=move?650:gesture.equals("long_press")?ViewConfiguration.getLongPressTimeout()+200:70;
            if(duration<40||duration>5000||gesture.equals("long_press")&&duration<ViewConfiguration.getLongPressTimeout()+50
                ||(gesture.equals("tap")||gesture.equals("double_tap"))&&duration>=ViewConfiguration.getLongPressTimeout())
                throw new Exception("Durée tactile invalide.");
            Gesture nativeGesture=new Gesture(root,web,p,cb,gesture,x,y,endX,endY,duration,controlAfterObservation);
            if(root instanceof WebView&&gesture.equals("tap")&&!AgentVision.visibleWindow(root)){
                backgroundTap(app,web,p,cb,x,y,nativeGesture);return;
            }
            nativeGesture.start();
        }catch(Exception e){cb.finish(false,e.getMessage()==null?"Geste impossible.":e.getMessage());}
    }
    /** Prefer a single DOM action for a plainly identified background web button.
     * Canvas, drag, native dialogs and foreground touches keep the Android route. */
    private static void backgroundTap(Context app,WebView web,JSONObject p,AgentClient.ResultCallback cb,float x,float y,Gesture nativeGesture){
        AgentVision.observeWeb(app,web,new AgentVision.Observation(){
            public void failed(String reason){if(cb.isActive())cb.finish(false,reason);}
            public void ready(JSONObject info){
                if(!cb.isActive())return;
                try{
                    AgentVision.guard(web,p);
                    if(AgentVision.visibleWindow(web)){nativeGesture.start();return;}
                    org.json.JSONArray controls=info.getJSONArray("controls");JSONObject target=null;double area=Double.MAX_VALUE;
                    for(int i=0;i<controls.length();i++){
                        JSONObject c=controls.getJSONObject(i),b=c.optJSONObject("bounds");
                        String role=c.optString("role");if(b==null||!c.optBoolean("enabled")||c.optBoolean("obstructed")||
                            !java.util.Arrays.asList("button","a","link","menuitem","tab","radio","checkbox","option").contains(role))continue;
                        double left=b.optDouble("x"),top=b.optDouble("y"),w=b.optDouble("width"),h=b.optDouble("height");
                        if(w>0&&h>0&&x>=left&&x<left+w&&y>=top&&y<top+h&&w*h<area){target=c;area=w*h;}
                    }
                    if(target==null){nativeGesture.start();return;}
                    double scale=info.getDouble("css_to_view_scale");
                    String script=BrowserScripts.backgroundTap(x/scale,y/scale,info.getDouble("css_width"),info.getDouble("css_height"),
                        info.optDouble("viewport_x"),info.optDouble("viewport_y"),JSONObject.quote(target.getString("role")),JSONObject.quote(target.optString("label")));
                    web.evaluateJavascript(script,raw->{
                        if(!cb.isActive())return;
                        try{
                            JSONObject out=new JSONObject(new org.json.JSONArray("["+raw+"]").getString(0));
                            out.put("gesture_sent",false).put("touch_accepted",false).put("outcome_confirmed",false)
                                .put("window_visible_at_dispatch",false).put("retry_command",false);
                            if(!out.optBoolean("ok")){cb.finish(false,out.toString());return;}
                            WorkspaceCommands.UI.postDelayed(()->AgentVision.observeWeb(app,web,new AgentVision.Observation(){
                                public void ready(JSONObject after){try{if(cb.isActive()){describeChange(out,p,after);cb.finish(true,out.toString());}}catch(Exception e){if(cb.isActive())cb.finish(false,e.getMessage());}}
                                public void failed(String reason){try{if(cb.isActive()){out.put("observation_error",reason).put("screen_changed",JSONObject.NULL);cb.finish(true,out.toString());}}catch(Exception e){if(cb.isActive())cb.finish(false,e.getMessage());}}
                            }),160L);
                        }catch(Exception e){cb.finish(false,"Résultat du clic HTML incertain : observer sans répéter.");}
                    });
                }catch(Exception e){cb.finish(false,e.getMessage());}
            }
        });
    }
    static boolean imageSpace(String space)throws Exception{
        if("image".equals(space)||"image_pixels".equals(space))return true;
        if("view".equals(space)||"view_pixels".equals(space))return false;
        throw new Exception("Coordonnées attendues en pixels de la vue ou de l’image.");
    }
    static float point(JSONObject p,String key,float scale,int bound)throws Exception{
        Object raw=p.get(key);if(!(raw instanceof Number))throw new Exception("Coordonnée numérique requise : "+key);
        double n=((Number)raw).doubleValue()*scale;
        if(!(n>=0&&(float)n<bound))throw new Exception("Coordonnée hors de l’écran : "+key);
        return (float)n;
    }
    static void describeChange(JSONObject out,JSONObject before,JSONObject after)throws Exception{
        boolean contextChanged=!after.optString("context").equals(before.optString("expected_context"));
        String revision=before.optString("expected_revision");
        boolean comparable=!revision.isEmpty()&&!after.optString("revision").isEmpty();
        boolean changed=comparable&&!revision.equals(after.optString("revision"));
        out.put("screen_after",after).put("context_changed",contextChanged)
            .put("revision_changed",comparable?Boolean.valueOf(changed):JSONObject.NULL)
            .put("screen_changed",contextChanged||comparable?Boolean.valueOf(contextChanged||changed):JSONObject.NULL);
    }
    private static final class Gesture {
        final View root;final WebView web;final JSONObject p;final AgentClient.ResultCallback cb;final String kind;final float x,y,ex,ey;final int duration;final boolean controlAfterObservation;long down;boolean accepted,held;int tap;
        Gesture(View r,WebView w,JSONObject p,AgentClient.ResultCallback cb,String kind,float x,float y,float ex,float ey,int duration,boolean controlAfterObservation){root=r;web=w;this.p=p;this.cb=cb;this.kind=kind;this.x=x;this.y=y;this.ex=ex;this.ey=ey;this.duration=duration;this.controlAfterObservation=controlAfterObservation;}
        boolean valid(){try{return cb.isActive()&&AgentVision.target(p,web)==root&&AgentVision.context(root).equals(p.optString("expected_context"));}catch(Exception e){return false;}}
        boolean event(int action,float x,float y){if(action!=MotionEvent.ACTION_CANCEL)AgentFeedback.point(root,x,y,"Souris CHK");MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);e.setSource(InputDevice.SOURCE_TOUCHSCREEN);try{return root.dispatchTouchEvent(e);}catch(RuntimeException failure){return false;}finally{e.recycle();}}
        void start(){
            if(!valid()){interrupted();return;}
            down=SystemClock.uptimeMillis();held=true;accepted=event(MotionEvent.ACTION_DOWN,x,y);
            WorkspaceCommands.UI.postDelayed(this::tick,16);
        }
        void interrupted(){
            if(held){event(MotionEvent.ACTION_CANCEL,x,y);held=false;}
            if(!cb.isActive())return;
            if(down==0){cb.finish(false,"Cible remplacée avant le geste. Aucun geste envoyé.");return;}
            try{cb.finish(true,new JSONObject().put("ok",false).put("gesture_sent",true)
                .put("touch_accepted",accepted).put("screen_changed",true).put("interrupted",true)
                .put("outcome_confirmed",false).put("retry_command",false).toString());}
            catch(Exception ignored){cb.finish(false,"Écran changé pendant le geste. Vérifier le résultat.");}
        }
        void secondTap(long firstUp){
            if(!valid()||!accepted){interrupted();return;}
            // A first tap can open another panel in the same document. Never
            // send the second tap blindly to the control that replaced it.
            Runnable send=()->{
                if(!cb.isActive())return;
                try{
                    if(SystemClock.uptimeMillis()-firstUp>=ViewConfiguration.getDoubleTapTimeout())throw new Exception();
                    AgentVision.guard(root,p);start();
                }catch(Exception changed){interrupted();}
            };
            if(root instanceof WebView)AgentVision.observeWeb(root.getContext().getApplicationContext(),web,new AgentVision.Observation(){
                public void ready(JSONObject info){send.run();}
                public void failed(String error){interrupted();}
            });else send.run();
        }
        void tick(){
            if(!valid()){interrupted();return;}
            long elapsed=SystemClock.uptimeMillis()-down;
            if(elapsed<duration){if(kind.equals("drag")||kind.equals("swipe")){float t=elapsed/(float)duration;event(MotionEvent.ACTION_MOVE,x+(ex-x)*t,y+(ey-y)*t);}WorkspaceCommands.UI.postDelayed(this::tick,16);return;}
            event(MotionEvent.ACTION_UP,ex,ey);held=false;
            if(kind.equals("double_tap")&&tap++==0){
                long firstUp=SystemClock.uptimeMillis();
                WorkspaceCommands.UI.postDelayed(()->secondTap(firstUp),100);return;
            }
            if(controlAfterObservation){
                // Control immediately performs its own guarded after-observation.
                try{cb.finish(true,new JSONObject().put("ok",accepted).put("gesture_sent",true)
                    .put("touch_accepted",accepted).put("outcome_confirmed",false).toString());}
                catch(Exception e){cb.finish(false,e.getMessage());}
                return;
            }
            WorkspaceCommands.UI.postDelayed(()->{
                if(!cb.isActive())return;
                try{JSONObject out=new JSONObject().put("ok",accepted).put("gesture_sent",true).put("touch_accepted",accepted).put("outcome_confirmed",false);
                    if(root instanceof WebView&&BrowserWebState.alive(web)){
                        AgentVision.observeWeb(root.getContext().getApplicationContext(),web,new AgentVision.Observation(){
                            public void ready(JSONObject info){report(out,info,null);}
                            public void failed(String error){report(out,null,error);}
                        });return;
                    }
                    try{report(out,AgentVision.inspect(AgentVision.target(p,web)),null);}
                    catch(Exception e){report(out,null,e.getMessage());}
                }catch(Exception e){cb.finish(false,e.getMessage());}
            },160);
        }
        void report(JSONObject out,JSONObject info,String error){
            if(!cb.isActive())return;
            try{
                if(info!=null){describeChange(out,p,info);if(root instanceof WebView&&!info.optBoolean("window_visible")&&!out.optBoolean("screen_changed"))out.put("warning","Geste natif sans changement observable dans une fenêtre web masquée.");}
                else out.put("observation_error",error).put("screen_changed",JSONObject.NULL);
                cb.finish(true,out.put("retry_command",false).toString());
            }catch(Exception e){cb.finish(false,e.getMessage());}
        }
    }
}
