package com.chk.agentbrowser;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.webkit.CookieManager;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.util.UUID;

/** Durable native downloads. IDs survive MCP timeouts; no file bytes enter JSON. */
final class BrowserDownloads {
    private static final java.util.concurrent.ExecutorService STARTS=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.ExecutorService WORKERS=java.util.concurrent.Executors.newFixedThreadPool(2);
    private static final java.util.Set<String> VERIFYING=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String,Boolean>());
    private static final java.util.Set<String> WATCHING=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String,Boolean>());
    private BrowserDownloads(){}
    static void recordLocal(Context context,JSONObject row){
        try{
            JSONObject copy=new JSONObject(row.toString());
            File source=new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),copy.getString("filename"));
            copy.put("completed",true).put("verified",true).put("state","completed").put("file_updated",source.lastModified())
                .put("completed_at",System.currentTimeMillis()).put("fingerprint","local");
            DownloadJournal.save(DownloadJournal.file(context,copy.getString("id")),copy);
        }catch(Exception ignored){/* in-memory row is still available */}
    }
    static void recover(Context c){Context app=c.getApplicationContext();STARTS.execute(()->DownloadJournal.recover(app));}
    static void manual(Context context,String url,String userAgent,String mime,String name,long length,AgentClient.ResultCallback cb){
        try{begin(context,url,userAgent,mime,new JSONObject().put("filename",FileNames.clean(name)),cb,true,length);}
        catch(Exception e){cb.finish(false,"Nom de fichier non valide.");}
    }
    static void start(Context context,String url,String userAgent,String mime,JSONObject args,AgentClient.ResultCallback cb){
        begin(context,url,userAgent,mime,args,cb,false,-1);
    }
    /** Workspace-only route. No WebView, site cookies or file bytes in MCP. */
    static void workspace(Context context, JSONObject args, AgentClient.ResultCallback cb) {
        Context app=context.getApplicationContext();
        STARTS.execute(()->{
            if(!cb.isActive())return;
            try{
                String op=args.getString("operation"),id=args.getString("id");
                if(!id.matches("[A-Za-z0-9_-]{1,80}"))throw new Exception("Identifiant de téléchargement invalide.");
                if("status".equals(op)||"cancel".equals(op)){
                    JSONObject row=WorkspaceDownload.status(app,id);
                    if("status".equals(op)||"cancelled".equals(row.optString("state")))finish(cb,true,row);
                    else cancel(app,id,cb);
                    return;
                }
                if(!"start".equals(op))throw new Exception("Utilise start, status ou cancel.");
                String path=args.getString("workspace_path");
                if(path.isEmpty())throw new Exception("Destination Fichiers requise.");
                long size=-1;
                if(args.has("size")){
                    if(!args.getString("size").matches("[1-9][0-9]{0,9}"))throw new Exception("Taille attendue invalide.");
                    size=args.getLong("size");
                    TransferLimits.checkSize(size);
                }
                JSONObject request=new JSONObject().put("id",id).put("workspace_path",path)
                    .put("sha256",args.optString("sha256","").toLowerCase(java.util.Locale.ROOT));
                begin(app,args.getString("url"),null,null,request,cb,false,size,true);
            }catch(Exception e){finish(cb,false,new JSONObject(),e.getMessage());}
        });
    }
    private static void begin(Context context,String url,String userAgent,String mime,JSONObject args,AgentClient.ResultCallback cb,boolean manual,long length){
        begin(context,url,userAgent,mime,args,cb,manual,length,false);
    }
    private static void begin(Context context,String url,String userAgent,String mime,JSONObject args,AgentClient.ResultCallback cb,boolean manual,long length,boolean direct){
        if(!(manual?BrowserPolicy.webUrl(url):BrowserPolicy.publicUrl(url))){cb.finish(false,"Adresse de téléchargement HTTP/HTTPS publique requise.");return;}
        final Context app=context.getApplicationContext();
        final String cookies=direct?null:CookieManager.getInstance().getCookie(url);
        STARTS.execute(()->{
            try{
                if(!cb.isActive())return;
                String id=args.optString("id",UUID.randomUUID().toString());
                File journal=DownloadJournal.file(app,id);
                String path=args.optString("workspace_path","");
                String expected=args.optString("sha256","");
                if(!expected.isEmpty()&&!expected.matches("[a-f0-9]{64}"))throw new Exception("SHA-256 attendu invalide.");
                String fingerprint=AgentVision.digest(url+"\n"+path+"\n"+mime+"\n"+expected+"\n"+args.optString("filename",""));
                if(direct)fingerprint=AgentVision.digest("workspace-v1:"+length+":"+fingerprint);
                if(journal.isFile()){
                    if(!DownloadJournal.read(journal).getString("fingerprint").equals(fingerprint))throw new Exception("Identifiant de téléchargement déjà utilisé pour une autre demande.");
                    finish(cb,true,direct?WorkspaceDownload.status(app,id):status(app,id));return;
                }
                if(direct)WorkspaceDownload.validateSource(url);
                if(!path.isEmpty()){
                    File target=new WorkspaceStore(app).file(path);
                    if(target.exists()||!target.getParentFile().isDirectory())throw new Exception("Destination existante ou dossier absent.");
                }
                File root=app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if(root==null||!root.isDirectory()&&!root.mkdirs())throw new Exception("Stockage des téléchargements indisponible.");
                if(length>0)TransferLimits.checkSize(length);
                TransferLimits.requireSpace(root,Math.max(0,length));
                if(direct){
                    WorkspaceStore store=new WorkspaceStore(app);
                    File target=store.file(path);
                    WorkspaceDownload.preflight(root,target,length);
                    DownloadJournal.recover(app);
                    for(JSONObject pending:DownloadJournal.snapshot()){
                        if(DownloadJournal.terminal(pending.optString("state"))||pending.optString("workspace_path").isEmpty())continue;
                        if(target.equals(store.file(pending.getString("workspace_path"))))
                            throw new Exception("Destination déjà réservée par un transfert actif.");
                    }
                }
                String requested=direct?"chk-import-"+UUID.randomUUID()+".part":args.optString("filename",android.webkit.URLUtil.guessFileName(url,null,mime));
                java.util.Set<String> reserved=new java.util.HashSet<>();
                DownloadManager manager=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
                // Failed Android entries can continue to reserve the old filename.
                // Keep it out of the retry path without treating it as an active job.
                try(Cursor rows=manager.query(new DownloadManager.Query().setFilterByStatus(
                        DownloadManager.STATUS_PENDING|DownloadManager.STATUS_RUNNING|DownloadManager.STATUS_PAUSED|DownloadManager.STATUS_FAILED))){
                    if(rows==null)throw new Exception("État des téléchargements inaccessible.");
                    while(rows.moveToNext()){
                        String local=rows.getString(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
                        Uri uri=local==null?null:Uri.parse(local);
                        String taken=uri!=null&&"file".equals(uri.getScheme())?uri.getLastPathSegment():null;
                        if(taken==null)taken=rows.getString(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
                        if(manual&&requested.equals(taken)&&rows.getInt(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))!=DownloadManager.STATUS_FAILED)
                            throw new Exception("Ce nom est déjà en cours de téléchargement. Consulte les transferts ou change le nom.");
                        reserved.add(taken);
                    }
                }
                String name=FileNames.available(root,requested,reserved);
                JSONObject state=new JSONObject().put("id",id).put("fingerprint",fingerprint).put("state","enqueuing")
                    .put("filename",name).put("manual",manual).put("host",Uri.parse(url).getHost()).put("bytes_total",length).put("workspace_path",path).put("expected_sha256",expected)
                    .put("mime",mime==null?"":mime).put("created_at",System.currentTimeMillis()).put("size_limit",TransferLimits.MAX_FILE_BYTES);
                // A crash between enqueue and acknowledgment is uncertain, never a reason to enqueue twice.
                DownloadManager.Request request=new DownloadManager.Request(Uri.parse(url));
                if(direct)state.put("direct_workspace",true).put("expected_size",length).put("display_name",new File(path).getName())
                    .put("bytes_received",0L).put("percent",length>0?0:-1).put("bytes_per_second",0L).put("eta_seconds",-1L);
                request.setTitle(state.optString("display_name",name));
                request.setNotificationVisibility(direct?DownloadManager.Request.VISIBILITY_VISIBLE:DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalFilesDir(app,Environment.DIRECTORY_DOWNLOADS,name);
                if(mime!=null&&!mime.isEmpty())request.setMimeType(mime);
                request.addRequestHeader("User-Agent",userAgent==null?"CHK-Agent-Browser":userAgent);
                if(cookies!=null&&!cookies.isEmpty())request.addRequestHeader("Cookie",cookies);
                if(!direct&&"assets.grok.com".equalsIgnoreCase(Uri.parse(url).getHost())){
                    request.addRequestHeader("Referer","https://grok.com/");request.addRequestHeader("Origin","https://grok.com");
                }
                if(!cb.isActive())return;
                DownloadJournal.save(journal,state);
                long nativeId;
                try{nativeId=manager.enqueue(request);}
                catch(Exception e){state.put("state","failed").put("reason","Android a refusé la demande.");DownloadJournal.save(journal,state);throw e;}
                state.put("download_id",nativeId).put("state","downloading");DownloadJournal.save(journal,state);
                watch(app,id);
                finish(cb,true,publicState(state).put("completed",false));
            }catch(Exception e){finish(cb,false,new JSONObject(),e.getMessage());}
        });
    }
    static void inspect(Context app,JSONObject args,AgentClient.ResultCallback cb){
        WORKERS.execute(()->{try{finish(cb,true,status(app,args.getString("id")));}
            catch(Exception e){finish(cb,false,new JSONObject(),e.getMessage());}});
    }
    static JSONObject status(Context app,String id)throws Exception{
        File journal=DownloadJournal.file(app,id);JSONObject state=DownloadJournal.read(journal);
        if(state.optString("state").equals("completed")){
            String path=state.optString("path","");
            File file=path.isEmpty()?new File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),state.getString("filename")):new WorkspaceStore(app).file(path);
            if(!file.isFile()||file.length()!=state.optLong("size")||file.lastModified()!=state.optLong("file_updated"))throw new Exception("Fichier téléchargé supprimé ou modifié.");
            return publicState(state);
        }
        if(DownloadJournal.terminal(state.optString("state")))return publicState(state);
        if(!state.has("download_id"))return publicState(state).put("state","unknown").put("completed",false)
            .put("reason","Envoi interrompu pendant la création du téléchargement. Inspecter Téléchargements avant de relancer.");
        DownloadManager manager=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
        int status,reason;long total,received;
        try(Cursor rows=manager.query(new DownloadManager.Query().setFilterById(state.getLong("download_id")))){
            if(rows==null||!rows.moveToFirst())throw new Exception("Téléchargement absent ou annulé.");
            status=rows.getInt(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            total=rows.getLong(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            received=rows.getLong(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
            reason=rows.getInt(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
        }
        // A second inspector or the Cancel button may have won the race during the
        // Android query. Never roll back an already verified or terminal record.
        synchronized(DownloadJournal.class){
            JSONObject latest=DownloadJournal.read(journal);
            if(DownloadJournal.terminal(latest.optString("state")))return publicState(latest);
            if(VERIFYING.contains(id))return publicState(latest).put("state","downloading").put("phase","verifying");
            state.put("bytes_received",received).put("bytes_total",total).put("completed",false);
            if(status==DownloadManager.STATUS_FAILED){
                state.put("state","failed").put("reason",explain(reason));
                DownloadJournal.save(journal,state);
                return publicState(state);
            }
            long expectedSize=state.optLong("expected_size",-1);
            if(expectedSize>0&&(received>expectedSize||total>0&&total!=expectedSize)){
                manager.remove(state.getLong("download_id"));throw new Exception("Taille du téléchargement différente de celle demandée.");
            }
            if(total>TransferLimits.MAX_FILE_BYTES||received>TransferLimits.MAX_FILE_BYTES){
                manager.remove(state.getLong("download_id"));throw new Exception("Téléchargement supérieur à 6 Go.");
            }
            if(status!=DownloadManager.STATUS_SUCCESSFUL){
                state.put("state","downloading").put("phase",status==DownloadManager.STATUS_PAUSED?"waiting":status==DownloadManager.STATUS_PENDING?"pending":"running");
                if(status==DownloadManager.STATUS_PAUSED)state.put("reason",waiting(reason));
                if(state.optBoolean("direct_workspace")){
                    if(total<=0&&expectedSize>0)state.put("bytes_total",expectedSize);
                    WorkspaceDownload.updateRate(state);
                }
                if("downloading".equals(latest.optString("state")))DownloadJournal.publish(state);
                return publicState(state);
            }
            VERIFYING.add(id);
        }
        try{
        state.put("state","verifying").put("phase","verifying");DownloadJournal.save(journal,state);
        File source=new File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),state.getString("filename"));
        if(!source.isFile()||source.length()<=0||total>=0&&source.length()!=total)throw new Exception("Fichier téléchargé absent, vide ou incomplet.");
        TransferLimits.checkSize(source.length());
        if(state.optBoolean("direct_workspace")){
            JSONObject result=WorkspaceDownload.publish(app,journal,state,source);
            WorkspaceDownload.cleanup(app,state);
            return result;
        }
        long size=source.length(),modified=source.lastModified();
        String mime=state.optString("mime","");String filename=state.getString("filename").toLowerCase(java.util.Locale.ROOT);
        if(mime.equals("video/mp4")||filename.endsWith(".mp4")||state.optString("workspace_path","").toLowerCase(java.util.Locale.ROOT).endsWith(".mp4")){
            byte[] header=new byte[12];try(FileInputStream in=new FileInputStream(source)){if(in.read(header)!=12||!new String(header,4,4,java.nio.charset.StandardCharsets.US_ASCII).equals("ftyp"))throw new Exception("La réponse téléchargée n'est pas un MP4 reconnu.");}
        }
        if(filename.endsWith(".aab")||state.optString("workspace_path").toLowerCase(java.util.Locale.ROOT).endsWith(".aab"))
            WorkspaceImportCheck.verifyBundle(source,WorkspaceImportCheck.SILENT);
        String sha=checkedHash(source);
        if(source.length()!=size||source.lastModified()!=modified)throw new Exception("Fichier modifié pendant le contrôle.");
        String expected=state.optString("expected_sha256","");
        if(!expected.isEmpty()&&!expected.equals(sha))throw new Exception("Empreinte SHA-256 différente. Import annulé.");
        state.put("size",source.length()).put("sha256",sha).put("state","verified");DownloadJournal.save(journal,state);
        String path=state.optString("workspace_path","");
        if(!path.isEmpty()){
            WorkspaceStore store=new WorkspaceStore(app);File target=store.file(path);
            if(target.exists()){
                if(!target.isFile()||target.length()!=source.length()||!sha.equals(WorkspaceTransfer.hash(target)))throw new Exception("Destination occupée par un autre fichier. Aucun écrasement.");
            }else{
                TransferLimits.requireSpace(target,source.length());store.importDownload(state.getString("filename"),path);
                if(!sha.equals(WorkspaceTransfer.hash(target)))throw new Exception("Fichier modifié pendant l'importation. Vérifier la destination.");
            }
            state.put("path",path);
        }
        File published=path.isEmpty()?source:new WorkspaceStore(app).file(path);
        state.remove("phase");state.put("state","completed").put("completed",true).put("verified",true).put("file_updated",published.lastModified()).put("completed_at",System.currentTimeMillis());
        DownloadJournal.save(journal,state);return publicState(state);
        }catch(Exception e){
            fail(app,id,e,true);
            if(!"completed".equals(state.optString("state")))WorkspaceDownload.cleanup(app,state);
            throw e;
        }finally{VERIFYING.remove(id);}
    }
    private static String checkedHash(File source)throws Exception{
        java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[128*1024];
        boolean nonZero=false;
        try(FileInputStream in=new FileInputStream(source)){
            int n;
            while((n=in.read(buffer))!=-1){
                if(!nonZero)for(int i=0;i<n;i++)if(buffer[i]!=0){nonZero=true;break;}
                digest.update(buffer,0,n);
            }
        }
        if(!nonZero)throw new Exception("Fichier vide ou rempli de zéros.");
        StringBuilder result=new StringBuilder(64);
        for(byte b:digest.digest())result.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return result.toString();
    }
    private static void fail(Context app,String id,Exception error,boolean owner){
        try{
            synchronized(DownloadJournal.class){
                if(!owner&&VERIFYING.contains(id))return;
                File file=DownloadJournal.file(app,id);JSONObject state=DownloadJournal.read(file);
                if(DownloadJournal.terminal(state.optString("state")))return;
                File source=new File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),state.getString("filename"));
                // A failed destination copy does not invalidate a checked source.
                if(!"verified".equals(state.optString("state"))&&source.isFile())state.put("failed_stamp",source.lastModified());
                state.remove("phase");
                state.put("state","failed").put("completed",false).put("reason",error.getMessage());
                DownloadJournal.save(file,state);
            }
        }catch(Exception ignored){}
    }
    static void watch(Context app,String id){
        if(WATCHING.add(id))schedule(app,id,500L);
    }
    private static void schedule(Context app,String id,long delay){
        WorkspaceCommands.UI.postDelayed(()->WORKERS.execute(()->{
            try{
                JSONObject current=status(app,id);
                if("downloading".equals(current.optString("state"))){
                    schedule(app,id,"waiting".equals(current.optString("phase"))?4000L:1000L);return;
                }
            }catch(Exception e){fail(app,id,e,false);}
            WATCHING.remove(id);
        }),delay);
    }
    static void cancel(Context c,String id,AgentClient.ResultCallback cb){
        Context app=c.getApplicationContext();
        STARTS.execute(()->{
            try{
                if(!cb.isActive())return;
                synchronized(DownloadJournal.class){
                    File file=DownloadJournal.file(app,id);JSONObject s=DownloadJournal.read(file);
                    if(!"downloading".equals(s.getString("state"))||VERIFYING.contains(id))throw new Exception("Ce transfert est déjà arrêté ou en vérification.");
                    DownloadManager manager=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
                    long key=s.getLong("download_id");
                    try(Cursor cursor=manager.query(new DownloadManager.Query().setFilterById(key))){
                        if(cursor==null||!cursor.moveToFirst()||cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))==DownloadManager.STATUS_SUCCESSFUL)
                            throw new Exception("Fichier déjà reçu ou absent.");
                    }
                    if(manager.remove(key)!=1)throw new Exception("Annulation non confirmée.");
                    s.put("state","cancelled").put("completed",false);DownloadJournal.save(file,s);
                }
                finish(cb,true,new JSONObject());
            }catch(Exception e){finish(cb,false,new JSONObject(),e.getMessage());}
        });
    }
    static void retryManual(Context c,JSONObject entry,String ua,AgentClient.ResultCallback cb){
        Context app=c.getApplicationContext();
        STARTS.execute(()->{
            try{
                if(!entry.optBoolean("manual")||!"failed".equals(entry.optString("state")))throw new Exception("Relance depuis la page d’origine.");
                DownloadManager manager=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
                try(Cursor cursor=manager.query(new DownloadManager.Query().setFilterById(entry.getLong("download_id")))){
                    if(cursor==null||!cursor.moveToFirst())throw new Exception("Lien indisponible. Relance depuis la page d’origine.");
                    String url=cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI));
                    WorkspaceCommands.UI.post(()->manual(app,url,ua,entry.optString("mime"),entry.optString("filename"),-1,cb));
                }
            }catch(Exception e){finish(cb,false,new JSONObject(),e.getMessage());}
        });
    }
    static String waiting(int reason){
        switch(reason){
            case DownloadManager.PAUSED_QUEUED_FOR_WIFI:return "En attente du Wi-Fi";
            case DownloadManager.PAUSED_WAITING_FOR_NETWORK:return "En attente du réseau";
            case DownloadManager.PAUSED_WAITING_TO_RETRY:return "Nouvel essai automatique en attente";
            default:return "Suspendu par Android";
        }
    }
    static String explain(int code){
        switch(code){
            case 401:case 403:return "Accès refusé. Rouvre la page et vérifie ta connexion au site.";
            case 404:case 410:return "Lien absent ou expiré. Demande un nouveau lien.";
            case DownloadManager.ERROR_INSUFFICIENT_SPACE:return "Espace libre insuffisant.";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND:return "Stockage déconnecté.";
            case DownloadManager.ERROR_CANNOT_RESUME:return "Le serveur ne permet pas la reprise.";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS:return "Fichier déjà présent. Change le nom.";
            case DownloadManager.ERROR_HTTP_DATA_ERROR:return "Transfert interrompu par le réseau.";
            default:return code>=400&&code<600?"Erreur HTTP "+code:"Erreur Android "+code;
        }
    }
    private static JSONObject publicState(JSONObject state)throws Exception{JSONObject out=new JSONObject(state.toString());out.remove("fingerprint");return out;}
    private static void finish(AgentClient.ResultCallback cb,boolean ok,JSONObject data){finish(cb,ok,data,null);}
    private static void finish(AgentClient.ResultCallback cb,boolean ok,JSONObject data,String error){
        WorkspaceCommands.UI.post(()->{if(cb.isActive())cb.finish(ok,error==null?data.toString():error);});
    }
}
