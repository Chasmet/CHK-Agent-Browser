package com.chk.agentbrowser;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.*;

/** Complete, native recycle bin: no touch-to-restore shortcut and no silent permanent deletion. */
public final class WorkspaceTrashActivity extends Activity {
    private static final int BLUE=0xff2468cb,RED=0xffb42318;
    private static final int PAGE_BG=0xfff5f7fb,WHITE=0xffffffff,INK=0xff202636,MUTED=0xff64748b,LINE=0xffe6eaf0;
    private final ArrayList<JSONObject> all=new ArrayList<>(),visible=new ArrayList<>();
    private final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private boolean notes,busy,loaded,mutating;
    private int sort;
    private android.app.AlertDialog confirmation;
    private EditText search;
    private TextView count,subcount,selectAll,clear,emptyBin,sortButton,selectionCount,restoreButton,deleteButton,emptyTitle,emptyDescription,feedback;
    private LinearLayout emptyState,actions;
    private ProgressBar progress;
    private RecyclerView list;
    private TrashAdapter adapter;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);notes="notes".equals(getIntent().getStringExtra("space"));
        setResult(RESULT_CANCELED);
        getWindow().setStatusBarColor(WHITE);
        getWindow().setNavigationBarColor(PAGE_BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root=column();root.setBackgroundColor(PAGE_BG);setContentView(root);
        LinearLayout header=row();header.setBackgroundColor(WHITE);header.setPadding(dp(8),dp(10),dp(16),dp(8));root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        TextView back=button("‹",INK,WHITE,0);back.setTextSize(30);back.setContentDescription("Retour aux "+(notes?"notes":"fichiers"));header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));back.setOnClickListener(v->leave());
        LinearLayout heading=column();header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(text("Corbeille",24,INK,true));heading.addView(text(notes?"Notes supprimées":"Fichiers et dossiers supprimés",13,MUTED,false));
        TextView refresh=button("↻",BLUE,0xffeff5ff,0);refresh.setTextSize(25);refresh.setContentDescription("Actualiser la corbeille");header.addView(refresh,new LinearLayout.LayoutParams(dp(48),dp(48)));refresh.setOnClickListener(v->{if(!busy)load();});

        LinearLayout summary=column();summary.setPadding(dp(16),dp(14),dp(16),dp(14));summary.setBackground(round(WHITE,LINE,14));
        root.addView(summary,margin(-1,-2,16,12,16,8));
        count=text("Chargement…",18,INK,true);summary.addView(count);
        subcount=text("",13,MUTED,false);subcount.setPadding(0,dp(4),0,dp(8));summary.addView(subcount);
        LinearLayout topActions=row();summary.addView(topActions,new LinearLayout.LayoutParams(-1,-2));
        selectAll=button("Sélectionner tout",BLUE,0xffedf4ff,0);topActions.addView(selectAll,new LinearLayout.LayoutParams(0,dp(46),1));selectAll.setOnClickListener(v->selectVisible());
        emptyBin=button("Vider la corbeille",RED,0xfffef0ef,0);LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(0,dp(46),1);ep.leftMargin=dp(8);topActions.addView(emptyBin,ep);emptyBin.setOnClickListener(v->confirmDelete(new ArrayList<>(all),true));
        LinearLayout tools=row();root.addView(tools,margin(-1,-2,16,4,16,8));
        search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(INK);search.setHintTextColor(MUTED);
        search.setHint("Rechercher…");search.setPadding(dp(12),0,dp(12),0);search.setBackground(round(WHITE,LINE,12));
        search.setCompoundDrawablesWithIntrinsicBounds(UiIcons.icon(this,"search",MUTED,19),null,null,null);search.setCompoundDrawablePadding(dp(8));
        tools.addView(search,new LinearLayout.LayoutParams(0,dp(48),1));
        sortButton=button("Récents",BLUE,WHITE,LINE);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(92),dp(48));sp.leftMargin=dp(8);tools.addView(sortButton,sp);
        sortButton.setOnClickListener(v->{if(!busy){sort=(sort+1)%(notes?2:3);applyFilter();}});
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){selected.clear();applyFilter();}
            public void afterTextChanged(Editable s){}
        });
        feedback=text("",13,RED,false);feedback.setPadding(dp(16),0,dp(16),dp(4));feedback.setVisibility(View.GONE);root.addView(feedback);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(BLUE));root.addView(progress,new LinearLayout.LayoutParams(-1,dp(4)));

        FrameLayout body=new FrameLayout(this);root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        list=new RecyclerView(this);list.setLayoutManager(new LinearLayoutManager(this));list.setPadding(dp(16),dp(4),dp(16),dp(12));list.setClipToPadding(false);adapter=new TrashAdapter();list.setAdapter(adapter);
        body.addView(list,new FrameLayout.LayoutParams(-1,-1));
        emptyState=column();emptyState.setGravity(Gravity.CENTER);emptyState.setPadding(dp(26),dp(24),dp(26),dp(24));
        ImageView icon=new ImageView(this);icon.setImageDrawable(UiIcons.icon(this,"trash",MUTED,56));emptyState.addView(icon,new LinearLayout.LayoutParams(dp(56),dp(56)));
        emptyTitle=text("Corbeille vide",19,INK,true);emptyTitle.setGravity(Gravity.CENTER);emptyTitle.setPadding(0,dp(14),0,dp(4));emptyState.addView(emptyTitle);
        emptyDescription=text("Les éléments supprimés apparaîtront ici.",14,MUTED,false);emptyDescription.setGravity(Gravity.CENTER);emptyState.addView(emptyDescription);
        body.addView(emptyState,new FrameLayout.LayoutParams(-1,-1));emptyState.setVisibility(View.GONE);

        actions=column();actions.setBackgroundColor(WHITE);actions.setPadding(dp(16),dp(8),dp(16),dp(12));root.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actionHead=row();actions.addView(actionHead,new LinearLayout.LayoutParams(-1,-2));
        selectionCount=text("0 sélectionné",13,MUTED,true);actionHead.addView(selectionCount,new LinearLayout.LayoutParams(0,-2,1));
        clear=button("Annuler",BLUE,WHITE,0);actionHead.addView(clear,new LinearLayout.LayoutParams(dp(90),dp(40)));clear.setOnClickListener(v->{if(!busy){selected.clear();adapter.notifyDataSetChanged();updateControls();}});
        LinearLayout buttons=row();actions.addView(buttons,new LinearLayout.LayoutParams(-1,-2));
        restoreButton=button("Restaurer",WHITE,BLUE,0);buttons.addView(restoreButton,new LinearLayout.LayoutParams(0,dp(50),1));restoreButton.setOnClickListener(v->perform(selectedRows(),false));
        deleteButton=button("Supprimer",RED,0xfffef0ef,0);LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(50),1);bp.leftMargin=dp(8);buttons.addView(deleteButton,bp);
        deleteButton.setOnClickListener(v->confirmDelete(selectedRows(),false));
        load();
    }
    @Override public void onBackPressed(){leave();}
    private void leave(){if(mutating){Toast.makeText(this,"Opération en cours, attends sa confirmation.",Toast.LENGTH_SHORT).show();return;}finish();}
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);r.setOrientation(LinearLayout.HORIZONTAL);return r;}
    private LinearLayout column(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);return c;}
    private LinearLayout.LayoutParams margin(int w,int h,int l,int t,int r,int b){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h);p.setMargins(dp(l),dp(t),dp(r),dp(b));return p;
    }
    private GradientDrawable round(int fill,int border,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private TextView button(String title,int color,int fill,int border){
        TextView t=text(title,14,color,true);t.setGravity(Gravity.CENTER);t.setPadding(dp(6),0,dp(6),0);t.setBackground(round(fill,border,10));t.setFocusable(true);t.setClickable(true);return t;
    }
    private void enabled(View v,boolean yes){v.setEnabled(yes);v.setAlpha(yes?1f:.45f);}
    private static String basename(String path){
        int slash=path.lastIndexOf('/');return slash<0?path:path.substring(slash+1);
    }
    private String name(JSONObject item){return notes?item.optString("title"):basename(item.optString("path"));}
    private String formatSize(long bytes){return bytes<0?"Taille indisponible":android.text.format.Formatter.formatShortFileSize(this,bytes);}
    private String when(JSONObject item){
        long at=item.optLong("updated",0);return at>0?DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(at)):"Date inconnue";
    }
    private void load(){
        if(busy)return;busy=true;loaded=false;selected.clear();updateControls();adapter.notifyDataSetChanged();
        final WorkspaceTrash.Review review=notes?null:WorkspaceTrash.takeReview();
        if(review!=null)search.setText("");
        WorkspaceCommands.IO.execute(()->{
            JSONArray data=null;String error=null;
            try{
                WorkspaceStore s=new WorkspaceStore(this);
                data=notes?s.deletedNoteEntries():s.trashEntries();
                if(review!=null&&!review.snapshot.equals(WorkspaceTrash.snapshot(data)))
                    error="La corbeille a changé. Vérifie la liste et sélectionne à nouveau.";
            }catch(Exception e){error="Impossible de charger la corbeille : "+String.valueOf(e.getMessage());}
            final JSONArray result=data;final String failure=error;
            WorkspaceCommands.UI.post(()->{
                if(isFinishing()||isDestroyed())return;busy=false;loaded=result!=null;all.clear();
                if(result!=null)for(int i=0;i<result.length();i++){JSONObject item=result.optJSONObject(i);if(item!=null)all.add(item);}
                if(failure!=null)showMessage(failure);
                else if(review!=null){
                    if(review.expiresAt<=android.os.SystemClock.elapsedRealtime())showMessage("Sélection expirée.");
                    else{
                        selected.addAll(review.ids);
                        showMessage("Vérifie la sélection proposée avant de confirmer.");
                    }
                }
                applyFilter();
            });
        });
    }
    private void showMessage(String message){feedback.setText(message);feedback.setVisibility(message==null||message.isEmpty()?View.GONE:View.VISIBLE);}
    private void applyFilter(){
        if(adapter==null)return;
        String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);visible.clear();
        for(JSONObject item:all){
            String key=notes?item.optString("title"):item.optString("path");
            if(key.toLowerCase(Locale.ROOT).contains(q))visible.add(item);
        }
        if(sort==1)Collections.sort(visible,(a,b)->name(a).compareToIgnoreCase(name(b)));
        else if(sort==2&&!notes)Collections.sort(visible,(a,b)->Long.compare(b.optLong("size",-1),a.optLong("size",-1)));
        sortButton.setText(sort==0?"Récents":sort==1?"Nom":"Poids");
        selected.retainAll(ids(visible));adapter.notifyDataSetChanged();
        if(loaded&&visible.isEmpty()){
            emptyState.setVisibility(View.VISIBLE);list.setVisibility(View.GONE);
            emptyTitle.setText(all.isEmpty()?"Corbeille vide":"Aucun résultat");
            emptyDescription.setText(all.isEmpty()?"Les éléments supprimés apparaîtront ici.":"Essaie une autre recherche.");
        }else{emptyState.setVisibility(View.GONE);list.setVisibility(View.VISIBLE);}
        updateControls();
    }
    private Set<String> ids(List<JSONObject> items){HashSet<String> out=new HashSet<>();for(JSONObject item:items)out.add(item.optString("id"));return out;}
    private void updateControls(){
        if(adapter==null)return;
        progress.setVisibility(busy?View.VISIBLE:View.INVISIBLE);
        long total=0;boolean unknown=false;for(JSONObject item:all){long n=item.optLong("size",-1);if(n<0)unknown=true;else if(Long.MAX_VALUE-total<n)total=Long.MAX_VALUE;else total+=n;}
        count.setText(!loaded&&busy?"Chargement…":all.size()+" "+(all.size()==1?"élément":"éléments"));
        subcount.setText(notes?"Les notes peuvent être restaurées ou supprimées définitivement.":formatSize(total)+(unknown&&!all.isEmpty()?" + tailles inconnues":"")+" dans la corbeille");
        enabled(selectAll,loaded&&!busy&&!visible.isEmpty());enabled(emptyBin,loaded&&!busy&&!all.isEmpty());
        enabled(search,loaded&&!busy);enabled(sortButton,loaded&&!busy);
        selectAll.setText(!visible.isEmpty()&&selected.size()==visible.size()?"Tout désélectionner":"Sélectionner tout");
        actions.setVisibility(!selected.isEmpty()?View.VISIBLE:View.GONE);
        selectionCount.setText(selected.size()+" sélectionné"+(selected.size()>1?"s":"")
            +(notes||selected.isEmpty()?"":" · "+sizeLabel(selectedRows())));
        enabled(restoreButton,!busy&&!selected.isEmpty());enabled(deleteButton,!busy&&!selected.isEmpty());enabled(clear,!busy);
    }
    private void selectVisible(){
        if(busy||!loaded)return;
        if(!visible.isEmpty()&&selected.size()==visible.size())selected.clear();else selected.addAll(ids(visible));
        adapter.notifyDataSetChanged();updateControls();
    }
    private ArrayList<JSONObject> selectedRows(){ArrayList<JSONObject> rows=new ArrayList<>();for(JSONObject item:all)if(selected.contains(item.optString("id")))rows.add(item);return rows;}
    private String sizeLabel(List<JSONObject> items){
        long total=0;boolean unknown=false;
        for(JSONObject item:items){
            long bytes=item.optLong("size",-1);
            unknown|=bytes<0;
            total=WorkspaceTrash.addBytes(total,bytes);
        }
        return formatSize(total)+(unknown?" + tailles inconnues":"");
    }
    private void confirmDelete(ArrayList<JSONObject> items,boolean everything){
        if(busy||!loaded||items.isEmpty()||!hasWindowFocus()||confirmation!=null)return;
        int n=items.size();String title=everything?"Vider la corbeille ?":"Supprimer définitivement ?";
        StringBuilder message=new StringBuilder(n+" élément"+(n>1?"s":""));
        if(!notes)message.append(" · ").append(sizeLabel(items));
        message.append("\n\n");
        for(int i=0;i<Math.min(n,4);i++){
            String label=name(items.get(i)).replace('\n',' ').replace('\r',' ');
            message.append("• ").append(label.length()>72?label.substring(0,69)+"…":label).append('\n');
        }
        if(n>4)message.append("… et ").append(n-4).append(" autre(s)\n");
        message.append("\nCette suppression est irréversible. Seuls les éléments indiqués de la corbeille ")
                .append(notes?"Notes":"Fichiers").append(" seront effacés.");
        // Do not register this final confirmation with remote agent controls.
        confirmation=new android.app.AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(title).setMessage(message.toString()).setNegativeButton("Annuler",null)
            .setPositiveButton(everything?"Vider définitivement":"Supprimer définitivement",(d,w)->{
                if(!isFinishing()&&!isDestroyed())perform(items,true);
            }).create();
        confirmation.setOnDismissListener(d->confirmation=null);
        confirmation.show();
        confirmation.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
    @Override protected void onPause(){
        if(confirmation!=null)confirmation.dismiss();
        super.onPause();
    }
    private void perform(ArrayList<JSONObject> items,boolean purge){
        if(busy||!loaded||items.isEmpty())return;
        busy=true;mutating=true;showMessage("");updateControls();adapter.notifyDataSetChanged();
        if(!purge&&!notes)Collections.sort(items,(a,b)->Integer.compare(a.optString("path").split("/").length,b.optString("path").split("/").length));
        final ArrayList<String> errors=new ArrayList<>();
        WorkspaceCommands.IO.execute(()->{
            int ok=0;
            try{
                WorkspaceStore s=new WorkspaceStore(this);
                for(JSONObject item:items){
                    String id=item.getString("id");
                    try{
                        if(notes){if(purge)s.purgeDeletedNote(id,item.getInt("revision"));else s.deleteNote(id,false,item.getInt("revision"));}
                        else if(purge)s.purgeTrash(id);else s.restore(id);
                        ok++;
                    }catch(Exception error){errors.add(name(item)+" : "+String.valueOf(error.getMessage()));}
                }
            }catch(Exception e){errors.add(String.valueOf(e.getMessage()));}
            final int done=ok;
            WorkspaceCommands.UI.post(()->{
                if(isFinishing()||isDestroyed())return;
                setResult(RESULT_OK);
                busy=false;mutating=false;selected.clear();
                String message=done+" élément"+(done>1?"s ":" ")+(purge?"supprimé":"restauré")+(done>1?"s":"");
                if(!errors.isEmpty()){
                    message+=" · "+(items.size()-done)+" non terminé(s)";
                    StringBuilder details=new StringBuilder(message);
                    for(int i=0;i<Math.min(3,errors.size());i++)details.append("\n").append(errors.get(i));
                    showMessage(details.toString());
                }else{showMessage("");Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
                load();
            });
        });
    }
    private final class TrashAdapter extends RecyclerView.Adapter<TrashAdapter.Holder>{
        final class Holder extends RecyclerView.ViewHolder{
            final LinearLayout card;final CheckBox check;final ImageView icon;final TextView title,origin,meta;
            Holder(LinearLayout card,CheckBox c,ImageView i,TextView t,TextView o,TextView m){super(card);this.card=card;check=c;icon=i;title=t;origin=o;meta=m;}
        }
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){
            LinearLayout card=row();card.setPadding(dp(10),dp(12),dp(10),dp(12));
            RecyclerView.LayoutParams lp=new RecyclerView.LayoutParams(-1,-2);lp.bottomMargin=dp(8);card.setLayoutParams(lp);
            CheckBox c=new CheckBox(WorkspaceTrashActivity.this);c.setButtonTintList(ColorStateList.valueOf(BLUE));c.setPadding(0,0,0,0);
            card.addView(c,new LinearLayout.LayoutParams(dp(42),dp(48)));
            ImageView image=new ImageView(WorkspaceTrashActivity.this);image.setPadding(dp(8),dp(8),dp(8),dp(8));image.setBackground(round(0xffedf4ff,0,10));
            card.addView(image,new LinearLayout.LayoutParams(dp(46),dp(46)));
            LinearLayout data=column();LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(0,-2,1);dp.leftMargin=WorkspaceTrashActivity.this.dp(12);card.addView(data,dp);
            TextView title=text("",16,INK,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);data.addView(title);
            TextView origin=text("",12,MUTED,false);origin.setMaxLines(2);origin.setEllipsize(TextUtils.TruncateAt.MIDDLE);data.addView(origin);
            TextView meta=text("",12,MUTED,false);meta.setPadding(0,WorkspaceTrashActivity.this.dp(4),0,0);data.addView(meta);
            return new Holder(card,c,image,title,origin,meta);
        }
        @Override public void onBindViewHolder(Holder h,int position){
            JSONObject item=visible.get(position);String id=item.optString("id"),label=name(item),path=item.optString("path","");
            h.title.setText(label.isEmpty()?"Sans titre":label);
            int slash=path.lastIndexOf('/');String origin=slash>=0?path.substring(0,slash):"Espace principal";
            h.origin.setText(origin);h.origin.setVisibility(notes?View.GONE:View.VISIBLE);
            String kind=notes?"document":item.optBoolean("directory")?"folder":kind(path);
            h.icon.setImageDrawable(UiIcons.icon(WorkspaceTrashActivity.this,kind,BLUE,28));
            h.meta.setText(when(item)+(notes?"":" · "+(!item.optBoolean("present")?"Fichier absent":formatSize(item.optLong("size",-1)))));
            h.check.setOnCheckedChangeListener(null);h.check.setChecked(selected.contains(id));h.check.setEnabled(!busy);
            h.check.setContentDescription("Sélectionner "+label);
            h.card.setBackground(round(selected.contains(id)?0xffedf4ff:WHITE,selected.contains(id)?0xff92b7ef:LINE,13));
            h.check.setOnCheckedChangeListener((v,checked)->{
                if(busy)return;if(checked)selected.add(id);else selected.remove(id);
                h.card.setBackground(round(checked?0xffedf4ff:WHITE,checked?0xff92b7ef:LINE,13));updateControls();
            });
            h.card.setOnClickListener(v->{if(!busy)h.check.setChecked(!h.check.isChecked());});
        }
        @Override public int getItemCount(){return visible.size();}
    }
    private String kind(String path){
        String p=path.toLowerCase(Locale.ROOT);
        if(p.matches(".*\\.(mp4|mov|mkv|webm|avi)$"))return "video";
        if(p.matches(".*\\.(png|jpg|jpeg|webp|gif)$"))return "image";
        if(p.matches(".*\\.(mp3|wav|m4a|aac|ogg|flac)$"))return "audio";
        if(p.endsWith(".glb")||p.endsWith(".gltf"))return "model";
        return "document";
    }
}
