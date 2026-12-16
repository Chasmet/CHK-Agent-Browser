package com.chk.agentbrowser;

import android.content.Context;
import android.os.Environment;
import android.webkit.CookieManager;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opt-in, in-process transfers. Only the verified result enters the durable journal. */
final class BrowserResumable {
    private static final ExecutorService IO=Executors.newFixedThreadPool(2);
    private static final Map<String,Job> JOBS=new LinkedHashMap<>();
    private static final Object CLEANUP=new Object();
    private static boolean swept;

    private BrowserResumable(){}

    static String start(Context c,String url,String name,String userAgent,String mime,long knownLength)throws Exception{
        if(!BrowserPolicy.publicUrl(url))throw new IOException("La reprise exige une adresse Web publique.");
        if(knownLength>0)TransferLimits.checkSize(knownLength);
        String cookies=CookieManager.getInstance().getCookie(url);
        Job job=new Job(c.getApplicationContext(),url,FileNames.clean(name),userAgent,cookies,mime,knownLength);
        synchronized(JOBS){
            int pending=0;
            Iterator<Job> it=JOBS.values().iterator();
            while(it.hasNext()){
                Job existing=it.next();
                if(existing.finished()){
                    if(JOBS.size()>=32)it.remove();
                    continue;
                }
                boolean duplicate=url.equals(existing.source)&&existing.requested.equals(job.requested);
                if("failed".equals(existing.state)){
                    if(duplicate||JOBS.size()>=32){existing.forget();it.remove();}
                    continue;
                }
                if(duplicate)
                    throw new IOException("Ce téléchargement existe déjà. Consulte les transferts pour le reprendre ou l’annuler.");
                pending++;
            }
            if(pending>=8)throw new IOException("Termine ou annule un des huit transferts en attente.");
            JOBS.put(job.id,job);
        }
        job.schedule();
        return job.id;
    }

    static JSONArray rows(Context context){
        JSONArray out=new JSONArray();
        try{sweep(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS));}catch(Exception ignored){}
        List<Job> jobs;
        synchronized(JOBS){jobs=new ArrayList<>(JOBS.values());}
        Collections.reverse(jobs);
        for(Job job:jobs)try{out.put(job.row());}catch(Exception ignored){}
        return out;
    }

    static void command(String id,String command){
        synchronized(JOBS){
            Job job=JOBS.get(id);
            if(job!=null)job.command(command);
        }
    }

    /** All jobs pass this barrier before opening a part. Nothing secret survives a restart. */
    private static void sweep(File root){
        synchronized(CLEANUP){
            if(swept||root==null)return;
            File[] files=root.listFiles();
            if(files==null)return;
            for(File f:files)if(f.getName().matches("\\.chk-range-[0-9a-f-]{36}\\.part")&&f.isFile())f.delete();
            swept=true;
        }
    }

    private static final class Job {
        final Context app;
        final String id="range-"+UUID.randomUUID(),requested,host,mime;
        final long created=System.currentTimeMillis(),expected;
        volatile String source,agent,cookies,resource,tag;
        volatile String state="downloading",reason="",name,sha="";
        volatile long received,total;
        volatile File part;
        volatile int generation;
        private boolean running;
        private boolean restart,nonZero;
        private MessageDigest digest;

        Job(Context app,String url,String name,String agent,String cookies,String mime,long expected)throws Exception{
            this.app=app;this.name=requested=name;this.source=url;this.agent=agent;this.cookies=cookies;
            this.mime=mime==null?"":mime;this.expected=total=expected>0?expected:-1;
            host=new URL(url).getHost();
        }
        boolean finished(){return "cancelled".equals(state)||"completed".equals(state);}
        boolean resumable(){return tag!=null&&(total<0||received<total);}
        JSONObject row()throws Exception{
            String phase=state;
            return new JSONObject().put("id",id).put("filename",name).put("state",phase)
                .put("reason",reason).put("bytes_received",received).put("bytes_total",total)
                .put("created_at",created).put("host",host).put("mime",mime)
                .put("sha256",sha).put("size",received).put("resumable",resumable())
                .put("verified","completed".equals(phase)).put("completed","completed".equals(phase));
        }
        void forget(){source=null;agent=null;cookies=null;resource=null;tag=null;}

        synchronized void command(String action){
            if(finished()||"verifying".equals(state))return;
            if("cancel".equals(action)){
                generation++;state="cancelled";reason="";
                if(!running)IO.execute(this::discard);
            }else if("pause".equals(action)&&"downloading".equals(state)&&resumable()){
                generation++;state="paused";reason="";
            }else if(("resume".equals(action)&&"paused".equals(state))||("retry".equals(action)&&"failed".equals(state))){
                restart="failed".equals(state);
                if(restart){
                    int occupied=0;
                    for(Job other:JOBS.values())if(!other.finished()&&!"failed".equals(other.state))occupied++;
                    if(occupied>=8){reason="Termine ou annule un des huit transferts en attente.";return;}
                }
                try{cookies=CookieManager.getInstance().getCookie(source);}catch(Exception unavailable){cookies=null;}
                reason="";state="downloading";
                schedule();
            }
        }
        synchronized void schedule(){
            if(!running&&"downloading".equals(state)){
                running=true;
                IO.execute(this::run);
            }
        }
        private void discard(){
            if(part!=null)part.delete();
            forget();
        }
        private void run(){
            int token;
            synchronized(this){token=generation;}
            boolean recorded=false;
            try{
                if(!"downloading".equals(state))return;
                File root=app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if(root==null||!root.isDirectory()&&!root.mkdirs())throw new RangeResponse.Rejected("Stockage indisponible.");
                sweep(root);
                part=new File(root,".chk-"+id+".part");
                if(restart){
                    if(part.exists()&&!part.delete())throw new RangeResponse.Rejected("Impossible de réinitialiser le fichier temporaire.");
                    restart=false;tag=null;resource=null;received=0;total=expected;
                }
                if(part.length()!=received)throw new RangeResponse.Rejected("Le téléchargement partiel a changé. Réessaie depuis le début.");
                if(generation!=token)return;
                if(received==0){digest=MessageDigest.getInstance("SHA-256");nonZero=false;}
                if(received!=total)receive(token);
                synchronized(this){
                    if(generation!=token||!"downloading".equals(state))return;
                    state="verifying";
                }
                if(received==0||part.length()!=received||total>=0&&total!=received)
                    throw new RangeResponse.Rejected("Fichier incomplet. Réessaie depuis le début.");
                if(!nonZero)throw new RangeResponse.Rejected("Le fichier ne contient que des zéros. Vérifie la source.");
                total=received;
                if(name.toLowerCase(Locale.ROOT).endsWith(".aab"))
                    WorkspaceImportCheck.verifyBundle(part,WorkspaceImportCheck.SILENT);
                StringBuilder expectedHash=new StringBuilder();
                for(byte b:digest.digest())expectedHash.append(String.format(Locale.ROOT,"%02x",b&255));
                sha=WorkspaceTransfer.hash(part);
                if(!sha.equals(expectedHash.toString()))
                    throw new RangeResponse.Rejected("Le contrôle SHA-256 a échoué. Réessaie depuis le début.");
                publish(root);
                forget();reason="";state="completed";
                recorded=true;
                BrowserDownloads.recordLocal(app,row());
            }catch(Exception e){
                synchronized(this){
                    if(token!=generation||recorded)return;
                    if(e instanceof RangeResponse.Rejected)reason=e.getMessage();
                    else if("verifying".equals(state))reason="Vérification ou enregistrement impossible. Vérifie le fichier et l’espace libre.";
                    else reason="Connexion ou écriture interrompue. Vérifie le réseau et l’espace libre.";
                    boolean keep=!(e instanceof RangeResponse.Rejected)&&"downloading".equals(state)&&received>0&&resumable();
                    if(!keep){tag=null;sha="";if(part!=null)part.delete();}
                    state=keep?"paused":"failed";
                }
            }finally{
                synchronized(this){
                    running=false;
                    if("cancelled".equals(state))discard();
                    else schedule();
                }
            }
        }

        // Credentials are scoped to the exact original request. Redirects get fresh, empty headers.
        private void receive(int token)throws Exception{
            String address=source;
            for(int hop=0;hop<=6;hop++){
                if(generation!=token)return;
                if(!BrowserPolicy.publicUrl(address))throw new RangeResponse.Rejected("Redirection interdite.");
                URL url=new URL(address);
                HttpURLConnection conn=(HttpURLConnection)url.openConnection();
                try{
                    conn.setConnectTimeout(12000);conn.setReadTimeout(15000);
                    conn.setUseCaches(false);conn.setInstanceFollowRedirects(false);
                    conn.setRequestProperty("Accept-Encoding","identity");
                    if(agent!=null)conn.setRequestProperty("User-Agent",agent);
                    if(hop==0&&cookies!=null&&!cookies.isEmpty())conn.setRequestProperty("Cookie",cookies);
                    if("assets.grok.com".equalsIgnoreCase(url.getHost())){
                        conn.setRequestProperty("Origin","https://grok.com");
                        conn.setRequestProperty("Referer","https://grok.com/");
                    }
                    boolean append=received>0&&address.equals(resource)&&tag!=null;
                    if(append){
                        conn.setRequestProperty("Range","bytes="+received+"-");
                        conn.setRequestProperty("If-Range",tag);
                    }
                    int status=conn.getResponseCode();
                    if(status==301||status==302||status==303||status==307||status==308){
                        String redirect=conn.getHeaderField("Location");
                        if(redirect==null)throw new RangeResponse.Rejected("Redirection incomplète.");
                        URL next=new URL(url,redirect);
                        if("https".equalsIgnoreCase(url.getProtocol())&&!"https".equalsIgnoreCase(next.getProtocol()))
                            throw new RangeResponse.Rejected("Redirection non sécurisée.");
                        address=next.toExternalForm();
                        continue;
                    }
                    if(received>0&&!append)throw new RangeResponse.Rejected("La destination a changé. Réessaie depuis le début.");
                    String validator=conn.getHeaderField("ETag");
                    long actual=RangeResponse.check(status,conn.getHeaderField("Content-Encoding"),
                        conn.getHeaderField("Content-Length"),conn.getHeaderField("Content-Range"),validator,received,total,tag);
                    if(actual>TransferLimits.MAX_FILE_BYTES)throw new RangeResponse.Rejected("Fichier supérieur à 6 Go.");
                    String type=conn.getContentType();
                    if(type!=null&&type.toLowerCase(Locale.ROOT).startsWith("text/html")
                            &&!mime.toLowerCase(Locale.ROOT).startsWith("text/html")
                            &&!name.toLowerCase(Locale.ROOT).matches(".*\\.html?"))
                        throw new RangeResponse.Rejected("Le site a renvoyé une page HTML. Vérifie la connexion au site.");
                    total=actual;resource=address;tag=RangeResponse.strong(validator);
                    if(generation!=token)return;
                    TransferLimits.requireSpace(part,Math.max(0,total-received));
                    stream(conn,token);
                    return;
                }finally{conn.disconnect();}
            }
            throw new RangeResponse.Rejected("Trop de redirections.");
        }
        private void stream(HttpURLConnection c,int token)throws Exception{
            long next=received;
            byte[] buf=new byte[128*1024];
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(part,received>0)){
                while(generation==token){
                    int n=in.read(buf);
                    if(n<0)break;
                    if(n==0)throw new EOFException();
                    if(generation!=token)break;
                    if(received+n>TransferLimits.MAX_FILE_BYTES||total>=0&&received+n>total)
                        throw new RangeResponse.Rejected("Le fichier dépasse la taille autorisée.");
                    if(received>=next){
                        TransferLimits.requireSpace(part,total<0?4L*1024*1024:Math.max(n,Math.min(4L*1024*1024,total-received)));
                        next=received+4L*1024*1024;
                    }
                    out.write(buf,0,n);
                    digest.update(buf,0,n);
                    if(!nonZero)for(int i=0;i<n;i++)if(buf[i]!=0){nonZero=true;break;}
                    received+=n;
                }
                out.getFD().sync();
            }
            if(generation==token&&total>=0&&received<total)throw new EOFException();
        }

        /** Claim an unused final path only when the hidden part has passed verification. */
        private void publish(File root)throws IOException{
            Set<String> reserved=new HashSet<>();
            for(String path:CompletedDownloads.unavailable(app))reserved.add(new File(path).getName());
            for(int i=0;i<32;i++){
                File target=new File(root,FileNames.available(root,requested,reserved));
                if(!target.createNewFile())continue;
                if(target.length()!=0)continue;
                if(!part.renameTo(target)){
                    if(target.length()==0)target.delete();
                    throw new IOException("Publication impossible.");
                }
                name=target.getName();return;
            }
            throw new IOException("Destination occupée.");
        }
    }
}
