package com.chk.agentbrowser;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.URLUtil;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Activity-owned view over the durable Android ledger and the live web session. */
final class BrowserTransfers {
    interface Importer {void select(String name);}
    private static final ExecutorService READ=Executors.newSingleThreadExecutor();
    private final Activity a;
    private final Importer importer;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final View strip;
    private final TextView caption;
    private final ProgressBar progress;
    private final Map<String,TransferMeter> meters=new HashMap<>();
    private boolean running,reading,dirty;
    private final Runnable tick=this::refresh;
    private String summary="",query="",last="";
    private long showUntil;
    private int filter;
    private Dialog sheet;
    private android.app.AlertDialog browserMenu;
    void followMenu(android.app.AlertDialog menu){
        browserMenu=menu;
        menu.setOnDismissListener(d->{if(browserMenu==menu)browserMenu=null;});
        refresh();
    }
    private void updateMenu(){
        if(browserMenu==null||!browserMenu.isShowing())return;
        ListView menu=browserMenu.getListView();
        if(menu!=null&&menu.getFirstVisiblePosition()==0&&menu.getChildAt(0) instanceof TextView)
            ((TextView)menu.getChildAt(0)).setText(menuLabel());
    }
    private TextView storage;
    private ListView list;
    private final ArrayList<TextView> chips=new ArrayList<>();
    private final List<Row> visible=new ArrayList<>(),all=new ArrayList<>();
    private TransferAdapter adapter;
    private long space=-1;

    BrowserTransfers(Activity activity,Importer onImport){
        a=activity;importer=onImport;
        strip=a.findViewById(R.id.transfer_strip);
        caption=a.findViewById(R.id.transfer_caption);
        progress=a.findViewById(R.id.transfer_progress);
        strip.setOnClickListener(v->open());
        BrowserDownloads.recover(a);
    }
    void resume(){running=true;refresh();}
    void pause(){running=false;ui.removeCallbacks(tick);}
    void destroy(){pause();if(sheet!=null)sheet.dismiss();}
    String menuLabel(){return "↓  Téléchargements et envois"+(summary.isEmpty()?"":"  ·  "+summary);}
    private int dp(int n){return MobileUi.dp(a,n);}
    private void toast(String message){if(!a.isDestroyed()&&!a.isFinishing())Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
    private String bytes(long n){return n<0?"—":Formatter.formatShortFileSize(a,n);}
    private void started(boolean ok,String message){
        if(!ok){toast(message);return;}
        toast("Transfert lancé · touche la barre pour le suivre");refresh();
    }

    void confirm(String url,String agent,String disposition,String mime,long length){
        LinearLayout form=MobileUi.column(a);form.setPadding(dp(20),dp(8),dp(20),0);
        EditText name=new EditText(a);name.setSingleLine(true);name.setHint("Nom du fichier");
        name.setText(FileNames.clean(URLUtil.guessFileName(url,disposition,mime)));form.addView(name);
        TextView info=new TextView(a);
        info.setText("Téléchargements CHK  ·  "+(length>0?bytes(length):"Taille inconnue")+"\nLe nom sera adapté si un fichier existe déjà.");
        info.setPadding(0,dp(8),0,dp(12));form.addView(info);
        CheckBox range=new CheckBox(a);
        range.setText("Pause et reprise si le serveur le permet");
        range.setEnabled(BrowserPolicy.publicUrl(url));form.addView(range);
        TextView help=new TextView(a);
        help.setText("Par défaut, Android poursuit le transfert en arrière-plan.");
        range.setOnCheckedChangeListener((b,on)->help.setText(on?
            "Garde CHK ouvert. Une fermeture complète interrompra ce mode.":"Par défaut, Android poursuit le transfert en arrière-plan."));
        form.addView(help);
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        new AgentDialog.Builder(a).setTitle("Télécharger le fichier").setView(scroll)
            .setNegativeButton("Annuler",null).setPositiveButton("Télécharger",(d,w)->{
                String requested=name.getText().toString().trim();
                if(requested.isEmpty()){toast("Nom de fichier requis");return;}
                if(!range.isChecked()){BrowserDownloads.manual(a,url,agent,mime,requested,length,this::started);return;}
                try{BrowserResumable.start(a,url,requested,agent,mime,length);started(true,"");}
                catch(Exception e){toast(e.getMessage());}
            }).show();
    }

    private void refresh(){
        ui.removeCallbacks(tick);
        if(!running)return;
        if(reading){dirty=true;return;}
        reading=true;dirty=false;
        final boolean needStorage=sheet!=null;
        final String recent=last;
        Context app=a.getApplicationContext();
        READ.execute(()->{
            Map<String,JSONObject> downloads=new LinkedHashMap<>();
            long free=-1;
            try{
                for(JSONObject job:DownloadJournal.snapshot()){
                    String key=job.optString("id");
                    // Off the main thread, skip inactive history unless the panel needs it.
                    if(needStorage||recent.equals("d"+key)||!DownloadJournal.terminal(job.optString("state")))
                        downloads.put(key,job);
                }
                JSONArray live=BrowserResumable.rows(app);
                for(int i=0;i<live.length();i++){
                    JSONObject job=live.getJSONObject(i);
                    String key=job.optString("id");
                    if(!downloads.containsKey(key)&&(needStorage||recent.equals("d"+key)||!DownloadJournal.terminal(job.optString("state"))))
                        downloads.put(key,job);
                }
                if(needStorage){
                    File root=app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if(root!=null)free=root.getUsableSpace();
                }
            }catch(Exception ignored){/* snapshots are read-only; retry on the next refresh */}
            final long available=free;
            ui.post(()->{
                reading=false;
                if(!running||a.isDestroyed()||a.isFinishing())return;
                if(available>=0)space=available;
                all.clear();
                for(JSONObject job:downloads.values())all.add(new Row(job,false));
                JSONArray uploads=BrowserUploadTracker.rows(a);
                for(int i=0;i<uploads.length();i++)all.add(new Row(uploads.optJSONObject(i),true));
                Collections.sort(all,(x,y)->x.active==y.active?Long.compare(y.time,x.time):x.active?-1:1);
                int active=updateStrip();updateMenu();
                if(sheet!=null)render(false);
                ui.postDelayed(tick,dirty?50:active>0?1000:sheet!=null?2300:3500);
            });
        });
    }

    private final class Row {
        final JSONObject data;
        final boolean upload,active,problem,done;
        final String id,state,name,host,label,detail;
        final long time;
        final int percent;
        Row(JSONObject item,boolean up){
            data=item;upload=up;id=item.optString("id");host=item.optString("host");
            state=item.optString(up?"phase":"state");time=item.optLong(up?"updated":"created_at");
            name=item.optString("display_name",item.optString(up?"name":"filename","Fichier"));
            active=up?item.optBoolean("active"):!DownloadJournal.terminal(state);
            done="completed".equals(state);problem="failed".equals(state)||"unknown".equals(state);
            if(up){
                label=item.optString("label");percent=item.optInt("percent",-1);
                detail=percent>=0?percent+" %":"";
                return;
            }
            long count=item.optLong("bytes_received",0),total=item.optLong("bytes_total",-1);
            percent=done?100:item.has("check_percent")?item.optInt("check_percent",-1):TransferMeter.percent(count,total);
            String phase=item.optString("phase");
            String reason=item.optString("reason");
            if(done)label="Terminé · fichier vérifié";
            else if("paused".equals(state))label="En pause";
            else if("cancelled".equals(state))label="Annulé";
            else if(problem)label="unknown".equals(state)?"À vérifier":"Échec";
            else if("verifying".equals(state)||"verified".equals(state))label="Vérification et import";
            else if("waiting".equals(phase))label=reason;
            else if("pending".equals(phase)||"enqueuing".equals(state))label="En attente";
            else label="Téléchargement";
            String text=done?bytes(item.optLong("size",-1)):problem?reason:
                (percent>=0?percent+" %  ·  ":"")+bytes(count)+(total>0?" / "+bytes(total):" reçus");
            if("downloading".equals(state)&&!"waiting".equals(phase)&&!"pending".equals(phase)){
                TransferMeter meter=meters.get(id);
                if(meter==null){meter=new TransferMeter();meters.put(id,meter);}
                long speed=meter.sample(count,SystemClock.elapsedRealtime());
                if(speed>0){
                    text+="  ·  "+bytes(speed)+"/s";
                    long sec=TransferMeter.remaining(count,total,speed);
                    if(sec>0)text+="  ·  ≈ "+(sec>=60?((sec+59)/60)+" min":sec+" s");
                }
            }else meters.remove(id);
            if("paused".equals(state)&&!reason.isEmpty())text+="\n"+reason;
            if(id.startsWith("range-")&&"downloading".equals(state)&&!item.optBoolean("resumable")&&count>0)
                text+="\nReprise non confirmée par le serveur";
            detail=text;
        }
    }

    private int updateStrip(){
        int n=0;Row first=null,ended=null;
        for(Row r:all){
            if(r.active){n++;if(first==null)first=r;}
            if((r.upload?"u":"d").concat(r.id).equals(last))ended=r;
        }
        long now=SystemClock.elapsedRealtime();
        if(first!=null){
            last=(first.upload?"u":"d")+first.id;showUntil=now+6500;
            summary=n>1?n+" actifs":first.percent>=0&&first.percent<100&&!first.state.equals("paused")?
                first.percent+" %":first.label;
        }else{
            summary="";
            if(now<showUntil)first=ended;else last="";
        }
        if(first==null){strip.setVisibility(View.GONE);return n;}
        String hint=(first.upload?"↑  ":"↓  ")+(n>1?n+" actifs  ·  ":"")
            +(first.active&&first.percent>=0?first.percent+" %  ·  ":"")+first.label+"  ·  "+first.name;
        caption.setText(hint);strip.setContentDescription(hint+". Afficher les transferts");
        caption.setTextColor(first.problem?0xffffb6a7:0xffb6f7ea);
        progress.setVisibility(first.active?View.VISIBLE:View.GONE);
        progress.setIndeterminate(first.percent<0);
        if(first.percent>=0)progress.setProgress(first.percent);
        strip.setVisibility(View.VISIBLE);
        return n;
    }
    void open(){
        if(sheet!=null||a.isFinishing()||a.isDestroyed())return;
        filter=0;query="";chips.clear();
        Dialog dialog=AgentDialog.watch(new Dialog(a,android.R.style.Theme_Material_NoActionBar));
        sheet=dialog;
        LinearLayout root=MobileUi.column(a);root.setBackgroundColor(0xff17181c);
        LinearLayout top=new LinearLayout(a);top.setGravity(Gravity.CENTER_VERTICAL);root.addView(top);
        top.addView(MobileUi.text(a,"Transferts",23,MobileUi.TEXT),new LinearLayout.LayoutParams(0,-2,1));
        TextView close=MobileUi.text(a,"Fermer",15,MobileUi.ACCENT);
        close.setMinHeight(dp(48));close.setGravity(Gravity.CENTER);close.setFocusable(true);
        close.setOnClickListener(v->dialog.dismiss());top.addView(close);
        storage=MobileUi.text(a,"Téléchargements et envois",13,MobileUi.MUTED);
        storage.setPadding(dp(16),0,dp(16),dp(10));root.addView(storage);
        EditText search=new EditText(a);search.setHint("Rechercher un fichier ou un site");
        search.setTextColor(MobileUi.TEXT);search.setHintTextColor(MobileUi.MUTED);
        search.setSingleLine(true);search.setTextSize(15);search.setPadding(dp(14),dp(10),dp(14),dp(10));
        search.setBackground(MobileUi.bg(a,0xff292b32));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){query=s.toString();render(true);}
            public void afterTextChanged(Editable e){}
        });
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.setMargins(dp(12),0,dp(12),0);root.addView(search,p);
        HorizontalScrollView filters=new HorizontalScrollView(a);filters.setHorizontalScrollBarEnabled(false);
        LinearLayout buttons=new LinearLayout(a);buttons.setPadding(dp(12),dp(10),0,dp(10));filters.addView(buttons);
        String[] names={"Tous","En cours","Téléchargements","Envois","Terminés","À vérifier"};
        for(int i=0;i<names.length;i++){
            int index=i;
            TextView chip=MobileUi.action(a,names[i]);chip.setGravity(Gravity.CENTER);
            chip.setOnClickListener(v->{filter=index;render(true);});
            LinearLayout.LayoutParams fit=new LinearLayout.LayoutParams(-2,-2);fit.rightMargin=dp(6);
            chips.add(chip);buttons.addView(chip,fit);
        }
        root.addView(filters);
        list=new ListView(a);list.setDivider(null);list.setDividerHeight(dp(8));
        list.setPadding(dp(12),0,dp(12),dp(16));list.setClipToPadding(false);
        adapter=new TransferAdapter();list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,position,id)->{
            if(v.getTag() instanceof Row)actions((Row)v.getTag());
        });
        TextView empty=MobileUi.text(a,"Aucun transfert à afficher",16,MobileUi.MUTED);empty.setGravity(Gravity.CENTER);
        root.addView(empty,new LinearLayout.LayoutParams(-1,0,1));list.setEmptyView(empty);
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        root.setFocusableInTouchMode(true);root.requestFocus();
        dialog.setContentView(root);dialog.setOnDismissListener(d->{
            sheet=null;list=null;storage=null;adapter=null;chips.clear();visible.clear();
        });
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null){
            window.setLayout(-1,-1);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        render(true);refresh();
    }

    private void render(boolean reset){
        if(adapter==null)return;
        String[] terms=BrowserTabIndex.terms(query);
        visible.clear();
        for(Row r:all){
            if((filter==1&&!r.active)||(filter==2&&r.upload)||(filter==3&&!r.upload)
                ||(filter==4&&!r.done)||(filter==5&&!r.problem))continue;
            if(BrowserTabIndex.matches(BrowserTabIndex.plain(r.name+" "+r.host+" "+r.label),terms))visible.add(r);
        }
        storage.setText(visible.size()+" résultat"+(visible.size()==1?"":"s")+(space>=0?"  ·  "+bytes(space)+" libres":""));
        for(int i=0;i<chips.size();i++){
            TextView chip=chips.get(i);boolean sel=i==filter;chip.setSelected(sel);
            chip.setTextColor(sel?0xff11312a:MobileUi.TEXT);
            chip.setBackground(MobileUi.bg(a,sel?MobileUi.ACCENT:0xff2a2d36));
        }
        adapter.notifyDataSetChanged();
        if(reset)list.setSelection(0);
    }
    private final class TransferAdapter extends BaseAdapter {
        public int getCount(){return visible.size();}
        public Row getItem(int i){return visible.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View view,ViewGroup parent){
            Row r=getItem(i);
            LinearLayout card;
            if(view==null){
                card=MobileUi.column(a);card.setBackground(MobileUi.bg(a,0xff24262e));
                card.setPadding(dp(14),dp(12),dp(14),dp(12));
                for(int line=0;line<4;line++){
                    TextView text=new TextView(a);text.setTextColor(line==0?MobileUi.TEXT:MobileUi.MUTED);
                    text.setTextSize(line==0?16:13);text.setPadding(0,line==0?0:dp(6),0,0);
                    if(line==0){text.setMaxLines(3);text.setEllipsize(android.text.TextUtils.TruncateAt.END);}
                    card.addView(text);
                }
                ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
                bar.setProgressTintList(android.content.res.ColorStateList.valueOf(MobileUi.ACCENT));
                bar.setMax(100);card.addView(bar,new LinearLayout.LayoutParams(-1,dp(10)));
            }else card=(LinearLayout)view;
            card.setTag(r);
            ((TextView)card.getChildAt(0)).setText((r.upload?"↑  ":"↓  ")+r.name);
            String date=r.time>0?android.text.format.DateUtils.formatDateTime(a,r.time,
                android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_SHOW_TIME):"";
            ((TextView)card.getChildAt(1)).setText((r.host.isEmpty()?"":r.host+"  ·  ")+date);
            TextView status=(TextView)card.getChildAt(2);
            status.setTextColor(r.problem?0xffffb6a7:MobileUi.ACCENT);status.setText(r.label);
            TextView detail=(TextView)card.getChildAt(3);detail.setText(r.detail);
            detail.setVisibility(r.detail.isEmpty()?View.GONE:View.VISIBLE);
            ProgressBar bar=(ProgressBar)card.getChildAt(4);bar.setVisibility(r.active?View.VISIBLE:View.GONE);
            bar.setIndeterminate(r.percent<0);if(r.percent>=0)bar.setProgress(r.percent);
            return card;
        }
    }

    private void actions(Row row){
        List<String> options=new ArrayList<>();
        List<Runnable> handlers=new ArrayList<>();
        boolean range=row.id.startsWith("range-")&&!row.data.has("download_id");
        if(!row.upload){
            if(row.done){
                if(!row.data.optBoolean("direct_workspace")){
                    options.add("Importer dans Fichiers…");
                    handlers.add(()->{if(sheet!=null)sheet.dismiss();importer.select(row.name);});
                }else{
                    options.add("Afficher la destination");
                    handlers.add(()->toast(row.data.optString("path")));
                }
                String sha=row.data.optString("sha256");
                if(!sha.isEmpty()){
                    options.add("Copier l’empreinte SHA‑256");
                    handlers.add(()->{
                        ClipboardManager clipboard=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
                        if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("SHA-256",sha));toast("Empreinte copiée");}
                    });
                }
            }
            if(range&&"downloading".equals(row.state)&&row.data.optBoolean("resumable")){
                options.add("Mettre en pause");handlers.add(()->command(row,"pause"));
            }
            if(range&&"paused".equals(row.state)){
                options.add("Reprendre");handlers.add(()->command(row,"resume"));
            }
            if("failed".equals(row.state)&&(range||row.data.optBoolean("manual"))){
                options.add("Réessayer depuis le début");handlers.add(()->{
                    if(range)command(row,"retry");else BrowserDownloads.retryManual(a,row.data,null,this::started);
                });
            }
            if("downloading".equals(row.state)||"paused".equals(row.state)){
                options.add("Annuler le téléchargement");handlers.add(()->new AgentDialog.Builder(a)
                    .setTitle("Annuler ce transfert ?").setMessage(row.name+"\nLa partie déjà reçue sera supprimée.")
                    .setNegativeButton("Garder",null).setPositiveButton("Annuler le transfert",(d,w)->{
                        if(range)command(row,"cancel");
                        else BrowserDownloads.cancel(a,row.id,(ok,message)->{toast(ok?"Téléchargement annulé":message);refresh();});
                    }).show());
            }
        }
        options.add("Détails");handlers.add(()->{
            String text=row.label+"\n"+row.detail+"\n"+row.host;
            if(row.upload)text+="\nSuivi d’après les informations visibles dans cet onglet. Vérifie le résultat sur le site.";
            else{
                text+="\n"+(range?"Mode avec reprise dans la session":"Gestionnaire Android");
                if(!row.data.optString("path").isEmpty())text+="\nFichiers / "+row.data.optString("path");
                if(row.done)text+="\n\nSHA‑256\n"+row.data.optString("sha256");
            }
            new AgentDialog.Builder(a).setTitle(row.name).setMessage(text).setPositiveButton("Fermer",null).show();
        });
        new AgentDialog.Builder(a).setTitle(row.name).setItems(options.toArray(new String[0]),(d,i)->handlers.get(i).run())
            .setNegativeButton("Fermer",null).show();
    }
    private void command(Row row,String action){BrowserResumable.command(row.id,action);refresh();}
}
