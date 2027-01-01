package com.chk.agentbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;

/** Native mobile file and note screens. All storage work is outside the UI thread. */
public final class WorkspacePanel {
    private static final int IMPORT=701,EXPORT=702,EXPORT_FOLDER=703,TRASH_SCREEN=704;
    private final Activity a;
    private final FrameLayout host;
    private LinearLayout list,legacyList,fileHeader,fileFooter;
    private View legacyScroller,filePane;
    private androidx.recyclerview.widget.RecyclerView recycler;
    private WorkspaceFileAdapter fileAdapter;
    private WorkspaceAudioBar audioBar;
    private LinearLayout selectionToolbar;
    private TextView floatingButton;
    private FrameLayout.LayoutParams floatingParams;
    private TextView selectionIndicator;
    private TextView location;
    private EditText search;
    private String folder="",space="files",exportPath="",importFolder="";
    private java.util.List<String> pendingPhoneExport=new java.util.ArrayList<>();
    private volatile int generation;
    private int offset,filesOffset,notesOffset;
    private String category="all",sort="name";
    private boolean grid=true,selectMode;
    private boolean batchRunning;
    private String filesQuery="",notesQuery="";
    private String notesFolder="*"; // * = all, empty = unfiled
    private boolean notesPinned;
    private boolean filesSearch,notesSearch,disposed;
    private final java.util.Set<String> selected=new java.util.LinkedHashSet<>();
    private LinearLayout gridRow;private int gridColumn;
    private final android.os.Handler handler=new android.os.Handler();
    private final Runnable filter=()->{offset=0;refresh();};
    public WorkspacePanel(Activity a,FrameLayout host){
        this.a=a;this.host=host;
        android.content.SharedPreferences prefs=a.getSharedPreferences("workspace_ui",Activity.MODE_PRIVATE);
        grid=prefs.getBoolean("grid",true);sort=prefs.getString("sort","name");
    }
    private void rememberSearch(){
        if(search==null)return;
        if(space.equals("files")){filesQuery=search.getText().toString();filesSearch=search.getVisibility()==View.VISIBLE;filesOffset=offset;}
        else{notesQuery=search.getText().toString();notesSearch=search.getVisibility()==View.VISIBLE;notesOffset=offset;}
    }
    private void rememberDisplay(){a.getSharedPreferences("workspace_ui",Activity.MODE_PRIVATE).edit().putBoolean("grid",grid).putString("sort",sort).apply();}
    void saveState(android.os.Bundle out){
        rememberSearch();out.putString("workspace_folder",folder);out.putString("workspace_export",exportPath);out.putString("workspace_import",importFolder);out.putString("workspace_import_category",importCategory);out.putString("workspace_category",category);
        out.putString("workspace_files_query",filesQuery);out.putString("workspace_notes_query",notesQuery);
        out.putBoolean("workspace_files_search",filesSearch);out.putBoolean("workspace_notes_search",notesSearch);
        out.putInt("workspace_files_offset",filesOffset);out.putInt("workspace_notes_offset",notesOffset);
        out.putBoolean("workspace_grid",grid);out.putString("workspace_sort",sort);
        out.putString("workspace_notes_folder",notesFolder);out.putBoolean("workspace_notes_pinned",notesPinned);
    }
    void restoreState(android.os.Bundle state){
        if(state==null)return;folder=state.getString("workspace_folder","");exportPath=state.getString("workspace_export","");importFolder=state.getString("workspace_import",folder);importCategory=state.getString("workspace_import_category","all");category=state.getString("workspace_category","all");
        filesQuery=state.getString("workspace_files_query","");notesQuery=state.getString("workspace_notes_query","");
        filesSearch=state.getBoolean("workspace_files_search",false);notesSearch=state.getBoolean("workspace_notes_search",false);
        filesOffset=Math.max(0,state.getInt("workspace_files_offset",0));notesOffset=Math.max(0,state.getInt("workspace_notes_offset",0));
        grid=state.getBoolean("workspace_grid",grid);sort=state.getString("workspace_sort",sort);
        notesFolder=state.getString("workspace_notes_folder","*");notesPinned=state.getBoolean("workspace_notes_pinned",false);
    }
    private int ink(){return space.equals("files")?0xff202124:MobileUi.TEXT;}
    private int muted(){return space.equals("files")?0xff687080:MobileUi.MUTED;}
    private TextView label(String value,int size){return MobileUi.text(a,value,size,ink());}
    private TextView action(String value){TextView v=MobileUi.action(a,value);if(space.equals("files")){v.setTextColor(0xff2468cb);v.setBackground(MobileUi.bg(a,0xffedf3fd));}return v;}
    public void show(String value){
        rememberSearch();handler.removeCallbacks(filter);
        if(audioBar!=null){audioBar.destroy();audioBar=null;}
        floatingButton=null;floatingParams=null;selectionToolbar=null;
        space=value;offset=space.equals("files")?filesOffset:notesOffset;generation++;selected.clear();selectMode=false;host.removeAllViews();
        FrameLayout frame=new FrameLayout(a);frame.setBackgroundColor(space.equals("files")?0xfffafbff:0xff17120f);host.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout root=MobileUi.column(a);frame.addView(root,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout toolbar=new LinearLayout(a);toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);toolbar.setBackgroundColor(space.equals("files")?0xfffafbff:0xff17120f);root.addView(toolbar,new LinearLayout.LayoutParams(-1,MobileUi.dp(a,56)));
        TextView menu=UiIcons.button(a,"", "menu",ink());toolbar.addView(menu,new LinearLayout.LayoutParams(MobileUi.dp(a,48),-1));menu.setContentDescription("Réglages et espaces");menu.setOnClickListener(v->new AgentDialog.Builder(a).setTitle("CHK").setItems(new String[]{"Réglages","Corbeille","Téléchargements"},(d,n)->{if(n==0)a.startActivity(new Intent(a,SettingsActivity.class));else if(n==1)trash();else downloads();}).show());
        location=MobileUi.text(a,space.equals("files")?"Mes fichiers":"Mes notes",18,ink());location.setSingleLine(true);location.setPadding(0,0,0,0);toolbar.addView(location,new LinearLayout.LayoutParams(0,-2,1));
        TextView find=UiIcons.button(a,"","search",ink());find.setContentDescription("Rechercher");toolbar.addView(find,new LinearLayout.LayoutParams(MobileUi.dp(a,48),-1));
        TextView more=UiIcons.button(a,"","sort",ink());more.setContentDescription("Options et tri");toolbar.addView(more,new LinearLayout.LayoutParams(MobileUi.dp(a,48),-1));more.setOnClickListener(v->options());
        search=new EditText(a);search.setTag("workspace_search");search.setSingleLine(true);search.setTextColor(ink());search.setHintTextColor(muted());search.setBackgroundColor(space.equals("files")?0xffedf0f5:0xff32261e);search.setTextSize(16);search.setPadding(MobileUi.dp(a,16),0,MobileUi.dp(a,16),0);search.setText(space.equals("files")?filesQuery:notesQuery);search.setVisibility((space.equals("files")?filesSearch:notesSearch)?View.VISIBLE:View.GONE);root.addView(search,new LinearLayout.LayoutParams(-1,MobileUi.dp(a,52)));
        find.setOnClickListener(v->{search.setVisibility(search.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);if(search.getVisibility()==View.VISIBLE){search.requestFocus();((android.view.inputmethod.InputMethodManager)a.getSystemService(Activity.INPUT_METHOD_SERVICE)).showSoftInput(search,0);}else{search.setText("");((android.view.inputmethod.InputMethodManager)a.getSystemService(Activity.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);}});
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int aft){}public void onTextChanged(CharSequence s,int st,int before,int count){handler.removeCallbacks(filter);handler.postDelayed(filter,180);}public void afterTextChanged(Editable e){}});
        FrameLayout contentHost=new FrameLayout(a);
        root.addView(contentHost,new LinearLayout.LayoutParams(-1,0,1));
        if(space.equals("files")){
            LinearLayout controls=MobileUi.column(a);
            root.addView(controls,new LinearLayout.LayoutParams(-1,-2));
            audioBar=new WorkspaceAudioBar(a,this::updateFloating);
            controls.addView(audioBar.view(),new LinearLayout.LayoutParams(-1,-2));
            selectionToolbar=MobileUi.column(a);
            selectionToolbar.setTag("workspace_selection_toolbar");
            selectionToolbar.setVisibility(View.GONE);
            controls.addView(selectionToolbar,new LinearLayout.LayoutParams(-1,-2));
        }
        ScrollView sc=new ScrollView(a);
        legacyScroller=sc;
        contentHost.addView(sc,new FrameLayout.LayoutParams(-1,-1));
        list=MobileUi.column(a);
        legacyList=list;
        list.setTag("workspace_content");
        list.addView(label("Chargement…",14));
        list.setPadding(MobileUi.dp(a,10),0,MobileUi.dp(a,10),MobileUi.dp(a,76));
        sc.addView(list);
        LinearLayout fileLayout=MobileUi.column(a);
        filePane=fileLayout;
        fileLayout.setVisibility(View.GONE);
        contentHost.addView(fileLayout,new FrameLayout.LayoutParams(-1,-1));
        fileHeader=MobileUi.column(a);
        fileLayout.addView(fileHeader,new LinearLayout.LayoutParams(-1,-2));
        recycler=new androidx.recyclerview.widget.RecyclerView(a);
        recycler.setTag("workspace_file_list");
        recycler.setHasFixedSize(false);
        recycler.setItemAnimator(null);
        recycler.setClipToPadding(false);
        recycler.setPadding(MobileUi.dp(a,8),0,MobileUi.dp(a,8),MobileUi.dp(a,6));
        androidx.recyclerview.widget.GridLayoutManager manager=
            new androidx.recyclerview.widget.GridLayoutManager(a,2);
        fileAdapter=new WorkspaceFileAdapter(a,selected,new WorkspaceFileAdapter.Actions(){
            public void openFolder(String path){
                folder=path;offset=0;search.setText("");refresh();
            }
            public void openFile(String path){WorkspacePanel.this.openFile(path,false);}
            public void menu(String path){fileMenu(path);}
            public void startSelection(String path){
                if(!selectMode){selectMode=true;selected.clear();}
                selected.add(path);
                fileAdapter.selectionMode(true);
                updateSelectionToolbar();
            }
            public void selectedChanged(){updateSelectionToolbar();}
        });
        manager.setSpanSizeLookup(new androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup(){
            @Override public int getSpanSize(int position){
                return fileAdapter.fullSpan(position)?2:1;
            }
        });
        recycler.setLayoutManager(manager);
        recycler.setAdapter(fileAdapter);
        fileLayout.addView(recycler,new LinearLayout.LayoutParams(-1,0,1));
        fileFooter=MobileUi.column(a);
        fileFooter.setPadding(MobileUi.dp(a,10),0,MobileUi.dp(a,10),MobileUi.dp(a,75));
        fileLayout.addView(fileFooter,new LinearLayout.LayoutParams(-1,-2));
        TextView add=MobileUi.action(a,space.equals("files")?"＋  Créer / Importer":"＋  Nouvelle note");
        add.setTextColor(0xffffffff);add.setBackground(MobileUi.bg(a,space.equals("notes")?0xffc47824:0xff087cf0));add.setElevation(MobileUi.dp(a,4));
        FrameLayout.LayoutParams floating=new FrameLayout.LayoutParams(-2,MobileUi.dp(a,50),android.view.Gravity.BOTTOM|android.view.Gravity.END);
        floating.setMargins(0,0,MobileUi.dp(a,14),MobileUi.dp(a,14));
        floatingButton=add;floatingParams=floating;
        frame.addView(add,floating);
        add.setOnClickListener(v->{if(space.equals("files"))createMenu();else openNote("");});
        updateFloating();refresh();
    }
    private void showFileRows(){
        legacyScroller.setVisibility(View.GONE);
        filePane.setVisibility(View.VISIBLE);
        list=fileHeader;
    }
    private void showLegacyRows(){
        filePane.setVisibility(View.GONE);
        legacyScroller.setVisibility(View.VISIBLE);
        list=legacyList;
    }
    public void refresh(){
        if(list==null||disposed||a.isFinishing()||a.isDestroyed())return;final int ticket=++generation;String mode=space,p=folder,q=search.getText().toString(),requestedCategory=category,order=sort;int page=offset;String selectedNoteFolder=notesFolder;boolean pinnedFilter=notesPinned;
        search.setHint(mode.equals("files")?(p.isEmpty()&&category.equals("all")?"Rechercher un fichier ou un dossier":p.isEmpty()?"Rechercher dans "+categoryName(category):"Rechercher ici et dans les sous-dossiers"):"Rechercher dans les notes");
        if(mode.equals("files")&&p.isEmpty()&&category.equals("all")&&q.isEmpty()&&!selectMode){
            showLegacyRows();list.removeAllViews();location.setText("Mes fichiers");dashboard();return;
        }
        WorkspaceCommands.IO.execute(()->{try{WorkspaceStore s=new WorkspaceStore(a);JSONObject files=mode.equals("files")?WorkspaceCategoryView.query(a,p,requestedCategory,q,order,page):null;JSONArray noteFolders=files==null?s.noteFolders():null;
            JSONArray notes=files==null?s.notesFiltered(q,false,selectedNoteFolder.equals("*")?null:selectedNoteFolder,pinnedFilter,page):null;
            WorkspaceCommands.UI.post(()->{if(disposed||a.isFinishing()||a.isDestroyed()||ticket!=generation)return;try{
                if(files!=null){
                    showFileRows();
                    fileHeader.removeAllViews();
                    fileFooter.removeAllViews();
                    selectionIndicator=null;
                    location.setText(category.equals("all")?(p.isEmpty()?"Mes fichiers":p):categoryName(category));
                    if(selectMode)updateSelectionToolbar();
                    breadcrumbs();
                    JSONArray rows=files.getJSONArray("items");
                    fileAdapter.submit(rows,grid,selectMode,ticket);
                    list=fileFooter;
                    if(files.optBoolean("truncated"))empty("Affichage limité aux 5 000 premiers éléments analysés.");
                    if(rows.length()==0)empty(q.isEmpty()?"Aucun élément ici. Appuie sur Créer / Importer pour ajouter un dossier ou un fichier.":"Aucun résultat dans cette catégorie.");
                    pager(files.getInt("next_offset"));
                    list=fileHeader;
                }else{
                    showLegacyRows();
                    list.removeAllViews();
                    notesHome(noteFolders,q.isEmpty());
                    for(int i=0;i<notes.length();i++)noteRow(notes.getJSONObject(i));
                    if(notes.length()==0)empty(q.isEmpty()?"Aucune note ici. Ajoute une note ou choisis un autre dossier.":"Aucune note ne correspond à ta recherche.");
                    pager(notes.length()==50?page+50:-1);
                }
            }catch(Exception e){showLegacyRows();list.removeAllViews();empty("Affichage impossible");}});
        }catch(Exception e){WorkspaceCommands.UI.post(()->{if(ticket==generation){list.removeAllViews();empty(e.getMessage());}});}});
    }
    private void pager(int next){if(offset>0){TextView prev=action("‹ Éléments précédents");list.addView(prev);prev.setOnClickListener(v->{offset=Math.max(0,offset-50);refresh();});}if(next>=0){TextView v=action("Éléments suivants ›");list.addView(v);v.setOnClickListener(w->{offset=next;refresh();});}}
    private void empty(String text){list.addView(MobileUi.text(a,text,16,muted()));}
    private String categoryName(String c){switch(c){case "video":return "Vidéos";case "image":return "Images";case "audio":return "Audio";case "document":return "Documents";case "archive":return "Archives";case "recent":return "Récents";default:return "Autres fichiers";}}
    private void breadcrumbs(){
        LinearLayout line=new LinearLayout(a);
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        list.addView(line,new LinearLayout.LayoutParams(-1,MobileUi.dp(a,48)));
        TextView home=label("⌂  Accueil",14);
        home.setMinHeight(MobileUi.dp(a,48));
        home.setGravity(android.view.Gravity.CENTER_VERTICAL);
        home.setPadding(MobileUi.dp(a,8),0,MobileUi.dp(a,6),0);
        line.addView(home);
        home.setOnClickListener(v->{folder="";category="all";offset=0;search.setText("");refresh();});
        HorizontalScrollView scroll=new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        line.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout segments=new LinearLayout(a);
        segments.setGravity(android.view.Gravity.CENTER_VERTICAL);
        scroll.addView(segments);
        if(!"all".equals(category)){
            TextView group=label(" › "+categoryName(category),13);
            group.setMinHeight(MobileUi.dp(a,46));
            group.setGravity(android.view.Gravity.CENTER_VERTICAL);
            segments.addView(group);
            group.setOnClickListener(v->{folder="";offset=0;search.setText("");refresh();});
        }
        String path=folder;
        if(!path.isEmpty()){
            String base=WorkspaceCategoryView.isContainerCategory(category)?
                WorkspaceCategoryView.storageRoot(category):"";
            if(!base.isEmpty()&&(path.equals(base)||path.startsWith(base+"/")))
                path=path.substring(base.length()).replaceFirst("^/","");
            else base="";
            String accumulating=base;
            for(String segment:path.split("/")){
                if(segment.isEmpty())continue;
                accumulating=accumulating.isEmpty()?segment:accumulating+"/"+segment;
                final String destination=accumulating;
                TextView crumb=label(" › "+segment,13);
                crumb.setMinHeight(MobileUi.dp(a,46));
                crumb.setGravity(android.view.Gravity.CENTER_VERTICAL);
                segments.addView(crumb);
                crumb.setOnClickListener(v->{folder=destination;offset=0;search.setText("");refresh();});
            }
            scroll.post(()->scroll.fullScroll(View.FOCUS_RIGHT));
        }
        TextView toggle=UiIcons.button(a,"",grid?"grid":"sort",0xff2b6fd6);
        toggle.setContentDescription("Basculer entre grille et liste");
        line.addView(toggle,new LinearLayout.LayoutParams(MobileUi.dp(a,48),-1));
        toggle.setOnClickListener(v->{grid=!grid;rememberDisplay();refresh();});
    }
    private void dashboard(){
        // Accueil : les six catégories uniquement, sans dossiers ni liste brute.
        String[] keys={"image","video","audio","document","downloads","recent"};String[] names={"Images","Vidéos","Audio","Documents","Téléchargements","Récents"};String[] icons={"image","video","audio","document","download","history"};int[] colors={0xff16ad4e,0xfffc3856,0xff9c5bdb,0xff2684f4,0xff11b559,0xffff9a1f};
        LinearLayout row=null;for(int i=0;i<keys.length;i++){if(i%3==0){row=new LinearLayout(a);list.addView(row);}String key=keys[i];TextView cell=UiIcons.button(a,names[i],icons[i],colors[i]);cell.setTag("files_category_"+key);cell.setTextColor(ink());cell.setBackground(MobileUi.bg(a,0xfff2f4f9));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,MobileUi.dp(a,76),1);lp.setMargins(MobileUi.dp(a,3),MobileUi.dp(a,5),MobileUi.dp(a,3),MobileUi.dp(a,5));row.addView(cell,lp);cell.setOnClickListener(v->{if(key.equals("downloads")){downloads();return;}category=key;folder="";offset=0;search.setText("");refresh();});}
    }
    private void fileRow(JSONObject row)throws Exception{
        String path=row.getString("path"),name=row.getString("name"),mime=row.getString("mime_type");boolean dir=row.getBoolean("directory");
        boolean tile=grid&&!dir;LinearLayout card=new LinearLayout(a);card.setOrientation(tile?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);card.setGravity(android.view.Gravity.CENTER_VERTICAL);card.setPadding(MobileUi.dp(a,4),MobileUi.dp(a,4),MobileUi.dp(a,4),MobileUi.dp(a,4));card.setBackground(MobileUi.bg(a,selected.contains(path)?0xffd7eaff:0xffffffff));card.setContentDescription((dir?"Dossier ":"Fichier ")+name);card.setFocusable(true);
        ImageView thumb=new ImageView(a);thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);thumb.setImageDrawable(UiIcons.icon(a,dir?"folder":mime.startsWith("video/")?"video":mime.startsWith("image/")?"image":mime.startsWith("audio/")?"audio":"document",dir?0xfffbbc04:0xff4e83c2,dir?34:28));thumb.setContentDescription(name);card.addView(thumb,new LinearLayout.LayoutParams(tile?-1:MobileUi.dp(a,46),MobileUi.dp(a,tile?76:44)));
        LinearLayout info=MobileUi.column(a);card.addView(info,new LinearLayout.LayoutParams(tile?-1:0,tile?-2:-1,tile?0:1));
        TextView text=label((selected.contains(path)?"✓ ":"")+name,tile?12:15);text.setMaxLines(tile?2:1);text.setPadding(MobileUi.dp(a,tile?1:8),MobileUi.dp(a,3),0,0);info.addView(text);
        TextView detail=MobileUi.text(a,dir?"Dossier":android.text.format.Formatter.formatShortFileSize(a,row.getLong("size")),11,muted());detail.setPadding(MobileUi.dp(a,tile?1:8),MobileUi.dp(a,2),0,0);info.addView(detail);
        if(tile){if(gridRow==null||gridColumn==3){gridRow=new LinearLayout(a);list.addView(gridRow);gridColumn=0;}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,MobileUi.dp(a,132),1);lp.setMargins(MobileUi.dp(a,3),MobileUi.dp(a,4),MobileUi.dp(a,3),MobileUi.dp(a,4));gridRow.addView(card,lp);gridColumn++;}
        else{if(gridRow!=null&&gridColumn<3){for(int i=gridColumn;i<3;i++)gridRow.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));}gridRow=null;gridColumn=0;if(dir){TextView next=label("›",24);card.addView(next);}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,MobileUi.dp(a,62));lp.bottomMargin=MobileUi.dp(a,2);list.addView(card,lp);}
        card.setOnClickListener(v->{
            if(selectMode){
                if(selected.contains(path))selected.remove(path);else selected.add(path);
                // Update the affected card only: do not reset scrolling or decode thumbnails again.
                boolean checked=selected.contains(path);
                card.setBackground(MobileUi.bg(a,checked?0xffd7eaff:0xffffffff));
                text.setText((checked?"✓ ":"")+name);
                if(selectionIndicator!=null)selectionIndicator.setText("✓ "+selected.size()+" sélectionné(s) · actions");
            }else if(dir){
                folder=path;offset=0;search.setText("");refresh();
            }else openFile(path,false);
        });card.setOnLongClickListener(v->{fileMenu(path);return true;});
        ThumbnailLoader.Kind thumbKind=dir?null:ThumbnailLoader.kindFor(name,mime);
        if(thumbKind==ThumbnailLoader.Kind.APK||thumbKind==ThumbnailLoader.Kind.PDF)thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if(thumbKind!=null){final int ticket=generation;ThumbnailLoader.load(a,path,0,thumbKind,new ThumbnailLoader.Result(){public boolean current(){return ticket==generation&&!a.isFinishing();}public void ready(android.graphics.Bitmap b){thumb.setImageBitmap(b);}});}
    }
    private void updateFloating(){
        if(floatingButton==null||floatingParams==null)return;
        floatingButton.setVisibility(space.equals("files")&&selectMode?View.GONE:View.VISIBLE);
        floatingParams.bottomMargin=MobileUi.dp(a,
            space.equals("files")&&audioBar!=null&&audioBar.visible()?76:14);
        floatingButton.setLayoutParams(floatingParams);
    }
    private TextView batchButton(String caption,Runnable onClick){
        TextView button=action(caption);
        button.setGravity(android.view.Gravity.CENTER);
        button.setMinHeight(MobileUi.dp(a,46));
        button.setPadding(MobileUi.dp(a,13),0,MobileUi.dp(a,13),0);
        button.setOnClickListener(v->onClick.run());
        return button;
    }
    private void endSelection(){
        selected.clear();selectMode=false;
        if(fileAdapter!=null)fileAdapter.selectionMode(false);
        updateSelectionToolbar();
    }
    private void updateSelectionToolbar(){
        if(selectionToolbar==null)return;
        selectionToolbar.removeAllViews();
        selectionToolbar.setVisibility(selectMode?View.VISIBLE:View.GONE);
        updateFloating();
        if(!selectMode)return;
        selectionToolbar.setBackgroundColor(0xffe9f1ff);
        LinearLayout heading=new LinearLayout(a);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        heading.setPadding(MobileUi.dp(a,12),0,MobileUi.dp(a,8),0);
        selectionToolbar.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        TextView count=label(selected.size()+" sélectionné(s)",15);
        count.setTag("workspace_selected_count");
        heading.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(batchButton("✕  Fermer",this::endSelection));
        LinearLayout first=new LinearLayout(a),second=new LinearLayout(a);
        first.setGravity(android.view.Gravity.CENTER_VERTICAL);
        second.setGravity(android.view.Gravity.CENTER_VERTICAL);
        selectionToolbar.addView(first,new LinearLayout.LayoutParams(-1,-2));
        selectionToolbar.addView(second,new LinearLayout.LayoutParams(-1,-2));
        addSelectionAction(first,batchButton("Partager",this::shareSelected));
        addSelectionAction(first,batchButton("Copier",()->batchAction(0)));
        addSelectionAction(first,batchButton("Déplacer",()->batchAction(1)));
        TextView rename=batchButton("Renommer",()->{
            if(selected.size()==1)renameItem(selected.iterator().next());
        });
        rename.setAlpha(selected.size()==1?1f:0.4f);
        rename.setEnabled(selected.size()==1);
        addSelectionAction(second,rename);
        addSelectionAction(second,batchButton("Corbeille",()->batchAction(2)));
        TextView more=batchButton("⋮ Plus",this::selectionMore);
        more.setTag("workspace_selection_more");
        more.setContentDescription("Plus d'options : partager, enregistrer sur le téléphone, ouvrir avec et propriétés");
        addSelectionAction(second,more);
    }
    /** Equal-width actions keep every label and the overflow visible on narrow phones. */
    private void addSelectionAction(LinearLayout row,TextView button){
        button.setTextSize(14);
        button.setMinHeight(MobileUi.dp(a,48));
        button.setMinWidth(MobileUi.dp(a,48));
        button.setPadding(MobileUi.dp(a,3),MobileUi.dp(a,5),MobileUi.dp(a,3),MobileUi.dp(a,5));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MobileUi.dp(a,48),-2,1);
        lp.setMargins(MobileUi.dp(a,2),MobileUi.dp(a,1),MobileUi.dp(a,2),MobileUi.dp(a,1));
        row.addView(button,lp);
    }
    private void renameItem(String path){
        boolean directory=false;
        try{directory=new WorkspaceStore(a).file(path).isDirectory();}
        catch(Exception e){toast("Fichier inaccessible");return;}
        WorkspaceRenameDialog.rename(a,
            path.substring(path.lastIndexOf('/')+1),directory,
            name->work(()->{
                String parent=path.contains("/")?path.substring(0,path.lastIndexOf('/')):"";
                new WorkspaceStore(a).move(path,WorkspacePaths.child(parent,name));
                WorkspaceCommands.UI.post(()->{
                    selected.remove(path);
                    if(selected.isEmpty())selectMode=false;
                    updateSelectionToolbar();
                });
                return "Élément renommé";
            }));
    }
    /** Android Sharesheet with URI permissions for all selected files. */
    private void shareSelected(){
        if(selected.isEmpty()){toast("Sélectionne au moins un fichier");return;}
        java.util.ArrayList<Uri> uris=new java.util.ArrayList<>();
        java.util.ArrayList<String> types=new java.util.ArrayList<>();
        int skipped=0;
        try{
            WorkspaceStore store=new WorkspaceStore(a);
            for(String path:new java.util.ArrayList<>(selected)){
                if(store.file(path).isDirectory()){skipped++;continue;}
                uris.add(store.uri(path));
                types.add(store.mime(path));
            }
        }catch(Exception e){toast("Partage impossible : "+e.getMessage());return;}
        if(uris.isEmpty()){
            toast("Sélectionne un fichier : les dossiers ne sont pas partageables directement");
            return;
        }
        String mime=types.get(0);
        for(String type:types)if(!mime.equals(type)){mime="*/*";break;}
        boolean multiple=uris.size()>1;
        Intent intent=new Intent(multiple?Intent.ACTION_SEND_MULTIPLE:Intent.ACTION_SEND);
        intent.setType(mime);
        if(multiple)intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);
        else intent.putExtra(Intent.EXTRA_STREAM,uris.get(0));
        ClipData clip=ClipData.newRawUri("Fichier",uris.get(0));
        for(int i=1;i<uris.size();i++)clip.addItem(new ClipData.Item(uris.get(i)));
        intent.setClipData(clip);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{
            a.startActivity(Intent.createChooser(intent,
                multiple?"Partager "+uris.size()+" fichiers":"Partager le fichier"));
            if(skipped>0)toast(skipped+" dossier(s) ignoré(s) pour le partage");
        }catch(Exception e){toast("Aucune application disponible pour partager");}
    }
    /** All secondary actions remain accessible through the overflow menu. */
    private void selectionMore(){
        if(selected.isEmpty()){toast("Sélectionne un fichier");return;}
        final String[] items={"Partager…","Enregistrer sur le téléphone","Ouvrir avec…",
            "Propriétés / informations","Copier","Déplacer","Renommer","Mettre à la corbeille"};
        new AgentDialog.Builder(a).setTitle(selected.size()+" élément(s) sélectionné(s)")
            .setItems(items,(d,index)->{
                switch(index){
                    case 0:shareSelected();break;
                    case 1:saveSelectedToPhone();break;
                    case 2:
                        if(selected.size()==1)openWithExternal(selected.iterator().next());
                        else toast("Choisis un seul fichier pour l'ouvrir");
                        break;
                    case 3:
                        if(selected.size()==1)showSelectedInfo(selected.iterator().next());
                        else showBatchInfo();
                        break;
                    case 4:batchAction(0);break;
                    case 5:batchAction(1);break;
                    case 6:
                        if(selected.size()==1)renameItem(selected.iterator().next());
                        else toast("Le renommage demande un seul élément");
                        break;
                    case 7:batchAction(2);break;
                }
            }).setNegativeButton("Fermer",null).show();
    }
    private void showSelectedInfo(String path){
        WorkspaceCommands.IO.execute(()->{
            try{
                File file=new WorkspaceStore(a).file(path);
                if(!file.exists())throw new IOException("Fichier introuvable");
                String description="Nom : "+file.getName()+
                    "\\nType : "+(file.isDirectory()?"Dossier":new WorkspaceStore(a).mime(path))+
                    "\\nTaille : "+android.text.format.Formatter.formatShortFileSize(a,file.length())+
                    "\\nModifié : "+android.text.format.DateFormat.format("dd MMM yyyy HH:mm",file.lastModified())+
                    "\\nChemin : "+path;
                WorkspaceCommands.UI.post(()->{
                    if(!disposed&&!a.isFinishing()&&!a.isDestroyed())
                        new AgentDialog.Builder(a).setTitle("Propriétés").setMessage(description)
                            .setPositiveButton("OK",null).show();
                });
            }catch(Exception e){WorkspaceCommands.UI.post(()->toast(e.getMessage()));}
        });
    }
    private void showBatchInfo(){
        WorkspaceCommands.IO.execute(()->{
            int files=0,folders=0;long bytes=0;
            try{
                WorkspaceStore store=new WorkspaceStore(a);
                for(String path:new java.util.ArrayList<>(selected)){
                    File file=store.file(path);
                    if(file.isDirectory())folders++;
                    else{files++;bytes+=file.length();}
                }
                final String description=files+" fichier(s), "+folders+" dossier(s)"+
                    "\\nTaille des fichiers : "+android.text.format.Formatter.formatShortFileSize(a,bytes);
                WorkspaceCommands.UI.post(()->{
                    if(!disposed&&!a.isFinishing()&&!a.isDestroyed())
                        new AgentDialog.Builder(a).setTitle("Sélection").setMessage(description)
                            .setPositiveButton("OK",null).show();
                });
            }catch(Exception e){WorkspaceCommands.UI.post(()->toast(e.getMessage()));}
        });
    }
    /** Save single files with Android Save As, or multiple items to an Android folder. */
    private void saveSelectedToPhone(){
        if(selected.isEmpty()){toast("Sélectionne un fichier");return;}
        savePathsToPhone(new java.util.ArrayList<>(selected));
    }
    private void savePathsToPhone(java.util.List<String> snapshot){
        if(snapshot.isEmpty()){toast("Sélectionne un fichier");return;}
        try{
            if(snapshot.size()==1&&new WorkspaceStore(a).file(snapshot.get(0)).isFile()){
                exportPicker(snapshot.get(0));
                return;
            }
            Intent request=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            request.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            pendingPhoneExport=snapshot;
            a.startActivityForResult(request,EXPORT_FOLDER);
        }catch(Exception e){toast("Choix du dossier Android impossible");}
    }
    private void batchAction(int operation){
        if(batchRunning){toast("Opération en cours…");return;}
        if(selected.isEmpty()){toast("Sélectionne un fichier ou un dossier");return;}
        java.util.List<String> paths=new java.util.ArrayList<>(selected);
        if(operation==2)
            confirm("Mettre "+paths.size()+" élément(s) à la corbeille ?",
                ()->selectionBatch(paths,2,""));
        else {
            String first=folder;
            if(first.isEmpty()&&WorkspaceCategoryView.isContainerCategory(category))
                first=WorkspaceCategoryView.storageRoot(category);
            chooseDestinationAt(paths,operation,first);
        }
    }
    private void chooseDestinationAt(java.util.List<String> paths,int operation,String at){
        WorkspaceCommands.IO.execute(()->{
            String dest=at;
            try{
                WorkspaceStore store=new WorkspaceStore(a);
                if(!dest.isEmpty()&&!store.file(dest).isDirectory())dest="";
                JSONObject page=store.list(dest,"",0);
                java.util.List<String> destinations=new java.util.ArrayList<>();
                java.util.List<String> choices=new java.util.ArrayList<>();
                choices.add("✓ Ici : "+(dest.isEmpty()?"Mes fichiers":dest));
                choices.add("↑ Dossier parent");
                choices.add("Saisir un chemin…");
                JSONArray rows=page.getJSONArray("items");
                for(int i=0;i<rows.length();i++){
                    JSONObject entry=rows.getJSONObject(i);
                    if(entry.optBoolean("directory")){
                        choices.add("📁 "+entry.optString("name"));
                        destinations.add(entry.getString("path"));
                    }
                }
                final String current=dest;
                WorkspaceCommands.UI.post(()->{
                    if(disposed||a.isFinishing()||a.isDestroyed())return;
                    new AgentDialog.Builder(a)
                        .setTitle(operation==0?"Copier vers…":"Déplacer vers…")
                        .setItems(choices.toArray(new String[0]),(d,n)->{
                            if(n==0)selectionBatch(paths,operation,current);
                            else if(n==1){
                                String parent=current.contains("/")?
                                    current.substring(0,current.lastIndexOf('/')):"";
                                chooseDestinationAt(paths,operation,parent);
                            }else if(n==2)
                                prompt("Chemin du dossier",current,
                                    value->selectionBatch(paths,operation,value));
                            else chooseDestinationAt(paths,operation,destinations.get(n-3));
                        }).setNegativeButton("Annuler",null).show();
                });
            }catch(Exception e){WorkspaceCommands.UI.post(()->{
                if(!disposed&&!a.isFinishing()&&!a.isDestroyed())toast(e.getMessage());
            });}
        });
    }
    private void selectionBatch(java.util.List<String> paths,int operation,String destination){
        if(batchRunning)return;batchRunning=true;toast("En cours…");
        WorkspaceCommands.IO.execute(()->{
            JSONObject report;
            try{report=WorkspaceBatch.run(a.getApplicationContext(),paths,operation,destination);}
            catch(Exception e){WorkspaceCommands.UI.post(()->{batchRunning=false;if(!disposed&&!a.isFinishing()&&!a.isDestroyed())toast(e.getMessage());});return;}
            WorkspaceCommands.UI.post(()->{
                batchRunning=false;if(disposed||a.isFinishing()||a.isDestroyed())return;
                JSONArray succeeded=report.optJSONArray("succeeded"),failed=report.optJSONArray("failed");
                if(space.equals("files")){for(int i=0;i<succeeded.length();i++)selected.remove(succeeded.optString(i));selectMode=!selected.isEmpty();updateSelectionToolbar();}
                toast(succeeded.length()+" / "+paths.size()+" élément(s) traité(s)"+
                    (failed.length()==0?"":" · "+failed.length()+" échec(s) : "+failed.optJSONObject(0).optString("error")));
                refresh();
            });
        });
    }
    private void notesHome(JSONArray folders,boolean showFolders)throws Exception{
        final boolean root=notesFolder.equals("*"),unfiled=notesFolder.isEmpty();
        location.setText(notesPinned?"★ Favoris":root?"Mes notes":unfiled?"Sans dossier":"Mes notes");
        // Warm compact filter row. The list and search remain native Android controls.
        LinearLayout strip=new LinearLayout(a);strip.setGravity(android.view.Gravity.CENTER_VERTICAL);
        HorizontalScrollView scroll=new HorizontalScrollView(a);scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(strip);list.addView(scroll,new LinearLayout.LayoutParams(-1,MobileUi.dp(a,56)));
        notesFilter(strip,"Dossiers",root&&!notesPinned,"*",false);
        notesFilter(strip,"★ Favoris",notesPinned,"*",true);
        notesFilter(strip,"Sans dossier",unfiled&&!notesPinned,"",false);
        if(!root&&!unfiled&&!notesPinned){
            JSONObject current=findNoteFolder(folders,notesFolder);
            if(current==null){notesFolder="*";offset=0;refresh();return;}
            location.setText(current.optString("emoji")+" "+current.optString("name"));
            LinearLayout bread=new LinearLayout(a);bread.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView back=label("‹  Accueil",14);back.setTextColor(0xffe8bc7e);bread.addView(back);
            back.setOnClickListener(v->{notesFolder="*";offset=0;refresh();});
            TextView path=label(" › "+NotesFolderDialogs.path(folders,notesFolder),13);
            path.setMaxLines(2);path.setTextColor(0xffe4d7c7);
            bread.addView(path,new LinearLayout.LayoutParams(0,-2,1));
            list.addView(bread);
        }
        if(!showFolders||notesPinned||unfiled)return;
        LinearLayout top=new LinearLayout(a);top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView heading=label(root?"Mes dossiers":"Sous-dossiers",18);
        heading.setTypeface(null,android.graphics.Typeface.BOLD);
        heading.setTextColor(0xfff6e2c8);
        top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        TextView add=action(root?"＋ Dossier":"＋ Sous-dossier");add.setTextColor(0xffefbd7b);
        add.setBackground(MobileUi.bg(a,0xff39281a));top.addView(add);
        String parent=root?"":notesFolder;
        add.setOnClickListener(v->NotesFolderDialogs.edit(a,null,parent,this::refresh));
        list.addView(top,new LinearLayout.LayoutParams(-1,MobileUi.dp(a,56)));
        // Show only direct children; descendants are reached by opening a folder.
        LinearLayout gridLine=null;int cell=0;
        for(int i=0;i<folders.length();i++){
            JSONObject folder=folders.getJSONObject(i);
            if(!parent.equals(folder.optString("parent_id","")))continue;
            if(cell%3==0){gridLine=new LinearLayout(a);list.addView(gridLine,new LinearLayout.LayoutParams(-1,-2));}
            final String folderId=folder.getString("id");
            int children=0;
            for(int j=0;j<folders.length();j++)if(folderId.equals(folders.getJSONObject(j).optString("parent_id","")))children++;
            String suffix=children==0?"":(" · "+children+" sous-d.");
            TextView card=label(folder.optString("emoji","📁")+"\n"+folder.optString("name")+"\n"+
                folder.optInt("note_count")+" notes"+suffix,13);
            card.setTextColor(0xffffffff);card.setMaxLines(4);
            card.setGravity(android.view.Gravity.CENTER);card.setPadding(MobileUi.dp(a,7),MobileUi.dp(a,8),MobileUi.dp(a,7),MobileUi.dp(a,8));
            android.graphics.drawable.GradientDrawable warm=MobileUi.bg(a,android.graphics.Color.parseColor(folder.optString("color","#9F6427")));
            warm.setStroke(MobileUi.dp(a,1),0x668c765c);card.setBackground(warm);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,MobileUi.dp(a,118),1);
            lp.setMargins(MobileUi.dp(a,3),MobileUi.dp(a,5),MobileUi.dp(a,3),MobileUi.dp(a,6));
            gridLine.addView(card,lp);
            card.setOnClickListener(v->{notesFolder=folderId;notesPinned=false;offset=0;search.setText("");refresh();});
            card.setOnLongClickListener(v->{folderActions(folder);return true;});
            cell++;
        }
        // Keep the last line aligned in a three-column grid without stretching remaining tiles.
        if(cell%3!=0&&gridLine!=null){
            for(int i=cell%3;i<3;i++)gridLine.addView(new android.view.View(a),
                new LinearLayout.LayoutParams(0,MobileUi.dp(a,1),1));
        }
        TextView recent=label(root?"Notes récentes":"Notes dans ce dossier",17);
        recent.setTextColor(0xffeec08b);
        recent.setTypeface(null,android.graphics.Typeface.BOLD);
        list.addView(recent);
    }
    private JSONObject findNoteFolder(JSONArray folders,String folderId){
        for(int i=0;i<folders.length();i++){
            JSONObject folder=folders.optJSONObject(i);
            if(folder!=null&&folderId.equals(folder.optString("id")))return folder;
        }
        return null;
    }
    private void notesFilter(LinearLayout row,String name,boolean active,String folderId,boolean pin){
        TextView item=action(name);
        item.setTextSize(13);
        item.setTextColor(active?0xffffffff:0xffdfc9ac);
        item.setBackground(MobileUi.bg(a,active?0xff97571c:0xff30251e));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,MobileUi.dp(a,42));
        lp.setMargins(MobileUi.dp(a,3),MobileUi.dp(a,5),MobileUi.dp(a,5),MobileUi.dp(a,4));
        row.addView(item,lp);
        item.setOnClickListener(v->{notesFolder=folderId;notesPinned=pin;offset=0;refresh();});
    }
    private void folderActions(JSONObject folder){
        String id=folder.optString("id");
        new AgentDialog.Builder(a).setTitle(folder.optString("emoji")+" "+folder.optString("name"))
            .setItems(new String[]{"Ouvrir","Créer un sous-dossier","Nom, couleur et emoji",
                "Déplacer le dossier","Supprimer (notes et sous-dossiers conservés)"},(d,i)->{
                if(i==0){notesFolder=id;notesPinned=false;offset=0;refresh();}
                else if(i==1)NotesFolderDialogs.edit(a,null,id,this::refresh);
                else if(i==2)NotesFolderDialogs.edit(a,folder,this::refresh);
                else if(i==3)NotesFolderDialogs.choose(a,folder.optString("parent_id",""),chosen->
                    work(()->{
                        WorkspaceStore store=new WorkspaceStore(a);
                        store.saveNoteFolder(id,folder.getString("name"),folder.getString("emoji"),
                            folder.getString("color"),chosen);
                        return "Dossier déplacé";
                    }));
                else new AgentDialog.Builder(a).setTitle("Supprimer ce dossier ?")
                    .setMessage("Les notes et les sous-dossiers seront déplacés dans le dossier parent. Aucun contenu ne sera effacé.")
                    .setNegativeButton("Annuler",null)
                    .setPositiveButton("Supprimer le dossier",(dialog,w)->work(()->{
                        new WorkspaceStore(a).deleteNoteFolder(id);
                        notesFolder="*";notesPinned=false;
                        return "Dossier retiré ; notes et sous-dossiers conservés";
                    })).show();
            }).show();
    }
    private void noteRow(JSONObject n)throws Exception{
        final String id=n.getString("id"),name=n.getString("title");
        LinearLayout card=MobileUi.column(a);
        card.setPadding(MobileUi.dp(a,17),MobileUi.dp(a,14),MobileUi.dp(a,15),MobileUi.dp(a,14));
        card.setBackground(MobileUi.bg(a,0xff2c211b));
        LinearLayout.LayoutParams margin=new LinearLayout.LayoutParams(-1,-2);
        margin.setMargins(MobileUi.dp(a,1),MobileUi.dp(a,4),MobileUi.dp(a,1),MobileUi.dp(a,8));
        list.addView(card,margin);
        LinearLayout titleRow=new LinearLayout(a);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.addView(titleRow,new LinearLayout.LayoutParams(-1,-2));
        TextView t=label((n.optBoolean("pinned")?"★  ":"▤  ")+name,17);
        t.setTextColor(0xffffebd3);t.setMaxLines(2);
        t.setPadding(MobileUi.dp(a,3),MobileUi.dp(a,2),MobileUi.dp(a,3),MobileUi.dp(a,2));
        t.setTypeface(null,android.graphics.Typeface.BOLD);
        titleRow.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        TextView dots=label("⋮",23);dots.setTextColor(0xffe5ba85);
        dots.setContentDescription("Options de la note");
        dots.setGravity(android.view.Gravity.CENTER);
        dots.setPadding(0,0,0,0);
        titleRow.addView(dots,new LinearLayout.LayoutParams(MobileUi.dp(a,44),MobileUi.dp(a,44)));
        dots.setOnClickListener(v->showNoteMenu(n));
        String excerpt=n.optString("preview","").replace('\n',' ').trim();
        if(!excerpt.isEmpty()){
            TextView snippet=MobileUi.text(a,excerpt,13,muted());
            snippet.setMaxLines(2);snippet.setTextColor(0xffd0bca6);snippet.setPadding(MobileUi.dp(a,3),MobileUi.dp(a,5),MobileUi.dp(a,3),0);card.addView(snippet);
        }
        TextView date=MobileUi.text(a,android.text.format.DateFormat.format("dd MMM · HH:mm",n.getLong("updated")).toString(),12,muted());
        date.setPadding(0,MobileUi.dp(a,10),0,0);date.setTextColor(0xffc0a68a);card.addView(date);
        card.setOnClickListener(v->openNote(id));
        card.setOnLongClickListener(v->{showNoteMenu(n);return true;});
    }
    private void showNoteMenu(JSONObject n){
        String id=n.optString("id"),name=n.optString("title");
        String pin=n.optBoolean("pinned")?"Désépingler":"Épingler";
            new AgentDialog.Builder(a).setTitle(name)
                .setItems(new String[]{"Ouvrir","Déplacer dans un dossier",pin,"Mettre à la corbeille"},(d,i)->{
                    if(i==0)openNote(id);
                    else if(i==1)NotesFolderDialogs.choose(a,n.optString("folder_id",""),chosen->
                        work(()->{new WorkspaceStore(a).moveNote(id,chosen,n.getInt("revision"));return "Note déplacée";}));
                    else if(i==2)work(()->{
                        WorkspaceStore s=new WorkspaceStore(a);JSONObject latest=s.note(id);
                        s.saveNote(id,latest.getString("title"),latest.getString("body"),
                            latest.getString("source_url"),!latest.getBoolean("pinned"),latest.getInt("revision"));
                        return "Épinglage actualisé";
                    });
                    else confirm("Mettre cette note à la corbeille ?",()->work(()->{
                        new WorkspaceStore(a).deleteNote(id,true,n.getInt("revision"));
                        return "Note dans la corbeille";
                    }));
                }).show();
    }
    private void openNote(String id){
        Intent intent=new Intent(a,NoteEditorActivity.class).putExtra("id",id);
        if(id.isEmpty()&&!notesFolder.equals("*"))intent.putExtra("folder_id",notesFolder);
        a.startActivity(intent);
    }
    private void chooseCategory(Runnable next){
        new AgentDialog.Builder(a).setTitle("Dans quelle catégorie ?")
            .setItems(new String[]{"Images","Vidéos","Audio","Documents"},(d,i)->{
                category=new String[]{"image","video","audio","document"}[i];
                folder="";offset=0;search.setText("");refresh();next.run();
            }).setNegativeButton("Annuler",null).show();
    }
    private boolean needsCategory(){
        return folder.isEmpty()&&!WorkspaceCategoryView.isContainerCategory(category);
    }
    private void createMenu(){
        if(needsCategory()){chooseCategory(this::createMenu);return;}
        String targetFolder=folder,targetCategory=category;
        new AgentDialog.Builder(a).setTitle("Ajouter dans "+(folder.isEmpty()?categoryName(category):folder))
            .setItems(new String[]{"Importer depuis le téléphone","Créer un dossier","Créer un document texte","Télécharger depuis un lien"},
                (d,i)->{
                    if(i==0){importPicker();return;}
                    if(i==3){WorkspaceDownloadDialog.show(a,targetCategory,targetFolder,this::refresh);return;}
                    if(i==1)prompt("Nom du dossier","",name->work(()->{
                        WorkspaceStore s=new WorkspaceStore(a);
                        String dest=WorkspaceCategoryView.destination(s,targetCategory,targetFolder);
                        s.mkdir(WorkspacePaths.child(dest,name));return "Dossier créé dans "+categoryName(targetCategory);
                    }));
                    if(i==2)prompt("Nom du document","Document.txt",name->work(()->{
                        WorkspaceStore s=new WorkspaceStore(a);
                        String dest=WorkspaceCategoryView.destination(s,targetCategory,targetFolder);
                        s.writeText(WorkspacePaths.child(dest,name),"",false);return "Document créé";
                    }));
                }).show();
    }
    private void options(){
        boolean home=space.equals("files")&&folder.isEmpty()&&"all".equals(category);
        String[] choices=!space.equals("files")?new String[]{"Actualiser","Corbeille"}:
            home?new String[]{"Actualiser","Téléchargements","Corbeille","Analyser le stockage CHK"}:
            new String[]{"Actualiser","Téléchargements","Corbeille",
                grid?"Afficher en liste":"Afficher en grille","Trier","Sélectionner plusieurs",
                folder.isEmpty()?"Analyser le stockage CHK":"Analyser ce dossier"};
        new AgentDialog.Builder(a).setTitle("Options").setItems(choices,(d,i)->{
            if(i==0)refresh();
            else if(!space.equals("files"))trash();
            else if(i==1)downloads();
            else if(i==2)trash();
            else if(i==choices.length-1)WorkspaceAuditDialog.show(a,folder);
            else if(i==3){grid=!grid;rememberDisplay();refresh();}
            else if(i==4)new AgentDialog.Builder(a).setTitle("Trier par")
                .setItems(new String[]{"Nom","Plus récents","Plus volumineux"},(x,n)->{
                    sort=new String[]{"name","date","size"}[n];rememberDisplay();offset=0;refresh();
                }).show();
            else{selectMode=true;selected.clear();refresh();}
        }).show();
    }
    private void fileMenu(String path){boolean directory=false;try{directory=new WorkspaceStore(a).file(path).isDirectory();}catch(Exception ignored){}final boolean dir=directory;new AgentDialog.Builder(a).setTitle(path.substring(path.lastIndexOf('/')+1)).setItems(dir?new String[]{"Renommer","Déplacer","Mettre à la corbeille","Enregistrer sur le téléphone","Propriétés"}:new String[]{"Ouvrir","Partager","Enregistrer sur le téléphone","Renommer","Déplacer","Modifier le texte","Mettre à la corbeille","Copier","Monter dans Studio","Informations du média","Ouvrir avec…","Convertir…"},(d,i)->{int choice=dir?new int[]{3,4,6,11,9}[i]:i;switch(choice){
        case 0:openFile(path,false);break;case 1:openFile(path,true);break;case 2:savePathsToPhone(java.util.Collections.singletonList(path));break;
        case 3:renameItem(path);break;
        case 4:prompt("Chemin de destination","",name->work(()->{new WorkspaceStore(a).move(path,name);return "Élément déplacé";}));break;
        case 5:editText(path);break;
        case 7:prompt("Destination de la copie","",destination->work(()->{WorkspaceCatalog.copy(a,path,destination);return "Fichier copié";}));break;
        case 8:a.startActivity(new Intent(a,VideoEditorActivity.class).putExtra(path.toLowerCase(java.util.Locale.ROOT).endsWith(".json")?"project_path":"add_path",path));break;
        case 9:showSelectedInfo(path);break;
        case 10:openWithExternal(path);break;
        case 12:convertFileDialog(path);break;
        case 11:savePathsToPhone(java.util.Collections.singletonList(path));break;
        case 6:confirm("Mettre cet élément à la corbeille ?",()->work(()->{new WorkspaceStore(a).trash(path);return "Élément dans la corbeille";}));break;
    }}).setNegativeButton("Fermer",null).show();}
    private void convertFileDialog(String path){
        WorkspaceCommands.IO.execute(()->{
            try{
                WorkspaceStore store=new WorkspaceStore(a);
                JSONObject info=FileFormats.detect(a,path);
                String[] formats=MediaConverter.isMediaInput(store,path,info)
                    ?("audio".equals(info.optString("kind"))||store.mime(path).startsWith("audio/")
                        ?new String[]{"mp3","wav","flac","m4a","aac","ogg","opus"}
                        :new String[]{"mp4","mov","mkv","avi","webm","3gp","gif","mp3","wav","flac","m4a","aac","ogg","opus"})
                    :"image".equals(info.optString("kind"))?new String[]{"png","jpg","webp"}
                    :java.util.Arrays.asList("csv","tsv").contains(info.optString("format"))?new String[]{"csv","xlsx","txt","pdf","docx"}
                    :java.util.Arrays.asList("text","document").contains(info.optString("kind"))?new String[]{"txt","pdf","docx","pptx","json"}:new String[0];
                WorkspaceCommands.UI.post(()->{
                    if(disposed||a.isFinishing()||a.isDestroyed())return;
                    if(formats.length==0){toast("Aucune conversion prise en charge pour ce format");return;}
                    new AgentDialog.Builder(a).setTitle("Convertir une copie").setItems(formats,(d,i)->{
                        String format=formats[i];
                        int dot=path.lastIndexOf('.'),slash=path.lastIndexOf('/');
                        String base=dot>slash?path.substring(0,dot):path;
                        String suggestion=base+" - converti."+format;
                        if("mp3".equals(format)){
                            int[] rates={320,256,192,128};
                            new AgentDialog.Builder(a).setTitle("Qualité MP3").setItems(new String[]{"320 kb/s · radio","256 kb/s","192 kb/s","128 kb/s · fichier léger"},(q,j)->{
                                prompt("Destination de la copie",suggestion,destination->convertWithCancel(path,destination,format,rates[j]));
                            }).setNegativeButton("Annuler",null).show();
                        }else prompt("Destination de la copie",suggestion,destination->convertWithCancel(path,destination,format,0));
                    }).setNegativeButton("Annuler",null).show();
                });
            }catch(Exception e){WorkspaceCommands.UI.post(()->toast(e.getMessage()));}
        });
    }
    private void convertWithCancel(String source,String destination,String format,int bitrate){
        java.util.concurrent.atomic.AtomicBoolean active=new java.util.concurrent.atomic.AtomicBoolean(true);
        android.app.AlertDialog dialog=new AgentDialog.Builder(a).setTitle("Conversion locale")
            .setMessage("Création de la copie "+format.toUpperCase(java.util.Locale.ROOT)+"…\nLe fichier original reste intact.")
            .setCancelable(false).setNegativeButton("Annuler",(d,i)->{active.set(false);toast("Arrêt demandé");}).create();
        dialog.show();
        WorkspaceCommands.IO.execute(()->{
            String message;
            try{
                JSONObject args=new JSONObject().put("path",source).put("destination",destination).put("format",format);
                if(bitrate>0)args.put("bitrate_kbps",bitrate);
                UniversalFiles.convert(a.getApplicationContext(),args,new AgentClient.ResultCallback(){
                    public void finish(boolean ok,String result){}
                    public boolean isActive(){return active.get();}
                });
                message="Copie convertie : "+destination;
            }catch(Exception e){message=e.getMessage();}
            final String result=message;
            WorkspaceCommands.UI.post(()->{
                if(disposed||a.isFinishing()||a.isDestroyed())return;
                if(dialog.isShowing())dialog.dismiss();
                toast(result);refresh();
            });
        });
    }
    private void openOtherFile(String path){try{WorkspaceStore store=new WorkspaceStore(a);Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(store.uri(path),store.mime(path)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);a.startActivity(Intent.createChooser(view,"Ouvrir le fichier"));}catch(Exception ex){toast("Fichier illisible");}}
    private void openFile(String path,boolean share){
        if(!share){
            WorkspaceCommands.IO.execute(()->{
                try{
                    JSONObject info=FileFormats.detect(a,path);
                    String extensionMime=new WorkspaceStore(a).mime(path);
                    boolean sound=info.optString("kind").equals("audio")
                        ||info.optString("kind").equals("media")&&extensionMime.startsWith("audio/");
                    boolean video=info.optString("mime_type",extensionMime).startsWith("video/")
                        ||extensionMime.startsWith("video/");
                    boolean animatedGif="gif".equals(info.optString("format"))
                        ||"image/gif".equalsIgnoreCase(extensionMime)
                        ||path.toLowerCase(java.util.Locale.ROOT).endsWith(".gif");
                    boolean model="glb".equals(info.optString("format"))||FileFormats.extension(path).equals("glb");
                    a.runOnUiThread(()->{
                        if(a.isFinishing())return;
                        if(sound&&audioBar!=null)audioBar.open(path);
                        else a.startActivity(new Intent(a,(video||animatedGif)?MediaPreviewActivity.class:model?GlbViewerActivity.class:FileViewerActivity.class).putExtra("path",path));
                    });
                }catch(Exception ex){a.runOnUiThread(()->toast(ex.getMessage()));}
            });return;
        }
        try{
            WorkspaceStore store=new WorkspaceStore(a);Uri uri=store.uri(path);
            Intent intent=new Intent(Intent.ACTION_SEND).setType(store.mime(path)).putExtra(Intent.EXTRA_STREAM,uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri("Fichier",uri));
            a.startActivity(Intent.createChooser(intent,"Partager le fichier"));
        }catch(Exception e){toast("Partage impossible : "+e.getMessage());}
    }

    private void openWithExternal(String path){
        try{
            WorkspaceStore store=new WorkspaceStore(a);
            if(store.file(path).isDirectory()){
                toast("Choisis un fichier pour l'ouvrir avec une application");return;
            }
            Uri uri=store.uri(path);
            Intent intent=new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri,store.mime(path));
            intent.setClipData(ClipData.newRawUri("Fichier",uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(intent,"Ouvrir avec"));
        }catch(Exception e){toast("Aucune application compatible");}
    }
    private String importCategory="all";
    private void importPicker(){
        if(needsCategory()){chooseCategory(this::importPicker);return;}
        importFolder=folder;importCategory=category;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType(folder.isEmpty()&&"video".equals(category)?"video/*":
                folder.isEmpty()&&"image".equals(category)?"image/*":
                folder.isEmpty()&&"audio".equals(category)?"audio/*":"*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{a.startActivityForResult(i,IMPORT);}catch(Exception e){toast("Sélecteur Android indisponible");}
    }
    private void exportPicker(String path){exportPath=path;try{WorkspaceStore s=new WorkspaceStore(a);Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(s.mime(path)).putExtra(Intent.EXTRA_TITLE,path.substring(path.lastIndexOf('/')+1));a.startActivityForResult(i,EXPORT);}catch(Exception e){toast(e.getMessage());}}
    public boolean result(int request,int result,Intent data){
        if(request==TRASH_SCREEN){refresh();return true;}
        if(request!=IMPORT&&request!=EXPORT&&request!=EXPORT_FOLDER)return false;
        if(result!=Activity.RESULT_OK||data==null){
            if(request==EXPORT_FOLDER)pendingPhoneExport.clear();
            return true;
        }
        if(request==EXPORT_FOLDER){
            Uri destination=data.getData();
            final java.util.List<String> paths=new java.util.ArrayList<>(pendingPhoneExport);
            pendingPhoneExport.clear();
            if(destination==null||paths.isEmpty()){toast("Aucun dossier choisi");return true;}
            work(()->WorkspacePhoneExport.save(a.getApplicationContext(),paths,destination));
            return true;
        }
        if(request==IMPORT){
            java.util.LinkedHashSet<Uri> uris=new java.util.LinkedHashSet<>();
            ClipData clip=data.getClipData();
            if(clip!=null){
                if(clip.getItemCount()>50){toast("Sélectionne 50 fichiers maximum à la fois.");return true;}
                for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());
            }else if(data.getData()!=null)uris.add(data.getData());
            if(uris.isEmpty()){toast("Aucun fichier sélectionné");return true;}
            runImports(new java.util.ArrayList<>(uris),null,importFolder,importCategory);
        }else {Uri target=data.getData();String path=exportPath;work(()->{try(InputStream in=new FileInputStream(new WorkspaceStore(a).file(path));OutputStream out=a.getContentResolver().openOutputStream(target)){if(out==null)throw new IOException("Destination inaccessible");byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}return "Fichier exporté";});}return true;
    }
    private void editText(String path){a.startActivity(new Intent(a,FileViewerActivity.class).putExtra("path",path));}

    private void trash(){
        a.startActivityForResult(new Intent(a,WorkspaceTrashActivity.class).putExtra("space",space),TRASH_SCREEN);
    }
    private void downloads(){
        WorkspaceCommands.IO.execute(()->{
            final java.util.List<String> names=new java.util.ArrayList<>();
            final java.util.List<String> labels=new java.util.ArrayList<>();
            try{
                JSONArray files=new WorkspaceStore(a).downloads();
                for(int i=0;i<files.length();i++){
                    JSONObject file=files.getJSONObject(i);names.add(file.getString("name"));
                    labels.add(file.getString("name")+" · "+android.text.format.Formatter.formatShortFileSize(a,file.getLong("size")));
                }
            }catch(Exception e){WorkspaceCommands.UI.post(()->{if(!disposed&&!a.isFinishing()&&!a.isDestroyed())toast(e.getMessage());});return;}
            WorkspaceCommands.UI.post(()->{
                if(disposed||a.isFinishing()||a.isDestroyed())return;
                if(names.isEmpty()){toast("Aucun téléchargement terminé. Les fichiers en cours apparaîtront à la fin.");return;}
                new AgentDialog.Builder(a).setTitle("Téléchargements terminés · importer")
                    .setItems(labels.toArray(new String[0]),(d,i)->{
                        importFromCenter(names.get(i));
                    }).setNegativeButton("Fermer",null).show();
            });
        });
    }
    void importFromCenter(String name){
        if(needsCategory())chooseCategory(()->importSelectedDownload(name));
        else importSelectedDownload(name);
    }
    private void importSelectedDownload(String name){
        runImports(java.util.Collections.emptyList(),name,folder,category);
    }

    private AlertDialog importDialog;
    private void runImports(java.util.List<Uri> uris,String download,String destFolder,String destCategory){
        if(importDialog!=null){toast("Une importation est déjà en cours.");return;}
        int total=download==null?uris.size():1;
        java.util.concurrent.atomic.AtomicBoolean stop=new java.util.concurrent.atomic.AtomicBoolean();
        LinearLayout body=new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(20*a.getResources().getDisplayMetrics().density);
        body.setPadding(pad,pad/2,pad,0);
        TextView item=new TextView(a),detail=new TextView(a);
        item.setMaxLines(2);item.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        item.setText("Préparation…");
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setMax(100);
        body.addView(item);body.addView(bar);body.addView(detail);
        AlertDialog dialog=new AgentDialog.Builder(a).setTitle("Import dans Fichiers")
            .setView(body).setCancelable(false).setNegativeButton("Annuler",null).create();
        importDialog=dialog;
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            stop.set(true);
            detail.setText("Arrêt demandé…");
            v.setEnabled(false);
        });
        WorkspaceCommands.IO.execute(()->{
            int added=0,reused=0;
            java.util.List<String> errors=new java.util.ArrayList<>();
            try{
                WorkspaceStore store=new WorkspaceStore(a);
                String dest=WorkspaceCategoryView.destination(store,destCategory,destFolder);
                for(int i=0;i<total&&!stop.get();i++){
                    String label=(i+1)+" / "+total;
                    try{
                        WorkspaceStore.ImportSource source=download==null?store.document(uris.get(i)):store.downloaded(download);
                        label+=" · "+source.name;
                        final String heading=label;
                        WorkspaceImportCheck.Progress progress=new WorkspaceImportCheck.Progress(){
                            long next;
                            String last="";
                            public void update(String phase,long done,long size)throws InterruptedIOException{
                                if(stop.get())throw new InterruptedIOException("Import interrompu");
                                long now=android.os.SystemClock.elapsedRealtime();
                                if(phase.equals(last)&&now<next&&done!=size)return;
                                last=phase;next=now+180;
                                WorkspaceCommands.UI.post(()->{
                                    if(disposed||stop.get()||!dialog.isShowing())return;
                                    item.setText(heading);
                                    bar.setIndeterminate(size<=0);
                                    String text=phase;
                                    if(size>0){
                                        int percent=(int)(done*100/size);
                                        bar.setProgress(percent);
                                        text+=" · "+percent+" % · "+shortSize(done)+" / "+shortSize(size);
                                    }else if(done>0)text+=" · "+shortSize(done);
                                    detail.setText(text);
                                });
                            }
                        };
                        if(store.importSelected(source,dest,progress)==null)reused++;
                        else added++;
                    }catch(Exception e){
                        if(stop.get())break;
                        errors.add(label+" — "+(e.getMessage()==null?"Fichier inaccessible":e.getMessage()));
                    }
                }
            }catch(Exception e){errors.add(e.getMessage()==null?"Dossier inaccessible":e.getMessage());}
            String result=added+" fichier(s) importé(s) et vérifié(s)";
            if(reused>0)result+="\n"+reused+" copie(s) identique(s) déjà présente(s).";
            if(stop.get()&&added+reused+errors.size()<total)result+="\nImport interrompu. Les copies terminées sont conservées.";
            if(!errors.isEmpty()){
                result+="\n"+errors.size()+" échec(s)";
                for(int i=0;i<Math.min(3,errors.size());i++)result+="\n"+errors.get(i);
            }
            final String message=result;
            WorkspaceCommands.UI.post(()->{
                importDialog=null;
                if(disposed||a.isFinishing()||a.isDestroyed())return;
                if(dialog.isShowing())dialog.dismiss();
                if(errors.isEmpty()&&!stop.get())Toast.makeText(a,message,Toast.LENGTH_LONG).show();
                else new AgentDialog.Builder(a).setTitle("Bilan de l’import").setMessage(message)
                        .setPositiveButton("Fermer",null).show();
                refresh();
            });
        });
    }
    private String shortSize(long bytes){
        return android.text.format.Formatter.formatShortFileSize(a,bytes);
    }

    private void upFolder(){
        if(!folder.isEmpty()){
            String parent=folder.contains("/")?folder.substring(0,folder.lastIndexOf('/')):"";
            folder=parent.equals(WorkspaceCategoryView.isContainerCategory(category)?
                WorkspaceCategoryView.storageRoot(category):"")?"":parent;
        }else{category="all";}
        offset=0;search.setText("");refresh();
    }
    public boolean back(){
        if(search!=null&&(search.getVisibility()==View.VISIBLE||search.length()>0)){
            search.setText("");handler.removeCallbacks(filter);search.setVisibility(View.GONE);search.clearFocus();offset=0;
            ((android.view.inputmethod.InputMethodManager)a.getSystemService(Activity.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);
            refresh();return true;
        }
        if(space.equals("notes")){
            if(!notesFolder.equals("*")||notesPinned){notesFolder="*";notesPinned=false;offset=0;refresh();return true;}
            return false;
        }
        if(selectMode){selectMode=false;selected.clear();refresh();return true;}
        if(folder.isEmpty()&&"all".equals(category))return false;
        upFolder();return true;
    }
    public interface Job{String run()throws Exception;}
    private void work(Job job){toast("En cours…");WorkspaceCommands.IO.execute(()->{String result;try{result=job.run();}catch(Exception e){result=e.getMessage();}String message=result;WorkspaceCommands.UI.post(()->{if(disposed||a.isFinishing()||a.isDestroyed())return;toast(message);refresh();});});}
    private interface Name{void done(String text);}
    private void prompt(String title,String value,Name cb){
        WorkspaceRenameDialog.text(a,title,value,cb::done);
    }
    private void confirm(String title,Runnable action){new AgentDialog.Builder(a).setTitle(title).setMessage("Tu pourras le restaurer depuis Options > Corbeille.").setNegativeButton("Annuler",null).setPositiveButton("Mettre à la corbeille",(d,i)->action.run()).show();}
    private void toast(String s){Toast.makeText(a,s==null?"Opération impossible":s,Toast.LENGTH_SHORT).show();}
    public void destroy(){
        disposed=true;generation++;handler.removeCallbacksAndMessages(null);
        if(importDialog!=null){importDialog.dismiss();importDialog=null;}
        if(audioBar!=null){audioBar.destroy();audioBar=null;}
        if(recycler!=null)recycler.setAdapter(null);
    }
}
