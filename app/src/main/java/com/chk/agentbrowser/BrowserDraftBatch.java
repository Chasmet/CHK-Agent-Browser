package com.chk.agentbrowser;

import android.net.Uri;
import android.webkit.WebView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Expands owner-authorized draft preparation into bounded, checkpointed offline steps.
 * This path does not upload media, enter credentials, navigate, or publish. */
final class BrowserDraftBatch {
    private static final String PLAN="browser_batch_plan";
    static final String STEP="browser_batch_draft_internal";
    private static final String PROCESS=UUID.randomUUID().toString();
    private static final Set<String> PHASES=new HashSet<>(Arrays.asList("open_editor","caption","open_calendar",
        "choose_day","choose_hour","choose_minute","save_schedule","save_editor"));
    private static String asset;
    private BrowserDraftBatch(){}
    static boolean envelope(JSONArray steps){
        return steps.length()==1&&steps.optJSONObject(0)!=null&&PLAN.equals(steps.optJSONObject(0).optString("action"));
    }
    private static String text(JSONObject obj,String key,int max)throws Exception{
        Object value=obj.get(key);
        if(!(value instanceof String)||((String)value).length()>max||((String)value).trim().isEmpty())
            throw new Exception("Lot de brouillons : "+key+" invalide.");
        return (String)value;
    }
    private static String selector(JSONObject obj,String key)throws Exception{return text(obj,key,340);}
    private static String token(JSONObject obj,String key,int max)throws Exception{
        String x=text(obj,key,max);if(!x.matches("[A-Za-z0-9_-]+"))throw new Exception("Identifiant de lot invalide.");return x;
    }
    private static void target(JSONObject p,boolean tab)throws Exception{
        String host=text(p,"expected_host",253),url=text(p,"expected_url",1000);Uri parsed=Uri.parse(url);
        if(!"https".equals(parsed.getScheme())||!host.equalsIgnoreCase(parsed.getHost())||parsed.getUserInfo()!=null
            ||!BrowserPolicy.webUrl(url))throw new Exception("URL HTTPS du même domaine requise.");
        if(tab&&!token(p,"tab_id",80).startsWith("tab-"))throw new Exception("Identifiant de l’onglet requis.");
    }
    private static JSONObject proof(JSONObject args,JSONObject item)throws Exception{
        return new JSONObject().put("media_label",text(item,"media_label",180)).put("caption",text(item,"caption",100))
            .put("slot_text",text(item,"slot_text",100));
    }
    static JSONArray expand(JSONObject envelope)throws Exception{
        JSONObject p=envelope.getJSONObject("args");
        if(p.toString().getBytes(StandardCharsets.UTF_8).length>26000)throw new Exception("Lot de brouillons trop volumineux.");
        target(p,true);
        JSONArray items=p.getJSONArray("items");if(items.length()<1||items.length()>5)throw new Exception("Lot : 1 à 5 brouillons.");
        JSONObject common=new JSONObject().put("tab_id",text(p,"tab_id",80)).put("expected_host",text(p,"expected_host",253))
            .put("expected_url",text(p,"expected_url",1000)).put("row_selector",selector(p,"row_selector"))
            .put("label_selector",selector(p,"label_selector")).put("caption_selector",selector(p,"caption_selector"))
            .put("slot_selector",selector(p,"slot_selector"));
        if(common.getString("label_selector").equals(common.getString("caption_selector"))||
            common.getString("label_selector").equals(common.getString("slot_selector"))||
            common.getString("caption_selector").equals(common.getString("slot_selector")))
            throw new Exception("Identité, légende et horaire doivent être trois champs distincts.");
        Set<String> ids=new HashSet<>(), labels=new HashSet<>(), slots=new HashSet<>();
        JSONArray out=new JSONArray(), proofs=new JSONArray();
        out.put(row("draft-bind",new JSONObject(common.toString()).put("kind","bind"),null));
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i), claimed=proof(p,item);
            String key=token(item,"id",20);
            if(!ids.add(key)||!labels.add(claimed.getString("media_label").replaceAll("\\s+"," ").trim())
                ||!slots.add(claimed.getString("slot_text").replaceAll("\\s+"," ").trim()))
                throw new Exception("Par lot : identifiants, fichiers et horaires distincts.");
            proofs.put(claimed);
            JSONObject scope=new JSONObject(common.toString()).put("item",claimed);
            JSONArray actions=item.getJSONArray("steps");if(actions.length()<1||actions.length()>8)throw new Exception("Par brouillon : 1 à 8 étapes.");
            JSONObject check=new JSONObject(scope.toString()).put("kind","identity");
            out.put(row("draft-"+key+"-identity",check,null));
            Set<String> used=new HashSet<>();
            for(int j=0;j<actions.length();j++){
                JSONObject a=actions.getJSONObject(j);String phase=text(a,"phase",24);
                if(!PHASES.contains(phase)||!used.add(phase))throw new Exception("Phase de brouillon inconnue ou dupliquée : "+phase);
                String sel=selector(a,"selector"),after=selector(a,"expect_selector");
                JSONObject write=new JSONObject(scope.toString()).put("kind","phase").put("phase",phase).put("selector",sel)
                    .put("expect_selector",after)
                    .put("scope_selector",a.has("scope_selector")?selector(a,"scope_selector"):"")
                    .put("name","caption".equals(phase)?"":text(a,"name",100));
                if(!phase.equals("open_editor")&&!phase.equals("open_calendar")&&write.getString("scope_selector").isEmpty())
                    throw new Exception("Conteneur du contrôle requis.");
                JSONObject verify=new JSONObject(write.toString()).put("kind","phase_proof");
                out.put(row("draft-"+key+"-"+phase,write,verify));
            }
            out.put(row("draft-"+key+"-proof",new JSONObject(scope.toString()).put("kind","proof"),null));
        }
        out.put(row("draft-all-proof",new JSONObject(common.toString()).put("kind","all_proof").put("items",proofs),null));
        return out;
    }
    private static JSONObject row(String id,JSONObject args,JSONObject verify)throws Exception{
        JSONObject result=new JSONObject().put("id",id).put("action",STEP).put("args",args);
        if(verify!=null)result.put("verify",new JSONObject().put("action",STEP).put("args",verify)
            .put("expect",new JSONObject().put("verified",true)).put("timeout_ms",7000).put("poll_ms",350));
        return result;
    }
    static boolean readOnly(JSONObject p){return !"phase".equals(p.optString("kind"));}
    private static String pageToken(WebView web){return PROCESS+":"+BrowserTabIds.id(web)+":"+BrowserWebState.documentVersion(web);}
    static void execute(WebView web,JSONObject p,String token,AgentClient.ResultCallback cb){
        if(!cb.isActive())return;
        try{
            target(p,true);
            if(!BrowserWebState.alive(web)||!p.getString("tab_id").equals(BrowserTabIds.id(web))
                ||!p.getString("expected_url").equals(web.getUrl()))throw new Exception("Onglet ou URL de préparation modifié.");
            String now=pageToken(web);
            if(!p.optString("kind").equals("bind")&&!now.equals(token))
                throw new Exception("Le document de préparation a été remplacé. Relecture nécessaire avant une nouvelle tâche.");
            if(p.optString("kind").equals("bind")){
                cb.finish(true,new JSONObject().put("ok",true).put("page_token",now).toString());return;
            }
            run(web,p,now,cb);
        }catch(Exception e){cb.finish(false,e.getMessage());}
    }
    static void verify(WebView web,JSONObject args,AgentClient.ResultCallback cb){
        if(!cb.isActive())return;
        try{
            target(args,false);
            if(!BrowserWebState.alive(web)||!args.getString("expected_url").equals(web.getUrl()))
                throw new Exception("Document de préparation différent.");
            JSONObject p=new JSONObject().put("kind","proof").put("expected_url",args.getString("expected_url"))
                .put("row_selector",selector(args,"row_selector")).put("label_selector",selector(args,"label_selector"))
                .put("caption_selector",selector(args,"caption_selector")).put("slot_selector",selector(args,"slot_selector"))
                .put("item",proof(args,args));
            run(web,p,pageToken(web),cb);
        }catch(Exception e){cb.finish(false,e.getMessage());}
    }
    private static synchronized String script(WebView web)throws Exception{
        if(asset!=null)return asset;
        try(InputStream in=web.getContext().getAssets().open("batch_draft.js");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            asset=new String(out.toByteArray(),StandardCharsets.UTF_8);return asset;
        }
    }
    private static void run(WebView web,JSONObject p,String token,AgentClient.ResultCallback cb)throws Exception{
        web.evaluateJavascript(script(web)+"("+p.toString()+")",raw->{
            if(!cb.isActive())return;
            if(!BrowserWebState.alive(web)||!token.equals(pageToken(web))||!p.optString("expected_url").equals(web.getUrl())){
                cb.finish(false,"Document changé : aucun résultat confirmé, pas de rejeu.");return;
            }
            try{
                JSONObject read=new JSONObject(new JSONArray("["+raw+"]").getString(0));
                cb.finish(read.optBoolean("ok"),read.toString());
            }catch(Exception e){cb.finish(false,"Réponse de préparation non vérifiable.");}
        });
    }
}
