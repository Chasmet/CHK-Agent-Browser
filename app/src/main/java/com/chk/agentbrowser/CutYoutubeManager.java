package com.chk.agentbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Durable local receipts, independent of Cut reminders. A channel/token is never guessed. */
final class CutYoutubeManager {
    static final String COMMAND="CutVideo/youtube_inbox.json", STATUS="CutVideo/youtube_status.json";
    private static final String PREF="cut_youtube_api_v1";
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static final Map<String,Session> SESSIONS=new HashMap<>();
    private static boolean busy;
    private static final class Session{
        final String token,id;final long expires;
        Session(String token,String id){this.token=token;this.id=id;expires=android.os.SystemClock.elapsedRealtime()+50*60*1000L;}
        boolean valid(){return android.os.SystemClock.elapsedRealtime()<expires;}
    }
    private CutYoutubeManager(){}
    static boolean alias(String a){return "chknoirshadow".equals(a)||"qg".equals(a);}
    static String label(String a){return "qg".equals(a)?"QG · contenu général":"CHKNOIRSHADOW · artiste";}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    private static JSONObject obj(Context c,String key){try{return new JSONObject(prefs(c).getString(key,"{}"));}catch(Exception e){return new JSONObject();}}
    private static void save(Context c,String key,JSONObject value)throws Exception{
        if(!prefs(c).edit().putString(key,value.toString()).commit())throw new IOException("Sauvegarde YouTube impossible.");
    }
    static synchronized void link(Context c,String alias,String token,JSONObject channel)throws Exception{
        if(!alias(alias)||token==null||token.isEmpty())throw new IOException("Autorisation Google manquante.");
        if(busy)throw new IOException("Une opération YouTube est en cours.");
        JSONObject links=obj(c,"links");String id=channel.getString("channel_id");
        JSONObject previous=links.optJSONObject(alias);
        if(previous!=null&&!id.equals(previous.optString("channel_id")))throw new IOException("Déconnecte d'abord l'ancienne chaîne de ce profil.");
        String other="qg".equals(alias)?"chknoirshadow":"qg";
        JSONObject old=links.optJSONObject(other);
        if(old!=null&&id.equals(old.optString("channel_id")))throw new IOException("Cette chaîne est déjà associée à l'autre profil Cut.");
        links.put(alias,new JSONObject().put("channel_id",id).put("title",channel.getString("title")));
        save(c,"links",links);SESSIONS.put(alias,new Session(token,id));mirror(c);
    }
    static synchronized void disconnect(Context c,String alias)throws Exception{
        if(!alias(alias)||busy)throw new IOException("Attends la fin de l'opération YouTube.");
        SESSIONS.remove(alias);JSONObject links=obj(c,"links");links.remove(alias);save(c,"links",links);mirror(c);
    }
    static synchronized boolean connected(String alias){Session s=SESSIONS.get(alias);return s!=null&&s.valid();}
    private static synchronized Session session(Context c,String alias)throws Exception{
        Session s=SESSIONS.get(alias);JSONObject link=obj(c,"links").optJSONObject(alias);
        if(s==null||!s.valid()||link==null||!s.id.equals(link.optString("channel_id")))
            throw new IOException("Autorise la chaîne "+label(alias)+" dans Réglages Cut > YouTube API.");
        return s;
    }
    static synchronized JSONObject status(Context c)throws Exception {
        JSONObject links=obj(c,"links"),out=new JSONObject(),journal=obj(c,"journal");
        for(String a:new String[]{"chknoirshadow","qg"}){
            JSONObject stored=links.optJSONObject(a);
            JSONObject display=new JSONObject().put("label",label(a)).put("authorized_in_session",connected(a));
            if(stored!=null)display.put("channel_id",stored.optString("channel_id")).put("channel_title",stored.optString("title"));
            out.put(a,display);
        }
        // A killed process cannot silently replay an upload with an unknown remote effect.
        if(!busy){
            java.util.Iterator<String> ids=journal.keys();boolean changed=false;
            while(ids.hasNext()){
                JSONObject row=journal.getJSONObject(ids.next());String st=row.optString("state");
                if("queued".equals(st)||"uploading".equals(st)||"verifying".equals(st)){
                    row.put("state","unknown").put("message","Session interrompue : vérifier YouTube avant toute nouvelle tentative.");changed=true;
                }
            }
            if(changed)save(c,"journal",journal);
        }
        return new JSONObject().put("profiles",out).put("busy",busy).put("receipts",journal).put("source","youtube_data_api_v3");
    }
    private static synchronized void mirror(Context c){
        try{new WorkspaceStore(c).writeText(STATUS,status(c).toString(2),true);}catch(Exception ignored){}
    }
    private static synchronized void receipt(Context c,JSONObject item)throws Exception{
        JSONObject journal=obj(c,"journal");
        journal.put(item.getString("schedule_id"),new JSONObject(item.toString()).put("updated_at",System.currentTimeMillis()));
        save(c,"journal",journal);mirror(c);
    }
    static JSONObject schedule(Context c,String id)throws Exception{
        if(id==null||id.isEmpty())throw new IOException("Identifiant de programmation manquant.");
        for(JSONObject row:CutStudioStore.list(c))if(id.equals(row.optString("id")))return row;
        throw new IOException("Programmation locale Cut introuvable.");
    }
    private static final class Job {
        final JSONObject schedule,metadata,receipt;final Session session;final File file;
        Job(JSONObject s,JSONObject m,JSONObject r,Session session,File f){schedule=s;metadata=m;receipt=r;this.session=session;file=f;}
    }
    static synchronized JSONObject command(Context context,String payload)throws Exception{
        Context c=context.getApplicationContext();
        if(payload==null||payload.length()>65536)throw new IOException("Commande YouTube trop grande.");
        JSONObject command=new JSONObject(payload);String op=command.optString("operation");
        if("status".equals(op)){JSONObject result=status(c);mirror(c);return result;}
        if("verify".equals(op)||"schedule_existing".equals(op))return verify(c,command.getString("schedule_id"),"schedule_existing".equals(op));
        if(!"schedule".equals(op))throw new IOException("Opération YouTube inconnue.");
        if(busy)throw new IOException("Une opération YouTube est déjà en cours.");
        JSONArray requests=command.getJSONArray("entries");
        if(requests.length()<1||requests.length()>25)throw new IOException("1 à 25 fiches YouTube par lot.");
        JSONObject journal=status(c).getJSONObject("receipts");
        List<Job> jobs=new ArrayList<>();HashSet<String> ids=new HashSet<>(),paths=new HashSet<>();
        for(int i=0;i<requests.length();i++){
            JSONObject request=requests.getJSONObject(i);
            String id=request.getString("schedule_id");
            if(!ids.add(id)||!(request.opt("made_for_kids") instanceof Boolean)||!(request.opt("synthetic_media") instanceof Boolean))
                throw new IOException("Identifiant unique et déclarations YouTube booléennes obligatoires.");
            JSONObject s=schedule(c,id);String a=s.getString("account");
            if(!alias(a)||s.optBoolean("published"))throw new IOException("Profil invalide ou vidéo déjà déclarée publiée.");
            JSONObject met=CutYoutubeApi.payload(s,request.getBoolean("made_for_kids"),request.getBoolean("synthetic_media"),System.currentTimeMillis());
            Session linked=session(c,a);
            String path=s.getString("path");File file=new WorkspaceStore(c).file(path);
            if(!path.startsWith("CutVideo/")||!path.endsWith(".mp4")||!file.isFile()||file.length()==0)throw new IOException("MP4 Cut introuvable.");
            if(!paths.add(a+"|"+path))throw new IOException("Vidéo en double dans le lot.");
            java.util.Iterator<String> previousIds=journal.keys();
            while(previousIds.hasNext()){
                JSONObject prev=journal.getJSONObject(previousIds.next());
                if(id.equals(prev.optString("schedule_id"))||(a.equals(prev.optString("account"))&&path.equals(prev.optString("path")))){
                    if(!"failed_before_upload".equals(prev.optString("state")))
                        throw new IOException("Une tentative YouTube existe déjà pour ce MP4 : consulter son reçu.");
                }
            }
            JSONObject rec=new JSONObject().put("schedule_id",id).put("path",path).put("account",a)
                .put("channel_id",linked.id).put("at",s.getLong("at")).put("state","queued")
                .put("total_bytes",file.length()).put("sent_bytes",0).put("made_for_kids",request.getBoolean("made_for_kids"))
                .put("synthetic_media",request.getBoolean("synthetic_media"));
            jobs.add(new Job(new JSONObject(s.toString()),met,rec,linked,file));
        }
        busy=true;
        try{
            for(Job j:jobs)journal.put(j.receipt.getString("schedule_id"),j.receipt);
            save(c,"journal",journal);mirror(c);
            WORK.execute(()->run(c,jobs));
        }catch(Exception e){busy=false;throw e;}
        return new JSONObject().put("queued",jobs.size()).put("state","queued").put("platform_publication_confirmed",false).put("status_path",STATUS);
    }
    private static void run(Context c,List<Job> jobs){
        try{
            for(Job j:jobs){
                JSONObject r=j.receipt;boolean started=false;
                try{
                    JSONObject current=schedule(c,r.getString("schedule_id"));
                    if(!current.toString().equals(j.schedule.toString()))throw new IOException("Fiche locale modifiée depuis la sélection.");
                    CutYoutubeApi.payload(current,r.getBoolean("made_for_kids"),r.getBoolean("synthetic_media"),System.currentTimeMillis());
                    if(!j.session.valid())throw new IOException("Autorisation de session expirée.");
                    JSONObject channel=CutYoutubeApi.channel(j.session.token);
                    if(!j.session.id.equals(channel.getString("channel_id")))throw new IOException("Chaîne Google différente de la chaîne autorisée.");
                    if(j.file.length()!=r.getLong("total_bytes"))throw new IOException("MP4 modifié depuis la sélection.");
                    r.put("state","uploading");receipt(c,r);started=true;
                    JSONObject remote=CutYoutubeApi.upload(j.file,j.session.token,CutYoutubeApi.uploadPayload(j.metadata),bytes->{
                        r.put("sent_bytes",bytes);receipt(c,r);
                    });
                    String id=remote.getString("id");
                    if(!id.matches("[A-Za-z0-9_-]{11}"))throw new IOException("Identifiant YouTube non valide.");
                    r.put("video_id",id).put("state","uploaded_unverified");receipt(c,r);
                    JSONObject actual=CutYoutubeApi.video(j.session.token,id);
                    CutYoutubeApi.scheduleUploaded(j.session.token,actual,j.session.id,r.getLong("at"),r.getBoolean("made_for_kids"),r.getBoolean("synthetic_media"));
                    actual=CutYoutubeApi.video(j.session.token,id);
                    boolean verified=CutYoutubeApi.verified(actual,j.session.id,r.getLong("at"));
                    r.put("state",verified?"scheduled":"uploaded_unverified")
                        .put("platform_publication_confirmed",false).put("youtube_schedule_confirmed",verified);
                    receipt(c,r);
                }catch(Exception e){
                    try{
                        r.put("state",r.has("video_id")?"uploaded_unverified":started?"unknown":"failed_before_upload")
                            .put("message",e instanceof IOException?String.valueOf(e.getMessage()):"Opération YouTube non confirmée.");
                        receipt(c,r);
                    }catch(Exception ignored){}
                }
            }
        }finally{synchronized(CutYoutubeManager.class){busy=false;mirror(c);}}
    }
    private static synchronized JSONObject verify(Context c,String id,boolean scheduleExisting)throws Exception{
        if(busy)throw new IOException("Attends la fin de l'opération YouTube.");
        JSONObject r=obj(c,"journal").optJSONObject(id);
        if(r==null||!r.has("video_id"))throw new IOException("Aucun identifiant vidéo YouTube à vérifier.");
        Session s=session(c,r.getString("account"));
        if(!s.id.equals(r.optString("channel_id")))throw new IOException("Chaîne différente.");
        busy=true;
        WORK.execute(()->{
            try{
                JSONObject video=CutYoutubeApi.video(s.token,r.getString("video_id"));
                if(scheduleExisting){
                    CutYoutubeApi.scheduleUploaded(s.token,video,s.id,r.getLong("at"),r.getBoolean("made_for_kids"),r.getBoolean("synthetic_media"));
                    video=CutYoutubeApi.video(s.token,r.getString("video_id"));
                }
                JSONObject snippet=video.optJSONObject("snippet"),status=video.optJSONObject("status");
                if(snippet==null||status==null||!s.id.equals(snippet.optString("channelId")))throw new IOException("Chaîne différente.");
                boolean scheduled=CutYoutubeApi.verified(video,s.id,r.getLong("at"));
                boolean published="public".equals(status.optString("privacyStatus"))&&"processed".equals(status.optString("uploadStatus"))&&System.currentTimeMillis()>=r.getLong("at")&&r.optBoolean("youtube_schedule_confirmed");
                r.put("state",published?"published":scheduled?"scheduled":"uploaded_unverified")
                    .put("youtube_schedule_confirmed",scheduled||r.optBoolean("youtube_schedule_confirmed"))
                    .put("platform_publication_confirmed",published);receipt(c,r);
            }catch(Exception e){try{r.put("message","Vérification YouTube non confirmée.");receipt(c,r);}catch(Exception ignored){}}
            finally{synchronized(CutYoutubeManager.class){busy=false;mirror(c);}}
        });
        return new JSONObject().put("state","verifying").put("status_path",STATUS);
    }
    static synchronized String summary(Context c,String path){
        try{
            JSONObject journal=obj(c,"journal");java.util.Iterator<String> ids=journal.keys();
            StringBuilder result=new StringBuilder();while(ids.hasNext()){
                JSONObject row=journal.getJSONObject(ids.next());if(!path.equals(row.optString("path")))continue;
                if(result.length()>0)result.append("\n");
                String st=row.optString("state");
                result.append("YouTube ").append(label(row.optString("account"))).append(" : ")
                    .append("scheduled".equals(st)?"programmé sur YouTube":"published".equals(st)?"publié sur YouTube":"état "+st);
            }
            return result.toString();
        }catch(Exception e){return "";}
    }
}
