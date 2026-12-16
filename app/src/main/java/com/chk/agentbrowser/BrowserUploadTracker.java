package com.chk.agentbrowser;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.UUID;

/**
 * Session-only, passive website observations. A site may never expose its upload.
 * Never equate local preparation, the HTML receipt, or a full meter with server success.
 * All WebView access and mutations take place on the main thread.
 */
final class BrowserUploadTracker implements Runnable {
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static final LinkedHashMap<String,BrowserUploadTracker> JOBS=new LinkedHashMap<>();
    private static String script;
    private final WeakReference<WebView> tab;
    private String page;
    private final String host,id,token=UUID.randomUUID().toString();
    private final long version;
    private final Runnable timeout=()->stop("unknown");
    private String name,fingerprint;
    private volatile String phase="preparing";
    private volatile int percent=-1;
    private long updated=System.currentTimeMillis(),lastEvidence;
    private boolean watching,closed;
    private BrowserUploadTracker(WebView web,String id,String name) {
        this.id=id;this.name=name;tab=new WeakReference<>(web);page=web.getUrl();
        host=page==null?"":Uri.parse(page).getHost();
        version=BrowserWebState.documentVersion(web);
    }

    static String pending(WebView web,String fingerprint) {
        for(BrowserUploadTracker job:JOBS.values()){
            if(!job.closed&&job.tab.get()==web&&job.same(web)&&fingerprint.equals(job.fingerprint))return job.id;
        }
        return null;
    }
    static BrowserUploadTracker start(WebView web,String id,JSONArray files,String fingerprint) {
        JSONObject item=files.optJSONObject(0);
        String path=item==null?"":item.optString("workspace_path","");
        String name=path.isEmpty()?(item==null?"":item.optString("name","")):new java.io.File(path).getName();
        BrowserUploadTracker job=add(web,id,files.length()==1?clean(name):files.length()+" fichiers");
        job.fingerprint=fingerprint;
        return job;
    }
    private static String clean(String s) {
        String value=s.replaceAll("\\s+"," ").replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]","").trim();
        return value.isEmpty()?"Fichier":value.substring(0,Math.min(255,value.length()));
    }
    private static BrowserUploadTracker add(WebView web,String id,String name) {
        BrowserUploadTracker next=new BrowserUploadTracker(web,id,name);
        synchronized(JOBS) {
            for(BrowserUploadTracker old:JOBS.values())
                if(old.tab.get()==web || old.id.equals(id))old.stop("unknown");
            if(JOBS.size()>=32)JOBS.remove(JOBS.keySet().iterator().next()).stop("unknown");
            JOBS.put(id,next);
        }
        UI.postDelayed(next.timeout,15*60*1000L);
        return next;
    }

    /** Wrap only the ordinary Android/CHK chooser, never an automated receipt. */
    static ValueCallback<Uri[]> picker(WebView web,ValueCallback<Uri[]> callback) {
        long version=BrowserWebState.documentVersion(web);
        String page=web.getUrl();
        return files->{
            if(files==null || files.length==0){callback.onReceiveValue(files);return;}
            if(!BrowserWebState.alive(web)||page==null||!page.equals(web.getUrl())
                    ||version!=BrowserWebState.documentVersion(web)){
                callback.onReceiveValue(null);return;
            }
            BrowserUploadTracker t=add(web,"picker_"+UUID.randomUUID(),files.length==1?"Fichier":files.length+" fichiers");
            t.watch(null);
            callback.onReceiveValue(files);
            t.selected(true);
        };
    }
    private boolean same(WebView web){
        return BrowserWebState.alive(web)&&page!=null&&page.equals(web.getUrl())
                &&version==BrowserWebState.documentVersion(web);
    }
    /** Register before handing the input to the website, without delaying selection on a JS result. */
    void watch(Uri[] prepared) {
        if(prepared!=null&&prepared.length==1&&prepared[0]!=null){
            String actual=prepared[0].getLastPathSegment();
            if(actual!=null)name=clean(actual);
        }
        WebView web=tab.get();
        if(closed||!same(web))return;
        try{
            if(script==null)try(InputStream in=web.getContext().getAssets().open("browser_upload_watch.js");
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);
                script=new String(bytes.toByteArray(),StandardCharsets.UTF_8);
            }
            web.evaluateJavascript(script.replace("/*TOKEN*/",JSONObject.quote(token)),null);
            watching=true;
        }catch(Exception ignored){/* Missing observer must not break file selection. */}
    }
    void selected(boolean ok) {
        if(closed)return;
        if(!watching || !same(tab.get())){stop("unknown");return;}
        lastEvidence=SystemClock.elapsedRealtime();
        update(ok?"selected":"unknown",-1);
        UI.removeCallbacks(timeout);UI.postDelayed(timeout,60*60*1000L);
        UI.postDelayed(this,300L);
    }
    private void update(String next,int value){
        phase=next;percent=value;updated=System.currentTimeMillis();
    }
    void stop(String next) {
        if(closed)return;
        closed=true;UI.removeCallbacks(this);UI.removeCallbacks(timeout);
        update(next,-1);
        WebView web=tab.get();
        if(watching&&BrowserWebState.alive(web)&&version==BrowserWebState.documentVersion(web))
            try{web.evaluateJavascript(call("close"),null);}catch(Exception ignored){}
        page=null;tab.clear();
    }
    private String call(String method) {
        return "(function(){var w=window.__chkTransferWatch;if(w&&w.token==="+JSONObject.quote(token)+")return w."+method+"();})()";
    }
    @Override public void run(){
        WebView web=tab.get();
        if(closed)return;
        if(!same(web)){stop("unknown");return;}
        try{
            web.evaluateJavascript(call("read"),raw->{
                if(closed)return;
                if(!same(web)){stop("unknown");return;}
                long now=SystemClock.elapsedRealtime();
                try{
                    if(raw==null||raw.length()>2048)throw new IllegalArgumentException();
                    JSONObject data=new JSONObject(raw);
                    String observed=clean(data.optString("name",""));
                    if(!observed.equals("Fichier")&&name.equals("Fichier"))name=observed;
                    if(!observed.equals("Fichier")&&!observed.equals(name)){stop("unknown");return;}
                    String next=data.optString("phase","");
                    if("failed".equals(next)||"completed".equals(next)){stop(next);return;}
                    if("uploading".equals(next)||"processing".equals(next)){
                        int value=data.optInt("percent",-1);
                        if(value<0||value>100||!"uploading".equals(next))value=-1;
                        if(!phase.equals(next)||percent!=value)update(next,value);
                        lastEvidence=now;
                    }else if(now-lastEvidence>12000L){
                        if(!"unknown".equals(phase))update("unknown",-1);
                        if(now-lastEvidence>90000L){stop("unknown");return;}
                    }
                    UI.postDelayed(this,now-lastEvidence>12000L?5000L:1500L);
                }catch(Exception ignored){stop("unknown");}
            });
        }catch(Exception ignored){stop("unknown");}
    }
    private String label(){
        switch(phase){
            case "preparing":return "Préparation locale";
            case "selected":return "Sélectionné · envoi non confirmé";
            case "uploading":return percent==100?"En attente de confirmation":"Envoi en cours";
            case "processing":return "Traitement par le site";
            case "completed":return "Envoi confirmé par le site";
            case "failed":return "Échec de l’envoi";
            default:return "État inconnu · vérifier sur le site";
        }
    }
    static JSONArray rows(Context context) {
        JSONArray rows=new JSONArray();
        ArrayList<BrowserUploadTracker> all=new ArrayList<>(JOBS.values());
        java.util.Collections.sort(all,(a,b)->Long.compare(b.updated,a.updated));
        for(BrowserUploadTracker t:all)try{
            rows.put(new JSONObject().put("id",t.id).put("name",t.name).put("host",t.host)
                .put("phase",t.phase).put("percent",t.percent).put("label",t.label())
                .put("active",!t.closed&&!"unknown".equals(t.phase)).put("updated",t.updated));
        }catch(Exception ignored){}
        return rows;
    }
    static void attach(String id,JSONObject state)throws Exception{
        BrowserUploadTracker t;
        synchronized(JOBS){t=JOBS.get(id);}
        state.put("upload_phase",t==null?"unknown":t.phase).put("upload_percent",t==null?-1:t.percent)
            .put("upload_label",t==null?"État inconnu · vérifier sur le site":t.label())
            .put("site_confirmation_observed",t!=null&&"completed".equals(t.phase));
    }
}
