package com.chk.agentbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** State is isolated from YouTube and the local Cut planner. No secrets in receipts. */
final class CutTikTokManager {
    private static final String PREFS="cut_tiktok_sandbox_receipts_v1";
    private static final LinkedHashMap<String,Account> accounts=new LinkedHashMap<>();
    static final class Account{
        final String openId,name,token;final long expires;
        Account(String id,String name,String token,long expires){openId=id;this.name=name;this.token=token;this.expires=expires;}
        boolean valid(){return android.os.SystemClock.elapsedRealtime()<expires;}
    }
    private CutTikTokManager(){}
    static final class TransferFailure extends IOException {
        final String stage,code;final int http;
        TransferFailure(String stage,Exception cause){
            super("TikTok — "+stage+" : "+CutTikTokApi.diagnosticCode(cause)+
                (cause instanceof CutTikTokApi.Failure&&((CutTikTokApi.Failure)cause).http>0?
                    " (HTTP "+((CutTikTokApi.Failure)cause).http+")":""));
            this.stage=stage;this.code=CutTikTokApi.diagnosticCode(cause);
            this.http=cause instanceof CutTikTokApi.Failure?((CutTikTokApi.Failure)cause).http:0;
        }
    }
    static Account authorize(JSONObject response)throws Exception{
        if(!"authorized".equals(response.optString("state"))||!"sandbox".equals(response.optString("mode")))
            throw new IOException("Autorisation sandbox non confirmée.");
        String token=response.getString("access_token"),id=response.getString("open_id");
        String scopes=response.optString("scope");
        if(!java.util.Arrays.asList(scopes.split("[, ]+")).contains("video.upload"))
            throw new IOException("Permission video.upload non accordée.");
        long seconds=Math.min(3600,response.optLong("expires_in",0));
        if(seconds<60)throw new IOException("Autorisation trop proche de l'expiration.");
        JSONObject profile=CutTikTokApi.profile(token);
        if(!id.equals(profile.getString("open_id")))throw new IOException("Compte TikTok différent de l'autorisation.");
        return new Account(id,profile.getString("display_name"),token,android.os.SystemClock.elapsedRealtime()+seconds*1000);
    }
    static synchronized void remember(Account a){accounts.put(a.openId,a);}
    static synchronized void disconnect(String id){accounts.remove(id);}
    static synchronized List<Account> accounts(){
        ArrayList<Account> result=new ArrayList<>();
        java.util.Iterator<Account> it=accounts.values().iterator();
        while(it.hasNext()){Account a=it.next();if(a.valid())result.add(a);else it.remove();}
        return result;
    }
    static synchronized JSONObject receipts(Context c){
        try{return new JSONObject(c.getSharedPreferences(PREFS,0).getString("receipts","{}"));}
        catch(Exception e){throw new IllegalStateException("Reçus TikTok illisibles : transfert bloqué.");}
    }
    private static synchronized void save(Context c,String key,JSONObject receipt)throws Exception{
        JSONObject all=receipts(c);receipt.put("updated_at",System.currentTimeMillis());all.put(key,receipt);
        SharedPreferences p=c.getSharedPreferences(PREFS,0);
        if(!p.edit().putString("receipts",all.toString()).commit())throw new IOException("Reçu TikTok non sauvegardé : transfert arrêté.");
        // Read-only mirror for Local 3. Preferences remain the authoritative journal. No tokens or upload URLs.
        try{new WorkspaceStore(c).writeText("CutVideo/tiktok_status.json",new JSONObject().put("mode","sandbox").put("receipts",all).toString(2),true);}catch(Exception ignored){}
    }
    static File video(Context c,JSONObject row)throws Exception{
        if(!"tiktok".equals(row.optString("platform"))||row.optBoolean("published"))
            throw new IOException("Une fiche TikTok non publiée est requise.");
        String path=row.optString("path");
        if(!path.startsWith(CutStudioStore.FOLDER+"/")||!path.toLowerCase(java.util.Locale.ROOT).endsWith(".mp4"))
            throw new IOException("MP4 Cut requis.");
        File f=new WorkspaceStore(c).file(path);
        if(!f.isFile())throw new IOException("MP4 introuvable.");
        CutTikTokApi.chunkSize(f.length());
        String meta=CutStudioStore.text(row);
        if(meta.trim().isEmpty()||meta.length()>100)throw new IOException("Métadonnées Cut : 1 à 100 caractères.");
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(f.getAbsolutePath());boolean video=false;
            for(int i=0;i<extractor.getTrackCount();i++){
                MediaFormat format=extractor.getTrackFormat(i);String mime=format.getString(MediaFormat.KEY_MIME);
                if("video/avc".equals(mime)||"video/hevc".equals(mime)){video=true;break;}
            }
            if(!video)throw new IOException("MP4 H.264 ou H.265 requis.");
        }finally{extractor.release();}
        return f;
    }
    static JSONObject upload(Context c,Account account,JSONObject row)throws Exception{
        if(!CutTikTokBroker.configured()||!account.valid())throw new IOException("Autorisation sandbox requise.");
        File file=video(c,row);long bytes=file.length();String hash=CutTikTokApi.digest(file);
        String key=CutTikTokApi.hex(java.security.MessageDigest.getInstance("SHA-256").digest((account.openId+"|"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        JSONObject r=new JSONObject().put("receipt_id",key).put("open_id",account.openId).put("display_name",account.name)
            .put("schedule_id",row.optString("id")).put("path",row.optString("path"))
            .put("sha256",hash).put("size",bytes).put("state","initializing").put("remote_schedule_confirmed",false);
        synchronized(CutTikTokManager.class){
            if(receipts(c).has(key))throw new IOException("Ce fichier a déjà une tentative pour ce compte. Vérifie le reçu, aucun renvoi automatique.");
            save(c,key,r);
        }
        String stage="initialisation";
        try{
            JSONObject result=CutTikTokApi.initialize(account.token,bytes);
            r.put("publish_id",result.getString("publish_id")).put("state","uploading").put("sent_bytes",0);
            save(c,key,r);
            stage="transfert";
            CutTikTokApi.upload(file,result.getString("upload_url"),bytes,n->{r.put("sent_bytes",n);save(c,key,r);});
            r.put("state","uploaded_unverified");save(c,key,r);
            stage="verification";
            return verify(c,account,key);
        }catch(Exception e){
            TransferFailure failure=new TransferFailure(stage,e);
            r.put("state","unknown").put("diagnostic_stage",failure.stage).put("diagnostic_code",failure.code);
            if(failure.http>0)r.put("diagnostic_http",failure.http);
            if(e instanceof CutTikTokApi.Failure){
                String logId=((CutTikTokApi.Failure)e).logId;
                if(!logId.isEmpty())r.put("diagnostic_log_id",logId);
            }
            save(c,key,r);
            // No raw exception or automatic reinitialization of uncertain uploads.
            throw failure;
        }
    }
    static JSONObject verify(Context c,Account account,String key)throws Exception{
        if(!CutTikTokBroker.configured()||!account.valid())throw new IOException("Autorisation sandbox requise.");
        JSONObject r=receipts(c).optJSONObject(key);
        if(r==null||!account.openId.equals(r.optString("open_id"))||r.optString("publish_id").isEmpty())
            throw new IOException("Reçu inexistant, sans identifiant distant ou compte différent.");
        JSONObject remote=CutTikTokApi.status(account.token,r.getString("publish_id"));
        java.util.Iterator<String> keys=remote.keys();while(keys.hasNext()){String k=keys.next();r.put(k,remote.get(k));}
        save(c,key,r);return r;
    }
}
