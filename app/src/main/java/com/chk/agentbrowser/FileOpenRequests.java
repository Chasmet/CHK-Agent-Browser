package com.chk.agentbrowser;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.json.JSONObject;

/** A launch is acknowledged only by the loaded, focused viewer. All state belongs to UI. */
final class FileOpenRequests {
    private static final class Pending {
        final AgentClient.ResultCallback callback;
        long deadline;
        Pending(AgentClient.ResultCallback callback,long timeout){
            this.callback=callback;deadline=SystemClock.elapsedRealtime()+timeout;
        }
    }
    private static final Map<String,Pending> pending=new HashMap<>();
    static void open(Context app,String path,AgentClient.ResultCallback callback){
        WorkspaceCommands.UI.post(()->{
            if(!callback.isActive())return;
            String id=UUID.randomUUID().toString();
            Pending request=new Pending(callback,FileFormats.extension(path).equals("glb")?60000:8000);
            pending.put(id,request);
            try{
                app.startActivity(new Intent(app,FileViewerActivity.class).putExtra("path",path)
                    .putExtra("request_id",id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }catch(RuntimeException error){failed(id,"Ouverture Android refusée : "+error.getClass().getSimpleName());return;}
            WorkspaceCommands.UI.postDelayed(()->expire(id),request.deadline-SystemClock.elapsedRealtime());
        });
    }
    /** A signature-detected GLB can arrive through a generic filename too. */
    static void beginModel(String id){
        Pending request=pending.get(id);
        if(request!=null)request.deadline=SystemClock.elapsedRealtime()+60000;
    }
    private static void expire(String id){
        Pending request=pending.get(id);if(request==null)return;
        long remaining=request.deadline-SystemClock.elapsedRealtime();
        if(remaining>0){WorkspaceCommands.UI.postDelayed(()->expire(id),remaining);return;}
        failed(id,"Affichage non confirmé : ouvre CHK au premier plan puis réessaie files_open");
    }
    static void visible(String id,String path){visible(id,path,"chk_integrated");}
    static void visible(String id,String path,String viewer){
        if(id==null)return;Pending request=pending.remove(id);
        if(request!=null&&request.callback.isActive())try{
            request.callback.finish(true,new JSONObject().put("opened",true).put("visible",true)
                .put("offscreen",false).put("render_verified",false).put("verification","viewer_focused")
                .put("path",path).put("viewer",viewer).toString());
        }catch(Exception error){request.callback.finish(false,error.getMessage());}
    }
    static void failed(String id,String message){
        if(id==null)return;Pending request=pending.remove(id);
        if(request!=null&&request.callback.isActive())request.callback.finish(false,message);
    }
}
