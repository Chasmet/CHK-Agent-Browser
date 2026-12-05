package com.chk.agentbrowser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/** Explicit Shorts preparation, single-use submission per video, and read-only Studio receipts. */
final class YouTubeShortsFlow {
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static String asset;
    private YouTubeShortsFlow(){}
    private static synchronized String source(Context c)throws Exception{
        if(asset==null)try(InputStream in=c.getAssets().open("youtube_shorts.js");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            asset=new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
        return asset;
    }
    private static JSONObject config(JSONObject a,boolean schedule)throws Exception{
        String channel=a.getString("channel_id"),video=a.getString("video_id");
        if(!channel.matches("UC[A-Za-z0-9_-]{22}")||!video.matches("[A-Za-z0-9_-]{11}")
                ||!a.optString("tab_id").matches("tab-[A-Za-z0-9_-]{10,90}"))
            throw new Exception("Onglet explicite, chaîne et identifiant exact du Short requis.");
        String title=a.getString("title").trim(),description=a.optString("description").trim();
        if(title.isEmpty()||title.codePointCount(0,title.length())>100||title.matches("(?s).*\\R.*")
                ||description.codePointCount(0,description.length())>100)
            throw new Exception("Titre sur une ligne et description de 100 caractères maximum chacun.");
        JSONObject p=new JSONObject().put("channel_id",channel).put("video_id",video).put("title",title).put("description",description);
        if(schedule){
            String iso=a.getString("schedule_at");
            if(!iso.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:00[+-](?:0[0-9]|1[0-4]):[0-5][0-9]"))
                throw new Exception("Créneau ISO complet à la minute, avec décalage explicite requis.");
            String off=iso.substring(19).replace(":","");
            SimpleDateFormat parser=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US);
            parser.setLenient(false);Date instant=parser.parse(iso.substring(0,19)+off);
            TimeZone zone=TimeZone.getTimeZone("GMT"+iso.substring(19));
            if(zone.getRawOffset()==0&&!off.equals("+0000")&&!off.equals("-0000"))
                throw new Exception("Décalage horaire invalide.");
            JSONArray dates=new JSONArray(),times=new JSONArray();
            for(String pattern:new String[]{"MMM d, yyyy","MMMM d, yyyy","d MMM yyyy","d MMMM yyyy","dd/MM/yyyy"})
                for(Locale l:new Locale[]{Locale.US,Locale.FRANCE}){SimpleDateFormat fmt=new SimpleDateFormat(pattern,l);fmt.setTimeZone(zone);dates.put(fmt.format(instant));}
            for(String pattern:new String[]{"HH:mm","h:mm a","H 'h' mm"}){SimpleDateFormat fmt=new SimpleDateFormat(pattern,Locale.US);fmt.setTimeZone(zone);times.put(fmt.format(instant));}
            p.put("instant_ms",instant.getTime()).put("schedule_at",iso).put("offset",off).put("dates",dates).put("times",times);
        }
        return p;
    }
    private static String script(String source,JSONObject p,String mode){return "("+source+")("+p+","+JSONObject.quote(mode)+")";}
    static String fixtureScript(Context c,JSONObject p,String mode)throws Exception{return script(source(c),p,mode);}
    private static JSONObject decoded(String raw)throws Exception{return new JSONObject(new JSONArray("["+raw+"]").getString(0));}
    private static File journal(Context c,JSONObject p)throws Exception{
        return AgentFiles.journal(c,"youtube_shorts",p.getString("channel_id")+"_"+p.getString("video_id"));
    }
    private static boolean same(WebView w,String url,long version){
        return BrowserWebState.alive(w)&&url.equals(w.getUrl())&&version==BrowserWebState.documentVersion(w);
    }
    private static void reply(AgentClient.ResultCallback cb,JSONObject o)throws Exception{
        o.put("ok",o.optBoolean("verified")).put("retry_command",false);cb.finish(o.optBoolean("verified"),o.toString());
    }
    static void execute(Context c,WebView w,JSONObject a,AgentClient.ResultCallback cb){
        try{
            if(!cb.isActive())return;
            if(!cb.isLocal3()||!Local3Client.get(c).autonomousAllowed()||!BrowserWebState.alive(w)
                ||!"studio.youtube.com".equals(BrowserViewport.host(w.getUrl()))
                ||!BrowserTabIds.id(w).equals(a.optString("tab_id"))||!BrowserWebState.committed(w))
                throw new Exception("YouTube Shorts : session Local 3 et onglet Studio exact vérifié requis.");
            String op=a.getString("operation");
            boolean submit=op.equals("youtube_short_schedule_once"),receipt=op.equals("youtube_short_schedule_receipt");
            boolean prep=op.equals("youtube_short_metadata_prepare");
            JSONObject p=config(a,submit||receipt);
            String src=source(c),url=w.getUrl();long version=BrowserWebState.documentVersion(w);
            if(submit){
                if(!a.optBoolean("owner_authorized")||!NativeKeyboard.foreground()||!w.isShown()
                        ||p.getLong("instant_ms")<=System.currentTimeMillis())
                    throw new Exception("Accord de programmation, échéance future et CHK au premier plan requis. Aucun clic.");
                w.evaluateJavascript(script(src,p,"submit_preflight"),raw->{
                    if(!cb.isActive())return;
                    try{
                        if(!same(w,url,version)||!NativeKeyboard.foreground()||!w.isShown())throw new Exception("Onglet modifié. Aucun clic.");
                        JSONObject observed=decoded(raw);
                        if(!"ready".equals(observed.optString("state"))){reply(cb,observed);return;}
                        File f=journal(c,p);
                        if(f.exists())throw new Exception("Une tentative existe déjà pour ce Short. Relire le reçu sans cliquer.");
                        AgentFiles.save(f,new JSONObject().put("config",p).put("state","attempt_recorded").put("at",System.currentTimeMillis()));
                        if(!cb.isActive()||!same(w,url,version)||!NativeKeyboard.foreground()||!w.isShown())
                            throw new Exception("Tentative consignée mais onglet interrompu. Ne pas rejouer.");
                        w.evaluateJavascript(script(src,p,"submit_click"),clicked->{
                            if(!cb.isActive())return;
                            try{
                                JSONObject evidence=decoded(clicked);
                                evidence.put("retry_command",false).put("verified",false)
                                    .put("state",evidence.optBoolean("publication_submitted")?"awaiting_receipt":"attempt_uncertain");
                                cb.finish(true,evidence.toString());
                            }catch(Exception e){cb.finish(false,"Tentative enregistrée ; résultat à relire sans recliquer.");}
                        });
                    }catch(Exception e){cb.finish(false,e.getMessage());}
                });
                return;
            }
            File saved=receipt?journal(c,p):null;
            if(receipt&&(!saved.exists()||!p.toString().equals(AgentFiles.read(saved).getJSONObject("config").toString())))
                throw new Exception("Aucune tentative ne correspond exactement à ce Short et ce créneau.");
            w.evaluateJavascript(script(src,p,receipt?"receipt":prep?"prepare":"verify"),raw->{
                if(!cb.isActive())return;
                try{
                    if(!same(w,url,version))throw new Exception("Document remplacé : relecture obligatoire, aucun rejeu.");
                    JSONObject state=decoded(raw);
                    if(prep&&state.optBoolean("verified")){
                        UI.postDelayed(()->{
                            if(!cb.isActive())return;
                            if(!same(w,url,version)){cb.finish(false,"Document remplacé après saisie.");return;}
                            w.evaluateJavascript(script(src,p,"verify"),again->{
                                if(!cb.isActive())return;
                                try{if(!same(w,url,version))throw new Exception("Document remplacé.");reply(cb,decoded(again));}
                                catch(Exception e){cb.finish(false,"Saisie à relire ; aucun rejeu automatique.");}
                            });
                        },500);
                        return;
                    }
                    if(receipt&&(state.optBoolean("verified")||"schedule_mismatch".equals(state.optString("state")))){
                        JSONObject j=AgentFiles.read(saved).put("receipt",state).put("verified_at",System.currentTimeMillis());
                        AgentFiles.save(saved,j);
                    }
                    if(receipt&&"awaiting_receipt".equals(state.optString("state"))){
                        JSONObject previous=AgentFiles.read(saved).optJSONObject("receipt");
                        if(previous!=null){reply(cb,previous.put("persisted_receipt",true));return;}
                    }
                    reply(cb,state);
                }catch(Exception e){cb.finish(false,"Relecture Shorts non confirmée. Ne pas répéter l'envoi.");}
            });
        }catch(Exception e){cb.finish(false,e.getMessage()==null?"Commande Shorts invalide.":e.getMessage());}
    }
}
