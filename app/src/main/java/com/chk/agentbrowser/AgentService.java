package com.chk.agentbrowser;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Handler;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkRequest;
import android.os.SystemClock;
import org.json.JSONObject;

/**
 * A user-enabled persistent MCP foreground service. Background WebView actions
 * run only while autonomous mode is enabled in Settings. Android can still
 * suspend network access while the device is sleeping or power saving.
 */
public final class AgentService extends Service implements AgentClient.IncomingListener {
    public static final String ACTION_STOP="com.chk.agentbrowser.STOP_AGENT";
    private static final String CHANNEL_RUNNING="mcp_connection";
    private static final String CHANNEL_APPROVAL="mcp_approval";
    private static final int ID_RUNNING=420;
    private static final int ID_APPROVAL=421;
    private static volatile AgentService instance;
    private NotificationManager notifications;
    private BackgroundBrowser background;
    private DirectMcpServer direct;
    public static boolean directRunning() {
        AgentService running = instance;
        return running != null && running.direct != null && running.direct.listening();
    }
    private volatile boolean deliberateStop=false;
    private volatile boolean foregroundReady;
    private boolean lastRender,lastLocal,lastDirect,lastThird;
    private String stopReason="fin du service, origine non déterminée";
    private long createdAt;
    private int startCount;
    private boolean sameChannels(){
        return lastRender==AgentClient.get(this).isEnabled()&&lastLocal==Local2Client.get(this).enabled()
            &&lastDirect==AgentClient.get(this).isDirectMode()
            &&lastThird==Local3Client.get(this).enabled();
    }
    static JSONObject state(Context c){
        JSONObject value=new JSONObject();AgentService service=instance;
        android.content.SharedPreferences p=c.getSharedPreferences("mcp_service_health",0);
        try{value.put("running",service!=null).put("foreground",service!=null&&service.foregroundReady)
            .put("start_commands",service==null?0:service.startCount)
            .put("uptime_ms",service==null?0:SystemClock.elapsedRealtime()-service.createdAt)
            .put("last_stop",p.getString("last_stop","aucun arrêt enregistré"))
            .put("start_error",p.getString("start_error","aucun"))
            .put("next_recovery_at",p.getLong("next_recovery_at",0))
            .put("rapid_stops",p.getInt("rapid_stops",0))
            .put("eco_mode",AgentClient.get(c).isEcoMode())
            .put("cpu_lock_held",service!=null && service.sessionLock!=null && service.sessionLock.isHeld())
            .put("relay_watchdog_ticks",service==null?0:service.watchdogTicks)
            .put("relay_watchdog_age_ms",service==null||service.lastWatchdogElapsed==0?-1:SystemClock.elapsedRealtime()-service.lastWatchdogElapsed)
            .put("relay_watchdog_gaps",service==null?0:service.watchdogGaps)
            .put("relay_watchdog_last_gap_ms",service==null?0:service.watchdogGapMs)
            .put("relay_watchdog_last_sleep_ms",service==null?0:service.watchdogSleepMs)
            .put("browser_attached",AgentClient.get(c).browserAttached())
            .put("browser_detached_commands",service==null?0:service.detachedCommands)
            .put("screen_on_events",service==null?0:service.screenOnEvents)
            .put("recovery_requests",service==null?0:service.recoveryRequests)
            .put("last_recovery_reason",service==null?"":service.lastRecoveryReason)
            .put("last_recovery_request_ms",service==null?0L:service.lastRecoveryRequest)
            .put("private_browser_display",BackgroundWebDisplay.status())
            .put("screen_off_commands",service==null?0:service.screenOffCommands)
            .put("last_screen_off_command_ms",service==null?0L:service.lastScreenOffCommand);
            PowerManager power=(PowerManager)c.getSystemService(POWER_SERVICE);
            if(power!=null)value.put("interactive",power.isInteractive())
                .put("device_idle",power.isDeviceIdleMode())
                .put("power_save",power.isPowerSaveMode())
                .put("battery_exempt",power.isIgnoringBatteryOptimizations(c.getPackageName()));
            if(Build.VERSION.SDK_INT>=28){
                android.app.ActivityManager am=(android.app.ActivityManager)c.getSystemService(ACTIVITY_SERVICE);
                if(am!=null)value.put("background_restricted",am.isBackgroundRestricted());
            }
        }catch(org.json.JSONException | RuntimeException ignored){}
        return value;
    }
    static long recoveryDelay(int rapidStops){return Math.min(900000L,60000L << Math.min(4,Math.max(0,rapidStops-1)));}
    public static void reconnect(Context c){
        ensureRunning(c);AgentClient.get(c).reconnect();Local2Client.get(c).reconnect();Local3Client.get(c).reconnect();
    }
    private void resumeEnabledTransports(){
        if(Local2Client.get(this).enabled())Local2Client.get(this).start();
        if(Local3Client.get(this).enabled())Local3Client.get(this).start();
        AgentClient client=AgentClient.get(this);
        if(client.isEnabled()&&!client.isDirectMode()&&!client.serviceModeRunning())client.startServiceMode(this);
        updateRelayWatchdog();
        refreshNotification();
    }
    private volatile int recoveryRequests, screenOnEvents, detachedCommands;
    private volatile String lastRecoveryReason="";
    private volatile long lastRecoveryRequest;
    // MainActivity attach/detach covers app switches without querying other apps.
    static void browserChanged(boolean attached){
        AgentService live=instance;
        if(live!=null)live.recoverChannels(attached?"retour navigateur":"navigateur en pause", true);
    }
    private void recoverChannels(String reason, boolean staleOnly){
        // Callbacks posted by an older service cannot re-enable a stopped session.
        if(instance!=this || !foregroundReady || deliberateStop)return;
        AgentClient relay=AgentClient.get(this);
        Local2Client local=Local2Client.get(this);
        Local3Client third=Local3Client.get(this);
        boolean wakeRelay=relay.isEnabled() && !relay.isDirectMode() && (!staleOnly || !relay.relayConnected());
        boolean wakeLocal=local.enabled() && !local.url().isEmpty() && (!staleOnly || !local.connected());
        boolean wakeThird=third.enabled() && third.paired() && (!staleOnly || "reconnecting".equals(third.connectionState()));
        if(!wakeRelay && !wakeLocal && !wakeThird)return;
        lastRecoveryReason=reason;
        lastRecoveryRequest=System.currentTimeMillis();
        recoveryRequests++;
        if(wakeRelay){
            if(!relay.serviceModeRunning())relay.startServiceMode(this);
            else relay.reconnect();
        }
        if(wakeLocal)local.reconnect();
        if(wakeThird)third.reconnect();
    }
    private void networkChanged(){
        main.post(()->recoverChannels("réseau",false));
    }
    private volatile PowerManager.WakeLock sessionLock;
    private java.util.concurrent.ScheduledExecutorService relayWatchdog;
    private volatile long lastWatchdogElapsed,lastWatchdogUptime,watchdogGapMs,watchdogSleepMs;
    private volatile int watchdogTicks,watchdogGaps;
    private void updateRelayWatchdog(){
        AgentClient relay=AgentClient.get(this);
        if(!foregroundReady||deliberateStop||!relay.isEnabled()||relay.isDirectMode()){
            stopRelayWatchdog();return;
        }
        if(relayWatchdog!=null)return;
        lastWatchdogElapsed=SystemClock.elapsedRealtime();
        lastWatchdogUptime=SystemClock.uptimeMillis();
        relayWatchdog=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"CHK-Render-watchdog"));
        relayWatchdog.scheduleWithFixedDelay(()->{
            if(instance!=this||!foregroundReady||deliberateStop||!relay.isEnabled()||relay.isDirectMode())return;
            try{
                long elapsed=SystemClock.elapsedRealtime(),uptime=SystemClock.uptimeMillis();
                long gap=elapsed-lastWatchdogElapsed;
                long suspended=Math.max(0,gap-(uptime-lastWatchdogUptime));
                lastWatchdogElapsed=elapsed;lastWatchdogUptime=uptime;watchdogTicks++;
                if(gap>35000L){
                    watchdogGaps++;watchdogGapMs=gap;watchdogSleepMs=suspended;
                    PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
                    AgentLog.add(this,"veille","surveillance retardée "+gap/1000+" s · CPU suspendu estimé "+suspended/1000+
                        " s · écran "+(power!=null&&power.isInteractive()?"actif":"éteint"));
                    relay.reconnect();
                }
                maintainSessionLock();
                relay.checkRelayHealth();
            }catch(RuntimeException failure){
                AgentLog.add(this,"veille","surveillance : "+failure.getClass().getSimpleName());
            }
        },0,15,java.util.concurrent.TimeUnit.SECONDS);
    }
    private void stopRelayWatchdog(){
        if(relayWatchdog!=null){relayWatchdog.shutdownNow();relayWatchdog=null;}
    }
    private boolean observingPower;
    private volatile long lastCommand=-1L;
    private volatile int screenOffCommands;
    private volatile long lastScreenOffCommand;
    private final BroadcastReceiver powerEvents=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(!foregroundReady || deliberateStop || intent==null)return;
            String action=intent.getAction();
            PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
            maintainSessionLock();
            // Idle maintenance windows can arrive with no change of network.
            if(Intent.ACTION_SCREEN_OFF.equals(action)){
                AgentLog.add(AgentService.this,"veille","écran éteint");
            }else if(Intent.ACTION_SCREEN_ON.equals(action)){
                AgentLog.add(AgentService.this,"veille","écran rallumé");
                screenOnEvents++;
                recoverChannels("écran rallumé",false);
            }else if(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED.equals(action)&&power!=null){
                AgentLog.add(AgentService.this,"veille",power.isDeviceIdleMode()?"entrée en veille système":"sortie de veille système");
                if(!power.isDeviceIdleMode())recoverChannels("sortie de veille",false);
            }else if(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(action) && !power.isPowerSaveMode()){
                recoverChannels("fin du mode économie",false);
            }
        }
    };
    static boolean recentCommand(){
        AgentService live=instance;
        return live!=null && live.foregroundReady && SessionPowerPolicy.recent(live.lastCommand,SystemClock.elapsedRealtime());
    }
    static void commandStarted(){
        AgentService live=instance;
        if(live==null)return;
        if(android.os.Looper.myLooper()==live.main.getLooper())live.recordCommand();
        else live.main.post(live::recordCommand);
    }
    private void recordCommand(){
        if(instance!=this || !foregroundReady || deliberateStop)return;
        lastCommand=SystemClock.elapsedRealtime();
        if(!AgentClient.get(this).browserAttached())detachedCommands++;
        PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        if(power!=null && !power.isInteractive()){
            screenOffCommands++;
            lastScreenOffCommand=System.currentTimeMillis();
        }
        maintainSessionLock();
    }
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback networkCallback;
    private String networkSignature="";
    private final Handler main=new Handler(android.os.Looper.getMainLooper());
    private final Runnable maintenance=new Runnable(){
        @Override public void run(){
            if(!AgentClient.get(AgentService.this).isEnabled() && !Local2Client.get(AgentService.this).enabled() && !Local3Client.get(AgentService.this).enabled())return;
            maintainSessionLock();
            AgentClient.get(AgentService.this).reconnect();
            if(Local2Client.get(AgentService.this).enabled())Local2Client.get(AgentService.this).start();
            if(Local3Client.get(AgentService.this).enabled())Local3Client.get(AgentService.this).start();
            if(SystemClock.elapsedRealtime()-createdAt>=120000L){
                android.content.SharedPreferences p=getSharedPreferences("mcp_service_health",0);
                if(p.getInt("rapid_stops",0)>0)p.edit().putInt("rapid_stops",0).apply();
            }
            refreshNotification();
            main.postDelayed(this,30000L);
        }
    };
    private synchronized void maintainSessionLock(){
        if(sessionLock==null)return;
        AgentClient client=AgentClient.get(this);
        boolean enabled=foregroundReady && !deliberateStop &&
            (client.isEnabled() || Local2Client.get(this).enabled() || Local3Client.get(this).enabled());
        boolean busy=client.isExecuting() || Local2Client.get(this).isExecuting() || Local3Client.get(this).isExecuting();
        long timeout=SessionPowerPolicy.leaseMs(enabled,client.isEcoMode(),busy,lastCommand,SystemClock.elapsedRealtime());
        // A non-reference-counted wake lock can be renewed without a release gap.
        // No screen wake-up, unlock or display flag is requested.
        if(timeout>0)sessionLock.acquire(timeout);
        else if(sessionLock.isHeld())sessionLock.release();
    }

    public static void ensureRunning(Context context) {
        if(!AgentClient.get(context).isEnabled() && !Local2Client.get(context).enabled() && !Local3Client.get(context).enabled())return;
        AgentService live=instance;
        if(live!=null&&live.foregroundReady&&live.sameChannels()){
            live.main.post(()->{if(instance==live)live.resumeEnabledTransports();});return;
        }
        Intent intent=new Intent(context,AgentService.class);
        try{
            if(Build.VERSION.SDK_INT>=26)context.startForegroundService(intent);
            else context.startService(intent);
        }catch(RuntimeException failure) {
            String type=failure.getClass().getSimpleName();
            android.content.SharedPreferences p=context.getSharedPreferences("mcp_service_health",0);
            if(!type.equals(p.getString("start_error","")))AgentLog.add(context,"service","démarrage refusé : "+type);
            p.edit().putString("start_error",type).apply();
        }
    }
    public static String latestBackgroundUrl() {
        AgentService running=instance;
        return running!=null&&running.background!=null
            ?running.background.pageUrl():"";
    }
    /**
     * Never navigate a background WebView while switching away from a visible form.
     * Cookies are shared, but form state and document JS are NOT shared across WebViews.
     * Preserve two explicit page snapshots instead of overwriting the agent's session.
     */
    public static void syncVisible(Context context,String url) {
        if(!BrowserPolicy.publicUrl(url))return;
        context.getApplicationContext().getSharedPreferences("browser_mcp_v1",MODE_PRIVATE)
            .edit().putString("last_visible_page",url).apply();
    }
    public static String latestVisibleUrl(Context context) {
        return context.getApplicationContext().getSharedPreferences("browser_mcp_v1",MODE_PRIVATE)
            .getString("last_visible_page","");
    }
    @Override public void onCreate() {
        super.onCreate();
        instance=this;createdAt=SystemClock.elapsedRealtime();
        PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        sessionLock=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"CHKAgentBrowser:McpSession");
        sessionLock.setReferenceCounted(false);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        try{
            if(Build.VERSION.SDK_INT>=33)registerReceiver(powerEvents,filter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(powerEvents,filter);
            observingPower=true;
        }catch(RuntimeException failure){
            AgentLog.add(this,"veille","Suivi système indisponible : "+failure.getClass().getSimpleName());
        }
        connectivity=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        networkCallback=new ConnectivityManager.NetworkCallback(){
            private Network blockedNetwork;
            @Override public void onBlockedStatusChanged(Network network,boolean blocked){
                // Android 10+ can restore access to the same network after Doze
                // without another onAvailable or capability change.
                if(blocked){
                    if(!network.equals(blockedNetwork))AgentLog.add(AgentService.this,"réseau","accès réseau bloqué par Android");
                    blockedNetwork=network;
                }else if(network.equals(blockedNetwork)){
                    AgentLog.add(AgentService.this,"réseau","accès réseau débloqué par Android");
                    blockedNetwork=null;
                    main.post(()->recoverChannels("accès réseau rétabli",false));
                }
            }
            @Override public void onAvailable(Network network){
                AgentLog.add(AgentService.this,"réseau","connexion disponible");
                networkChanged();
                refreshNotification();
            }
            @Override public void onLost(Network network){
                if(network.equals(blockedNetwork))blockedNetwork=null;
                networkSignature="";
                AgentLog.add(AgentService.this,"réseau","connexion perdue");
                refreshNotification();
            }
            @Override public void onCapabilitiesChanged(Network network,android.net.NetworkCapabilities caps){
                String signature=network.toString()+":"+caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                    +":"+caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
                    +":"+caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                if(signature.equals(networkSignature))return;
                networkSignature=signature;
                String type=caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":
                    (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)?"mobile":"autre");
                AgentLog.add(AgentService.this,"réseau","transport actif : "+type);
                networkChanged();
            }
        };
        try{
            if(Build.VERSION.SDK_INT>=24)connectivity.registerDefaultNetworkCallback(networkCallback);
            else connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),networkCallback);
        }
        catch(RuntimeException ignored){networkCallback=null;}
        notifications=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel running=new NotificationChannel(CHANNEL_RUNNING,
                "Connexion MCP active",NotificationManager.IMPORTANCE_LOW);
            running.setDescription("Le service réseau MCP reste actif pendant ChatGPT");
            notifications.createNotificationChannel(running);
            NotificationChannel confirmation=new NotificationChannel(CHANNEL_APPROVAL,
                "Commande MCP en attente",NotificationManager.IMPORTANCE_HIGH);
            confirmation.setDescription("Ouvrir le navigateur pour confirmer si le mode autonome est désactivé");
            notifications.createNotificationChannel(confirmation);
        }
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        startCount++;
        if(foregroundReady&&sameChannels()&&(intent==null||!ACTION_STOP.equals(intent.getAction()))){
            resumeEnabledTransports();return START_STICKY;
        }
        AgentLog.add(this,"service",foregroundReady?"actualisation des canaux MCP":"démarrage ou reprise du service MCP");
        if(intent!=null&&ACTION_STOP.equals(intent.getAction())) {
            deliberateStop=true;stopReason="arrêt demandé par le propriétaire via notification";
            cancelRecovery();
            Local2Client.get(this).disable();
            Local3Client.get(this).setEnabled(false);
            AgentLog.add(this,"service",stopReason);
            AgentClient.get(this).disable();
            if(background!=null) {
                AgentClient.get(this).removeBackgroundHandler(background);
                background.destroy();background=null;
            }
            stopForeground(true);stopSelf();
            return START_NOT_STICKY;
        }
        if(!AgentClient.get(this).isEnabled() && !Local2Client.get(this).enabled() && !Local3Client.get(this).enabled()){
            deliberateStop=true;stopReason="aucun canal MCP activé";cancelRecovery();
            stopSelf();return START_NOT_STICKY;
        }
        try {
            if(Build.VERSION.SDK_INT>=34)
                startForeground(ID_RUNNING,createOngoingNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID_RUNNING,createOngoingNotification());
        }catch(RuntimeException failure){
            stopReason="démarrage foreground refusé : "+failure.getClass().getSimpleName();
            getSharedPreferences("mcp_service_health",0).edit().putString("start_error",failure.getClass().getSimpleName()).apply();
            AgentLog.add(this,"service",stopReason);
            stopSelf();
            return START_NOT_STICKY;
        }
        foregroundReady=true;cancelRecovery();
        BackgroundWebDisplay.start(this,()->foregroundReady&&!deliberateStop&&AgentClient.get(this).isAutonomous()
            &&(AgentClient.get(this).isEnabled()||Local2Client.get(this).enabled()||Local3Client.get(this).enabled()));
        getSharedPreferences("mcp_service_health",0).edit().putString("start_error","aucun").apply();
        if(background!=null&&!AgentClient.get(this).isEnabled()){
            AgentClient.get(this).removeBackgroundHandler(background);background.destroy();background=null;
        }
        if(background==null && AgentClient.get(this).isEnabled()) {
            try {
                background=new BackgroundBrowser(this);
                AgentClient client=AgentClient.get(this);
                if(client.isAutonomous() && !client.hasOwnerBrowser())background.restore();
                AgentClient.get(this).setBackgroundHandler(background);
            }catch(RuntimeException failure) {
                AgentLog.add(this,"webview","moteur autonome indisponible : "+failure.getClass().getSimpleName());
                // Keep network connectivity even on a device missing WebView.
                background=null;
            }
        }
        if (AgentClient.get(this).isEnabled() && AgentClient.get(this).isDirectMode()) {
            if (direct == null) {
                try {
                    direct = new DirectMcpServer(this, new DirectMcpServer.Runner() {
                        @Override public boolean active() {
                            AgentClient c = AgentClient.get(AgentService.this);
                            return c.isEnabled() && c.isDirectMode();
                        }
                        @Override public JSONObject status() {
                            JSONObject state = new JSONObject();
                            try {
                                state.put("online", directRunning());
                                state.put("transport", "private-Tailscale-no-Render");
                                state.put("public_https", false);
                                state.put("cloud_chatgpt_access", false);
                                state.put("autonomous", AgentClient.get(AgentService.this).isAutonomous());
                                state.put("page", latestBackgroundUrl());
                            } catch (org.json.JSONException ignored) {}
                            return state;
                        }
                        @Override public void execute(String action, JSONObject args,
                                                      DirectMcpServer.Reply callback) {
                            AgentClient.get(AgentService.this).executeDirect(action, args, callback);
                        }
                    });
                    direct.start();
                    AgentLog.add(this,"mcp","serveur privé Tailscale sur Android démarré ; 0 appel Render");
                } catch (Exception failure) {
                    if (direct != null) direct.close();
                    direct = null;
                    AgentLog.add(this,"mcp","échec serveur direct : " + failure.getClass().getSimpleName());
                }
            }
        } else if (direct != null) {
            direct.close();
            direct = null;
        }
        if (Local2Client.get(this).enabled()) Local2Client.get(this).start();
        else Local2Client.get(this).stop();
        if (Local3Client.get(this).enabled()) Local3Client.get(this).start();
        else Local3Client.get(this).stop();
        main.removeCallbacks(maintenance);main.post(maintenance);
        AgentClient.get(this).startServiceMode(this);
        updateRelayWatchdog();
        lastRender=AgentClient.get(this).isEnabled();lastLocal=Local2Client.get(this).enabled();lastDirect=AgentClient.get(this).isDirectMode();lastThird=Local3Client.get(this).enabled();
        return START_STICKY;
    }
    private PendingIntent openBrowser(int code) {
        Intent open=new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this,code,open,PendingIntent.FLAG_UPDATE_CURRENT|
            (Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));
    }
    private Notification.Builder builder(String channel) {
        return Build.VERSION.SDK_INT>=26?
            new Notification.Builder(this,channel):new Notification.Builder(this);
    }
    private Notification createOngoingNotification() {
        Intent stop=new Intent(this,AgentService.class).setAction(ACTION_STOP);
        PendingIntent stopAction=PendingIntent.getService(this,30,stop,
            PendingIntent.FLAG_UPDATE_CURRENT|
            (Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));
        boolean auto=AgentClient.get(this).isAutonomous();
        String connection = Local3Client.get(this).enabled() ? Local3Client.get(this).status()
            : Local2Client.get(this).enabled() ? Local2Client.get(this).status()
            : AgentClient.get(this).connectionStatus();
        return builder(CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_browser)
            .setContentTitle("CHK Agent Browser — MCP actif")
            .setContentText((auto?"Autonome · ":"Confirmation · ")+connection)
            .setContentIntent(openBrowser(31))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Arrêter le MCP",stopAction)
            .build();
    }
    public void refreshNotification() {
        if(notifications!=null&&(AgentClient.get(this).isEnabled() || Local2Client.get(this).enabled() || Local3Client.get(this).enabled())) {
            notifications.notify(ID_RUNNING,createOngoingNotification());
        }
    }
    public static void refresh(Context context) {
        AgentService running=instance;
        if(running!=null)running.main.post(()->{
            if(instance!=running || !running.foregroundReady || running.deliberateStop)return;
            running.maintainSessionLock();
            running.refreshNotification();
        });
    }
    @Override public void waitingForApproval(String action) {
        if(AgentClient.get(this).isAutonomous())return;
        Notification alert=builder(CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_browser)
            .setContentTitle("Commande ChatGPT en attente")
            .setContentText("Ouvre CHK Agent Browser pour valider ou activer le mode autonome.")
            .setContentIntent(openBrowser(32)).setAutoCancel(true)
            .setPriority(Notification.PRIORITY_HIGH)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build();
        notifications.notify(ID_APPROVAL,alert);
    }
    @Override public void approvalFinished() {
        notifications.cancel(ID_APPROVAL);
    }
    private PendingIntent recoveryIntent(){
        Intent intent=new Intent(this,AgentRestartReceiver.class).setAction(AgentRestartReceiver.ACTION_RECOVER);
        return PendingIntent.getBroadcast(this,490,intent,PendingIntent.FLAG_UPDATE_CURRENT|
            (Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));
    }
    private void cancelRecovery(){
        try{((AlarmManager)getSystemService(ALARM_SERVICE)).cancel(recoveryIntent());}catch(RuntimeException ignored){}
        getSharedPreferences("mcp_service_health",0).edit().putLong("next_recovery_at",0).apply();
    }
    private void scheduleRecovery() {
        if(!AgentClient.get(this).isEnabled() && !Local2Client.get(this).enabled() && !Local3Client.get(this).enabled())return;
        try {
            AlarmManager alarms=(AlarmManager)getSystemService(ALARM_SERVICE);
            PendingIntent pending=recoveryIntent();
            android.content.SharedPreferences p=getSharedPreferences("mcp_service_health",0);
            long delay=recoveryDelay(p.getInt("rapid_stops",0));
            long next=SystemClock.elapsedRealtime()+delay;
            p.edit().putLong("next_recovery_at",System.currentTimeMillis()+delay).apply();
            if(Build.VERSION.SDK_INT>=23)alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,next,pending);
            else alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,next,pending);
        }catch(RuntimeException ignored){}
    }
    @Override public void onTaskRemoved(Intent rootIntent) {
        AgentLog.add(this,"service","tâche retirée par Android, reprise planifiée");
        super.onTaskRemoved(rootIntent);
        scheduleRecovery();
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy() {
        foregroundReady=false;
        BackgroundWebDisplay.stop();
        stopRelayWatchdog();
        android.content.SharedPreferences health=getSharedPreferences("mcp_service_health",0);
        long now=SystemClock.elapsedRealtime(),previous=health.getLong("last_destroy_elapsed",-1);
        int rapid=previous>=0&&now>=previous&&now-previous<120000L?Math.min(10,health.getInt("rapid_stops",0)+1):1;
        health.edit().putString("last_stop",stopReason).putLong("last_destroy_elapsed",now)
            .putInt("rapid_stops",deliberateStop?0:rapid).apply();
        main.removeCallbacksAndMessages(null);
        if(observingPower){
            unregisterReceiver(powerEvents);
            observingPower=false;
        }
        synchronized(this){if(sessionLock!=null&&sessionLock.isHeld())sessionLock.release();}
        if(connectivity!=null&&networkCallback!=null){
            try{connectivity.unregisterNetworkCallback(networkCallback);}catch(RuntimeException ignored){}
        }
        if (direct != null) {
            direct.close();
            direct = null;
        }
        Local2Client.get(this).stop();
        Local3Client.get(this).stop();
        AgentClient.get(this).stopServiceMode();
        if(background!=null){
            AgentClient.get(this).removeBackgroundHandler(background);
            background.destroy();background=null;
        }
        if(notifications!=null)notifications.cancel(ID_APPROVAL);
        if(!deliberateStop){
            AgentLog.add(this,"service",stopReason+" ; reprise demandée dans "+(recoveryDelay(rapid)/1000)+" s minimum");
            scheduleRecovery();
        }
        else cancelRecovery();
        if(instance==this)instance=null;
        super.onDestroy();
    }
}
