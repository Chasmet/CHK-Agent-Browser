package com.chk.agentbrowser;

import android.content.Context;
import android.os.Handler;
import android.webkit.WebView;
import android.net.Uri;
import org.json.JSONArray;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final Handler UI = new Handler(android.os.Looper.getMainLooper());
    private static boolean samePage(WebView web,String address,long version) {
        return BrowserWebState.alive(web)&&version==BrowserWebState.documentVersion(web)&&address.equals(web.getUrl());
    }
    private static JSONObject job(Context context,String id)throws Exception{
        return PublicationJobs.command(context,PublicationJobs.ACTION_STATUS,new JSONObject().put("id",id));
    }
    private static boolean reconcilable(JSONObject job,String page) {
        JSONObject proof=job.optJSONObject("schedule_proof");
        return proof!=null&&proof.optString("url").equals(ScheduledPublicationProof.page(page))
            &&Arrays.asList("click_pending","uncertain","schedule_browser_confirmed").contains(job.optString("status"));
    }
    private static JSONObject batchItem(Context context,String id,String address,JSONObject job,String observed)throws Exception{
        if("DONE".equals(observed)){
            JSONObject proof=PublicationJobs.reconcile(context,id,address);
            return new JSONObject().put("id",id).put("status","schedule_browser_confirmed")
                .put("remote_verified",true).put("action_sent",proof.opt("action_sent"))
                .put("schedule_at",proof.optString("schedule_at")).put("retry_command",false);
        }
        return new JSONObject().put("id",id).put("status",observed)
            .put("remote_verified",false).put("action_sent",job==null?JSONObject.NULL:
                job.opt("action_sent")==null?JSONObject.NULL:job.opt("action_sent"))
            .put("previously_verified",job!=null&&job.optBoolean("remote_verified",false))
            .put("retry_command",false);
    }
    /** One read of one listing; never navigate/reload, fill or replay an action. */
    static void reconcileBatch(Context context,WebView web,JSONObject args,AgentClient.ResultCallback callback){
        if(!callback.isActive())return;
        if(!BrowserWebState.alive(web)||web.getUrl()==null){callback.finish(false,"Onglet de vérification indisponible.");return;}
        try{
            JSONArray ids=args.getJSONArray("ids");
            if(ids.length()<1||ids.length()>8)throw new Exception("Vérification : 1 à 8 identifiants distincts requis.");
            String address=web.getUrl();long version=BrowserWebState.documentVersion(web);
            if(!PublicationJobs.validDestination("tiktok",address))throw new Exception("Ouvre la liste TikTok Studio.");
            JSONArray proofs=new JSONArray();
            JSONObject[] jobs=new JSONObject[ids.length()];
            String[] reasons=new String[ids.length()];
            HashSet<String> unique=new HashSet<>();
            for(int i=0;i<ids.length();i++){
                String id=ids.getString(i);
                if(!id.matches("[A-Za-z0-9_-]{1,80}")||!unique.add(id))
                    throw new Exception("Identifiant invalide ou répété. Aucun résultat déduit.");
                try{jobs[i]=job(context,id);}catch(Exception unavailable){reasons[i]="unknown_job";}
                if(jobs[i]!=null&&!reconcilable(jobs[i],address))reasons[i]="listing_not_bound";
                proofs.put(reasons[i]==null?jobs[i].getJSONObject("schedule_proof"):JSONObject.NULL);
            }
            AtomicBoolean complete=new AtomicBoolean();
            Runnable timeout=()->{
                if(callback.isActive()&&complete.compareAndSet(false,true))
                    callback.finish(false,"Lecture de liste interrompue. Aucun clic. Ne pas répéter la soumission.");
            };
            UI.postDelayed(timeout,6500L);
            web.evaluateJavascript(ScheduledPublicationProof.batchScript(proofs),raw->{
                if(!callback.isActive()||!complete.compareAndSet(false,true))return;
                UI.removeCallbacks(timeout);
                try{
                    if(!samePage(web,address,version))throw new Exception("La liste a changé pendant la vérification.");
                    JSONArray states=new JSONArray(new JSONArray("["+raw+"]").getString(0));
                    if(states.length()!=ids.length())throw new Exception("Lecture de la liste incomplète.");
                    JSONArray items=new JSONArray();int confirmed=0;
                    for(int i=0;i<ids.length();i++){
                        String state=states.optString(i);
                        String outcome=reasons[i]!=null?reasons[i]:"DONE".equals(state)?"DONE":
                            "AMBIGUOUS".equals(state)?"ambiguous_row":"unconfirmed";
                        if("DONE".equals(outcome))confirmed++;
                        items.put(batchItem(context,ids.getString(i),address,jobs[i],outcome));
                    }
                    callback.finish(true,new JSONObject().put("items",items).put("confirmed_count",confirmed)
                        .put("all_confirmed",confirmed==ids.length()).put("submitted",false).put("retry_command",false).toString());
                }catch(Exception e){callback.finish(false,e.getMessage());}
            });
        }catch(Exception e){callback.finish(false,e.getMessage());}
    }
    /** Reads independent local upload and visible third-party evidence; does not submit. */
    static void receiptStatus(Context context,WebView web,JSONObject args,AgentClient.ResultCallback callback){
        if(!callback.isActive())return;
        if(!BrowserWebState.alive(web)||web.getUrl()==null){callback.finish(false,"Onglet de vérification indisponible.");return;}
        try{
            String id=args.getString("id"),address=web.getUrl(),host=Uri.parse(address).getHost();
            long version=BrowserWebState.documentVersion(web);
            JSONObject job=job(context,id);
            if(!PublicationJobs.validDestination(job.optString("platform"),address))
                throw new Exception("L'onglet n'est pas sur la plateforme prévue.");
            String uploadId=args.optString("upload_id","");
            JSONObject upload=null;
            if(!uploadId.isEmpty())try{
                JSONObject record=BrowserAutomation.uploadStatus(context,uploadId);
                upload=host!=null&&host.equalsIgnoreCase(record.optString("host"))?record:
                    new JSONObject().put("state","different_host");
            }catch(Exception absent){upload=new JSONObject().put("state","unavailable");}
            final JSONObject nativeUpload=upload;
            String selector=args.optString("upload_progress_selector","").trim();
            if(selector.length()>340)throw new Exception("Sélecteur de progression trop long.");
            if(selector.isEmpty()){
                replyStatus(callback,job,nativeUpload,new JSONObject().put("state","not_requested"),web);
                return;
            }
            AtomicBoolean complete=new AtomicBoolean();
            Runnable timeout=()->{
                if(callback.isActive()&&complete.compareAndSet(false,true)){
                    JSONObject site=new JSONObject();
                    try{site.put("state","observation_timed_out");}catch(Exception ignored){}
                    replyStatus(callback,job,nativeUpload,site,web);
                }
            };
            UI.postDelayed(timeout,5000L);
            web.evaluateJavascript(PublicationReceipt.uploadObservationScript(selector),raw->{
                if(!callback.isActive()||!complete.compareAndSet(false,true))return;
                UI.removeCallbacks(timeout);
                try{
                    JSONObject site=samePage(web,address,version)
                        ?new JSONObject(new JSONArray("["+raw+"]").getString(0)):new JSONObject().put("state","page_changed");
                    replyStatus(callback,job,nativeUpload,site,web);
                }catch(Exception e){callback.finish(false,"Progression non observée. Ne pas relancer l'envoi.");}
            });
        }catch(Exception e){callback.finish(false,e.getMessage());}
    }
    private static void replyStatus(AgentClient.ResultCallback callback,JSONObject job,JSONObject upload,JSONObject site,WebView web){
        try{
            callback.finish(true,PublicationReceipt.status(job,upload,site,NativeKeyboard.foreground(),
                BrowserWebState.alive(web)&&web.isShown()).toString());
        }catch(Exception e){callback.finish(false,"Reçu de vérification indisponible. Aucun clic.");}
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
