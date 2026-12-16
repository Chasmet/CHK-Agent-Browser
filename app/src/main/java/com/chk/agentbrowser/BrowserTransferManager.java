package com.chk.agentbrowser;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded file transfer helper. It never reads arbitrary phone files. */
public final class BrowserTransferManager {
    private static final long MAX_FILE=TransferLimits.MAX_FILE_BYTES;
    private static final long MAX_TOTAL=TransferLimits.MAX_FILE_BYTES;
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final Handler UI=new Handler(Looper.getMainLooper());
    public interface UploadCallback{void done(boolean ok,Uri[] uris,String message);}
    public interface DownloadCallback{void done(boolean ok,String message);}

    private BrowserTransferManager(){}

    public static void prepareUploads(Context context,JSONArray files,String bearer,UploadCallback callback){
        if(files==null || files.length()<1 || files.length()>8){
            callback.done(false,null,"Entre 1 et 8 fichiers sont requis.");return;
        }
        final Context app=context.getApplicationContext();
        IO.execute(()->{
            try{
                File root=new File(app.getCacheDir(),"agent_uploads");
                if(!root.exists()&&!root.mkdirs())throw new Exception("Stockage temporaire indisponible");
                cleanup(root);
                Uri[] uris=new Uri[files.length()];
                long total=0;
                for(int i=0;i<files.length();i++){
                    JSONObject item=files.optJSONObject(i);
                    if(item==null)throw new Exception("Description de fichier invalide");
                    String expected=item.optString("sha256","").toLowerCase(Locale.ROOT);
                    if(!expected.isEmpty()&&!expected.matches("[0-9a-f]{64}"))throw new Exception("Empreinte SHA-256 invalide.");
                    String local=item.optString("workspace_path","");
                    if(!local.isEmpty()){
                        WorkspaceStore workspace=new WorkspaceStore(app);File source=workspace.file(local);
                        if(!source.isFile())throw new Exception("Fichier Fichiers introuvable");
                        long size=source.length(),modified=source.lastModified();
                        if(size<=0)throw new Exception("Fichier vide.");
                        if(size>WorkspaceStore.MAX_IMPORT-total)throw new Exception("Ensemble de fichiers supérieur à 6 Go");
                        if(source.getName().toLowerCase(Locale.ROOT).endsWith(".aab"))
                            WorkspaceImportCheck.verifyBundle(source,WorkspaceImportCheck.SILENT);
                        if(!expected.isEmpty()&&!expected.equals(WorkspaceTransfer.hash(source)))throw new Exception("Empreinte du fichier incorrecte");
                        if(size!=source.length()||modified!=source.lastModified())throw new Exception("Fichier modifié pendant la préparation.");
                        total+=size;
                        uris[i]=workspace.uri(local);continue;
                    }
                    String url=item.optString("url","");
                    String name=safeName(item.optString("name","file-"+(i+1)));
                    if(!url.startsWith(AgentClient.BASE+"/agentbrowser/api/transfers/"))
                        throw new Exception("Source de transfert non autorisée");
                    File target=new File(root,Long.toHexString(System.nanoTime())+"-"+name);
                    MessageDigest digest=MessageDigest.getInstance("SHA-256");
                    long size=download(url,bearer,target,digest);
                    total+=size;
                    if(size<=0||size>MAX_FILE||total>MAX_TOTAL){target.delete();throw new Exception("Taille de fichier refusée");}
                    String actual=hex(digest.digest());
                    if(!expected.isEmpty()&&!expected.equals(actual)){target.delete();throw new Exception("Empreinte du fichier incorrecte");}
                    if(name.toLowerCase(Locale.ROOT).endsWith(".aab")){
                        try{WorkspaceImportCheck.verifyBundle(target,WorkspaceImportCheck.SILENT);}
                        catch(Exception invalid){target.delete();throw invalid;}
                    }
                    uris[i]=new Uri.Builder().scheme("content")
                        .authority(app.getPackageName()+".browserfiles").appendPath(target.getName()).build();
                }
                UI.post(()->callback.done(true,uris,"Fichiers préparés"));
            }catch(Exception e){
                UI.post(()->callback.done(false,null,"Importation impossible : "+safeMessage(e)));
            }
        });
    }

    private static long download(String value,String bearer,File target,MessageDigest digest)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(value).openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(30000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","*/*");c.setRequestProperty("User-Agent","CHK-Agent-Browser/2.1");
        c.setRequestProperty("Authorization","Bearer "+bearer);
        long total=0;boolean complete=false;
        try {
        int code=c.getResponseCode();
        if(code<200||code>=300)throw new Exception("Serveur de transfert HTTP "+code);
        try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(target)){
            byte[] buf=new byte[16384];int n;
            while((n=in.read(buf))!=-1){
                total+=n;if(total>MAX_FILE)throw new Exception("Fichier supérieur à 6 Go");
                digest.update(buf,0,n);out.write(buf,0,n);
            }
        }
        complete=true;return total;
        }finally{c.disconnect();if(!complete)target.delete();}
    }

    public static void downloadToApp(Context context,String url,String userAgent,String mime,DownloadCallback callback){
        downloadToApp(context,url,userAgent,null,mime,callback);
    }
    public static void downloadToApp(Context context,String url,String userAgent,String disposition,String mime,DownloadCallback callback){
        if(!BrowserPolicy.webUrl(url)){callback.done(false,"Adresse de téléchargement HTTP ou HTTPS requise.");return;}
        String name=android.webkit.URLUtil.guessFileName(url,disposition,mime);
        BrowserDownloads.manual(context,url,userAgent,mime,name,-1,(ok,message)->{
            if(!ok){callback.done(false,message);return;}
            try{
                String id=new JSONObject(message).getString("id");
                // Compatibility callers still receive a terminal result, never an enqueue success.
                Runnable observation=new Runnable(){
                    @Override public void run(){
                        JSONObject row=DownloadJournal.snapshot(id);
                        if(row==null){callback.done(false,"Suivi du téléchargement indisponible.");return;}
                        String state=row.optString("state");
                        if(!DownloadJournal.terminal(state)){UI.postDelayed(this,1500L);return;}
                        if("completed".equals(state))callback.done(true,"Fichier vérifié • "+row.optString("filename"));
                        else callback.done(false,row.optString("reason","Téléchargement annulé."));
                    }
                };
                UI.post(observation);
            }catch(Exception e){callback.done(false,"Suivi du téléchargement indisponible.");}
        });
    }

    private static void cleanup(File root){
        File[] files=root.listFiles();if(files==null)return;
        long cutoff=System.currentTimeMillis()-3600000L;
        for(File f:files)if(f.isFile()&&f.lastModified()<cutoff)f.delete();
    }
    private static String safeName(String value){
        String cleaned=value.replaceAll("[^A-Za-z0-9._-]","_");
        if(cleaned.length()>120)cleaned=cleaned.substring(cleaned.length()-120);
        if(cleaned.isEmpty())cleaned="file";
        return cleaned;
    }
    private static String hex(byte[] value){
        StringBuilder b=new StringBuilder(value.length*2);
        for(byte v:value)b.append(String.format(Locale.ROOT,"%02x",v&255));
        return b.toString();
    }
    private static String safeMessage(Exception e){
        String m=e.getMessage();
        if(m==null||m.contains("://")||m.contains("Bearer "))return "Échec du transfert. Vérifie la source et la connexion.";
        return m;
    }
}
