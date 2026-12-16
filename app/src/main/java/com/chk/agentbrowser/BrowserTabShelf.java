package com.chk.agentbrowser;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;
import org.json.JSONArray;
import org.json.JSONObject;
import com.chk.agentbrowser.BrowserTabIndex.Closed;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.WeakHashMap;

/** Main-thread browser UI. Grouping never reorders the tabs used by the agent. */
abstract class BrowserTabShelf {
    private static final String TABS="tabs", FAVORITES="favorites";
    private static final WeakHashMap<WebView,String> groups=new WeakHashMap<>();
    // Store addresses only, never WebViews, page contents, POST bodies or form state.
    private static final BrowserTabIndex closed=new BrowserTabIndex();
    private final Activity owner;
    private final List<WebView> tabs;
    private final BrowserStore store;

    BrowserTabShelf(Activity owner,List<WebView> tabs,BrowserStore store){
        this.owner=owner;this.tabs=tabs;this.store=store;
    }
    abstract WebView active();
    abstract void activate(WebView web);
    abstract void remove(WebView web);
    abstract void open(String url);
    abstract void add(String url); // null means a fresh home page
    abstract void save();

    static void clearClosed(){closed.clear();}
    static String group(WebView web){
        String name=groups.get(web);
        return name==null?"":name;
    }
    static void assign(WebView web,String name){
        String value=BrowserTabIndex.groupName(name);
        if(value.isEmpty())groups.remove(web);
        else groups.put(web,value);
    }
    static void replace(WebView previous,WebView next){
        assign(next,groups.remove(previous));
    }
    private static String urlOf(WebView web){
        String url=web.getUrl();
        return url==null?BrowserWebState.url(web):url;
    }
    static void rememberClosed(WebView web){
        String name=group(web);
        groups.remove(web);
        closed.remember(urlOf(web),name);
    }
    private static Closed lastClosed(){return closed.last();}
    // Store the group names beside the existing URL array. Ignore stale metadata
    // if background browsing has since replaced the session.
    static SharedPreferences.Editor saveGroups(SharedPreferences.Editor editor,List<WebView> tabs,String urls){
        JSONArray names=new JSONArray();
        for(WebView web:tabs)names.put(group(web));
        return editor.putString("tab_groups",names.toString()).putInt("tab_group_session",urls.hashCode());
    }
    static void restoreGroups(SharedPreferences prefs,List<WebView> tabs,String urls){
        if(!prefs.contains("tab_group_session")||prefs.getInt("tab_group_session",0)!=urls.hashCode())return;
        try{
            JSONArray names=new JSONArray(prefs.getString("tab_groups","[]"));
            if(names.length()!=tabs.size())return;
            for(int i=0;i<tabs.size();i++)assign(tabs.get(i),names.optString(i,""));
        }catch(org.json.JSONException ignored){/* old session remains usable */}
    }
    private int dp(int n){return MobileUi.dp(owner,n);}
    private void toast(String message){Toast.makeText(owner,message,Toast.LENGTH_SHORT).show();}
    private TextView button(String text,String label){
        TextView view=MobileUi.action(owner,text);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(6),dp(4),dp(6),dp(4));
        view.setContentDescription(label);
        return view;
    }
    private boolean hasRoom(){
        if(tabs.size()<BrowserPolicy.MAX_TABS)return true;
        toast("Ferme un onglet pour en ouvrir un autre (maximum "+BrowserPolicy.MAX_TABS+").");
        return false;
    }
    void showTabs(){new Panel(TABS).show();}
    void showList(String key){new Panel(key).show();}

    private static final class Entry {
        final WebView tab;
        final String title,url,group,index;
        Entry(WebView tab,String title,String url){
            this.tab=tab;this.url=url;this.group=group(tab);
            String host=Uri.parse(url).getHost();
            this.title=TextUtils.isEmpty(title)?(host==null?url:host):title;
            this.index=BrowserTabIndex.plain(this.title+" "+url+" "+group);
        }
    }

    private final class Panel extends BaseAdapter {
        final String mode;
        final boolean isTabs;
        final Dialog dialog=AgentDialog.watch(new Dialog(owner));
        final List<Entry> all=new ArrayList<>(),shown=new ArrayList<>();
        final ListView list=new ListView(owner);
        final EditText search=new EditText(owner);
        final TextView empty=MobileUi.text(owner,"",15,MobileUi.MUTED);
        final TextView heading=MobileUi.text(owner,"",18,MobileUi.TEXT);
        final TextView restore=button("Rouvrir","Rouvrir le dernier onglet fermé");
        Panel(String mode){this.mode=mode;isTabs=TABS.equals(mode);}

        void show(){
            LinearLayout root=MobileUi.column(owner);
            root.setBackgroundColor(0xff17191f);
            root.setPadding(dp(10),dp(6),dp(10),dp(8));
            // Keep the keyboard closed until the user actually chooses to search.
            root.setFocusableInTouchMode(true);
            LinearLayout top=new LinearLayout(owner);
            top.setGravity(Gravity.CENTER_VERTICAL);
            root.addView(top,new LinearLayout.LayoutParams(-1,-2));
            top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            if(isTabs){
                restore.setOnClickListener(v->reopen());
                top.addView(restore);
                TextView plus=button("＋","Nouvel onglet");
                plus.setTextSize(23);
                plus.setOnClickListener(v->{if(hasRoom()){dialog.dismiss();add(null);}});
                top.addView(plus,new LinearLayout.LayoutParams(dp(48),-2));
            }
            TextView done=button("×","Retour à la page");done.setTextSize(23);
            done.setOnClickListener(v->dialog.dismiss());
            top.addView(done,new LinearLayout.LayoutParams(dp(48),-2));
            search.setHint(isTabs?"Titre, adresse ou groupe":"Titre ou adresse");
            search.setTextColor(MobileUi.TEXT);search.setHintTextColor(MobileUi.MUTED);
            search.setSingleLine(true);search.setTextSize(16);search.setMinHeight(dp(48));
            search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            int imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH;
            if(android.os.Build.VERSION.SDK_INT>=26)imeOptions|=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            search.setImeOptions(imeOptions);
            search.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(Editable s){filter();list.setSelection(0);}
            });
            search.setOnEditorActionListener((v,id,event)->{
                if(shown.size()==1){choose(shown.get(0));return true;}return false;
            });
            root.addView(search,new LinearLayout.LayoutParams(-1,-2));
            root.addView(empty,new LinearLayout.LayoutParams(-1,-2));
            list.setDividerHeight(dp(5));list.setAdapter(this);
            root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
            reload();
            dialog.setContentView(root);
            dialog.show();
            Window window=dialog.getWindow();
            if(window!=null){
                window.setBackgroundDrawableResource(android.R.color.transparent);
                window.setLayout(-1,-1);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        }
        void reopen(){
            Closed item=lastClosed();
            if(item==null||!hasRoom())return;
            int before=tabs.size();
            add(item.url);
            if(tabs.size()==before+1){
                closed.restored(item);
                assign(active(),item.group);
                save();dialog.dismiss();
            }
        }
        void reload(){
            all.clear();
            if(isTabs){
                for(WebView web:tabs)if(BrowserWebState.alive(web))all.add(new Entry(web,web.getTitle(),urlOf(web)));
                restore.setVisibility(lastClosed()==null?View.GONE:View.VISIBLE);
            }else{
                JSONArray rows=store.get(mode);
                for(int i=0;i<rows.length();i++){
                    JSONObject row=rows.optJSONObject(i);
                    if(row!=null&&BrowserPolicy.webUrl(row.optString("url")))
                        all.add(new Entry(null,row.optString("title"),row.optString("url")));
                }
            }
            filter();
        }
        void filter(){
            String[] terms=BrowserTabIndex.terms(search.getText().toString());
            shown.clear();
            for(Entry entry:all)if(BrowserTabIndex.matches(entry.index,terms))shown.add(entry);
            heading.setText((isTabs?"Onglets":FAVORITES.equals(mode)?"Favoris":"Historique")+" · "+shown.size());
            empty.setText(all.isEmpty()?"Aucun élément":"Aucun résultat");
            empty.setVisibility(shown.isEmpty()?View.VISIBLE:View.GONE);
            notifyDataSetChanged();
        }
        void choose(Entry e){
            if(isTabs&&!tabs.contains(e.tab)){reload();return;}
            dialog.dismiss();
            if(isTabs)activate(e.tab);else open(e.url);
        }
        @Override public int getCount(){return shown.size();}
        @Override public Entry getItem(int i){return shown.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public View getView(int position,View recycled,ViewGroup parent){
            Row row=recycled instanceof Row?(Row)recycled:new Row();
            row.bind(getItem(position));
            return row;
        }
        private final class Row extends LinearLayout {
            final ImageView icon=new ImageView(owner);
            final TextView info=MobileUi.text(owner,"",13,MobileUi.ACCENT);
            final TextView name=MobileUi.text(owner,"",16,MobileUi.TEXT);
            final TextView url=MobileUi.text(owner,"",13,MobileUi.MUTED);
            final TextView more=button("⋮","Options");
            final TextView close=button("×","Fermer l’onglet");
            Row(){
                super(owner);setGravity(Gravity.CENTER_VERTICAL);setPadding(dp(10),dp(8),dp(4),dp(8));
                addView(icon,new LinearLayout.LayoutParams(dp(26),dp(26)));
                LinearLayout details=MobileUi.column(owner);
                for(TextView t:new TextView[]{info,name,url}){
                    t.setMaxLines(t==name?2:1);t.setEllipsize(TextUtils.TruncateAt.END);
                    t.setPadding(dp(6),dp(2),dp(4),dp(2));
                    details.addView(t,new LinearLayout.LayoutParams(-1,-2));
                }
                addView(details,new LinearLayout.LayoutParams(0,-2,1));
                more.setTextSize(23);close.setTextSize(23);
                addView(more,new LinearLayout.LayoutParams(dp(48),-2));
                if(isTabs)addView(close,new LinearLayout.LayoutParams(dp(48),-2));
                setFocusable(true);
            }
            void bind(Entry e){
                boolean current=isTabs&&e.tab==active();
                setBackground(MobileUi.bg(owner,current?0xff343449:0xff262933));
                name.setText(e.title);
                Uri address=Uri.parse(e.url);
                url.setText(address.getHost()==null?e.url:address.getHost()+(address.getPath()==null?"":address.getPath()));
                info.setVisibility(isTabs?VISIBLE:GONE);
                if(isTabs)info.setText((current?"● Actif":"Onglet "+(tabs.indexOf(e.tab)+1))+
                    (e.group.isEmpty()?"":"  ·  "+e.group));
                Bitmap favicon=isTabs&&tabs.contains(e.tab)&&BrowserWebState.alive(e.tab)?e.tab.getFavicon():null;
                icon.setImageBitmap(favicon);icon.setVisibility(favicon==null?GONE:VISIBLE);
                setOnClickListener(v->choose(e));
                more.setContentDescription((isTabs?"Groupe et options de ":"Options de ")+e.title);
                more.setOnClickListener(v->options(e));
                close.setContentDescription("Fermer l’onglet "+e.title);
                close.setOnClickListener(v->{if(tabs.contains(e.tab))remove(e.tab);reload();});
            }
        }
        void options(Entry e){
            if(isTabs&&!tabs.contains(e.tab)){reload();return;}
            boolean favorite=store.hasFavorite(e.url);
            String toggle=favorite?"Retirer des favoris":"Ajouter aux favoris";
            String[] items=isTabs?new String[]{"Choisir un groupe","Dupliquer dans un nouvel onglet",toggle}
                :new String[]{"Ouvrir dans un nouvel onglet",toggle};
            new AgentDialog.Builder(owner).setTitle(e.title).setItems(items,(d,i)->{
                if(isTabs&&i==0){groupMenu(e);return;}
                if(!BrowserPolicy.webUrl(e.url)){toast("Adresse indisponible");return;}
                if(i==items.length-1){
                    if(favorite)store.removeFavorite(e.url);else store.add(FAVORITES,e.title,e.url);
                    toast(favorite?"Favori retiré":"Favori ajouté");reload();
                }else if(hasRoom()){
                    dialog.dismiss();add(e.url);
                    if(isTabs){assign(active(),e.group);save();}
                }
            }).setNegativeButton("Annuler",null).show();
        }
        void groupMenu(Entry entry){
            LinkedHashSet<String> names=new LinkedHashSet<>();
            for(WebView web:tabs)if(!group(web).isEmpty())names.add(group(web));
            List<String> options=new ArrayList<>();
            options.add("Créer un groupe");options.add("Sans groupe");options.addAll(names);
            new AgentDialog.Builder(owner).setTitle("Groupe de l’onglet")
                .setItems(options.toArray(new String[0]),(d,i)->{
                    if(i!=0){move(entry,i==1?"":options.get(i));return;}
                    EditText input=new EditText(owner);input.setSingleLine(true);input.setHint("Nom du groupe");
                    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(BrowserTabIndex.MAX_GROUP)});
                    new AgentDialog.Builder(owner).setTitle("Nouveau groupe").setView(input)
                        .setNegativeButton("Annuler",null).setPositiveButton("Créer",(dialog,which)->{
                            String name=input.getText().toString().trim();
                            if(!name.isEmpty())move(entry,name);else toast("Le nom est vide");
                        }).show();
                }).setNegativeButton("Annuler",null).show();
        }
        void move(Entry entry,String name){
            if(tabs.contains(entry.tab)){assign(entry.tab,name);save();}
            reload();
        }
    }
}
