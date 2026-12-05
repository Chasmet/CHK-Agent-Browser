package com.chk.agentbrowser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exact, read-only top-document semantic queries. No scroll, writes, or click dispatch. */
final class BrowserSemanticSelectors {
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static final Set<String> ROLES=new HashSet<>(Arrays.asList(
        "button","link","checkbox","radio","switch","tab","menuitem","menuitemcheckbox","menuitemradio",
        "option","textbox","searchbox","combobox","listbox","slider","spinbutton","heading","img",
        "group","region","row","cell","gridcell","columnheader","rowheader","table","list","listitem",
        "article","dialog","form","toolbar","navigation"));
    private static volatile String scriptSource;
    private BrowserSemanticSelectors(){}

    private static String asset(Context context)throws Exception{
        String source=scriptSource;
        if(source!=null)return source;
        try(InputStream input=context.getAssets().open("semantic_selector.js");
            ByteArrayOutputStream sink=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int size;
            while((size=input.read(buffer))!=-1){
                if(sink.size()+size>32000)throw new IllegalStateException("Ressource sémantique trop longue.");
                sink.write(buffer,0,size);
            }
            source=new String(sink.toByteArray(),StandardCharsets.UTF_8).trim();
        }
        scriptSource=source;return source;
    }

    private static String field(JSONObject args,String key,int max){
        if(!args.has(key))return "";
        Object raw=args.opt(key);
        if(!(raw instanceof String))throw new IllegalArgumentException(key+" doit être du texte.");
        String value=((String)raw).trim();
        if(value.isEmpty()||value.length()>max)
            throw new IllegalArgumentException(key+" : entre 1 et "+max+" caractères.");
        return value;
    }
    private static String role(JSONObject args,String key){
        String r=field(args,key,30).toLowerCase(Locale.ROOT);
        if(!r.isEmpty()&&!ROLES.contains(r))throw new IllegalArgumentException("Rôle non pris en charge : "+key+".");
        return r;
    }
    static JSONObject query(JSONObject args)throws Exception{
        if(args==null)throw new IllegalArgumentException("Critères sémantiques requis.");
        String role=role(args,"role"), name=field(args,"name",250);
        String scopeRole=role(args,"scope_role"),scopeName=field(args,"scope_name",350);
        String scopeText=field(args,"scope_text",350),scopeSelector=field(args,"scope_selector",340);
        String iconHref=field(args,"icon_href",200), iconTestId=field(args,"icon_testid",160),
            iconData=field(args,"icon_data_icon",160);
        int icons=(iconHref.isEmpty()?0:1)+(iconTestId.isEmpty()?0:1)+(iconData.isEmpty()?0:1);
        if(role.isEmpty()||icons>1||(!name.isEmpty()&&icons!=0)||(name.isEmpty()&&icons!=1))
            throw new IllegalArgumentException("Rôle avec nom exact ou un seul indice SVG précis requis.");
        if(icons==1&&(scopeName.isEmpty()&&scopeText.isEmpty()||scopeRole.isEmpty()&&scopeSelector.isEmpty()))
            throw new IllegalArgumentException("SVG : rôle/sélecteur du conteneur et nom/texte exact du conteneur requis.");
        // Reject selectors with broad alternatives or expensive descendant tests; use role/text instead.
        if(!scopeSelector.isEmpty()&&(scopeSelector.contains(",")||scopeSelector.toLowerCase(Locale.ROOT).contains(":has")
            ||scopeSelector.split(">",-1).length>24))
            throw new IllegalArgumentException("Sélecteur de conteneur trop large.");
        JSONObject q=new JSONObject().put("role",role);
        if(!name.isEmpty())q.put("name",name);
        if(!scopeRole.isEmpty())q.put("scope_role",scopeRole);
        if(!scopeName.isEmpty())q.put("scope_name",scopeName);
        if(!scopeText.isEmpty())q.put("scope_text",scopeText);
        if(!scopeSelector.isEmpty())q.put("scope_selector",scopeSelector);
        if(!iconHref.isEmpty())q.put("icon_href",iconHref);
        if(!iconTestId.isEmpty())q.put("icon_testid",iconTestId);
        if(!iconData.isEmpty())q.put("icon_data_icon",iconData);
        return q;
    }
    private static String evaluate(Context context,JSONObject args)throws Exception{
        return asset(context)+"("+query(args).toString()+")";
    }
    static String script(Context context,JSONObject args)throws Exception{
        return "JSON.stringify(("+evaluate(context,args)+").proof)";
    }

    /**
     * A same-evaluator Boolean predicate for the existing verified click guard.
     * It must be invoked with the actual DOM element, immediately before dispatch.
     * It never authorizes or invokes a click, even when the predicate passes.
     */
    static String guardPredicate(Context context,JSONObject args,String observedUrl)throws Exception{
        if(!BrowserPolicy.webUrl(observedUrl))throw new IllegalArgumentException("URL observée requise pour la garde sémantique.");
        return "(function(chkCandidate){if(!chkCandidate||location.href!=="+JSONObject.quote(observedUrl)
            +")return false;return ("+evaluate(context,args)+").target===chkCandidate;})";
    }

    private static String inconclusive(String reason){
        try{return new JSONObject().put("semantic_state","inconclusive").put("reason",reason)
            .put("verified",false).put("read_only",true).put("revalidate_before_action",true).toString();}
        catch(Exception ignored){return "Cible sémantique non confirmée.";}
    }

    static void resolve(WebView web,JSONObject args,AgentClient.ResultCallback callback){
        if(Looper.myLooper()!=Looper.getMainLooper()){UI.post(()->resolve(web,args,callback));return;}
        if(!callback.isActive())return;
        if(!BrowserWebState.alive(web)){callback.finish(false,inconclusive("tab_unavailable"));return;}
        try{
            String initial=web.getUrl();
            String host=BrowserViewport.host(initial);
            if(host.isEmpty()||!host.equalsIgnoreCase(args.optString("expected_host",""))){
                callback.finish(false,inconclusive("expected_host_mismatch"));return;
            }
            final String probe=script(web.getContext(),args);
            final long version=BrowserWebState.documentVersion(web);
            final AtomicBoolean done=new AtomicBoolean();
            final Runnable deadline=()->{
                if(done.compareAndSet(false,true)&&callback.isActive())callback.finish(false,inconclusive("probe_timeout"));
            };
            UI.postDelayed(deadline,3000);
            try{
                web.evaluateJavascript(probe,raw->{
                    if(!done.compareAndSet(false,true))return;
                    UI.removeCallbacks(deadline);
                    if(!callback.isActive())return;
                    try{
                        JSONObject value=new JSONObject(new JSONArray("["+raw+"]").getString(0));
                        if(!BrowserWebState.alive(web)||version!=BrowserWebState.documentVersion(web)
                            ||!initial.equals(web.getUrl())||!initial.equals(value.optString("document_url"))){
                            callback.finish(false,inconclusive("document_changed"));return;
                        }
                        value.put("tab_id",BrowserTabIds.id(web));
                        callback.finish("resolved".equals(value.optString("semantic_state")),value.toString());
                    }catch(Exception e){callback.finish(false,inconclusive("probe_unreadable"));}
                });
            }catch(RuntimeException e){
                UI.removeCallbacks(deadline);
                if(done.compareAndSet(false,true)&&callback.isActive())callback.finish(false,inconclusive("probe_error"));
            }
        }catch(Exception e){callback.finish(false,inconclusive("invalid_query"));}
    }
}
