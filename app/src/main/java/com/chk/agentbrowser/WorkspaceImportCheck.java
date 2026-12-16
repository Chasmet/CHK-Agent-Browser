package com.chk.agentbrowser;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** No extraction. The staged file is private until all checks pass. */
final class WorkspaceImportCheck {
    private WorkspaceImportCheck() {}
    interface Progress {
        void update(String phase,long done,long total) throws InterruptedIOException;
    }
    static final Progress SILENT=(phase,done,total)->{};
    private static final int BUFFER=128*1024;
    private static final long INTERVAL=8L*1024*1024;

    /** Android app sandboxes may forbid hard links. Reserve the unused name exclusively,
     * then rename the synced private file on the same volume. Never retry by streaming
     * directly into a visible destination or replacing a pre-existing user file. */
    static synchronized void publish(File staged,File target)throws IOException{
        if(!staged.isFile()||staged.length()<=0)throw new IOException("Import temporaire absent ou vide.");
        long size=staged.length();
        if(!target.createNewFile())throw new IOException("Destination déjà occupée. Aucun écrasement.");
        boolean moved=false;
        try{
            if(!target.isFile()||target.length()!=0)throw new IOException("Destination modifiée pendant l’import.");
            moved=staged.renameTo(target);
            if(!moved||target.length()!=size)throw new IOException("Enregistrement de l’import impossible. Vérifie le stockage.");
        }finally{
            if(!moved&&target.isFile()&&target.length()==0)target.delete();
        }
    }

    static byte[] copy(InputStream in,File staged,String name,long expected,Progress progress)throws Exception{
        if(in==null)throw new IOException("Fichier inaccessible.");
        if(expected>=0)TransferLimits.checkSize(expected);
        TransferLimits.requireSpace(staged,Math.max(0,expected));
        progress.update("Copie",0,expected);
        byte[] buffer=new byte[BUFFER];
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        long count=0,next=0;
        boolean nonZero=false;
        try(FileOutputStream out=new FileOutputStream(staged)){
            for(int n;(n=in.read(buffer))!=-1;){
                if(n==0)throw new IOException("Lecture interrompue. Réessaie depuis le fichier source.");
                if(count>=next){
                    TransferLimits.requireSpace(staged,n);
                    next=count+INTERVAL;
                }
                count+=n;
                TransferLimits.checkSize(count);
                if(expected>=0&&count>expected)throw new IOException("La taille du fichier a changé pendant la copie.");
                if(!nonZero)for(int j=0;j<n;j++)if(buffer[j]!=0){nonZero=true;break;}
                sha.update(buffer,0,n);
                out.write(buffer,0,n);
                progress.update("Copie",count,expected);
            }
            if(expected>=0&&count!=expected)throw new IOException("Copie incomplète. "+count+" octets reçus sur "+expected+".");
            if(count==0||!nonZero)throw new IOException("Fichier vide ou rempli de zéros. Télécharge à nouveau l’original.");
            out.getFD().sync();
        }
        byte[] digest=sha.digest();
        if(staged.length()!=count||!MessageDigest.isEqual(digest,hash(staged,"Vérification SHA-256",progress)))
            throw new IOException("Les données relues diffèrent de la source. Copie annulée.");
        if(name.toLowerCase(Locale.ROOT).endsWith(".aab"))verifyBundle(staged,progress);
        return digest;
    }

    private static byte[] hash(File file,String phase,Progress progress)throws Exception{
        long size=file.length(),done=0;
        progress.update(phase,0,size);
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[BUFFER];
            for(int n;(n=in.read(buf))!=-1;){
                digest.update(buf,0,n);
                progress.update(phase,done+=n,size);
            }
        }
        return digest.digest();
    }

    /** Compare content only within the requested name and its numbered variants. */
    static File duplicate(File folder,String name,long size,byte[] digest,Progress progress)throws Exception{
        int dot=name.lastIndexOf('.');
        String ext=dot>0?name.substring(dot):"";
        String stem=(dot>0?name.substring(0,dot):name).replaceFirst(" \\([0-9]+\\)$","");
        java.util.regex.Pattern family=java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(stem)
                +"(?: \\([0-9]+\\))?"+java.util.regex.Pattern.quote(ext));
        File[] children=folder.listFiles();
        if(children!=null)for(File f:children){
            if(!family.matcher(f.getName()).matches()||!f.isFile()||f.length()!=size)continue;
            long modified=f.lastModified();
            if(MessageDigest.isEqual(digest,hash(f,"Comparaison des copies",progress))
                    &&f.length()==size&&f.lastModified()==modified)return f;
        }
        return null;
    }

    /** Structural and payload integrity only. Signer and Play eligibility are separate. */
    static void verifyBundle(File file,Progress progress)throws IOException{
        progress.update("Contrôle de l’AAB",0,-1);
        try(DataInputStream head=new DataInputStream(new FileInputStream(file))){
            if(head.readInt()!=0x504b0304)throw new IOException("En-tête AAB invalide. Vérifie le fichier source.");
        }
        try(ZipFile zip=new ZipFile(file)){
            if(zip.size()>100000)throw new IOException("AAB trop complexe pour le contrôle local.");
            for(String required:new String[]{"BundleConfig.pb","base/manifest/AndroidManifest.xml"}){
                ZipEntry entry=zip.getEntry(required);
                if(entry==null||entry.getSize()<=0)throw new IOException("AAB incomplet. Élément absent ou vide • "+required);
            }
            Set<String> names=new HashSet<>();
            byte[] buf=new byte[BUFFER];
            long done=0,total=0;
            Enumeration<? extends ZipEntry> list=zip.entries();
            while(list.hasMoreElements()){
                ZipEntry e=list.nextElement();
                if(!names.add(e.getName())||e.getSize()<0||e.getSize()>TransferLimits.MAX_ACTIVE_BYTES-total)
                    throw new IOException("AAB trop volumineux ou entrée en double.");
                total+=e.getSize();
            }
            list=zip.entries();
            CRC32 crc=new CRC32();
            while(list.hasMoreElements()){
                ZipEntry e=list.nextElement();
                crc.reset();
                long bytes=0;
                try(InputStream in=zip.getInputStream(e)){
                    for(int n;(n=in.read(buf))!=-1;){
                        if((bytes+=n)>e.getSize())throw new IOException("Taille interne de l’AAB incorrecte.");
                        crc.update(buf,0,n);
                        progress.update("Contrôle de l’AAB",done+=n,total);
                    }
                }
                if(bytes!=e.getSize()||crc.getValue()!=e.getCrc())
                    throw new IOException("AAB endommagé. Contrôle CRC incorrect.");
            }
        }catch(ZipException|EOFException e){
            throw new IOException("Archive AAB illisible ou incomplète. Télécharge à nouveau l’original.",e);
        }
    }
}
