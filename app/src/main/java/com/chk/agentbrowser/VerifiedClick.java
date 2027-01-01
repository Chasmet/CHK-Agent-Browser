package com.chk.agentbrowser;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.SystemClock;
import android.webkit.WebView;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One real click, guarded by explicit target and postcondition.
 * The optional wait_until_enabled mode is used for reactive buttons (e.g. Grok's
 * arrow after a media upload). It waits, clicks at most once, and persists an
 * idempotency receipt before any unconfirmed navigation can be retried.
 *
 * A sent click is NEVER reported as proof of a completed video or download.
 */
public final class VerifiedClick {
    private VerifiedClick() {}

    private static String result(String state,Object sent,boolean confirmed,String message) {
        try{return new JSONObject().put("state",state).put("action_sent",sent).put("outcome_confirmed",confirmed).put("retry_command",false).put("message",message).toString();}
        catch(Exception e){return message;}
    }
    private static final class DeadlineCallback implements AgentClient.ResultCallback {
        final AgentClient.ResultCallback parent;
        final Handler handler;
        final long timeout;
        final Runnable expiry;
        final Runnable observation=this::probe;
        final java.util.concurrent.atomic.AtomicBoolean done=new java.util.concurrent.atomic.AtomicBoolean();
        WebView web;
        String condition, expectedUrl, originalUrl;
        long originalDocument, originalTouch;
        boolean urlOnly, attempted, acknowledged, reconciling;
        long reconcileUntil;
        int observationNumber;
        DeadlineCallback(AgentClient.ResultCallback parent,Handler handler,long timeout){
            this.parent=parent;this.handler=handler;this.timeout=timeout;
            expiry=()->{
                if(!isActive())return;
                if(attempted&&web!=null&&condition!=null&&BrowserWebState.alive(web)){
                    reconcile();
                }else finish(false,result("timed_out",sent(),false,
                    attempted?"Retour JavaScript absent : résultat inconnu, ne pas répéter le clic.":"Délai dépassé avant le clic : aucun geste envoyé."));
            };
            handler.postDelayed(expiry,timeout);
        }
        Object sent(){return acknowledged?Boolean.TRUE:attempted?JSONObject.NULL:Boolean.FALSE;}
        void prepare(WebView target,String proof,boolean onlyUrl,String url){
            web=target;condition=proof;expectedUrl=url;
            originalDocument=BrowserWebState.documentVersion(target);
            originalTouch=BrowserWebState.touchVersion(target);
            originalUrl=target.getUrl()==null?"":target.getUrl();
            // Native URL proof must also be a transition: getUrl() can lead the DOM.
            urlOnly=onlyUrl&&(target.getUrl()==null||!target.getUrl().contains(url));
        }
        // Check at every asynchronous boundary before dispatch. A reload can
        // keep the exact same URL while replacing the original document.
        boolean sameDocument(){
            if(!isActive()||attempted)return false;
            if(originalTouch!=BrowserWebState.touchVersion(web)){
                finish(false,result("stale_target",false,false,
                    "Intervention manuelle pendant la vérification. Aucun clic envoyé."));
                return false;
            }
            if(BrowserWebState.alive(web)&&originalDocument==BrowserWebState.documentVersion(web)
                &&originalUrl.equals(web.getUrl()==null?"":web.getUrl()))return true;
            finish(false,result("stale_target",false,false,"La page a changé pendant la vérification. Aucun clic envoyé."));
            return false;
        }
        void attempting(){
            if(attempted)return;
            attempted=true;
            handler.removeCallbacks(expiry);
            handler.postDelayed(expiry,timeout);
        }
        // Navigation may destroy the JS execution context after el.click() while
        // changing the page correctly. Observe again without dispatching a click.
        void reconcile(){
            if(!isActive()||reconciling)return;
            reconciling=true;
            // After a positive JS receipt a final short read window suffices. Reserve the
            // longer recovery window for interrupted navigations without a receipt.
            reconcileUntil=SystemClock.elapsedRealtime()+Math.min(acknowledged?1500L:9000L,timeout);
            scheduleObservation(0);
        }
        void scheduleObservation(long delay){
            handler.removeCallbacks(observation);
            handler.postDelayed(observation,delay);
        }
        void probe(){
            if(!isActive())return;
            if(web==null||!BrowserWebState.alive(web)||(reconciling&&SystemClock.elapsedRealtime()>reconcileUntil)){
                finish(false,result("timed_out",sent(),false,
                    "Action possiblement exécutée, mais aucun résultat observé. Ne pas répéter ; inspecter la page."));
                return;
            }
            // For an URL-only condition the Android WebView URL remains observable
            // even if the JavaScript callback is lost during a navigation.
            if((!acknowledged||reconciling)&&urlOnly&&expectedUrl!=null&&web.getUrl()!=null&&web.getUrl().contains(expectedUrl)){
                finish(true,result("completed",sent(),true,
                    "Transition vers l’URL attendue observée, sans deuxième clic."));
                return;
            }
            // A renderer transition may also discard the observation callback. Arm the
            // next read before sending this one, keeping a single pending timer.
            final int currentObservation=++observationNumber;
            scheduleObservation(650L);
            try{
                web.evaluateJavascript(condition,raw->{
                    if(!isActive())return;
                    String state=value(raw);
                    if("DONE".equals(state)){
                        finish(true,result("completed",sent(),true,acknowledged
                            ?"Clic confirmé : condition devenue vraie après un seul clic."
                            :"Condition observée après envoi, sans deuxième clic."));
                    }else if("WAIT".equals(state)&&!reconciling&&currentObservation==observationNumber){
                        scheduleObservation(150L);
                    }
                });
            }catch(RuntimeException ignored){
                // Keep the scheduled read when the renderer is changing.
            }
        }
        public boolean isActive(){return !done.get()&&parent.isActive();}
        public boolean isLocal2(){return parent.isLocal2();}
        public boolean isLocal3(){return parent.isLocal3();}
        public String inputLease(){return parent.inputLease();}
        public void finish(boolean ok,String text){
            if(!done.compareAndSet(false,true))return;
            handler.removeCallbacks(expiry);
            handler.removeCallbacks(observation);
            parent.finish(ok,text);
        }
    }
    private static String value(String raw) {
        try { return new JSONArray("[" + raw + "]").getString(0); }
        catch(Exception ignored) { return ""; }
    }

    public static void run(WebView web, JSONObject args, Handler handler,
                           AgentClient.ResultCallback parent) {
        run(web,args,handler,parent,null);
    }

    static void run(WebView web,JSONObject args,Handler handler,
                    AgentClient.ResultCallback parent,String observedCondition) {
        AgentClient.ResultCallback lease;
        boolean wait=args.optBoolean("wait_until_enabled",false);
        long budget=Math.max(800L,Math.min(25000L,args.optLong("timeout_ms",wait?20000L:10000L)));
        try { lease=AgentControl.lease(web,false,parent,Math.min(60000L,budget*(wait?2:1)+Math.min(9000L,budget)+3000L)); } catch(Exception e){parent.finish(false,e.getMessage());return;}
        runBounded(web,args,handler,new DeadlineCallback(lease,handler,budget),observedCondition);
    }
    private static void runBounded(WebView web,JSONObject args,Handler handler,DeadlineCallback callback,String observedCondition) {
        if(web == null) { callback.finish(false, "Aucune page active."); return; }
        final String selector=args.optString("selector", "");
        final String expectedSelector=args.optString("expected_selector", "");
        final String expectedText=args.optString("expected_text", "");
        final String expectedUrl=args.optString("expected_url_contains", "");
        final String expectedHost=args.optString("expected_host", "");
        final boolean waitEnabled=args.optBoolean("wait_until_enabled",false);
        final String receiptId=args.optString("receipt_id","");
        if(selector.isEmpty() || selector.length()>340 ||
            (observedCondition==null && expectedSelector.isEmpty() && expectedText.isEmpty() && expectedUrl.isEmpty()) ||
            expectedSelector.length()>340 || expectedText.length()>250 ||
            expectedUrl.length()>500 ||
            (waitEnabled && receiptId.isEmpty()) || (!receiptId.isEmpty()&&!receiptId.matches("[A-Za-z0-9_-]{1,100}"))) {
            callback.finish(false,"Sélecteur, condition attendue et (en mode attente) receipt_id stable requis.");return;
        }
        if(!expectedHost.isEmpty()){
            String actual=android.net.Uri.parse(web.getUrl()==null?"":web.getUrl()).getHost();
            if(!expectedHost.equalsIgnoreCase(actual)){
                callback.finish(false,"Le domaine a changé. Aucun clic.");return;
            }
        }
        final long timeout=Math.max(800L,Math.min(25000L,args.optLong("timeout_ms",waitEnabled?20000L:10000L)));
        final String condition=observedCondition!=null?observedCondition:BrowserScripts.condition(JSONObject.quote(expectedSelector),
                JSONObject.quote(expectedText),JSONObject.quote(expectedUrl));
        callback.prepare(web,condition,
            observedCondition==null&&!expectedUrl.isEmpty()&&expectedSelector.isEmpty()&&expectedText.isEmpty(),expectedUrl);
        final long start=SystemClock.elapsedRealtime();
        final String originalUrl=callback.originalUrl;
        final SharedPreferences receipts=!receiptId.isEmpty()
                ?web.getContext().getApplicationContext().getSharedPreferences("chk-click-once-v1",0):null;
        final String semanticGuard,semanticIdentity;
        if(args.has("semantic_target")||args.has("semantic_document_url")){
            try{
                JSONObject query=BrowserSemanticSelectors.query(args.getJSONObject("semantic_target"));
                String document=args.getString("semantic_document_url");
                semanticGuard=BrowserSemanticSelectors.guardPredicate(web.getContext(),query,document);
                semanticIdentity="|semantic:"+AgentVision.digest(document+"\n"+query.toString());
            }catch(Exception invalid){
                callback.finish(false,"Preuve de cible sémantique invalide. Aucun clic.");return;
            }
        }else{semanticGuard=null;semanticIdentity="";}
        // Preserve the fingerprint of legacy requests. Semantic identities are separate, so an id
        // cannot be reused for a different observed row or document, even with the same CSS selector.
        final String actionFingerprint="|"+selector+"|"+expectedSelector+"|"+expectedText+"|"+expectedUrl+semanticIdentity;
        final String fingerprint=originalUrl+actionFingerprint;
        if(receipts!=null){
            String prior=receipts.getString(receiptId,"");
            if(!prior.isEmpty()){
                // The accepted click can legitimately navigate to a new URL.
                // Its target/postcondition must still match the original receipt;
                // only read the postcondition here, never click again.
                if(!prior.endsWith(actionFingerprint)){
                    callback.finish(false,"receipt_id déjà utilisé pour une autre action. Aucun clic.");return;
                }
                // A delayed site response may have completed since the timeout.
                // Recheck the postcondition, never dispatch another click.
                callback.attempting();
                web.evaluateJavascript(condition,raw->{
                    if(!callback.isActive())return;
                    boolean done="DONE".equals(value(raw));
                    callback.finish(done,result(done?"completed":"unconfirmed",JSONObject.NULL,done,
                        done?"Clic antérieur vérifié par observation, aucun nouveau clic.":
                        "Clic antérieur non confirmé : ne pas le répéter sans nouvelle preuve."));
                });return;
            }
        }
        // A visible target must remain in the same position for two samples. Polling on
        // Android's main handler also works when background Chromium throttles animation frames.
        final String nonce=JSONObject.quote(java.util.UUID.randomUUID().toString());
        final String prepare=BrowserScripts.prepareClick(JSONObject.quote(selector),condition,nonce,false);
        final String recheck=BrowserScripts.prepareClick(JSONObject.quote(selector),condition,nonce,true);
        handler.post(new Runnable(){
            boolean pinned;
            @Override public void run(){
                if(!callback.sameDocument())return;
                web.evaluateJavascript(pinned?recheck:prepare,before->{
                    if(!callback.sameDocument())return;
                    String state=value(before);
                    if("DONE".equals(state)){
                        callback.finish(true,result("already_satisfied",false,observedCondition!=null,
                            "Condition déjà satisfaite avant la demande : aucun clic supplémentaire, aucun geste envoyé."));
                    }else if("READY".equals(state)){
                        clickOnce(web,selector,callback,receipts,receiptId,fingerprint,semanticGuard,nonce,observedCondition!=null);
                    }else if("STALE".equals(state)){
                        callback.finish(false,result("stale_target",false,false,
                            "Cible remplacée ou modifiée. Relire la page. Aucun clic envoyé."));
                    }else{
                        boolean moving="MOVING".equals(state),covered="COVERED".equals(state);
                        boolean missing="MISSING".equals(state),disabled="DISABLED".equals(state);
                        boolean hidden="HIDDEN".equals(state)||state.startsWith("HIDDEN:");
                        if(!moving&&!covered&&!missing&&!disabled&&!hidden){
                            callback.finish(false,"État avant le clic non vérifiable : "+state);return;
                        }
                        pinned|=moving||covered;
                        long limit=waitEnabled?timeout:Math.min(timeout,850L);
                        long delay=moving?64L:120L;
                        if(SystemClock.elapsedRealtime()-start+delay<limit&&(waitEnabled||moving||covered||missing||hidden)){
                            handler.postDelayed(this,delay);
                        }else{
                            String reason=missing?"Élément introuvable":disabled?"Élément désactivé":
                                moving?"Position instable":hidden&&state.startsWith("HIDDEN:")
                                ?"Élément masqué : "+state.substring(7):"Élément masqué ou recouvert";
                            callback.finish(false,result("not_ready",false,false,reason+". Aucun clic envoyé."));
                        }
                    }
                });
            }
        });
    }

    private static void clickOnce(WebView web,String selector,DeadlineCallback callback,
                                  SharedPreferences receipts,String receiptId,String fingerprint,String semanticGuard,
                                  String nonce,boolean observedProof){
        if(!callback.sameDocument())return;
        // Fail closed if Android is interrupted between dispatch and confirmation.
        if(receipts!=null && !receipts.edit().putString(receiptId,fingerprint).commit()){
            callback.finish(false,"Journal d'idempotence indisponible : aucun clic envoyé.");return;
        }
        callback.attempting();
        // Following a link can destroy the old JS context (and its click callback).
        // Observe the destination independently; never dispatch the click again.
        callback.scheduleObservation(150L);
        // Repeat the document/scope guard inside the script, immediately
        // before click(), including when scrolling changes the target.
        String guard="function(el){return el.isConnected!==false&&inScope(el)"
            +"&&!el.matches(':disabled,[aria-disabled=true],[aria-busy=true]')"
            +"&&!el.closest('[inert],[aria-hidden=true],[aria-disabled=true]')"
            +(callback.originalUrl.isEmpty()?"":"&&location.href===(new URL("+JSONObject.quote(callback.originalUrl)+")).href")
            +(semanticGuard==null?"":"&&("+semanticGuard+")(el)")+";}";
        web.evaluateJavascript(BrowserScripts.click(JSONObject.quote(selector),guard,nonce,callback.condition),raw->{
            if(!callback.isActive())return;
            if(raw==null||"null".equals(raw))return; // No acknowledgement during navigation.
            String clicked=value(raw);
            if(!"Clic effectué".equals(clicked)){
                boolean already="Déjà satisfait".equals(clicked);
                boolean unsent=already||"Condition illisible".equals(clicked)||"Cible déplacée ou remplacée".equals(clicked)
                    ||"Élément désactivé".equals(clicked)||"Élément masqué ou recouvert".equals(clicked)
                    ||"Élément introuvable".equals(clicked)||"Cible sémantique non confirmée".equals(clicked);
                if(unsent&&receipts!=null)receipts.edit().remove(receiptId).commit();
                if(already)callback.finish(true,result("already_satisfied",false,observedProof,
                    "Condition devenue vraie avant l’envoi : aucun clic supplémentaire."));
                else callback.finish(false,result(unsent?"not_ready":"unconfirmed",unsent?Boolean.FALSE:JSONObject.NULL,
                    false,"Aucun clic confirmé : "+clicked));
                return;
            }
            callback.acknowledged=true;
            callback.scheduleObservation(0);
        });
    }
}
