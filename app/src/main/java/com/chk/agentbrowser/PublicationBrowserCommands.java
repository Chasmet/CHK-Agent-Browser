package com.chk.agentbrowser;

import android.content.Context;
import android.os.Handler;
import android.webkit.WebView;
import org.json.JSONObject;

/** Commit a publication click exactly once, only on the bound platform host.
 * DOM/browser confirmation is recorded separately from platform analytics. */
final class PublicationBrowserCommands {
    private PublicationBrowserCommands(){}
    static void reconcile(Context context,WebView web,JSONObject args,AgentClient.ResultCallback callback){
        if(!callback.isActive()||!BrowserWebState.alive(web))return;
        try{
            String id=args.getString("id"),address=web.getUrl();
            long version=BrowserWebState.documentVersion(web);
            JSONObject job=PublicationJobs.command(context,PublicationJobs.ACTION_STATUS,new JSONObject().put("id",id));
            JSONObject proof=job.optJSONObject("schedule_proof");
            if(proof==null||!proof.optString("url").equals(ScheduledPublicationProof.page(address))
                    ||!java.util.Arrays.asList("click_pending","uncertain","schedule_browser_confirmed").contains(job.optString("status")))
                throw new Exception("Ouvre la liste TikTok Studio prévue pour cette tentative.");
            web.evaluateJavascript(ScheduledPublicationProof.script(proof),raw->{
                if(!callback.isActive())return;
                try{
                    boolean seen=BrowserWebState.alive(web)&&version==BrowserWebState.documentVersion(web)
                        &&address.equals(web.getUrl())
                        &&"DONE".equals(new org.json.JSONArray("["+raw+"]").optString(0));
                    JSONObject result=seen?PublicationJobs.reconcile(context,id,address):new JSONObject()
                        .put("id",id).put("status","unconfirmed").put("remote_verified",false).put("retry_command",false)
                        .put("message","Ligne programmée non confirmée. Ne pas répéter le clic.");
                    callback.finish(seen,result.toString());
                }catch(Exception e){callback.finish(false,"Vérification indisponible. Aucun nouveau clic.");}
            });
        }catch(Exception e){callback.finish(false,e.getMessage());}
    }
    static void submit(Context context,WebView web,JSONObject args,Handler handler,
                       AgentClient.ResultCallback callback){
        if(!callback.isActive())return;
        if(web==null||web.getUrl()==null||!BrowserWebState.alive(web)){
            callback.finish(false,"Onglet de publication indisponible.");return;
        }
        final String id=args.optString("id","");
        final long documentVersion=BrowserWebState.documentVersion(web);
        final String originalAddress=web.getUrl();
        final Runnable finalAction=()->{
            if(!callback.isActive()||!BrowserWebState.alive(web)
                ||documentVersion!=BrowserWebState.documentVersion(web)
                ||!originalAddress.equals(web.getUrl())){
                callback.finish(false,"Page modifiée durant le contrôle de compte. Aucun clic.");return;
            }
            final String proofScript;
            try{
                // Record an irreversible attempt before dispatching the browser click.
                JSONObject job=PublicationJobs.begin(context,args,web.getUrl());
                JSONObject proof=job.optJSONObject("schedule_proof");
                proofScript=proof==null?null:ScheduledPublicationProof.script(proof);
            }catch(Exception e){callback.finish(false,"Publication refusée : "+e.getMessage());return;}
            final AgentClient.ResultCallback receipt=new AgentClient.ResultCallback(){
                @Override public boolean isActive(){return callback.isActive();}
                @Override public void finish(boolean ok,String message){
                    try{
                        JSONObject state=PublicationJobs.finish(context,id,ok,message,web.getUrl());
                        boolean confirmed=state.optString("status").endsWith("browser_confirmed");
                        callback.finish(confirmed,state.toString());
                    }catch(Exception e){
                        callback.finish(false,"Le clic peut avoir eu lieu, mais le journal est incertain : "
                            +e.getClass().getSimpleName()+". Ne pas republier.");
                    }
                }
            };
            VerifiedClick.run(web,args,handler,receipt,proofScript);
        };
        try{
            JSONObject plan=PublicationJobs.command(context,PublicationJobs.ACTION_STATUS,
                new JSONObject().put("id",id));
            String account=plan.optString("account","");
            if(account.isEmpty()){finalAction.run();return;}
            String selector=args.optString("account_selector","");
            if(selector.length()<2||selector.length()>340){
                callback.finish(false,"Sélecteur du compte connecté obligatoire ; inspecte d'abord la page.");return;
            }
            web.evaluateJavascript(ScheduledPublicationProof.required(plan)?ScheduledPublicationProof.accountScript(selector,account):
                BrowserScripts.accountMatches(JSONObject.quote(selector),JSONObject.quote(account)),raw->{
                try{
                    String state=new org.json.JSONArray("["+raw+"]").getString(0);
                    if(!"MATCH".equals(state)){
                        callback.finish(false,"Compte connecté non confirmé ("+state+"). Aucun clic de publication.");return;
                    }
                    finalAction.run();
                }catch(Exception error){callback.finish(false,"Compte non vérifiable. Aucun clic de publication.");}
            });
        }catch(Exception error){
            callback.finish(false,"Publication non préparée : "+error.getMessage());
        }
    }
}
