package com.chk.agentbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Isolated CHK Universal Control channel (Local 3). Does NOT use Render or
 * Supabase, and never embeds owner credentials in the public APK.
 * App secret is provisioned once with the Universal Control invitation.
 */
public final class Local3Client {
    // Real owner-provided HTTPS endpoint, never a fabricated hostname.
    private static final String PREF="chk_local3_v1";
    private static Local3Client instance;
    private final Context app;
    private final SharedPreferences p;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private volatile boolean running, busy;
    private boolean pairing;
    boolean pairing() { return pairing; }
    // A wake signal stays latched until the next poll actually starts.
    private final SessionPowerPolicy.ResumeSignal resume = new SessionPowerPolicy.ResumeSignal();
    private volatile int generation, errors;
    private volatile String status="Désactivé";
    private volatile long lastContact, nextCapabilitySync, nextConsentSync;
    private volatile String capabilityStatus="À synchroniser", lastAction="aucune", lastOutcome="aucun";
    private volatile boolean executing;
    private final java.util.Set<String> inFlight=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String,Boolean>());
    private final Local3Dispatcher dispatcher;
    private volatile String sentConsent="", permissionStatus="À synchroniser";
    private final Runnable loop=this::poll;

    public interface PairCallback { void complete(boolean ok,String message); }
    private Local3Client(Context c){
        app=c.getApplicationContext();
        p=app.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        dispatcher=new Local3Dispatcher((action,args,reply)->AgentClient.get(app).executeLocal3(action,args,reply));
    }
    public static synchronized Local3Client get(Context c){
        if(instance==null)instance=new Local3Client(c);return instance;
    }
    public boolean enabled(){return p.getBoolean("enabled",false);}
    public boolean isExecuting(){return executing || !p.getString("outbox","").isEmpty();}
    public int sessionGeneration(){return generation;}
    public boolean paired(){return !p.getString("app_id","").isEmpty()&&!p.getString("secret","").isEmpty();}
    public String serverUrl(){return p.getString("server_url","");}
    /** Accept a secure server base URL or its /mcp endpoint; refuse tokenized links. */
    public static String normalizeUrl(String raw){
        try{
            java.net.URI uri=new java.net.URI(raw==null?"":raw.trim());
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null
                ||uri.getHost().trim().isEmpty()||uri.getRawUserInfo()!=null
                ||uri.getRawQuery()!=null||uri.getRawFragment()!=null)
                throw new IllegalArgumentException("Adresse HTTPS MCP invalide.");
            String path=uri.getPath();
            if(!("".equals(path)||"/".equals(path)||"/mcp".equals(path)||"/mcp/".equals(path)))
                throw new IllegalArgumentException("Colle l'adresse racine du serveur ou son lien /mcp.");
            int port=uri.getPort();
            if(port==0||port>65535||port < -1)
                throw new IllegalArgumentException("Port HTTPS invalide.");
            return "https://"+uri.getRawAuthority();
        }catch(java.net.URISyntaxException e){
            throw new IllegalArgumentException("Adresse HTTPS MCP invalide.");
        }
    }
    public void configureBase(String provided){
        if (pairing) throw new IllegalStateException("Association déjà en cours.");
        String normalized=normalizeUrl(provided);
        if(normalized.equals(serverUrl()))return;
        stop();
        // Never send a previous server's credentials or unacknowledged results elsewhere.
        if(!p.edit().putString("server_url",normalized).remove("app_id").remove("secret")
            .remove("outbox").remove("leased_task").putBoolean("enabled",false).commit())
            throw new IllegalStateException("Enregistrement sécurisé impossible.");
        SharedPreferences.Editor clean=p.edit();for(String key:p.getAll().keySet())if(key.startsWith("task_v2_")||key.startsWith("done_v2_")||key.startsWith("done_time_"))clean.remove(key);clean.commit();
        lastContact=0;
        status="Serveur configuré · association nécessaire";
    }
    public String status(){
        if(!enabled())return "Désactivé";
        if(!paired())return "Activé · association sécurisée nécessaire";
        switch(connectionState()){
            case "offline": return "Android hors ligne";
            case "reconnecting": return status.startsWith("Connexion Local 3 indisponible")
                ? "En attente de reconnexion · "+status : "En attente de reconnexion";
            case "reachable": return executing ? "Android joignable · commande en cours" : "Android joignable";
            default: return status;
        }
    }
    String connectionState(){
        if(!enabled())return "disabled";
        if(!paired())return "unpaired";
        android.net.ConnectivityManager cm=(android.net.ConnectivityManager)
            app.getSystemService(Context.CONNECTIVITY_SERVICE);
        if(cm!=null && cm.getActiveNetwork()==null)return "offline";
        long last=lastContact;
        if(!running||errors>0||last==0||android.os.SystemClock.elapsedRealtime()-last>=20000L)
            return "reconnecting";
        return "reachable";
    }
    public String diagnostic(){
        String id=p.getString("app_id","");
        return "Local 3 : "+status()+"\nHôte : "+(serverUrl().isEmpty()?"non configuré":serverUrl().replace("https://",""))
            +"\nIdentifiant : "+(id.isEmpty()?"non associé":id)
            +"\nAppels Render / Supabase par ce canal : aucun"
            +"\nÉchecs consécutifs : "+errors
            +"\nDernier contact : "+(lastContact==0?"jamais":((android.os.SystemClock.elapsedRealtime()-lastContact)/1000)+" s")
            +"\nAutorisations : "+permissionStatus+" · nombre de demandes sans quota"
            +"\nOutils : "+capabilityStatus
            +"\nDernière commande : "+lastAction+" · "+lastOutcome
            +"\nRésultat en attente : "+(!p.getString("outbox","").isEmpty()?"oui":"non");
    }
    public boolean persistentPermissions(){return p.getBoolean("persistent_permissions",true);}
    public boolean autonomousAllowed(){return persistentPermissions()&&AgentClient.get(app).isAutonomous();}
    public void setPersistentPermissions(boolean on){
        p.edit().putBoolean("persistent_permissions",on).apply();
        consentChanged();
    }
    public void consentChanged(){
        sentConsent="";nextConsentSync=0;
        if(!paired()||serverUrl().isEmpty())return;
        io.execute(()->{try{syncConsent(p.getString("app_id",""),p.getString("secret",""));}
            catch(Exception e){permissionStatus="Serveur à mettre à jour : "+safe(e);}});
        reconnect();
    }
    private void syncConsent(String id,String secret)throws Exception{
        boolean allowed=enabled()&&autonomousAllowed();
        String desired=Boolean.toString(allowed);
        if(desired.equals(sentConsent))return;
        long clock=android.os.SystemClock.elapsedRealtime();
        if(clock<nextConsentSync)return;
        nextConsentSync=clock+30000L;
        String version=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName;
        request("PUT","/api/agent/"+id+"/permissions",new JSONObject().put("enabled",allowed).put("version",version),secret);
        sentConsent=desired;nextConsentSync=0;permissionStatus=allowed?"Autorisations persistantes actives":"Autorisations révoquées";
    }
    public void setEnabled(boolean on){
        if(!on)stop();
        p.edit().putBoolean("enabled",on).apply();
        if(!on)main.post(()->AgentClient.get(app).closeRetainedBrowserIfIdle());
        consentChanged();
        if(on){status=paired()?"Connexion à CHK Universal Control":"Association nécessaire";start();}
    }
    public void start(){
        if(!enabled()||!paired()||serverUrl().isEmpty()||running)return;
        running=true;nextCapabilitySync=0;sentConsent="";main.post(loop);
        AgentTasks.recoverLocal3(app);
    }
    public void stop(){
        running=false;generation++;lastContact=0;lastTaskResultMs=-1L;resume.clear();main.removeCallbacks(loop);
        status="Désactivé";
    }
    public JSONObject snapshot() throws Exception{
        String version=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName;
        return new JSONObject().put("protocol_version",BrowserAutomation.VERSION).put("version",version)
            .put("enabled",enabled()).put("paired",paired()).put("status",status())
            .put("connection_state",connectionState())
            .put("autonomous",autonomousAllowed()).put("persistent_permissions",persistentPermissions())
            .put("permission_sync",permissionStatus).put("request_quota",JSONObject.NULL)
            .put("max_file_bytes",TransferLimits.MAX_FILE_BYTES).put("max_tabs",BrowserPolicy.MAX_TABS)
            .put("active_transport_tasks",inFlight.size()).put("max_transport_tasks",4).put("input_timeout_ms",45000)
            .put("agent_control",AgentControl.capabilities())
            .put("agent_hearing",AgentHearing.capabilities()).put("studio_transport","desktop / tool=studio / operation=capabilities").put("tor_transport","desktop / tool=tor / operation=capabilities").put("tor_integrated_min_api",29)
            .put("previews_allowed",AgentClient.get(app).isPreviewAllowed())
            .put("android_space_transport","desktop / tool=android_space / operation=native_status|native_create|native_list_apps|native_launch|native_observe|native_tap|native_swipe|native_key|native_text|native_release")
            .put("production_transport","desktop / tool=production / operation=capabilities").put("production_protocol",1)
            .put("capability_sync",capabilityStatus).put("last_action",lastAction)
            .put("last_outcome",lastOutcome).put("result_pending",!p.getString("outbox","").isEmpty());
    }
    public void reconnect(){
        final int session=generation;
        main.post(()->{
            if(session!=generation || !enabled() || !paired())return;
            // A network wake does not change the manifest for the current session.
            resume.request();
            if(!running)start();
            else if(!busy)schedule(session,1200L);
        });
    }
    static boolean validInvitation(String value){
        return value != null && value.trim().matches("chkinvite_[A-Za-z0-9_-]{20,}");
    }
    /** Credentials are generated by the PC; they are never part of the app source. */
    public void pair(String invitation,PairCallback callback){
        if (pairing) {
            callback.complete(false, "Association déjà en cours.");
            return;
        }
        String code=invitation==null?"":invitation.trim();
        if(!validInvitation(code)){
            callback.complete(false,"Invitation invalide. Crée une invitation avec app_invite dans Local 3.");return;
        }
        if(serverUrl().isEmpty()){
            callback.complete(false,"Configure d’abord le lien HTTPS du serveur Local 3.");return;
        }
        pairing = true;
        io.execute(()->{
            try{
                JSONObject input=new JSONObject().put("name","CHK Agent Browser Android · Local 3")
                    .put("invite",code).put("capabilities",capabilities());
                JSONObject response=request("POST","/api/onboard",input,null);
                String id=response.getString("id"),secret=response.getString("secret");
                if(!id.matches("[a-f0-9-]{36}")||!secret.startsWith("chkapp_"))
                    throw new IllegalStateException("Identifiants de l'application invalides");
                // Commit both credentials atomically before starting the channel.
                if(!p.edit().putString("app_id",id).putString("secret",secret).putBoolean("enabled",true).commit())
                    throw new IllegalStateException("Enregistrement local des identifiants impossible");
                status="Association réussie · connexion en cours";
                main.post(()->{pairing=false;start();AgentService.ensureRunning(app);callback.complete(true,"Local 3 associé et activé");});
            }catch(Exception e){
                main.post(()->{pairing=false;callback.complete(false,"Association impossible : "+safe(e));});
            }
        });
    }
    static JSONArray capabilities() throws Exception{
        JSONArray a=new JSONArray();
        String[] read={
            "browser_upload_status","browser_get_page_status","browser_verify_fields","browser_viewport_status","browser_full_page_scan","workflow_status",
            "local3_status","browser_inspect","browser_capture","browser_status","browser_read_page","browser_get_form","files_list",
            "files_read_text","files_read_bytes","files_transfer_read","files_stat","files_hash","files_catalog",
            "files_downloads","files_preview","files_render","files_inspect","files_detect_format","files_capabilities",
            "files_archive_list","files_archive_read","files_media_inspect",
            "document_read","document_page","media_info","media_frame","media_codecs",
            "workspace_status","notes_list","notes_read","notes_folders","video_editor_capabilities",
            "video_editor_queue_status","video_editor_status","video_editor_wait",
            "video_editor_project_read","video_editor_verify_output","publication_list",
            "publication_status"
        };
        String[] write={
            "browser_upload_file","browser_download_file","browser_click_when_enabled","browser_fill_fields","browser_viewport","workflow_run","workflow_resume","workflow_cancel",
            "android_action","browser_tabs","browser_open_url","browser_click",
            "browser_type","browser_scroll","browser_batch","files_write_text",
            "files_edit_text","files_move","files_copy","files_mkdir","files_trash",
            "files_restore","files_zip","files_unzip","files_import_download",
            "files_external","files_transfer_begin","files_transfer_write",
            "files_transfer_commit","files_transfer_abort","files_task",
            "files_batch","files_convert","files_extract_archive","document_create",
            "notes_save","notes_trash","notes_restore","notes_export",
            "notes_folder_save","notes_folder_delete","notes_move",
            "video_editor_project_create","video_editor_project_update",
            "video_editor_render","publication_prepare","publication_cancel",
            "keyboard","desktop"
        };
        for(String name:read)a.put(new JSONObject().put("name",name).put("readOnly",true)
            .put("description","Lire ou inspecter les données CHK Android avec autorisation du propriétaire"));
        for(String name:write)a.put(new JSONObject().put("name",name).put("readOnly",false)
            .put("description","Contrôler CHK Android selon les autorisations persistantes du propriétaire"));
        return a;
    }
    /** Preserve all earlier tools if a strict server predates off-screen previews. */
    static JSONArray previousCapabilities() throws Exception{
        JSONArray previous=new JSONArray(),all=capabilities();
        for(int i=0;i<all.length();i++){
            JSONObject entry=all.getJSONObject(i);
            String name=entry.getString("name");
            if(!"files_render".equals(name) && !"files_inspect".equals(name))previous.put(entry);
        }
        return previous;
    }
    /** Exact protocol-2 manifest accepted by Universal Control 1.0.4. */
    static JSONArray compatibleCapabilities() throws Exception{
        JSONArray compatible=new JSONArray(),all=previousCapabilities();
        for(int i=0;i<all.length();i++){
            JSONObject entry=all.getJSONObject(i);String name=entry.getString("name");
            if(!name.equals("browser_download_file")&&!name.equals("browser_click_when_enabled")
                &&!name.equals("browser_viewport")&&!name.equals("browser_viewport_status")&&!name.equals("browser_full_page_scan")
                &&!name.equals("notes_folders")&&!name.equals("notes_folder_save")
                &&!name.equals("notes_folder_delete")&&!name.equals("notes_move"))
                compatible.put(entry);
        }
        return compatible;
    }
    private void syncCapabilities(String id,String secret)throws Exception{
        JSONArray manifest=capabilities();
        for(int attempt=0;;attempt++){
            try{
                request("PUT","/api/agent/"+id+"/capabilities",new JSONObject()
                    .put("capabilities",manifest).put("diagnostic",snapshot()),secret);
                capabilityStatus="Synchronisés · "+manifest.length()+" outils"+
                    (attempt==0?"":attempt==1?" · compatibilité sans aperçu hors écran direct":" · compatibilité serveur 1.0.4");
                return;
            }catch(java.io.IOException e){
                // Only negotiate after a definite manifest rejection. Never repeat
                // onboarding, a command, or requests interrupted by auth/network errors.
                if(!"HTTP 400".equals(e.getMessage()) || attempt>=2)throw e;
                manifest=attempt==0?previousCapabilities():compatibleCapabilities();
            }
        }
    }
    private JSONObject request(String method,String route,JSONObject payload,String secret)throws Exception{
        String base=serverUrl();
        if(base.isEmpty())throw new java.io.IOException("Serveur Local 3 non configuré");
        URL u=new URL(base+route);
        HttpURLConnection c=(HttpURLConnection)u.openConnection();
        try{
            c.setRequestMethod(method);c.setConnectTimeout(9000);c.setReadTimeout(25000);
            c.setInstanceFollowRedirects(false);c.setRequestProperty("Accept","application/json");
            if(route.endsWith("/result"))c.setRequestProperty("Prefer","return=minimal");
            if(secret!=null)c.setRequestProperty("Authorization","Bearer "+secret);
            if(payload!=null){
                byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8);
                if(bytes.length>340000)throw new IllegalArgumentException("Message trop volumineux");
                c.setRequestProperty("Content-Type","application/json");c.setDoOutput(true);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            int http=c.getResponseCode();
            if(http!=200 && http!=201){
                if(route.endsWith("/result")&&http==400){
                    try(InputStream error=c.getErrorStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                        if(error!=null){byte[] buf=new byte[512];int n;while((n=error.read(buf))!=-1){if(out.size()+n>4096)break;out.write(buf,0,n);}
                            if(terminalResultError(http,new String(out.toByteArray(),StandardCharsets.UTF_8)))throw new ResultClosed();}
                    }
                }
                throw new java.io.IOException("HTTP "+http);
            }
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int len;
                while((len=in.read(buf))!=-1){
                    if(out.size()+len>350000)throw new java.io.IOException("Réponse trop volumineuse");
                    out.write(buf,0,len);
                }
                return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
        }finally{c.disconnect();}
    }
    private static final class ResultClosed extends java.io.IOException {ResultClosed(){super("Résultat clos par le serveur");}}
    static boolean terminalResultError(int status,String body){
        if(status!=400)return false;
        try{return new JSONObject(body).optString("error").equals("invalid_job_result");}catch(Exception e){return false;}
    }
    private static boolean resultClosed(java.io.IOException error){
        return error instanceof ResultClosed||java.util.Arrays.asList("HTTP 404","HTTP 409","HTTP 410").contains(error.getMessage());
    }
    /** Large text, MP3/MP4/PDF metadata and previews remain in Android workspace. */
    static String compactResult(Context app,String result)throws Exception{
        if(result==null)return "";
        if(result.getBytes(StandardCharsets.UTF_8).length<=240000
            &&new JSONObject().put("message",result).toString().getBytes(StandardCharsets.UTF_8).length<=330000)return result;
        return resultFile(app,result);
    }
    static String compactWorkflowResult(Context app,String result)throws Exception{
        return result.getBytes(StandardCharsets.UTF_8).length<=26000?result:resultFile(app,result);
    }
    private static String resultFile(Context app,String result)throws Exception{
        byte[] bytes=result.getBytes(StandardCharsets.UTF_8);
        WorkspaceStore store=new WorkspaceStore(app);
        java.io.File directory=store.file("AgentResults");
        if(!directory.exists())store.mkdir("AgentResults");
        String name="Local3-"+java.util.UUID.randomUUID()+".json";
        String path="AgentResults/"+name;
        java.io.File target=store.file(path);
        java.io.File stage=new java.io.File(directory,".stage-"+java.util.UUID.randomUUID());
        try{
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(stage)){
                out.write(bytes);out.getFD().sync();
            }
            if(!stage.renameTo(target))throw new java.io.IOException("Enregistrement du résultat impossible");
            return new JSONObject().put("result_in_file",true).put("result_file",path)
                .put("size",target.length()).put("updated",target.lastModified()).put("sha256",WorkspaceTransfer.hash(target))
                .put("read_action","files_transfer_read").put("truncated",false).toString();
        }finally{stage.delete();}
    }
    private static String safe(Exception e){
        if(e instanceof java.net.SocketTimeoutException)return "délai réseau dépassé";
        if(e instanceof java.net.UnknownHostException)return "serveur PC introuvable";
        if(e instanceof javax.net.ssl.SSLException)return "certificat HTTPS non reconnu";
        String m=e.getMessage();
        if(m!=null && m.matches("HTTP [0-9]{3}"))return m;
        return e.getClass().getSimpleName();
    }
    private void schedule(int session,long delay){
        main.post(()->{
            if(session==generation&&running&&enabled()){
                long effectiveDelay=resume.nextDelay(android.os.SystemClock.elapsedRealtime(),delay);
                main.removeCallbacks(loop);main.postDelayed(loop,effectiveDelay);
            }
        });
    }
    // A short burst keeps consecutive agent steps responsive, with no faster idle
    // polling when the browser is not being used. Network backoff is unchanged.
    private volatile long lastTaskResultMs=-1L;
    static long idlePollDelay(long now,long lastResult){
        return lastResult>=0L&&now>=lastResult&&now-lastResult<5000L?300L:1000L;
    }
    private void poll(){
        if(!running||!enabled()||!paired()||busy)return;
        resume.dispatched(android.os.SystemClock.elapsedRealtime());
        busy=true;
        final int session=generation, idLength=p.getString("app_id","").length();
        final String id=p.getString("app_id",""),secret=p.getString("secret","");
        io.execute(()->{
            long delay=idlePollDelay(android.os.SystemClock.elapsedRealtime(),lastTaskResultMs);
            try{
                if(session!=generation||!running||idLength!=36)return;
                try{syncConsent(id,secret);}catch(Exception e){permissionStatus="Serveur à mettre à jour : "+safe(e);}
                // A process interruption after leasing must never silently repeat an effect.
                String interrupted=p.getString("leased_task","");
                if(!interrupted.isEmpty()&&p.getString("outbox","").isEmpty()){
                    JSONObject unknown=new JSONObject().put("task_id",interrupted).put("result",new JSONObject()
                        .put("ok",false).put("execution_state","unknown").put("retry_command",false)
                        .put("message","Android a été interrompu pendant cette commande. Vérifier son effet avant de la relancer."));
                    if(!p.edit().putString("outbox",unknown.toString()).remove("leased_task").commit())
                        throw new java.io.IOException("Journal d’interruption non enregistré");
                }
                // An already executed action is acknowledged first. Never replay it.
                String queued=p.getString("outbox","");
                if(!queued.isEmpty()){
                    JSONObject o=new JSONObject(queued);
                    try{request("POST","/api/agent/"+id+"/result",o,secret);}catch(java.io.IOException e){
                        if(!resultClosed(e))throw e;
                        p.edit().putString("last_task_receipt",o.toString()).commit();
                    }
                    if(queued.equals(p.getString("outbox","")))p.edit().remove("outbox").commit();
                }
                // Each task owns a durable result. A dead worker cannot occupy all slots.
                for(String key:new java.util.ArrayList<>(p.getAll().keySet())){
                    if(!key.startsWith("task_v2_"))continue;
                    JSONObject item=new JSONObject(p.getString(key,"{}"));String tid=item.getString("task_id");
                    if(inFlight.contains(tid))continue;
                    if(!item.has("result")){
                        item.put("result",new JSONObject().put("ok",false).put("execution_state","unknown").put("retry_command",false)
                            .put("message","Exécution interrompue : observer son effet avant toute nouvelle action."));
                        if(!p.edit().putString(key,item.toString()).commit())throw new java.io.IOException("Journal non enregistré");
                    }
                    try{request("POST","/api/agent/"+id+"/result",item,secret);}
                    catch(java.io.IOException e){
                        if(!resultClosed(e))throw e;
                    }
                    lastTaskResultMs=android.os.SystemClock.elapsedRealtime();
                    delay=idlePollDelay(lastTaskResultMs,lastTaskResultMs);
                    String receipt=item.toString();
                    if(receipt.length()>8192)receipt=new JSONObject().put("task_id",tid).put("result",new JSONObject().put("ok",false)
                        .put("execution_state","already_completed").put("retry_command",false).put("message","Tâche déjà exécutée et résultat transmis. Lire son résultat initial sur le serveur ; aucun rejeu.")).toString();
                    p.edit().putString("last_task_receipt",receipt).putString("done_v2_"+tid,receipt).putLong("done_time_"+tid,System.currentTimeMillis()).remove(key).commit();
                    java.util.ArrayList<String> receipts=new java.util.ArrayList<>();for(String entry:p.getAll().keySet())if(entry.startsWith("done_v2_"))receipts.add(entry);
                    if(receipts.size()>64){java.util.Collections.sort(receipts,(a,b)->Long.compare(p.getLong("done_time_"+a.substring(8),0),p.getLong("done_time_"+b.substring(8),0)));
                        SharedPreferences.Editor trim=p.edit();for(int n=0;n<receipts.size()-64;n++){String old=receipts.get(n);trim.remove(old).remove("done_time_"+old.substring(8));}trim.commit();}
                }
                if(inFlight.size()>=4)return;
                // Refresh this paired worker's fixed tool manifest after every APK update.
                // Older servers may reject this route; keep polling existing tools.
                long clock=android.os.SystemClock.elapsedRealtime();
                if(clock>=nextCapabilitySync){
                    nextCapabilitySync=clock+30000L;
                    try{
                        syncCapabilities(id,secret);
                        nextCapabilitySync=clock+21600000L;
                    }catch(Exception e){capabilityStatus="Serveur à mettre à jour : "+safe(e);}
                }
                // The same executor journals completed actions. Never hold it in a
                // long poll while a result from the browser might be ready to send.
                boolean waitForTask=inFlight.isEmpty();
                String pollRoute="/api/agent/"+id+"/poll"+(waitForTask?"?wait_ms=5500":"");
                JSONObject reply=request("GET",pollRoute,null,secret);
                if(session!=generation||!running||!enabled())return;
                lastContact=android.os.SystemClock.elapsedRealtime();
                status="Connecté au serveur local · Android disponible";errors=0;
                JSONObject task=reply.optJSONObject("task");
                // A compatible server has already waited for new work. Legacy
                // servers ignore the query and keep their usual idle/burst delay.
                if(task==null&&waitForTask&&reply.optBoolean("wait_supported",false))delay=0;
                if(task!=null){
                    String taskId=task.getString("id");
                    if(!taskId.matches("[a-f0-9-]{36}"))throw new java.io.IOException("Identifiant de tâche incorrect");
                    if(inFlight.contains(taskId)){delay=1200L;return;}
                    if(p.contains("done_v2_"+taskId)){request("POST","/api/agent/"+id+"/result",new JSONObject(p.getString("done_v2_"+taskId,"{}")),secret);return;}
                    String action=task.getString("action");
                    JSONObject args=task.optJSONObject("args");final JSONObject parameters=args==null?new JSONObject():args;
                    final String journalKey="task_v2_"+taskId;
                    if(p.contains(journalKey))return;
                    if(!p.edit().putString(journalKey,new JSONObject().put("task_id",taskId).toString()).commit())
                        throw new java.io.IOException("Journal de tâche non enregistré");
                    inFlight.add(taskId);executing=true;lastAction=action;lastOutcome="en cours";
                    CommandLease lease=new CommandLease(Local3TaskPolicy.timeout(action,parameters)+15000L,new DirectMcpServer.Reply(){
                        private final java.util.concurrent.atomic.AtomicBoolean ended=new java.util.concurrent.atomic.AtomicBoolean();
                        public boolean isActive(){return !ended.get()&&session==generation&&running&&enabled();}
                        public void finish(boolean ok,String message){
                            if(!ended.compareAndSet(false,true))return;
                            io.execute(()->{
                                try{
                                    if(!id.equals(p.getString("app_id","")))return;
                                    String bounded=compactResult(app,message);lastOutcome=ok?"réussie":"échec ou résultat incertain";
                                    JSONObject outbound=new JSONObject().put("task_id",taskId).put("result",new JSONObject().put("ok",ok).put("message",bounded));
                                    if(!p.edit().putString(journalKey,outbound.toString()).commit())throw new java.io.IOException("Résultat non enregistré");
                                }catch(Exception e){status="Résultat Android non confirmé : "+safe(e);}
                                finally{inFlight.remove(taskId);executing=!inFlight.isEmpty();schedule(generation,0);}
                            });
                        }
                    });
                    main.post(()->dispatcher.submit(taskId,action,parameters,lease));
                    delay=150L;
                }
            }catch(Exception e){
                if(session!=generation||!running||!enabled())return;
                errors=Math.min(8,errors+1);
                status="Connexion Local 3 indisponible : "+safe(e);
                delay=SessionPowerPolicy.local3Backoff(errors,e.getMessage());
            }finally{
                busy=false;
                // The new session may have tried to start while the old request was still busy.
                if (session != generation) {
                    if (running && enabled()) schedule(generation, 0);
                } else schedule(session,delay);
            }
        });
    }
}
