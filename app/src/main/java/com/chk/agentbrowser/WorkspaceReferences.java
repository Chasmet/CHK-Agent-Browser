package com.chk.agentbrowser;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read-only, bounded inventory. Never return note text, source URLs, titles or other media paths. */
final class WorkspaceReferences {
    private final Context app;
    private final WorkspaceStore store;
    private final AgentClient.ResultCallback cb;
    private final String path;
    private final File target;
    private final Set<String> mentions=new HashSet<>();
    private final Set<String> seen=new HashSet<>();
    private final JSONArray rows=new JSONArray();
    private int projects,notes,reminders,publications,unreadable,hits;
    private boolean limited;

    WorkspaceReferences(Context app,WorkspaceStore store,String path,AgentClient.ResultCallback cb)throws Exception {
        this.app=app;this.store=store;this.cb=cb;this.path=path;
        target=store.file(path);
        String canonical=target.getPath().substring(new File(app.getFilesDir(),"workspace").getCanonicalPath().length()+1);
        for(String name:new String[]{path,canonical}){
            mentions.add(name);mentions.add(store.uri(name).toString());
        }
    }
    private void check()throws IOException {WorkspaceRelayFiles.check(cb);}
    private void hit(String area,String id,String kind)throws Exception {
        hits++;
        if(rows.length()<100)rows.put(new JSONObject().put("area",area)
            .put("id",id.length()>128?"":id).put("kind",kind));
    }
    private boolean matches(String candidate){
        if(candidate.isEmpty())return false;
        try{
            File source=store.file(candidate);
            return target.equals(source)||source.getPath().startsWith(target.getPath()+File.separator);
        }catch(IOException invalid){unreadable++;return false;}
    }
    private void record(File file,String area)throws Exception {
        check();
        if(!file.isFile()||file.length()==0||file.length()>1_000_000L){unreadable++;return;}
        byte[] bytes=new byte[(int)file.length()];
        JSONObject p;
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){
            in.readFully(bytes);
            p=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        }catch(IOException|org.json.JSONException invalid){unreadable++;return;}
        if(area.equals("publication")){
            JSONArray media=p.optJSONArray("media");
            if(media==null){unreadable++;return;}
            publications++;
            for(int i=0;i<media.length();i++){
                JSONObject item=media.optJSONObject(i);
                if(item==null||item.optString("path","").isEmpty()){unreadable++;continue;}
                if(matches(item.optString("path"))){hit(area,p.optString("id",""),"media");break;}
            }
            return;
        }
        String id=p.optString("project_id","");
        // The active snapshot is usually identical to one library entry.
        if(!id.isEmpty()&&!seen.add(id+"/"+p.optInt("revision",-1)+"/"+area.equals("studio_trash")))return;
        projects++;
        for(String kind:new String[]{"clips","audio","layers"}){
            JSONArray items=p.optJSONArray(kind);
            if(items==null){if(p.has(kind))unreadable++;continue;}
            for(int i=0;i<items.length();i++){
                JSONObject item=items.optJSONObject(i);
                if(item==null||item.optString("path","").isEmpty()){unreadable++;continue;}
                if(matches(item.optString("path"))){hit(area,id,kind);break;}
            }
        }
        if(matches(p.optString("output","")))hit(area,id,"output");
    }
    private void records(String folder,String area)throws Exception {
        File dir=new File(app.getFilesDir(),folder);
        if(!dir.exists())return;
        String pattern=area.equals("publication")?"[A-Za-z0-9_-]{1,80}\\.json":"[0-9a-fA-F-]{36}\\.json";
        File[] files=dir.listFiles((d,n)->n.matches(pattern));
        if(files==null){unreadable++;return;}
        for(int i=0;i<files.length;i++){
            if(i>=1000){limited=true;break;}
            record(files[i],area);
        }
    }
    private void scanNotes(boolean deleted)throws Exception {
        for(int offset=0;offset<1000;offset+=50){
            check();
            JSONArray page=store.notes("",deleted,offset);
            for(int i=0;i<page.length();i++){
                check();String id=page.getJSONObject(i).getString("id");
                JSONObject item;
                try{item=store.note(id);}catch(IOException changed){unreadable++;continue;}
                notes++;
                String text=item.getString("title")+"\n"+item.getString("body")+"\n"+item.getString("source_url");
                for(String marker:mentions)if(text.contains(marker)){
                    hit(deleted?"notes_trash":"notes",id,"text_mention");break;
                }
            }
            if(page.length()<50)return;
        }
        if(store.notes("",deleted,1000).length()>0)limited=true;
    }
    private void cut()throws Exception {
        JSONArray entries;
        try{entries=CutStudioStore.planning(app);}
        catch(IOException invalid){unreadable++;return;}
        for(int i=0;i<entries.length();i++){
            check();
            JSONObject row=entries.optJSONObject(i);
            if(row==null||row.optString("path","").isEmpty()){unreadable++;continue;}
            reminders++;
            if(matches(row.optString("path")))hit("cut",row.optString("id",""),row.optBoolean("published")?"published_record":"reminder");
        }
    }
    JSONObject report()throws Exception {
        File active=new File(app.getFilesDir(),"video_editor_project.json");
        if(active.exists())record(active,"studio_active");
        records("studio_projects","studio_library");records("studio_projects_trash","studio_trash");
        records("agent_desktop/publications","publication");
        scanNotes(false);scanNotes(true);cut();check();
        return new JSONObject().put("path",path).put("exists",target.exists()).put("references",rows)
            .put("count",hits).put("truncated",limited||hits>rows.length()).put("unreadable",unreadable)
            .put("scanned",new JSONObject().put("studio_projects",projects).put("notes",notes)
                .put("cut_records",reminders).put("publication_records",publications))
            .put("scope","Studio actif, bibliothèque et corbeille (clips, audio, calques, sortie), notes et corbeille, planning Cut et journaux locaux de publication. Chemin ou descendants.")
            .put("limits","Instantané indicatif. Mentions littérales de notes, sans preuve de dépendance. Hors historiques Studio, files d’attente, autres applications et sauvegardes. 1 000 documents par dossier et 1 000 notes par état, 100 résultats détaillés. Aucun résultat ne garantit une suppression sans risque.");
    }
}
