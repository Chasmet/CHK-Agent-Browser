package com.chk.agentbrowser;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.*;

/** Durable local workflows; actions are checkpointed before dispatch and before verification. */
final class AgentTasks {
    private static final Set<String> running=new HashSet<>();
    private static final java.util.concurrent.ConcurrentHashMap<String,Boolean> active=new java.util.concurrent.ConcurrentHashMap<>(); // Accessed only on WorkspaceCommands.IO.
    private static final Set<String> ACTIONS=new HashSet<>(Arrays.asList("files_render","files_inspect","files_detect_format","files_copy_content","files_extract_archive","files_convert","files_search_content","files_media_inspect","files_verify","files_archive_list","files_archive_read","files_database","files_edit_text","files_stat","files_hash","files_zip","files_unzip","files_external","document_create","document_read","document_page","media_frame","video_editor_capabilities","video_editor_project_import","video_editor_timeline","video_editor_subtitles_generate","video_editor_history","video_editor_queue_add","video_editor_queue_status","video_editor_queue_pause","video_editor_queue_resume","video_editor_project_read","video_editor_project_save","video_editor_project_open","video_editor_export","video_editor_status","video_editor_wait","video_editor_verify_output","get_form","wait_for_element","click_verified","type","select_option","check","upload_file","download_file","keyboard","desktop","files_list","files_catalog","files_mkdir","files_copy","files_move","files_trash","files_read_text","files_write_text","notes_list","notes_read","notes_save","media_info","media_analyze_audio","media_audio_capabilities","media_transcribe","video_editor_project_duplicate","video_editor_cancel","cut_submit","video_editor_project_new","cut_cancel","cut_resume","video_editor_resume","cut_planning","cut_status","video_editor_offline_audit","workspace_capabilities","files_references","video_editor_project_trash","media_model_status","cut_schedule","video_editor_project_list","video_editor_project_restore","video_editor_project_rename","files_archive","workspace_status","tabs","list_tabs","get_page_status","read_page","scroll","collect_public_comments","open_url","new_tab","open_tab","resume_visible_page","publication_prepare","publication_status","publication_list","publication_cancel","publication_submit","publication_handoff","switch_tab","close_tab","translate_page"));
    private AgentTasks(){}
    static void requestCancel(String id){active.put(id,false);}
    static void validate(JSONArray steps)throws Exception{validate(steps,false);}
    private static void validate(JSONArray steps,boolean draftBatch)throws Exception{
        if(steps==null||steps.length()<1)throw new Exception("Une tâche doit contenir au moins une étape.");
        HashSet<String> ids=new HashSet<>();
        for(int i=0;i<steps.length();i++){
            JSONObject step=steps.getJSONObject(i);String id=step.getString("id");if(!id.matches("[A-Za-z0-9_-]{1,45}")||!ids.add(id))throw new Exception("Chaque étape doit avoir un identifiant unique.");
            if(draftBatch){
                if(!BrowserDraftBatch.STEP.equals(step.getString("action"))||step.optJSONObject("args")==null)
                    throw new Exception("Étape préparatoire invalide.");
                JSONObject verification=step.optJSONObject("verify");
                if(!BrowserDraftBatch.readOnly(step.getJSONObject("args"))&&
                    (verification==null||!BrowserDraftBatch.STEP.equals(verification.optString("action"))||
                        !BrowserDraftBatch.readOnly(verification.getJSONObject("args"))))
                    throw new Exception("Une préparation exige une vérification indépendante.");
                continue;
            }
            validateAction(step.getString("action"),step.optJSONObject("args"));
            JSONObject verify=step.optJSONObject("verify");if(verify!=null){String action=verify.getString("action");JSONObject args=verify.optJSONObject("args");validateAction(action,args);
                if(!readOnly(action,args))throw new Exception("Une vérification doit uniquement lire l’état.");
                if(verify.has("timeout_ms")&&(verify.getLong("timeout_ms")<200||verify.getLong("timeout_ms")>900000))throw new Exception("Délai de vérification entre 200 et 900000 ms requis");
                if(verify.optJSONObject("expect")==null&&verify.optJSONObject("contains")==null)throw new Exception("Précise le résultat attendu par la vérification.");}
            String action=step.getString("action");
            if(action.equals("desktop")&&Arrays.asList("browser","control").contains(step.getJSONObject("args").optString("tool"))
                &&!readOnly(action,step.getJSONObject("args"))&&verify==null)throw new Exception("Une écriture navigateur exige une vérification explicite.");
            if(action.equals("desktop")&&step.getJSONObject("args").optString("tool").equals("production")&&!readOnly(action,step.getJSONObject("args"))&&verify==null)throw new Exception("Production : vérification explicite obligatoire après écriture");
            if(action.equals("desktop")&&step.getJSONObject("args").optString("tool").equals("studio")&&!readOnly(action,step.getJSONObject("args"))&&verify==null)throw new Exception("Studio : vérification du projet obligatoire après écriture.");
            if(action.equals("desktop")&&step.getJSONObject("args").optString("tool").equals("pointer")&&verify==null)
                throw new Exception("Un geste dans une tâche exige une vérification explicite.");
            if(Arrays.asList("video_editor_project_duplicate","video_editor_cancel","cut_submit","video_editor_project_new","cut_cancel","cut_resume","video_editor_resume","video_editor_project_trash","cut_schedule","video_editor_project_restore","video_editor_project_rename","files_archive").contains(action)&&verify==null)
                throw new Exception("Vérification indépendante obligatoire pour cette modification du téléphone.");
            if(Arrays.asList("type","select_option","check","upload_file","click_verified","download_file").contains(action)&&verify==null)
                throw new Exception("La saisie, le choix, le clic vérifié et l'importation exigent une lecture de contrôle après l'action.");
        }
    }
    private static void validateAction(String action,JSONObject p)throws Exception{
        if(!ACTIONS.contains(action)||p==null)throw new Exception("Action de tâche non autorisée : "+action);
        if(action.equals("download_file")||action.equals("desktop")&&p.optString("tool").equals("browser")&&p.optString("operation").equals("download_file")){
            if(!p.optString("id","").matches("[A-Za-z0-9_-]{1,80}"))throw new Exception("Téléchargement : id stable obligatoire pour reprendre sans doublon.");
            if(p.optString("expected_host","").isEmpty())throw new Exception("Téléchargement : domaine de destination attendu obligatoire.");
        }
        if(action.equals("collect_public_comments"))PublicCommentCollector.validate(p);
        if(action.equals("publication_handoff") &&
            !p.optString("id","").matches("[A-Za-z0-9_-]{1,80}"))
            throw new Exception("Transmission sociale : identifiant de fiche préparée obligatoire.");
        if(action.equals("publication_submit")){
            String selector=p.optString("selector","");
            String expected=p.optString("expected_host","");
            String proofUrl=p.optString("expected_url_contains","");
            String proofText=p.optString("expected_text","");
            if(!p.optString("id","").matches("[A-Za-z0-9_-]{1,80}")
                ||selector.length()<2||selector.length()>340
                ||!expected.matches("[A-Za-z0-9.-]{3,253}")
                ||(proofUrl.length()<10&&proofText.trim().length()<6&&p.optJSONObject("schedule_proof")==null)
                ||!java.util.Arrays.asList("publish","schedule").contains(p.optString("mode","publish")))
                throw new Exception("Publication : ID, domaine, cible et résultat observable requis.");
        }
        if(action.equals("desktop")){
            String tool=p.optString("tool");if(!Arrays.asList("vision","pointer","files","browser","control","hearing","studio","production").contains(tool))throw new Exception("Pas de tâche ou script imbriqué.");
            if(tool.equals("production")&&!ProductionMcp.OPERATIONS.contains(p.optString("operation")))throw new Exception("Opération Production inconnue");
            if(tool.equals("studio")&&!StudioMcp.OPERATIONS.contains(StudioMcp.operation(p)))throw new Exception("Opération Studio MCP inconnue");
            if(tool.equals("hearing")&&!Arrays.asList("status","capabilities","media","analyze","transcribe").contains(p.optString("operation")))throw new Exception("Écoute dans une tâche : utiliser analyse ou transcription, puis écouter séparément les extraits.");
            if(tool.equals("control")&&!Arrays.asList("observe","status","capabilities","act").contains(p.optString("operation")))throw new Exception("Opération de contrôle non autorisée dans une tâche.");
            if(tool.equals("browser")&&!Arrays.asList("upload_file","upload_status","get_form","fill_form","verify_form","get_page_status","read_pdf","click_verified","click_when_enabled","download_file","download_status","publication_reconcile","resolve_target","publication_reconcile_batch","publication_receipt_status","batch_draft_verify","youtube_short_metadata_prepare","youtube_short_metadata_verify","youtube_short_schedule_receipt").contains(p.optString("operation")))throw new Exception("Opération navigateur non autorisée dans une tâche.");
            if(tool.equals("vision")&&p.optBoolean("capture",false))throw new Exception("Utilise la vision structurée dans une tâche, puis capture séparément.");
        }
        if(Arrays.asList("type","select_option","check","click_verified","upload_file","wait_for_element").contains(action)){
            String selector=p.optString("selector","");
            if(selector.trim().isEmpty()||selector.length()>340)throw new Exception("Sélecteur CSS précis obligatoire pour "+action+".");
        }
        if(action.equals("click_verified")){
            if(p.optString("expected_selector","").isEmpty()&&p.optString("expected_text","").isEmpty()
                    &&p.optString("expected_url_contains","").isEmpty())
                throw new Exception("Le clic vérifié exige une condition de réussite observable.");
            if(p.optInt("timeout_ms",10000)>20000)throw new Exception("Vérification du clic limitée à 20 secondes.");
        }
        if(action.equals("type")&&p.optString("text","").length()>8000)
            throw new Exception("Saisie trop longue : maximum 8 000 caractères.");
        if(action.equals("upload_file")){
            String host=p.optString("expected_host","");
            JSONArray files=p.optJSONArray("files");
            if(!host.matches("[A-Za-z0-9.-]{3,253}")||host.startsWith(".")||host.endsWith("."))
                throw new Exception("Importation : domaine de destination attendu obligatoire.");
            if(files==null||files.length()<1||files.length()>8)
                throw new Exception("Importation : entre 1 et 8 fichiers autorisés sont requis.");
        }
    }
    private static boolean readOnly(String action,JSONObject p){return action.equals("desktop")&&p.optString("tool").equals("production")&&ProductionMcp.readOnly(p)||action.equals("desktop")&&p.optString("tool").equals("studio")&&StudioMcp.readOnly(p)||action.equals("desktop")&&p.optString("tool").equals("hearing")||action.equals("desktop")&&p.optString("tool").equals("control")&&Arrays.asList("observe","status","capabilities").contains(p.optString("operation"))||action.equals("desktop")&&p.optString("tool").equals("browser")&&Arrays.asList("download_status","upload_status","get_form","verify_form","get_page_status","read_pdf","publication_reconcile","resolve_target","publication_reconcile_batch","publication_receipt_status","batch_draft_verify","youtube_short_metadata_verify","youtube_short_schedule_receipt").contains(p.optString("operation"))||action.equals("files_external")&&Arrays.asList("external_roots","external_list","external_read_text").contains(p.optString("operation"))||action.equals("keyboard")&&p.optString("operation").equals("inspect")||action.equals("desktop")&&(p.optString("tool").equals("vision")||p.optString("tool").equals("files")&&Arrays.asList("stat","status","external_list","external_read_text").contains(p.optString("operation")))||Arrays.asList("files_render","files_inspect","files_detect_format","files_copy_content","files_search_content","files_media_inspect","files_verify","files_archive_list","files_archive_read","files_database","files_stat","files_hash","document_read","document_page","media_frame","video_editor_capabilities","video_editor_queue_status","video_editor_status","video_editor_wait","video_editor_verify_output","video_editor_project_read","files_list","files_catalog","files_read_text","notes_list","notes_read","media_info","media_analyze_audio","media_audio_capabilities","media_transcribe","workspace_capabilities","files_references","cut_status","cut_planning","video_editor_project_list","video_editor_offline_audit","media_model_status","workspace_status","tabs","list_tabs","get_page_status","get_form","wait_for_element","read_page","publication_status","publication_list").contains(action);}
    static JSONObject command(Context c,JSONObject p)throws Exception{
        return command(c,p,false);
    }
    static JSONObject command(Context c,JSONObject p,boolean local2)throws Exception{
        return command(c,p,local2,false);
    }
    static JSONObject command(Context c,JSONObject p,boolean local2,boolean local3)throws Exception{
        String op=p.optString("operation","status");
        if(op.equals("list"))return list(c,p.optInt("offset",0),local3);
        String id=p.getString("id");File file=AgentFiles.journal(c,"tasks",id);JSONObject state;
        if(!op.equals("submit")&&!file.isFile()){
            // Some relay versions send status/all for an unqualified list request.
            if(op.equals("status")&&id.equals("all"))return list(c,p.optInt("offset",0),local3);
            throw new Exception("Tâche introuvable.");
        }
        if(op.equals("submit")){
            JSONArray input=p.getJSONArray("steps");boolean draftBatch=BrowserDraftBatch.envelope(input);
            if(draftBatch&&!local3)throw new Exception("Le lot de brouillons requiert Local 3.");
            JSONArray steps=draftBatch?BrowserDraftBatch.expand(input.getJSONObject(0)):input;
            validate(steps,draftBatch);String fingerprint=AgentVision.digest(steps.toString());
            if(file.exists()){
                state=AgentFiles.read(file);
                if(requiresLocal3(state)&&!local3)throw new Exception("Cette tâche requiert Local 3.");
                if(!state.getString("fingerprint").equals(fingerprint))throw new Exception("Cet identifiant appartient à une autre tâche.");
            }
            else{JSONArray rows=new JSONArray();for(int i=0;i<steps.length();i++)rows.put(new JSONObject(steps.getJSONObject(i).toString()).put("state","pending"));state=new JSONObject().put("id",id).put("fingerprint",fingerprint).put("state","ready").put("steps",rows).put("created",System.currentTimeMillis()).put("auto_resume",p.optBoolean("auto_resume",false)).put("safe_read_retries",2).put("draft_batch",draftBatch);AgentFiles.save(file,state);}
            if(state.getString("state").equals("ready"))start(c,file,state,local2,local3);
        }else{
            state=AgentFiles.read(file);
            if(requiresLocal3(state)&&!local3)throw new Exception("Cette tâche requiert Local 3.");
            if(!running.contains(id)&&state.optString("state").equals("running")){
                for(int i=0;i<state.getJSONArray("steps").length();i++){JSONObject step=state.getJSONArray("steps").getJSONObject(i);if(step.optString("state").equals("effect_running"))step.put("state","uncertain");}
                state.put("state","paused");AgentFiles.save(file,state);
            }
            if(op.equals("cancel")){active.put(id,false);state.put("state","cancelled").remove("user_paused");AgentFiles.save(file,state);}
            else if(op.equals("pause")){
                // The in-flight step must still deliver its receipt. Stop before dispatching the next command.
                if(!Arrays.asList("cancelled","completed").contains(state.optString("state"))){
                    state.put("user_paused",true);
                    if(!running.contains(id))state.put("state","paused");
                    AgentFiles.save(file,state);
                }
            }
            else if(op.equals("resume")){
                if(running.contains(id)||state.optString("state").equals("completed"))return summary(state,p.optInt("offset",0));
                if(state.getString("state").equals("cancelled"))throw new Exception("Tâche annulée ; utilise un nouvel identifiant.");
                JSONArray rows=state.getJSONArray("steps");for(int i=0;i<rows.length();i++){JSONObject step=rows.getJSONObject(i);String status=step.optString("state");
                    if(status.equals("failed")&&p.optBoolean("retry_failed",false))step.put("state","pending");
                    if(status.equals("effect_running")){status="uncertain";step.put("state",status);}
                    if(status.equals("uncertain")&&step.has("verify"))step.put("state","effect_done");
                    else if(status.equals("uncertain")&&p.optBoolean("retry_uncertain",false)
                            &&readOnly(step.optString("action"),step.optJSONObject("args")))step.put("state","pending");
                    // Never replay an uncertain write, even with retry_uncertain=true.
                    // Its postcondition must first be observed by a read-only verify step.
                }start(c,file,state,local2,local3);
            }else if(!op.equals("status"))throw new Exception("Opération de tâche inconnue.");
        }
        return summary(state,p.optInt("offset",0));
    }
    private static boolean requiresLocal3(JSONObject state){
        return state.optBoolean("draft_batch")||"local3".equals(state.optString("transport"));
    }
    private static JSONObject list(Context c,int offset,boolean local3)throws Exception{
        if(offset<0)throw new Exception("Pagination invalide.");
        File folder=new File(c.getFilesDir(),"agent_desktop/tasks");
        File[] files=folder.exists()?folder.listFiles((dir,name)->name.endsWith(".json")):new File[0];
        if(files==null)throw new Exception("Liste de tâches indisponible.");
        // Avoid API 24 Comparator factory methods. The name breaks ties on coarse file clocks.
        Arrays.sort(files,(a,b)->{
            int order=Long.compare(b.lastModified(),a.lastModified());
            return order!=0?order:a.getName().compareTo(b.getName());
        });
        JSONArray tasks=new JSONArray();int total=0,unreadable=0;
        for(File file:files){
            try{
                JSONObject state=AgentFiles.read(file);
                if(!local3&&requiresLocal3(state))continue;
                String id=state.getString("id"),status=state.getString("state");
                if(!file.getName().equals(id+".json"))throw new Exception("Identifiant incompatible.");
                JSONArray steps=state.getJSONArray("steps");int done=0;
                for(int i=0;i<steps.length();i++)if("done".equals(steps.getJSONObject(i).optString("state")))done++;
                if("running".equals(status)&&!running.contains(id))status="paused";
                if(total>=offset&&tasks.length()<20)tasks.put(new JSONObject().put("id",id)
                    .put("state",status).put("user_paused",state.optBoolean("user_paused"))
                    .put("completed",done).put("total",steps.length()).put("updated_ms",file.lastModified()));
                total++;
            }catch(Exception invalid){unreadable++;}
        }
        if(offset>total)throw new Exception("Pagination invalide.");
        int next=offset+tasks.length();
        return new JSONObject().put("ok",true).put("tasks",tasks).put("offset",offset).put("total",total)
            .put("unreadable",unreadable).put("next_offset",next<total?next:-1);
    }
    static boolean recoverState(JSONObject state)throws Exception {
        boolean safe=true;
        JSONArray rows=state.getJSONArray("steps");
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String status=row.optString("state");
            if(status.equals("verify_failed")||status.equals("failed")){safe=false;continue;}
            if(!status.equals("effect_running")&&!status.equals("uncertain"))continue;
            if(readOnly(row.getString("action"),row.getJSONObject("args")))row.put("state","pending");
            else if(row.has("verify"))row.put("state","effect_done");
            else{row.put("state","uncertain");safe=false;}
        }
        return safe;
    }
    static void recoverLocal3(Context context){
        Context app=context.getApplicationContext();
        WorkspaceCommands.IO.execute(()->{
            if(!Local3Client.get(app).enabled()||!Local3Client.get(app).autonomousAllowed())return;
            File folder=new File(app.getFilesDir(),"agent_desktop/tasks");File[] files=folder.listFiles();
            if(files==null)return;
            for(File file:files){
                if(!file.getName().endsWith(".json"))continue;
                try{
                    JSONObject state=AgentFiles.read(file);String id=state.getString("id"),status=state.optString("state");
                    if(state.optBoolean("user_paused")||!state.optBoolean("auto_resume")||!"local3".equals(state.optString("transport"))
                        ||running.contains(id)||!Arrays.asList("running","paused","ready").contains(status))continue;
                    validate(state.getJSONArray("steps"),state.optBoolean("draft_batch"));
                    if(!recoverState(state)){state.put("state","paused").put("error","Reprise arrêtée sur une écriture incertaine ou une vérification échouée");AgentFiles.save(file,state);continue;}
                    AgentFiles.save(file,state);start(app,file,state,false,true);
                }catch(Exception error){AgentLog.add(app,"workflow","Reprise à vérifier : "+error.getClass().getSimpleName());}
            }
        });
    }
    private static void start(Context c,File file,JSONObject state,boolean local2,boolean local3)throws Exception{
        if(!(local3?Local3Client.get(c).enabled():local2?Local2Client.get(c).enabled():AgentClient.get(c).isEnabled())||!(local3?Local3Client.get(c).autonomousAllowed():AgentClient.get(c).isAutonomous()))throw new Exception("Active le canal MCP demandé et le mode autonome pour une tâche à étapes.");
        String id=state.getString("id");if(!running.add(id))return;active.put(id,true);state.put("state","running").put("transport",local3?"local3":local2?"local2":"render");
        if(state.optBoolean("draft_batch"))state.put("started_ms",state.optLong("started_ms",System.currentTimeMillis())).remove("ended_ms");
        state.remove("user_paused");
        try{AgentFiles.save(file,state);WorkspaceCommands.IO.execute(()->new Runner(c,file,id,local2,local3).next());}
        catch(Exception failure){running.remove(id);active.remove(id);throw failure;}
    }
    private static JSONObject summary(JSONObject state,int offset)throws Exception{
        JSONArray rows=state.getJSONArray("steps"),page=new JSONArray();if(offset<0||offset>rows.length())throw new Exception("Pagination invalide.");int done=0;
        for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(row.optString("state").equals("done"))done++;if(i>=offset&&i<offset+10){JSONObject shown=new JSONObject().put("id",row.getString("id")).put("state",row.getString("state"));if(row.has("error"))shown.put("error",row.get("error"));if(row.has("result")){String result=row.get("result").toString();shown.put("result_excerpt",result.length()>900?result.substring(0,900):result).put("result_truncated",result.length()>900);}page.put(shown);}}
        JSONObject result=new JSONObject().put("auto_resume",state.optBoolean("auto_resume",false)).put("ok",!state.optString("state").equals("failed")).put("id",state.getString("id")).put("state",state.getString("state")).put("completed",done).put("total",rows.length()).put("steps",page).put("next_offset",offset+10<rows.length()?offset+10:-1);
        result.put("user_paused",state.optBoolean("user_paused"))
            .put("pause_pending",state.optBoolean("user_paused")&&"running".equals(state.optString("state")));
        if(state.optBoolean("draft_batch")){
            int rowsConfirmed=0;boolean all=false;
            for(int i=0;i<rows.length();i++){
                JSONObject step=rows.getJSONObject(i);
                if(!"done".equals(step.optString("state")))continue;
                String key=step.getString("id");
                if(key.equals("draft-all-proof"))all=true;else if(key.endsWith("-proof"))rowsConfirmed++;
            }
            long start=state.optLong("started_ms",System.currentTimeMillis());
            result.put("draft_batch",new JSONObject().put("local_steps",rows.length()).put("submission_commands",1)
                .put("elapsed_ms",Math.max(0,state.optLong("ended_ms",System.currentTimeMillis())-start))
                .put("rows_confirmed",rowsConfirmed).put("all_rows_verified_together",all).put("publication_submitted",false));
        }
        return result;
    }
    private static Object at(Object current,String path)throws Exception{
        for(String part:path.split("\\.")){if(current instanceof JSONObject)current=((JSONObject)current).get(part);else if(current instanceof JSONArray)current=((JSONArray)current).get(Integer.parseInt(part));else throw new Exception("Référence de résultat invalide : "+path);}return current;
    }
    private static Object fullResult(Context app,Object value)throws Exception{
        if(!(value instanceof JSONObject)||!((JSONObject)value).optBoolean("result_in_file"))return value;
        JSONObject reference=(JSONObject)value;String path=reference.getString("result_file");
        if(!path.startsWith("AgentResults/Local3-"))throw new Exception("Référence de résultat non reconnue.");
        File source=new WorkspaceStore(app).file(path);
        if(source.length()>2000000||!WorkspaceTransfer.hash(source).equals(reference.getString("sha256")))throw new Exception("Résultat externe trop grand ou modifié.");
        try(java.io.InputStream in=new java.io.FileInputStream(source);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>2000000)throw new Exception("Résultat trop grand.");out.write(buffer,0,n);}
            return new org.json.JSONTokener(new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8)).nextValue();
        }
    }
    private static Object resolve(Context app,Object value,JSONObject state)throws Exception{
        if(value instanceof String&&((String)value).startsWith("$")){
            String[] ref=((String)value).substring(1).split("\\.",2);JSONArray steps=state.getJSONArray("steps");
            for(int i=0;i<steps.length();i++){JSONObject row=steps.getJSONObject(i);if(row.getString("id").equals(ref[0])&&(row.optString("state").equals("done")||row.optString("state").equals("effect_done")||row.optString("state").equals("verify_failed"))&&row.has("result")){Object result=fullResult(app,row.get("result"));return ref.length==1?result:at(result,ref[1]);}}
            throw new Exception("Étape référencée non confirmée : "+ref[0]);
        }
        if(value instanceof JSONObject){JSONObject out=new JSONObject();Iterator<String> keys=((JSONObject)value).keys();while(keys.hasNext()){String key=keys.next();out.put(key,resolve(app,((JSONObject)value).get(key),state));}return out;}
        if(value instanceof JSONArray){JSONArray out=new JSONArray();for(int i=0;i<((JSONArray)value).length();i++)out.put(resolve(app,((JSONArray)value).get(i),state));return out;}
        return value;
    }
    private static final class Runner {
        final Context app;final File file;final String id;final boolean local2,local3;final int epoch;
        Runner(Context c,File f,String id,boolean local2,boolean local3){app=c.getApplicationContext();file=f;this.id=id;this.local2=local2;this.local3=local3;epoch=local3?Local3Client.get(app).sessionGeneration():Local2Client.get(app).sessionGeneration();}
        boolean allowed(){try{return (local3?Local3Client.get(app).enabled()&&epoch==Local3Client.get(app).sessionGeneration():local2?Local2Client.get(app).enabled()&&epoch==Local2Client.get(app).sessionGeneration():AgentClient.get(app).isEnabled())&&(local3?Local3Client.get(app).autonomousAllowed():AgentClient.get(app).isAutonomous())&&Boolean.TRUE.equals(active.get(id));}catch(Exception e){return false;}}
        void stop(JSONObject state,String reason){try{if(!state.optString("state").equals("cancelled"))state.put("state","paused").put("error",reason);
            if(state.optBoolean("draft_batch"))state.put("ended_ms",System.currentTimeMillis());
            AgentFiles.save(file,state);}catch(Exception ignored){}running.remove(id);}
        void next(){
            JSONObject state=null;try{
                state=AgentFiles.read(file);if(!allowed()){stop(state,"MCP arrêté, mode autonome désactivé ou tâche annulée.");return;}
                JSONArray rows=state.getJSONArray("steps");int index=0;while(index<rows.length()&&rows.getJSONObject(index).optString("state").equals("done"))index++;
                if(index==rows.length()){state.put("state","completed").remove("user_paused");if(state.optBoolean("draft_batch"))state.put("ended_ms",System.currentTimeMillis());AgentFiles.save(file,state);running.remove(id);return;}
                if(state.optBoolean("user_paused")){stop(state,"Pause demandée.");return;}
                JSONObject row=rows.getJSONObject(index);String status=row.optString("state");if(status.equals("uncertain")||status.equals("failed")||status.equals("effect_running")){stop(state,"Étape non confirmée : inspecte son résultat avant de reprendre.");return;}
                boolean verify=status.equals("effect_done")||status.equals("verify_failed");
                if(verify&&!row.has("verify")){row.put("state","done");AgentFiles.save(file,state);WorkspaceCommands.IO.execute(this::next);return;}
                JSONObject source=verify?row.getJSONObject("verify"):row;
                boolean draftBatch=state.optBoolean("draft_batch");
                JSONObject args=draftBatch?source.getJSONObject("args"):(JSONObject)resolve(app,source.getJSONObject("args"),state);
                JSONObject binding=draftBatch?rows.getJSONObject(0).optJSONObject("result"):null;
                final String token=binding==null?"":binding.optString("page_token");
                if(!verify){row.put("state","effect_running");AgentFiles.save(file,state);}
                final int stepIndex=index;final boolean verifying=verify;
                if ("files_render".equals(source.optString("action")))
                    args.put("metadata_only", true);
                JSONObject command=new JSONObject().put("action",source.getString("action")).put("args",args);
                java.util.concurrent.atomic.AtomicBoolean received=new java.util.concurrent.atomic.AtomicBoolean();
                AgentClient.ResultCallback callback=new AgentClient.ResultCallback(){public boolean isLocal2(){return local2;}public boolean isLocal3(){return local3;}public boolean isActive(){return !received.get()&&allowed();}public void finish(boolean ok,String text){if(!received.compareAndSet(false,true))return;WorkspaceCommands.IO.execute(()->receipt(stepIndex,verifying,ok,text));}};
                WorkspaceCommands.UI.post(()->{
                    if(!callback.isActive()){WorkspaceCommands.IO.execute(this::next);return;}
                    AgentClient client=AgentClient.get(app);
                    if(!draftBatch){client.executeTaskStep(command,callback);return;}
                    AgentClient.CommandHandler browser=client.controlBrowser(callback);
                    BrowserDraftBatch.execute(browser==null?null:browser.selectedWebView(),args,token,callback);
                });
                long timeout=draftBatch?12000L:source.optString("action").equals("video_editor_wait")?125000L:verifying?120000L:"upload_file".equals(source.optString("action"))?180000L:
                    "wait_for_element".equals(source.optString("action"))?35000L:(TransferLimits.longOperation(source.optString("action"))||source.optString("action").equals("video_editor_subtitles_generate")||source.optString("action").equals("desktop")&&source.getJSONObject("args").optString("tool").equals("production"))?900000L:120000L;
                WorkspaceCommands.UI.postDelayed(()->{if(received.compareAndSet(false,true))WorkspaceCommands.IO.execute(()->receipt(stepIndex,verifying,false,"Délai dépassé ("+timeout+" ms) : résultat non confirmé, aucune répétition automatique."));},timeout);
            }catch(Exception e){if(state!=null)stop(state,e.getMessage());else running.remove(id);}
        }
        void receipt(int index,boolean verify,boolean ok,String text){
            JSONObject state=null;try{
                state=AgentFiles.read(file);if(state.optString("state").equals("cancelled")){running.remove(id);return;}
                JSONObject row=state.getJSONArray("steps").getJSONObject(index);Object result;
                try{result=new org.json.JSONTokener(text).nextValue();}catch(Exception e){result=new JSONObject().put("message",text==null?"":text);}
                ok=ok&&(!(result instanceof JSONObject)||((JSONObject)result).optBoolean("ok",true));
                if(verify&&ok&&result instanceof JSONObject&&((JSONObject)result).optString("state").equals("downloading")
                    &&row.getJSONObject("verify").getJSONObject("args").optString("operation").equals("download_status")){
                    long began=row.optLong("verification_started",System.currentTimeMillis());row.put("verification_started",began);
                    if(System.currentTimeMillis()-began<7200000L){row.put("state","effect_done");AgentFiles.save(file,state);WorkspaceCommands.UI.postDelayed(()->WorkspaceCommands.IO.execute(this::next),2000L);return;}
                }
                if(verify&&ok){JSONObject rule=row.getJSONObject("verify"),expect=rule.optJSONObject("expect"),contains=rule.optJSONObject("contains");
                    if(expect!=null){Iterator<String> keys=expect.keys();while(keys.hasNext()){String key=keys.next();Object actual=at(result,key),wanted=resolve(app,expect.get(key),state);if(!String.valueOf(actual).equals(String.valueOf(wanted)))ok=false;}}
                    if(contains!=null){Iterator<String> keys=contains.keys();while(keys.hasNext()){String key=keys.next();if(!String.valueOf(at(result,key)).contains(String.valueOf(resolve(app,contains.get(key),state))))ok=false;}}
                }
                if(verify&&!ok&&row.getJSONObject("verify").has("timeout_ms")){
                    long began=row.optLong("verification_started",System.currentTimeMillis());
                    row.put("verification_started",began);
                    if(System.currentTimeMillis()-began<Math.min(900000,row.getJSONObject("verify").optLong("timeout_ms",30000))){
                        row.put("state","effect_done");AgentFiles.save(file,state);
                        long delay=Math.max(200,Math.min(5000,row.getJSONObject("verify").optLong("poll_ms",1000)));
                        WorkspaceCommands.UI.postDelayed(()->WorkspaceCommands.IO.execute(this::next),delay);return;
                    }
                }
                if(!verify&&!ok&&(state.optBoolean("draft_batch")?BrowserDraftBatch.readOnly(row.getJSONObject("args")):
                    readOnly(row.getString("action"),row.getJSONObject("args")))&&row.optInt("read_attempts")<state.optInt("safe_read_retries",0)){
                    int attempts=row.optInt("read_attempts")+1;row.put("read_attempts",attempts).put("state","pending");AgentFiles.save(file,state);
                    WorkspaceCommands.UI.postDelayed(()->WorkspaceCommands.IO.execute(this::next),1000L*attempts);return;
                }
                if(ok&&!verify&&result instanceof JSONObject&&((JSONObject)result).optString("state").equals("action_sent")&&!row.has("verify")){
                    row.put("state","uncertain").put("result",result).put("error","Geste envoyé sans postcondition : ajouter une vérification indépendante.");
                    AgentFiles.save(file,state);stop(state,"Action envoyée, résultat non vérifié : aucune répétition automatique.");return;
                }
                if(ok){if(!verify){if(result.toString().getBytes("UTF-8").length>26000)result=new JSONObject(Local3Client.compactWorkflowResult(app,result.toString()));row.put("result",result);}row.put("state",verify?"done":"effect_done").remove("error");AgentFiles.save(file,state);WorkspaceCommands.IO.execute(this::next);}
                else {row.put("state",verify?"verify_failed":"uncertain").put("error",text==null?"Résultat inattendu.":text.substring(0,Math.min(text.length(),500)));AgentFiles.save(file,state);stop(state,verify?"Vérification échouée : l’action déjà exécutée ne sera pas répétée.":"Action non confirmée : aucune répétition automatique.");}
            }catch(Exception e){if(state!=null)stop(state,e.getMessage());else running.remove(id);}
        }
    }
}
