package com.chk.agentbrowser;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.provider.Settings;
import android.widget.Switch;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import org.json.JSONObject;
import android.os.Handler;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;

/** In-app updater and background agent controls. No GitHub website required. */
public final class SettingsActivity extends Activity {
    private static final int NOTIFICATION_PERMISSION_CODE = 735;
    private UpdateManager updates;
    private AgentClient agent;
    private TextView status, localAiStatus;
    private Button check, install, aiDownload, aiDelete;
    private boolean askedToInstall, awaitingInstallPermission;
    private long validatedDownloadId=Long.MIN_VALUE;
    private Switch autonomousMode, previewMode, aiSwitch;
    private android.widget.ScrollView settingsGeneralScroll, settingsAiScroll;
    private Button settingsTabGeneral, settingsTabAi;
    private boolean showingAiTab;
    private SettingsChannels channels;
    private final Handler refresh = new Handler();
    private final Runnable statusTick = new Runnable() {
        @Override public void run() {
            if (showingAiTab) showAi();
            else {
                showMcp();
                showDownloadProgress();
            }
            refresh.postDelayed(this, 2000L);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        if (state != null) awaitingInstallPermission = state.getBoolean("awaiting_install_permission", false);
        updates = new UpdateManager(this);
        agent = AgentClient.get(this);
        settingsGeneralScroll = findViewById(R.id.settings_general_scroll);
        settingsAiScroll = findViewById(R.id.settings_ai_scroll);
        settingsTabGeneral = findViewById(R.id.settings_tab_general);
        settingsTabAi = findViewById(R.id.settings_tab_ai);
        settingsTabGeneral.setOnClickListener(v -> showSettingsTab(false));
        settingsTabAi.setOnClickListener(v -> showSettingsTab(true));
        findViewById(R.id.settings_back).setOnClickListener(v -> finish());
        channels = new SettingsChannels(this, state, this::requestNotificationsIfNeeded);
        bindAi();
        bindGeneral();
        showSettingsTab(state != null && state.getBoolean("settings_ai_tab", false));
        showInstall();
    }

    private void bindAi() {
        LocalAiController localAi = LocalAiController.get(this);
        localAiStatus = findViewById(R.id.ai_status);
        aiSwitch = findViewById(R.id.local_ai_toggle);
        aiSwitch.setChecked(localAi.enabled());
        aiSwitch.setOnCheckedChangeListener((b, on) -> {
            if (on != localAi.enabled()) localAi.setEnabled(on);
            showAi();
        });
        aiDownload = findViewById(R.id.ai_download);
        aiDelete = findViewById(R.id.ai_delete);
        aiDownload.setOnClickListener(v->{
            if(!localAi.enabled()||!LocalAiController.nativeAvailable()){
                Toast.makeText(this,"Active l'IA et vérifie la disponibilité du moteur natif.",Toast.LENGTH_LONG).show();return;
            }
            new AgentDialog.Builder(this).setTitle("Installer le modèle open source ?")
                .setMessage("Télécharger environ 105 Mo depuis Hugging Face, avec contrôle SHA-256. "
                    +"Aucune page CHK n'est envoyée à ce service.")
                .setNegativeButton("Annuler",null)
                .setPositiveButton("Télécharger",(d,w)->{
                    boolean started=localAi.install((ok,message)->{
                        if(!isFinishing()&&!isDestroyed())
                            Toast.makeText(this,message,Toast.LENGTH_LONG).show();
                    });
                    Toast.makeText(this,started?"Téléchargement lancé":"Déjà installé ou téléchargement en cours",Toast.LENGTH_LONG).show();
                }).show();
        });
        aiDelete.setOnClickListener(v->new AgentDialog.Builder(this)
            .setTitle("Supprimer le modèle ?")
            .setMessage("Les fichiers, notes et données CHK ne seront pas supprimés.")
            .setNegativeButton("Annuler",null)
            .setPositiveButton("Supprimer", (d, w) -> localAi.deleteModel((ok, message) -> {
                if (isFinishing() || isDestroyed()) return;
                showAi();
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            })).show());
    }

    private void showAi() {
        LocalAiController ai = LocalAiController.get(this);
        org.json.JSONObject info = ai.status();
        boolean installed = info.optBoolean("model_installed");
        boolean available = info.optBoolean("native_available");
        aiSwitch.setChecked(ai.enabled());
        String message;
        if (!available) message = "Moteur indisponible sur cet appareil.";
        else if (info.optBoolean("download_in_progress"))
            message = "Téléchargement · " + (info.optLong("downloaded_bytes") / 1048576) + " Mo reçus";
        else if (info.optBoolean("inference_in_progress")) message = "Réponse en cours de génération…";
        else if (!installed) message = ai.enabled() ? "Modèle à télécharger" : "Active l’IA locale pour télécharger le modèle.";
        else message = ai.enabled() ? "Modèle installé et prêt" : "Modèle installé · IA désactivée";
        if (!info.optString("last_error").isEmpty()) message += "\n" + info.optString("last_error");
        if (!android.text.TextUtils.equals(message, localAiStatus.getText())) localAiStatus.setText(message);
        aiDownload.setVisibility(available && ai.enabled() && !installed && !ai.busy() ? View.VISIBLE : View.GONE);
        aiDelete.setVisibility(ai.modelFile().isFile() && !ai.busy() ? View.VISIBLE : View.GONE);
    }

    private void bindGeneral() {
        findViewById(R.id.external_folders).setOnClickListener(v ->
            startActivity(new Intent(this, ExternalFilesActivity.class)));
        findViewById(R.id.publications).setOnClickListener(v -> showPublicationJobs());
        View nativeAndroid = findViewById(R.id.settings_native_android);
        if (getResources().getBoolean(R.bool.chk_native_display_supported)) {
            nativeAndroid.setVisibility(View.VISIBLE);
            nativeAndroid.setOnClickListener(v ->
                startActivity(new Intent(this, NativeAndroidActivity.class)));
        }
        findViewById(R.id.notification_settings).setOnClickListener(v ->
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        Switch eco = findViewById(R.id.eco_mode);
        eco.setChecked(agent.isEcoMode());
        eco.setOnCheckedChangeListener((button, on) -> {
            agent.setEcoMode(on);
            AgentService.refresh(this);
            showBattery();
        });
        Switch autoUpdate = findViewById(R.id.auto_update);
        android.content.SharedPreferences monitor = getSharedPreferences("update_monitor", MODE_PRIVATE);
        autoUpdate.setChecked(monitor.getBoolean("enabled", true));
        autoUpdate.setOnCheckedChangeListener((b, on) -> monitor.edit().putBoolean("enabled", on).apply());
        autonomousMode=findViewById(R.id.autonomous_mode);
        previewMode=findViewById(R.id.preview_mode);
        autonomousMode.setChecked(agent.isAutonomous());
        previewMode.setChecked(agent.isPreviewAllowed());
        autonomousMode.setOnCheckedChangeListener((button,enabled)->{
            if(!enabled){
                agent.setAutonomous(false);
                AgentService.refresh(this);
                showMcp();
                return;
            }
            new AgentDialog.Builder(this)
                .setTitle("Autoriser le mode autonome ?")
                .setMessage("ChatGPT pourra ouvrir des sites, lire des pages, cliquer et remplir des formulaires sans validation à chaque étape, même quand tu utilises une autre application. Cela inclut potentiellement des actions sensibles sur des comptes connectés. N'active ce mode que si tu fais confiance au plugin MCP et à ses commandes. Tu pourras le désactiver à tout moment.")
                .setNegativeButton("Annuler",(dialog,which)->autonomousMode.setChecked(false))
                .setPositiveButton("Activer le mode autonome",(dialog,which)->{
                    agent.setAutonomous(true);
                    AgentService.ensureRunning(this);
                    AgentService.refresh(this);
                    showMcp();
                })
                .setOnCancelListener(dialog->autonomousMode.setChecked(false))
                .show();
        });
        previewMode.setOnCheckedChangeListener((button,enabled)->{
            agent.setPreviewAllowed(enabled);
            showMcp();
        });
        findViewById(R.id.battery_settings).setOnClickListener(v->{
            try {
                PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
                if(Build.VERSION.SDK_INT>=23&&!power.isIgnoringBatteryOptimizations(getPackageName()))
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:"+getPackageName())));
                else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:"+getPackageName())));
            }catch(Exception e){
                Toast.makeText(this,"Ouvre Paramètres Android > Applications > Batterie > CHK Agent Browser",Toast.LENGTH_LONG).show();
            }
        });
        status = findViewById(R.id.update_status);
        check = findViewById(R.id.check_update);
        install = findViewById(R.id.install_update);
        check.setOnClickListener(v->checkUpdate());
        install.setOnClickListener(v->confirmInstall());
        findViewById(R.id.clear_history).setOnClickListener(v->
            new AgentDialog.Builder(this)
                .setTitle("Effacer l'historique ?")
                .setMessage("Les favoris et les cookies seront conservés.")
                .setNegativeButton("Annuler",null)
                .setPositiveButton("Effacer",(dialog,which)->{
                    new BrowserStore(this).clearHistory();
                    Toast.makeText(this,"Historique effacé",Toast.LENGTH_SHORT).show();
                }).show());
        String version = BuildConfig.VERSION_NAME;
        ((TextView) findViewById(R.id.version)).setText("v" + version);
        long lastCheck = monitor.getLong("last_check", 0);
        status.setText(lastCheck > 0 ? "Dernière vérification · "
            + android.text.format.DateUtils.formatDateTime(this, lastCheck,
                android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_TIME)
            : "Version installée · " + version);
    }

    private void showPublicationJobs(){
        try{
            org.json.JSONArray items=PublicationJobs.command(this,"publication_list",new org.json.JSONObject())
                .getJSONArray("items");
            if(items.length()==0){
                new AgentDialog.Builder(this).setTitle("Publications CHK")
                    .setMessage("Aucune campagne enregistrée. Les agents peuvent préparer une publication avec publication_prepare via les tâches MCP.")
                    .setPositiveButton("Fermer",null).show();
                return;
            }
            String[] labels=new String[items.length()];
            for(int i=0;i<items.length();i++){
                org.json.JSONObject item=items.getJSONObject(i);
                labels[i]=item.optString("platform").toUpperCase(java.util.Locale.ROOT)+" · "
                    +item.optString("status")+"\n"+item.optString("title");
            }
            new AgentDialog.Builder(this).setTitle("Campagnes CHK · "+items.length())
                .setItems(labels,(dialog,index)->{
                    try{
                        String id=items.getJSONObject(index).getString("id");
                        org.json.JSONObject detail=PublicationJobs.command(this,"publication_status",
                            new org.json.JSONObject().put("id",id));
                        String summary="Plateforme : "+detail.optString("platform")
                            +"\nCompte : "+detail.optString("account")
                            +"\nÉtat : "+detail.optString("status")
                            +"\nProgrammation : "+detail.optString("schedule_at","immédiate")
                            +"\nConfirmation du navigateur : "+detail.optBoolean("remote_verified")
                            +"\n\n"+detail.optString("next",detail.optString("proof_message"));
                        new AgentDialog.Builder(this).setTitle(detail.optString("title","Publication"))
                            .setMessage(summary).setPositiveButton("OK",null).show();
                    }catch(Exception error){Toast.makeText(this,"Journal Publication illisible.",Toast.LENGTH_LONG).show();}
                }).setNegativeButton("Fermer",null).show();
        }catch(Exception error){Toast.makeText(this,"Historique Publications indisponible.",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putBoolean("awaiting_install_permission",awaitingInstallPermission);
        out.putBoolean("settings_ai_tab",showingAiTab);
        channels.save(out);
    }
    private void showSettingsTab(boolean ai) {
        showingAiTab=ai;
        settingsGeneralScroll.setVisibility(ai?View.GONE:View.VISIBLE);
        settingsAiScroll.setVisibility(ai?View.VISIBLE:View.GONE);
        settingsTabGeneral.setSelected(!ai);
        settingsTabAi.setSelected(ai);
        if (ai) showAi();
        else showMcp();
    }

    @Override protected void onPause() {
        refresh.removeCallbacks(statusTick);
        super.onPause();
    }

    private void showMcp() {
        channels.refresh();
        showBattery();
        boolean missing = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
        boolean any = agent.isEnabled() || Local2Client.get(this).enabled() || Local3Client.get(this).enabled();
        findViewById(R.id.notification_settings).setVisibility(any && missing ? View.VISIBLE : View.GONE);
    }

    private void showBattery() {
        TextView battery = findViewById(R.id.battery_status);
        JSONObject state = AgentService.state(this);
        boolean restricted = state.optBoolean("background_restricted");
        boolean exempt = state.optBoolean("battery_exempt");
        boolean running = state.optBoolean("foreground");
        String service = !running ? "Service MCP arrêté" : !agent.isAutonomous()
            ? "Mode manuel · les commandes demandent ton accord"
            : agent.isEcoMode() ? "Veille économique · réponse parfois différée"
            : "Mode autonome · priorité à la réactivité";
        String system = restricted ? "Android limite CHK en arrière-plan. Vérifie la batterie de l’application."
            : !exempt ? "Android peut suspendre le réseau en veille. Ouvre les réglages de batterie pour autoriser CHK."
            : state.optBoolean("power_save") ? "Économiseur de batterie du téléphone actif"
            : "Optimisation de batterie désactivée pour CHK";
        battery.setTextColor(getColor(running && !restricted && exempt && !state.optBoolean("power_save")
            ? R.color.settings_mint : R.color.settings_amber));
        String label = service + "\n" + system;
        if (running) label += "\nCommandes reçues écran éteint depuis le démarrage du service · "
            + state.optInt("screen_off_commands");
        if (!label.contentEquals(battery.getText())) battery.setText(label);
    }

    private void requestNotificationsIfNeeded() {
        if(Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("notification_asked",false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notification_asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATION_PERMISSION_CODE);
        }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==NOTIFICATION_PERMISSION_CODE)showMcp();
    }
    private void checkUpdate() {
        check.setEnabled(false);
        status.setText("Recherche d'une nouvelle version signée…");
        updates.check((message,release)->{
            if(isFinishing()||isDestroyed())return;
            check.setEnabled(true);
            status.setText(message);
            if(release!=null) {
                new AgentDialog.Builder(this)
                    .setTitle("CHK Agent Browser "+release.version)
                    .setMessage("Télécharger la mise à jour sur ce téléphone ? L'installation garde les données avec la signature Android d'origine.")
                    .setNegativeButton("Plus tard",null)
                    .setPositiveButton("Télécharger",(dialog,which)->{
                        try {
                            updates.download(release);
                            status.setText("Téléchargement en cours. Une notification proposera l'installation ici, sans passer par GitHub.");
                            requestNotificationsIfNeeded();
                        }catch(Exception e) {
                            status.setText("Échec du téléchargement : "+e.getMessage());
                        }
                    }).show();
            }
        });
    }
    private void showDownloadProgress(){
        if(!check.isEnabled())return;
        String message=updates.downloadProgress();
        if(message==null)return;
        if(message.equals("ready")){if(install.getVisibility()!=View.VISIBLE)showInstall();}
        else status.setText(message);
    }
    private void showInstall() {
        long id=updates.downloadId();
        if(id==validatedDownloadId)return;
        // DownloadManager status is cheap; certificate parsing runs outside the UI.
        if(!"ready".equals(updates.downloadProgress())){install.setVisibility(View.GONE);return;}
        validatedDownloadId=id;install.setVisibility(View.GONE);
        updates.checkCompletedApk(ready->{
            if(isFinishing()||isDestroyed()||id!=updates.downloadId())return;
            install.setVisibility(ready==null?View.GONE:View.VISIBLE);
            status.setText(ready==null?"APK déjà installé ou incompatible. Vérifie les mises à jour pour réessayer.":
                "Mise à jour vérifiée. Appuie sur Installer puis confirme dans Android.");
        });
    }
    private void confirmInstall() {
        if(updates.completedApk()==null) {
            status.setText("Pas de mise à jour compatible téléchargée.");
            return;
        }
        new AgentDialog.Builder(this)
            .setTitle("Installer la mise à jour ?")
            .setMessage("L'application sera mise à jour directement sur ce téléphone. Favoris, historique et connexion MCP resteront enregistrés.")
            .setNegativeButton("Annuler",null)
            .setPositiveButton("Installer",(dialog,which)->installReady())
            .show();
    }
    private void installReady() {
        File apk=updates.completedApk();
        if(apk==null) {
            status.setText("APK indisponible ou signature incompatible.");
            showInstall();return;
        }
        try {
            if(!updates.install(apk)) {
                awaitingInstallPermission=true;
                status.setText("Autorise l'installation depuis CHK Agent Browser dans les réglages Android, puis reviens.");
            }else {
                awaitingInstallPermission=false;
                status.setText("Installateur Android ouvert : valide la mise à jour sans désinstaller l'application.");
            }
        }catch(Exception e) {
            status.setText("Installation impossible : "+e.getMessage());
        }
    }
    private void handleInstallationNotification() {
        if(askedToInstall)return;
        Intent launch=getIntent();
        if(launch!=null && UpdateManager.ACTION_INSTALL_READY.equals(launch.getAction())) {
            askedToInstall=true;
            launch.setAction(null);
            confirmInstall();
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        askedToInstall=false;
        handleInstallationNotification();
    }
    @Override public void onResume() {
        super.onResume();
        refresh.removeCallbacks(statusTick);refresh.post(statusTick);
        if(agent!=null && (agent.isEnabled() || Local2Client.get(this).enabled() || Local3Client.get(this).enabled())) {
            AgentService.ensureRunning(this);
            requestNotificationsIfNeeded();
            showMcp();
        }
        if(updates!=null) {
            showInstall();
            if(awaitingInstallPermission &&
               (Build.VERSION.SDK_INT<26 || getPackageManager().canRequestPackageInstalls())) {
                awaitingInstallPermission=false;
                installReady();
            } else {
                handleInstallationNotification();
            }
        }
    }
}
