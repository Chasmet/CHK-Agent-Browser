package com.chk.agentbrowser;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Relay commands processed on WorkspaceCommands.IO. No browser or user interface required. */
final class WorkspaceRelayFiles {
    private WorkspaceRelayFiles(){}
    static JSONObject run(Context app,String action,JSONObject args,AgentClient.ResultCallback cb)throws Exception {
        check(cb);
        WorkspaceStore store=new WorkspaceStore(app);
        if("files_references".equals(action))
            return new WorkspaceReferences(app,store,args.getString("path"),cb).report();
        if(!"files_archive".equals(action))throw new IOException("Commande de fichiers inconnue.");
        return new Archive(store,cb,args.getString("destination")).write(args.getJSONArray("paths"));
    }
    static void check(AgentClient.ResultCallback cb)throws IOException {
        if(!cb.isActive())throw new InterruptedIOException("Opération annulée.");
    }
    // Same limits as WorkspaceArchive. Keep full, relative source names so files from
    // different folders can share a basename without overwriting one another.
    private static final class Archive {
        final WorkspaceStore store;
        final AgentClient.ResultCallback cb;
        final String destination;
        final File target;
        final Map<File,String> entries=new LinkedHashMap<>();
        long size;
        int skippedHidden;
        Archive(WorkspaceStore store,AgentClient.ResultCallback cb,String destination)throws Exception {
            this.store=store;this.cb=cb;this.destination=destination;
            target=store.file(destination);
            if(!destination.toLowerCase(Locale.ROOT).endsWith(".zip")||target.exists()||!target.getParentFile().isDirectory())
                throw new IOException("Destination ZIP requise, libre et dans un dossier existant.");
        }
        void collect(String path)throws Exception {
            check(cb);
            if(entries.size()>=5000||path.split("/",-1).length>24)
                throw new IOException("Limite ZIP de 5 000 entrées et 24 niveaux.");
            File file=store.file(path);
            if(!file.isDirectory()&&!file.isFile())throw new IOException("Source absente ou illisible.");
            if(target.getPath().startsWith(file.getPath()+File.separator))
                throw new IOException("Destination à l’intérieur de la source.");
            if(entries.put(file,path)!=null)throw new IOException("Sélections de fichiers en double ou imbriquées.");
            if(file.isFile()){
                long bytes=file.length();
                if(bytes>TransferLimits.MAX_FILE_BYTES-size)throw new IOException("Sources ZIP supérieures à 6 Go.");
                size+=bytes;return;
            }
            File[] children=file.listFiles();
            if(children==null)throw new IOException("Dossier illisible.");
            Arrays.sort(children,(left,right)->left.getName().compareTo(right.getName()));
            for(File child:children){
                // Never export internal files or the Cut trash with a visible folder.
                if(child.getName().startsWith(".")){skippedHidden++;continue;}
                if(!child.equals(child.getCanonicalFile()))throw new IOException("Lien symbolique non archivable.");
                collect(path+"/"+child.getName());
            }
        }
        JSONObject write(JSONArray paths)throws Exception {
            if(paths.length()<1||paths.length()>5000)throw new IOException("Sélection ZIP vide ou trop grande.");
            for(int i=0;i<paths.length();i++){
                if(!(paths.get(i) instanceof String))throw new IOException("Chaque chemin doit être une chaîne.");
                collect(paths.getString(i));
            }
            TransferLimits.requireSpace(target,size+size/100+entries.size()*4096L);
            File stage=File.createTempFile(".chk-zip-",".part",target.getParentFile());
            try{
                long copied=0;
                byte[] buffer=new byte[65536];
                try(FileOutputStream file=new FileOutputStream(stage);
                    ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(file))){
                    for(Map.Entry<File,String> entry:entries.entrySet()){
                        check(cb);
                        File source=entry.getKey();
                        if(!source.equals(store.file(entry.getValue())))throw new IOException("Chemin source modifié.");
                        boolean directory=source.isDirectory();
                        zip.putNextEntry(new ZipEntry(entry.getValue()+(directory?"/":"")));
                        if(!directory){
                            long start=copied,expected=source.length(),modified=source.lastModified();
                            try(InputStream in=new FileInputStream(source)){
                                for(int n;(n=in.read(buffer))!=-1;){
                                    check(cb);
                                    if((copied+=n)>size)throw new IOException("Source agrandie pendant l’archivage.");
                                    zip.write(buffer,0,n);
                                }
                            }
                            if(copied-start!=expected||source.length()!=expected||source.lastModified()!=modified)
                                throw new IOException("Source modifiée pendant l’archivage.");
                        }
                        zip.closeEntry();
                    }
                    zip.finish();zip.flush();file.getFD().sync();
                }
                if(copied!=size)throw new IOException("Taille des sources modifiée.");
                long length=stage.length();TransferLimits.checkSize(length);
                try(ZipFile zip=new ZipFile(stage)){
                    if(zip.size()!=entries.size())throw new IOException("Nombre d’entrées ZIP différent.");
                }
                String sha;
                try(InputStream in=new FilterInputStream(new FileInputStream(stage)){
                    @Override public int read(byte[] b,int off,int len)throws IOException{
                        check(cb);return super.read(b,off,len);
                    }
                }){sha=WorkspaceTransfer.hash(in);}
                check(cb);
                if(!target.equals(store.file(destination)))throw new IOException("Destination modifiée.");
                WorkspaceImportCheck.publish(stage,target);
                return new JSONObject().put("path",destination).put("exists",true).put("entries",entries.size())
                    .put("skipped_hidden_entries",skippedHidden)
                    .put("uncompressed_bytes",size).put("size",length).put("sha256",sha).put("verified",true)
                    .put("verification","zip_directory_count_and_file_sha256");
            }finally{stage.delete();}
        }
    }
}
