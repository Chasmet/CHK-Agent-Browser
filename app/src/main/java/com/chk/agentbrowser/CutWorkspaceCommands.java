package com.chk.agentbrowser;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Commands from the phone relay. A local reminder never submits a post. */
final class CutWorkspaceCommands {
    private CutWorkspaceCommands(){}
    static boolean handles(String action){
        switch(action){
            case "cut_submit":case "cut_cancel":case "cut_status":
            case "cut_resume":case "cut_schedule":case "cut_planning":return true;
            default:return false;
        }
    }
    static JSONObject run(Context app,String action,JSONObject args)throws Exception{
        switch(action){
            case "cut_submit":return CutStudioAutomation.submit(app,args.toString());
            case "cut_cancel":return CutStudioAutomation.cancel(app,args.toString());
            case "cut_resume":return CutStudioAutomation.resume(app,args.getString("request_id"));
            case "cut_status":return CutStudioAutomation.status(app,args.optString("request_id"));
            case "cut_schedule":
                JSONObject payload=args.has("entries")?args:new JSONObject().put("entries",new JSONArray().put(args));
                return CutStudioStore.importFromAgent(app,payload.toString());
            case "cut_planning":
                JSONArray all=CutStudioStore.planning(app), page=new JSONArray();
                int start=Math.max(0,args.optInt("offset",0));
                for(int i=start;i<all.length()&&page.length()<25;i++)page.put(all.getJSONObject(i));
                int end=start+page.length();
                return new JSONObject().put("entries",page).put("total",all.length())
                    .put("next_offset",end<all.length()?end:-1).put("scope","local_reminders")
                    .put("platform_publication_confirmed",false);
            default:throw new IllegalArgumentException("Opération Cut inconnue.");
        }
    }
}
