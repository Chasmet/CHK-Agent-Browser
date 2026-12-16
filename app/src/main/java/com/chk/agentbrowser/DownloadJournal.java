package com.chk.agentbrowser;

import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Serialize AtomicFile reads/writes. Never enumerate the disk on the UI thread.
 * Published rows are detached from mutable verification work. */
final class DownloadJournal {
    private static final Map<String,JSONObject> index=new HashMap<>();
    private static final Object LOAD=new Object();
    private static boolean loaded;
    private DownloadJournal(){}
    static synchronized JSONObject read(File f)throws Exception{return AgentFiles.read(f);}
    static synchronized File file(Context app,String id)throws Exception{return AgentFiles.journal(app,"downloads",id);}
    static synchronized void save(File f,JSONObject value)throws Exception{
        AgentFiles.save(f,value);
        publish(value);
    }
    static synchronized void publish(JSONObject value)throws Exception{
        JSONObject row=new JSONObject(value.toString());
        row.remove("fingerprint");
        index.put(row.getString("id"),row);
    }
    static boolean terminal(String state){
        return "completed".equals(state)||"failed".equals(state)||"cancelled".equals(state)||"unknown".equals(state);
    }
    static synchronized JSONObject snapshot(String id){return index.get(id);}
    static synchronized List<JSONObject> snapshot(){return new ArrayList<>(index.values());}
    static void recover(Context app){
        // File imports may run before MainActivity is created. Wait for the full initial
        // index without holding the short lock used by snapshots over a directory scan.
        synchronized(LOAD){
            if(loaded)return;
            load(app);
            loaded=true;
        }
    }
    private static void load(Context app){
        File dir=new File(app.getFilesDir(),"agent_desktop/downloads");
        String[] files=dir.list();
        if(files==null)return;
        for(String filename:files){
            if(!filename.matches("[a-zA-Z0-9_-]{1,80}\\.json(\\.bak)?"))continue;
            String id=filename.substring(0,filename.indexOf('.'));
            try{
                synchronized(DownloadJournal.class){
                    if(index.containsKey(id))continue;
                    JSONObject entry=read(file(app,id));
                    if(!id.equals(entry.getString("id")))continue;
                    if(!entry.has("download_id")&&!terminal(entry.optString("state")))
                        entry.put("state","unknown").put("completed",false).put("verified",false).put("reason","Création interrompue. Vérifie les fichiers avant de relancer.");
                    if("completed".equals(entry.optString("state"))){
                        File root=app.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
                        String path=entry.optString("path");
                        File local=path.isEmpty()?new File(root,entry.getString("filename")):new WorkspaceStore(app).file(path);
                        if(!local.isFile()||local.length()!=entry.optLong("size")||local.lastModified()!=entry.optLong("file_updated"))
                            entry.put("state","unknown").put("completed",false).put("verified",false).put("reason","Fichier déplacé, supprimé ou modifié.");
                    }
                    publish(entry);
                    if(!terminal(entry.optString("state")))BrowserDownloads.watch(app,id);
                }
            }catch(Exception ignored){/* one damaged record must not suppress the others */}
        }
    }
    static synchronized void excludeUnverified(File root,java.util.Set<String> paths)throws java.io.IOException{
        for(JSONObject obj:index.values()){
            String name=obj.optString("filename"),state=obj.optString("state");
            if(name.isEmpty()||"completed".equals(state)||"cancelled".equals(state)||"unknown".equals(state)&&obj.has("completed_at"))continue;
            File file=new File(root,name).getCanonicalFile();
            if("verified".equals(state))continue; // only the verified source can be copied into the workspace
            if("failed".equals(state)&&(!obj.has("failed_stamp")||file.lastModified()!=obj.optLong("failed_stamp")))continue;
            if(root.getCanonicalFile().equals(file.getParentFile()))paths.add(file.getPath());
        }
    }
}
