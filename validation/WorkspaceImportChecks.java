package com.chk.agentbrowser;

import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Stand-alone JVM checks. Optionally pass an actual AAB for an end-to-end streamed copy. */
public final class WorkspaceImportChecks {
    private static File staged;
    private interface Action { void run() throws Exception; }
    private static void rejects(Action action) throws Exception {
        try{action.run();throw new AssertionError("Corruption accepted");}
        catch(IOException expected){System.out.println("Rejected: "+expected.getMessage());}
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError("Import check failed");}
    private static byte[] copy(byte[] bytes,String name,long size)throws Exception{
        return WorkspaceImportCheck.copy(new ByteArrayInputStream(bytes),staged,name,size,WorkspaceImportCheck.SILENT);
    }
    private static byte[] archive(boolean manifest)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(data)){
            for(String key:new String[]{"BundleConfig.pb","base/manifest/AndroidManifest.xml"}){
                byte[] payload={0x11,0x55,0x33,0x22};
                CRC32 crc=new CRC32();
                crc.update(payload);
                ZipEntry entry=new ZipEntry(key);
                entry.setMethod(ZipEntry.STORED);entry.setCrc(crc.getValue());entry.setSize(payload.length);
                zip.putNextEntry(entry);zip.write(payload);zip.closeEntry();
                if(!manifest)break;
            }
        }
        return data.toByteArray();
    }
    public static void main(String[] args)throws Exception{
        File folder=Files.createTempDirectory("import-checks").toFile();
        staged=new File(folder,".temp");
        File existing=new File(folder,"Sync3D.aab");
        try{
            byte[] good=archive(true);
            byte[] sha=copy(good,"Sync3D.AAB",good.length);
            check(Arrays.equals(MessageDigest.getInstance("SHA-256").digest(good),sha));
            check(Arrays.equals(sha,copy(good,"Sync3D.aab",-1)));
            Files.write(existing.toPath(),good);
            check(existing.equals(WorkspaceImportCheck.duplicate(folder,"Sync3D (1).aab",good.length,sha,WorkspaceImportCheck.SILENT)));
            check(WorkspaceImportCheck.duplicate(folder,"Sync3D.aab",good.length,new byte[32],WorkspaceImportCheck.SILENT)==null);
            rejects(()->copy(new byte[0],"empty.bin",-1));
            rejects(()->copy(new byte[1048576],"zero.bin",1048576));
            rejects(()->copy(good,"test.bin",good.length+1));
            rejects(()->copy(good,"test.bin",good.length-1));
            rejects(()->copy(good,"test.bin",TransferLimits.MAX_FILE_BYTES+1));
            rejects(()->copy(archive(false),"missing.aab",-1));
            rejects(()->copy(Arrays.copyOf(good,good.length-8),"short.aab",-1));
            rejects(()->copy("<html>Error</html>".getBytes("UTF-8"),"error.aab",-1));
            byte[] corrupt=good.clone();corrupt[30+"BundleConfig.pb".length()]^=1;
            rejects(()->copy(corrupt,"bad-crc.aab",-1));
            rejects(()->WorkspaceImportCheck.copy(new ByteArrayInputStream(good),staged,"cancel.bin",good.length,
                (phase,done,size)->{if(done>0)throw new InterruptedIOException("cancelled");}));
            rejects(()->WorkspaceImportCheck.copy(new ByteArrayInputStream(good),staged,"bad.bin",good.length,
                (phase,done,size)->{
                    if(done==0&&phase.contains("SHA-256"))try(RandomAccessFile f=new RandomAccessFile(staged,"rw")){
                        f.write(0);
                    }catch(IOException e){throw new AssertionError(e);}
                }));
            File target=new File(folder,"published.aab");
            try{
                copy(good,"Sync3D.aab",good.length);
                WorkspaceImportCheck.publish(staged,target);
                check(!staged.exists()&&Arrays.equals(good,Files.readAllBytes(target.toPath())));
                Files.write(staged.toPath(),new byte[]{9,8,7});
                rejects(()->WorkspaceImportCheck.publish(staged,target));
                check(staged.isFile()&&Arrays.equals(good,Files.readAllBytes(target.toPath())));
                check(target.delete()&&target.createNewFile());
                rejects(()->WorkspaceImportCheck.publish(staged,target));
                check(target.length()==0&&staged.length()==3);
                check(target.delete()&&staged.delete());
                rejects(()->WorkspaceImportCheck.publish(staged,target));
                check(!target.exists());
                System.out.println("PASS: verified publish, occupied or empty name, vanished staging");
            }finally{target.delete();}
            for(String arg:args){
                File source=new File(arg);
                Map<String,Long> phases=new LinkedHashMap<>();
                try(InputStream in=new FileInputStream(source)){
                    byte[] digest=WorkspaceImportCheck.copy(in,staged,source.getName(),source.length(),
                        (phase,done,size)->{check(size<0||done<=size);phases.put(phase,done);});
                    check(phases.containsKey("Contrôle de l’AAB"));
                    System.out.printf("Verified %d bytes, SHA-256 %064x, %s%n",staged.length(),new java.math.BigInteger(1,digest),phases);
                }
            }
            System.out.println("WorkspaceImportChecks OK");
        }finally{staged.delete();existing.delete();folder.delete();}
    }
}
