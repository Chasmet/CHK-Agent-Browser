package com.chk.agentbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;
import org.json.JSONObject;
import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Cut Vidéo intégré à CHK : découpe Media3 hors ligne, bibliothèque, planning et validation. */
@OptIn(markerClass=UnstableApi.class)
public final class CutStudioActivity extends Activity {
    private static final int PICK_VIDEO=9031;
    private static final int INK=0xffffffff, MUTED=0xffb7c0bf, PANEL=0xff252b2b;
    private final String[] networks={"YouTube","TikTok","Instagram","X"};
    private final String[] keys={"youtube","tiktok","instagram","x"};
    private LinearLayout content;
    private TextView status;
    private int tab=0;
    private int cutMode=0; // 0=rapide, 1=personnalise, 2=rogner
    private String libraryFolder="";
    private String planningPath="";
    private Uri source;
    private String sourceName="";
    private long sourceDurationMs;
    private EditText lengthInput,startInput,endInput;
    private WorkspaceStore workspace;
    private Transformer transformer;
    private File pendingTemp;
    private File outputDir;
    private String outputFolder="";
    private boolean exporting,disposed;
    private int segmentIndex;
    private final List<long[]> segments=new ArrayList<>();

    @Override public void onCreate(Bundle state){
        super.onCreate(state);setContentView(R.layout.activity_cut_studio);
        content=findViewById(R.id.cut_content);status=findViewById(R.id.cut_status);
        try{workspace=new WorkspaceStore(this);ensureFolder();}
        catch(Exception e){message("Espace CHK indisponible : "+e.getMessage());}
        findViewById(R.id.cut_back).setOnClickListener(v->finish());
        findViewById(R.id.cut_tab_export).setOnClickListener(v->render(0));
        findViewById(R.id.cut_tab_library).setOnClickListener(v->startActivity(new Intent(this,CutStudioLibraryActivity.class)));
        findViewById(R.id.cut_tab_planning).setOnClickListener(v->render(2));
        planningPath=getIntent().getStringExtra("cut_view_schedule_path");
        if(planningPath==null)planningPath="";
        render(!planningPath.isEmpty()?2:getIntent().getIntExtra("cut_tab",getIntent().hasExtra("schedule_id")?2:0));
        String target=getIntent().getStringExtra("cut_schedule_path");
        if(target!=null&&!target.isEmpty())scheduleEditor(target,null);
        requestNotificationPermission();
    }
    private void requestNotificationPermission(){
        if(android.os.Build.VERSION.SDK_INT>=33&&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=
                android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9032);
    }
    private void ensureFolder() throws Exception{
        File f=workspace.file(CutStudioStore.FOLDER);
        if(!f.exists())workspace.mkdir(CutStudioStore.FOLDER);
        else if(!f.isDirectory())throw new IllegalStateException("CutVideo n'est pas un dossier");
    }
    @Override protected void onResume(){super.onResume();if(content!=null&&!exporting&&tab!=0)render(tab);}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(null,android.graphics.Typeface.BOLD);t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(8),dp(6),dp(8),dp(6));return t;
    }
    private LinearLayout column(){
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private LinearLayout panel(){
        LinearLayout l=column();l.setPadding(dp(10),dp(10),dp(10),dp(12));
        l.setBackground(CutStudioHomeActivity.surface(PANEL,dp(12)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);
        content.addView(l,lp);return l;
    }
    private Button button(String label,LinearLayout parent,Runnable action){
        Button b=new Button(this);b.setText(label);b.setTextSize(13);b.setAllCaps(false);
        b.setTextColor(INK);b.setBackground(CutStudioHomeActivity.surface(0xff00796b,dp(9)));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(49));params.bottomMargin=dp(6);
        b.setOnClickListener(v->action.run());parent.addView(b,params);
        return b;
    }
    private EditText field(LinearLayout parent,String label,String hint,String value,boolean numeric){
        parent.addView(text(label,13,MUTED,false));
        EditText e=new EditText(this);e.setTextColor(INK);e.setHintTextColor(MUTED);
        e.setHint(hint);e.setText(value);e.setSingleLine(!label.startsWith("Description"));
        if(numeric)e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|
            android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        else e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|
            android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        parent.addView(e,new LinearLayout.LayoutParams(-1,dp(53)));return e;
    }
    private void message(String text){if(status!=null)status.setText(text);}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();message(text);}
    private void render(int which){
        tab=which;content.removeAllViews();
        int[] ids={R.id.cut_tab_export,R.id.cut_tab_library,R.id.cut_tab_planning};
        for(int i=0;i<3;i++){
            TextView v=findViewById(ids[i]);v.setTextColor(i==which?0xff00c7b0:INK);
            v.setTypeface(null,i==which?android.graphics.Typeface.BOLD:android.graphics.Typeface.NORMAL);
        }
        if(which==0)renderCut();else if(which==1)renderLibrary();else renderPlanning();
    }
    private void renderCut(){
        LinearLayout p=panel();p.addView(text("01 · Choisir une vidéo",18,INK,true));
        p.addView(text(source==null?"Aucune source sélectionnée":
            sourceName+" · "+format(sourceDurationMs),13,MUTED,false));
        if(source!=null&&!exporting){
            android.widget.VideoView preview=new android.widget.VideoView(this);
            preview.setVideoURI(source);
            preview.setMediaController(new android.widget.MediaController(this));
            p.addView(preview,new LinearLayout.LayoutParams(-1,dp(230)));
            p.addView(text("Aperçu vidéo · lecture, pause et déplacement libre",12,MUTED,false));
        }
        button("Importer depuis le téléphone",p,()->{
            if(exporting){toast("Export en cours");return;}
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*")
                .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i,PICK_VIDEO);
        });
        button("Choisir dans Fichiers CHK",p,()->chooseWorkspace(""));
        LinearLayout v=panel();v.addView(text("02 · Durée des morceaux",18,INK,true));
        LinearLayout modes=new LinearLayout(this);modes.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels={"Découpe rapide","Personnalisé","Rogner"};
        for(int m=0;m<labels.length;m++){
            final int selected=m;
            Button choice=new Button(this);choice.setText(labels[m]);choice.setTextSize(11);
            choice.setAllCaps(false);
            choice.setTextColor(cutMode==m?0xff00c7b0:INK);
            modes.addView(choice,new LinearLayout.LayoutParams(0,dp(52),1));
            choice.setOnClickListener(w->{if(!exporting){cutMode=selected;render(0);}});
        }
        v.addView(modes);
        lengthInput=field(v,"Longueur (secondes)","15 / 30 / 60 / 90","30",true);
        LinearLayout presets=new LinearLayout(this);presets.setOrientation(LinearLayout.HORIZONTAL);
        for(int seconds:new int[]{15,30,60,90}){
            Button b=new Button(this);b.setText(seconds+"s");b.setTextSize(12);b.setAllCaps(false);
            presets.addView(b,new LinearLayout.LayoutParams(0,dp(49),1));
            b.setOnClickListener(w->lengthInput.setText(String.valueOf(seconds)));
        }
        v.addView(presets);
        presets.setVisibility(cutMode==0?View.VISIBLE:View.GONE);
        lengthInput.setVisibility(cutMode==2?View.GONE:View.VISIBLE);
        startInput=field(v,"Début (secondes)","0","0",true);
        endInput=field(v,"Fin (secondes) · vide = fin de vidéo","Fin",
            sourceDurationMs>0?String.format(Locale.US,"%.2f",sourceDurationMs/1000d):"",true);
        startInput.setVisibility(cutMode==2?View.VISIBLE:View.GONE);
        endInput.setVisibility(cutMode==2?View.VISIBLE:View.GONE);
        v.addView(text("Découpe exacte via Media3. Maximum 100 morceaux par lot, durée 1 à 600 s.",12,MUTED,false));
        button(exporting?"Export en cours…":"Découper et enregistrer les MP4",v,this::startCut);
        if(exporting)button("Annuler l'export",v,this::cancelCut);
        showAutomationStatus();
        LinearLayout info=panel();info.addView(text("03 · Publier",18,INK,true));
        info.addView(text("Les morceaux arrivent dans Fichiers CHK > CutVideo. Ouvre « Mes vidéos » pour les programmer sur chaque réseau.",13,MUTED,false));
        button("Ouvrir l'éditeur vidéo avancé",info,()->
            startActivity(new Intent(this,StudioProjectsActivity.class)));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK_VIDEO||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        try{
            getContentResolver().takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }catch(SecurityException ignored){}
        setSource(uri,displayName(uri));
    }
    private String displayName(Uri uri){
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},
            null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getString(0);
        }catch(Exception ignored){}
        return "video.mp4";
    }
    private void setSource(Uri uri,String name){
        if(exporting){toast("Termine ou annule le découpage actuel");return;}
        MediaMetadataRetriever m=new MediaMetadataRetriever();
        try{
            m.setDataSource(this,uri);
            String raw=m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long duration=Long.parseLong(raw==null?"0":raw);
            if(duration<=0)throw new IllegalArgumentException("Durée inconnue");
            source=uri;sourceName=name;sourceDurationMs=duration;
            CutStudioAutomation.rememberSelected(this,uri,name);
            render(0);message("Vidéo prête : "+name);
        }catch(Exception ex){toast("Vidéo non prise en charge : "+ex.getMessage());}
        finally{try{m.release();}catch(Exception ignored){}}
    }
    private void chooseWorkspace(String folder){
        if(workspace==null)return;
        try{
            File dir=WorkspacePaths.resolve(new File(getFilesDir(),"workspace"),folder,true);
            File[] all=dir.listFiles();if(all==null)throw new IllegalStateException("Dossier illisible");
            List<File> entries=new ArrayList<>();
            for(File f:all)
                if(!f.getName().startsWith(".")&&(f.isDirectory()||(f.isFile()&&f.getName().toLowerCase(Locale.ROOT).endsWith(".mp4"))))
                    entries.add(f);
            java.util.Collections.sort(entries,(a,b)->a.isDirectory()==b.isDirectory()?
                a.getName().compareToIgnoreCase(b.getName()):(a.isDirectory()?-1:1));
            String[] names=new String[entries.size()];
            for(int i=0;i<entries.size();i++)names[i]=
                (entries.get(i).isDirectory()?"▣  ":"▶  ")+entries.get(i).getName();
            new AgentDialog.Builder(this).setTitle(folder.isEmpty()?"Fichiers CHK":folder)
                .setItems(names,(d,n)->{
                    File f=entries.get(n);String relative=folder.isEmpty()?f.getName():folder+"/"+f.getName();
                    if(f.isDirectory())chooseWorkspace(relative);
                    else try{setSource(Uri.fromFile(workspace.file(relative)),f.getName());}
                        catch(Exception e){toast(e.getMessage());}
                }).setNegativeButton("Fermer",null).show();
        }catch(Exception e){toast("Fichiers : "+e.getMessage());}
    }
    private double parse(EditText e,double fallback){
        String s=e.getText().toString().trim().replace(',','.');
        return s.isEmpty()?fallback:Double.parseDouble(s);
    }
    private void startCut(){
        if(exporting||source==null||workspace==null){toast("Choisis d'abord une vidéo");return;}
        try{
            double size=parse(lengthInput,30),start=parse(startInput,0),
                end=parse(endInput,sourceDurationMs/1000d);
            if(Double.isNaN(size)||Double.isInfinite(size)||Double.isNaN(start)||Double.isInfinite(start)||Double.isNaN(end)||Double.isInfinite(end)||
                size<1||size>600||start<0||end<=start||end*1000>sourceDurationMs+50)
                throw new IllegalArgumentException("Durée, début ou fin invalides");
            long length=Math.round(size*1000),begin=Math.round(start*1000),
                stop=Math.min(sourceDurationMs,Math.round(end*1000));
            segments.clear();
            if(cutMode==2){
                segments.add(new long[]{begin,stop});
            }else while(begin<stop){
                if(segments.size()>=100)throw new IllegalArgumentException(
                    "Plus de 100 morceaux. Augmente la durée ou réduis la plage.");
                long next=Math.min(stop,begin+length);segments.add(new long[]{begin,next});begin=next;
            }
            String folder="lot_"+new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US)
                .format(new Date())+"_"+UUID.randomUUID().toString().substring(0,6);
            outputFolder=CutStudioStore.FOLDER+"/"+folder;
            workspace.mkdir(outputFolder);
            outputDir=workspace.file(outputFolder);
            exporting=true;segmentIndex=0;message("Préparation "+segments.size()+" morceaux…");
            render(0);exportNext();
        }catch(Exception e){toast("Découpe impossible : "+e.getMessage());}
    }
    private void exportNext(){
        if(!exporting||disposed)return;
        if(segmentIndex>=segments.size()){
            exporting=false;transformer=null;pendingTemp=null;
            message(segments.size()+" morceaux créés dans "+outputFolder);
            libraryFolder=outputFolder;
            startActivity(new Intent(this,CutStudioLibraryActivity.class));return;
        }
        long[] times=segments.get(segmentIndex);
        String base=sourceName.replaceAll("\\.[^.]+$","").replaceAll("[^A-Za-z0-9_-]","_");
        if(base.isEmpty())base="clip";
        if(base.length()>36)base=base.substring(0,36);
        String name=String.format(Locale.US,"%s_%02d.mp4",base,segmentIndex+1);
        File dest=new File(outputDir,name);
        pendingTemp=new File(outputDir,"temp_"+UUID.randomUUID()+".mp4");
        try{
            MediaItem media=new MediaItem.Builder().setUri(source)
                .setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(times[0]).setEndPositionMs(times[1]).build()).build();
            EditedMediaItem edited=new EditedMediaItem.Builder(media).build();
            File temporary=pendingTemp;
            transformer=new Transformer.Builder(this).addListener(new Transformer.Listener(){
                @Override public void onCompleted(Composition c,ExportResult r){
                    if(!exporting||disposed)return;
                    transformer=null;
                    if(dest.exists()||!temporary.renameTo(dest)){
                        temporary.delete();failCut("Enregistrement de "+name+" impossible");return;
                    }
                    pendingTemp=null;segmentIndex++;
                    message("Morceau "+segmentIndex+"/"+segments.size()+" exporté");
                    exportNext();
                }
                @Override public void onError(Composition c,ExportResult r,ExportException ex){
                    failCut("Codec/export : "+ex.getMessage());
                }
            }).build();
            message("Export "+(segmentIndex+1)+"/"+segments.size()+" · "+
                format(times[0])+" → "+format(times[1]));
            transformer.start(edited,temporary.getAbsolutePath());
        }catch(Exception ex){failCut(ex.getMessage());}
    }
    private void failCut(String error){
        if(transformer!=null){transformer.cancel();transformer=null;}
        if(pendingTemp!=null){pendingTemp.delete();pendingTemp=null;}
        exporting=false;toast("Export arrêté : "+error+". Les morceaux terminés sont conservés.");
        render(1);
    }
    private void cancelCut(){
        if(!exporting)return;
        if(transformer!=null){transformer.cancel();transformer=null;}
        if(pendingTemp!=null){pendingTemp.delete();pendingTemp=null;}
        exporting=false;toast("Export annulé ; morceaux terminés conservés");render(1);
    }
    private void showAutomationStatus(){
        LinearLayout p=panel();
        p.addView(text("Commande ChatGPT · Découpe automatique",16,INK,true));
        p.addView(text("L'agent utilise les MP4 de Fichiers CHK, sans modifier l'application Cut Vidéo indépendante.",12,MUTED,false));
        try {
            JSONObject job=new JSONObject(CutStudioAutomation.statusText(this));
            String state=job.optString("state","idle");
            if(!"idle".equals(state)&&!state.isEmpty()){
                p.addView(text(state+" · "+job.optInt("completed")+"/"+job.optInt("total")
                    +" morceaux",14,0xff00c7b0,true));
                if(job.has("output_folder"))
                    p.addView(text(job.optString("output_folder"),12,MUTED,false));
                if(job.has("error"))p.addView(text(job.optString("error"),12,0xffef9a9a,false));
                button("Actualiser le suivi",p,()->render(0));
            } else p.addView(text("Aucune découpe distante en cours",12,MUTED,false));
        }catch(Exception e){p.addView(text("État de découpe indisponible",12,MUTED,false));}
    }

    private void renderLibrary(){
        LinearLayout head=panel();
        head.addView(text(libraryFolder.isEmpty()?"Mes vidéos · Dossiers":
            "Mes vidéos · "+libraryFolder.substring(libraryFolder.lastIndexOf('/')+1),18,INK,true));
        head.addView(text("Importations et découpes locales. Les sources sont conservées.",12,MUTED,false));
        try{
            ensureFolder();
            if(libraryFolder.isEmpty()){
                File root=workspace.file(CutStudioStore.FOLDER);
                File[] folders=root.listFiles();
                int total=0;
                if(folders!=null){
                    java.util.Arrays.sort(folders,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
                    for(File folder:folders){
                        if(!folder.isDirectory()||folder.getName().startsWith("."))continue;
                        File[] files=folder.listFiles();
                        int number=0;
                        if(files!=null)for(File mp4:files)
                            if(mp4.isFile()&&mp4.getName().toLowerCase(Locale.ROOT).endsWith(".mp4")
                                    &&!mp4.getName().startsWith("temp_"))number++;
                        if(number==0)continue;
                        total+=number;
                        LinearLayout card=panel();
                        card.addView(text("▣ "+folder.getName(),16,INK,true));
                        card.addView(text(number+" morceaux · "+new Date(folder.lastModified()),12,MUTED,false));
                        String selected=CutStudioStore.FOLDER+"/"+folder.getName();
                        button("Ouvrir le dossier",card,()->{libraryFolder=selected;render(1);});
                    }
                }
                head.addView(text(total==0?"Aucun morceau découpé":total+" morceaux disponibles",
                    13,0xff00c7b0,true));
            }else{
                String open=libraryFolder;
                button("← Tous les dossiers",head,()->{libraryFolder="";render(1);});
                File folder=workspace.file(open);
                if(!folder.isDirectory())throw new java.io.IOException("Dossier introuvable");
                File[] files=folder.listFiles();
                int count=0;
                if(files!=null){
                    java.util.Arrays.sort(files,(a,b)->a.getName().compareToIgnoreCase(b.getName()));
                    for(File file:files){
                        if(!file.isFile()||!file.getName().toLowerCase(Locale.ROOT).endsWith(".mp4")
                                ||file.getName().startsWith("temp_"))continue;
                        count++;
                        String path=open+"/"+file.getName();
                        LinearLayout card=panel();
                        card.addView(text("▶ "+file.getName(),14,INK,true));
                        card.addView(text((file.length()/1024/1024)+" Mo",12,MUTED,false));
                        button("Lire le morceau",card,()->startActivity(
                            new Intent(this,MediaPreviewActivity.class).putExtra("path",path)));
                        button("Planifier la publication",card,()->scheduleEditor(path,null));
                        button("Partager le MP4",card,()->shareVideo(path));
                    }
                }
                head.addView(text(count+" vidéos dans ce dossier",13,0xff00c7b0,true));
            }
        }catch(Exception e){toast("Bibliothèque indisponible : "+e.getMessage());}
    }
    private void shareVideo(String path){
        try{
            Uri uri=workspace.uri(path);
            Intent share=new Intent(Intent.ACTION_SEND).setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM,uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(ClipData.newUri(getContentResolver(),"Vidéo Cut",uri));
            startActivity(Intent.createChooser(share,"Partager le fichier vidéo"));
        }catch(Exception e){toast("Partage : "+e.getMessage());}
    }
    private String format(long ms){
        long sec=ms/1000;return String.format(Locale.FRANCE,"%02d:%02d",sec/60,sec%60);
    }
    private void renderPlanning(){
        LinearLayout head=panel();head.addView(text(
            planningPath.isEmpty()?"Planning de publication":
                "Planifier · "+new File(planningPath).getName(),18,INK,true));
        head.addView(text("Rappels Android locaux. Les plateformes doivent confirmer l'envoi. X : publication manuelle, sans programmation native dans ce module.",12,MUTED,false));
        List<JSONObject> entries=CutStudioStore.list(this);
        if(!planningPath.isEmpty()){
            List<JSONObject> filtered=new ArrayList<>();
            for(JSONObject item:entries)
                if(planningPath.equals(item.optString("path")))filtered.add(item);
            entries=filtered;
            String selected=planningPath;
            button("＋ AJOUTER UNE PROGRAMMATION",head,()->scheduleEditor(selected,null));
        }
        head.addView(text(entries.size()+" fiches de publication enregistrées",13,0xff00c7b0,true));
        for(JSONObject j:entries){
            LinearLayout p=panel();
            long at=j.optLong("at");boolean done=j.optBoolean("published");
            boolean manualX="x".equals(j.optString("platform"));
            String state=done?"Publié (confirmé manuellement)":manualX
                ?"Prêt à publier sur X (sans programmation)"
                :at<=System.currentTimeMillis()?"À publier":"Programmé (rappel local)";
            p.addView(text(j.optString("platform").toUpperCase(Locale.ROOT)+
                " · "+j.optString("account"),14,0xff00c7b0,true));
            p.addView(text(j.optString("title"),15,INK,true));
            if(!manualX)p.addView(text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM,
                DateFormat.SHORT,Locale.FRANCE).format(new Date(at)),13,MUTED,false));
            p.addView(text(state+" · "+j.optString("path"),12,MUTED,false));
            p.addView(text(CutStudioStore.text(j),13,INK,false));
            button("PUBLIER · partager MP4 et métadonnées",p,
                ()->CutPublicationShare.publish(this,workspace,j));
            button("Copier les métadonnées",p,()->{
                ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if(clipboard!=null)clipboard.setPrimaryClip(
                    ClipData.newPlainText("Métadonnées Cut",CutStudioStore.text(j)));
                toast("Titre, description et hashtags copiés");
            });
            button("Ouvrir via le navigateur (alternative)",p,()->openPlatform(j));
            button("Modifier",p,()->scheduleEditor(j.optString("path"),j));
            button("Dupliquer",p,()->scheduleEditor(j.optString("path"),copyForDuplicate(j)));
            button(done?"Annuler la validation":"Valider : publié",p,()->{
                if(done){
                    try{CutStudioStore.published(this,j.optString("id"),false);render(2);}
                    catch(Exception e){toast(e.getMessage());}
                    return;
                }
                new AgentDialog.Builder(this).setTitle("Confirmer la publication")
                    .setMessage("As-tu vérifié que la vidéo est réellement publiée sur "
                        +j.optString("platform").toUpperCase(Locale.ROOT)
                        +" ? Une fiche locale ne prouve pas la publication.")
                    .setNegativeButton("Pas encore",null)
                    .setPositiveButton("Oui, publiée",(d,w)->{
                        try{CutStudioStore.published(this,j.optString("id"),true);render(2);}
                        catch(Exception e){toast(e.getMessage());}
                    }).show();
            });
            button(manualX?"Supprimer la fiche X":"Supprimer la programmation",p,()->new AgentDialog.Builder(this)
                .setTitle(manualX?"Supprimer le brouillon X ?":"Supprimer le rappel ?").setMessage("Le fichier MP4 sera conservé.")
                .setNegativeButton("Annuler",null).setPositiveButton("Supprimer",(d,n)->{
                    try{CutStudioStore.remove(this,j.optString("id"));render(2);}
                    catch(Exception e){toast(e.getMessage());}
                }).show());
        }
    }
    private JSONObject copyForDuplicate(JSONObject item){
        try{
            JSONObject clone=new JSONObject(item.toString());clone.remove("id");
            clone.put("published",false);
            clone.put("at","x".equals(item.optString("platform"))?0L:
                Math.max(System.currentTimeMillis()+3600000L,item.optLong("at")+86400000L));
            return clone;
        }catch(Exception ignored){return null;}
    }
    private Spinner spinner(LinearLayout p,String label,String[] values,int selected){
        p.addView(text(label,13,MUTED,false));
        Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(
            this,android.R.layout.simple_spinner_dropdown_item,values);
        s.setAdapter(a);s.setSelection(Math.max(0,selected));p.addView(s);return s;
    }
    private void scheduleEditor(String path,JSONObject existing){
        if(workspace==null)return;
        final LinearLayout form=column();form.setPadding(dp(16),dp(10),dp(16),dp(8));
        TextView file=text(path,12,MUTED,false);form.addView(file);
        Spinner network=spinner(form,"Plateforme",networks,networkIndex(
            existing==null?"youtube":existing.optString("platform")));
        Spinner account=spinner(form,"Compte",new String[]{"CHKNOIRSHADOW","QG"},
            existing!=null&&"qg".equals(existing.optString("account"))?1:0);
        Spinner visibility=spinner(form,"Visibilité",new String[]{"Publique","Non répertoriée","Privée"},
            existing==null?0:visibilityIndex(existing.optString("visibility")));
        String fallback=new File(path).getName().replace(".mp4","").replace('_',' ');
        String suggested=fallback.length()>45?fallback.substring(0,45):fallback;
        JSONObject initialMeta=null;
        if(existing==null)try{
            initialMeta=CutShareMetadata.forVideo(workspace,path,"youtube");
        }catch(Exception ignored){}
        EditText title=field(form,"Titre","Titre",existing==null?
            (initialMeta==null?suggested:initialMeta.optString("title",suggested)):
            existing.optString("title"),false);
        EditText description=field(form,"Description","Description",
            existing==null?(initialMeta==null?"":initialMeta.optString("description")):
                existing.optString("description"),false);
        EditText hashtags=field(form,"Hashtags · maximum 5","#video #shorts",
            existing==null?(initialMeta==null?"#video #shorts":initialMeta.optString("hashtags")):
                existing.optString("hashtags"),false);
        button("Charger les métadonnées du réseau choisi",form,()->{
            try{
                JSONObject meta=CutShareMetadata.forVideo(workspace,path,keys[network.getSelectedItemPosition()]);
                title.setText(meta.getString("title"));
                description.setText(meta.getString("description"));
                hashtags.setText(meta.getString("hashtags"));
                toast("Métadonnées chargées pour "+network.getSelectedItem());
            }catch(Exception ex){toast("Pas de métadonnées disponibles : "+ex.getMessage());}
        });
        button("Coller un bloc de métadonnées ChatGPT",form,()->{
            ClipboardManager manager=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(manager==null||!manager.hasPrimaryClip()||manager.getPrimaryClip()==null)return;
            CharSequence raw=manager.getPrimaryClip().getItemAt(0).coerceToText(this);
            if(raw==null||raw.length()==0)return;
            String[] lines=raw.toString().trim().split("\\n");
            StringBuilder body=new StringBuilder(),tags=new StringBuilder();
            boolean hasTitle=false;
            for(String line:lines){
                String v=line.trim().replaceFirst("(?i)^(titre|description|hashtags?)\\s*:\\s*","");
                if(v.isEmpty())continue;
                if(v.startsWith("#")){if(tags.length()>0)tags.append(" ");tags.append(v);}
                else if(!hasTitle){title.setText(v);hasTitle=true;}
                else{if(body.length()>0)body.append(" ");body.append(v);}
            }
            description.setText(body.toString());hashtags.setText(tags.toString());
            toast("Métadonnées collées : vérifier avant de programmer");
        });
        Calendar selected=Calendar.getInstance();
        selected.setTimeInMillis(existing!=null&&existing.optLong("at",0)>System.currentTimeMillis()
            ?existing.optLong("at"):System.currentTimeMillis()+86400000L);
        Button date=button("Date : "+android.text.format.DateFormat.getDateFormat(this).format(selected.getTime()),
            form,()->{});
        Button time=button("Heure : "+android.text.format.DateFormat.getTimeFormat(this).format(selected.getTime()),
            form,()->{});
        date.setOnClickListener(v->AgentDialog.watch(new DatePickerDialog(this,(picker,y,m,d)->{
            selected.set(y,m,d);date.setText("Date : "+
                android.text.format.DateFormat.getDateFormat(this).format(selected.getTime()));
        },selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),
            selected.get(Calendar.DAY_OF_MONTH))).show());
        time.setOnClickListener(v->AgentDialog.watch(new TimePickerDialog(this,(picker,h,m)->{
            selected.set(Calendar.HOUR_OF_DAY,h);selected.set(Calendar.MINUTE,m);
            time.setText("Heure : "+
                android.text.format.DateFormat.getTimeFormat(this).format(selected.getTime()));
        },selected.get(Calendar.HOUR_OF_DAY),selected.get(Calendar.MINUTE),true)).show());
        network.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                boolean manualX=position==3;
                date.setVisibility(manualX?View.GONE:View.VISIBLE);
                time.setVisibility(manualX?View.GONE:View.VISIBLE);
                if(position>=2&&account.getSelectedItemPosition()==1)account.setSelection(0);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        form.addView(text("YouTube, TikTok et Instagram : rappel local. X : publication immédiate, sans date ni programmation.",12,MUTED,false));
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog=new AgentDialog.Builder(this)
            .setTitle(existing!=null&&existing.has("id")?"Modifier le planning":"Nouvelle programmation")
            .setView(scroll).setNegativeButton("Annuler",null).setPositiveButton("Enregistrer",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                JSONObject row=new JSONObject().put("path",path)
                    .put("platform",keys[network.getSelectedItemPosition()])
                    .put("account",account.getSelectedItemPosition()==0?"chknoirshadow":"qg")
                    .put("visibility",new String[]{"public","unlisted","private"}[visibility.getSelectedItemPosition()])
                    .put("title",title.getText().toString().trim())
                    .put("description",description.getText().toString().trim())
                    .put("hashtags",hashtags.getText().toString().trim())
                    .put("at",network.getSelectedItemPosition()==3?0L:selected.getTimeInMillis())
                    .put("published",existing!=null&&existing.has("id")&&existing.optBoolean("published"));
                if(existing!=null&&existing.has("id"))row.put("id",existing.getString("id"));
                CutStudioStore.save(this,row);dialog.dismiss();render(2);
                toast(network.getSelectedItemPosition()==3
                    ?"Fiche X prête. Publie sur X puis confirme.":
                    "Rappel local enregistré. Vérifie ensuite la plateforme.");
            }catch(Exception ex){toast("Programmation : "+ex.getMessage());}
        }));
        dialog.show();
    }
    private int networkIndex(String v){
        for(int i=0;i<keys.length;i++)if(keys[i].equals(v))return i;
        return 0;
    }
    private int visibilityIndex(String v){return "private".equals(v)?2:"unlisted".equals(v)?1:0;}
    private void openPlatform(JSONObject item){
        String network=item.optString("platform");
        String url;
        switch(network){
            case "youtube":url="https://studio.youtube.com/";break;
            case "tiktok":url="https://www.tiktok.com/upload";break;
            case "instagram":url="https://www.instagram.com/";break;
            default:url="https://x.com/compose/post";
        }
        String text=CutStudioStore.text(item);
        ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(
            ClipData.newPlainText("Métadonnées Cut Vidéo",text));
        try{
            startActivity(new Intent(this,MainActivity.class)
                .putExtra("cutstudio_url",url));
            toast("Métadonnées copiées. Sélectionne le MP4 dans la page du réseau et vérifie la publication.");
        }catch(Exception e){toast("Ouverture du réseau : "+e.getMessage());}
    }
    @Override protected void onDestroy(){
        disposed=true;if(exporting){
            if(transformer!=null)transformer.cancel();
            if(pendingTemp!=null)pendingTemp.delete();
        }
        super.onDestroy();
    }
}
