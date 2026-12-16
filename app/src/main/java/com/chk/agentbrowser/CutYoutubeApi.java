package com.chk.agentbrowser;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** YouTube Data API v3. OAuth access tokens never leave the device or enter logs. */
final class CutYoutubeApi {
    static final String SCOPE="https://www.googleapis.com/auth/youtube.force-ssl";
    static final String API="https://youtube.googleapis.com/youtube/v3/";
    private static final String UPLOAD="https://youtube.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status";
    private static final int CHUNK=8*1024*1024;
    interface Progress { void received(long bytes) throws Exception; }
    private CutYoutubeApi(){}

    static String iso(long at){
        SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(at));
    }
    static long instant(String text) {
        for(String pattern:new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'","yyyy-MM-dd'T'HH:mm:ss'Z'"}){
            SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US);f.setLenient(false);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            java.text.ParsePosition p=new java.text.ParsePosition(0);
            Date date=f.parse(text,p);
            if(date!=null&&p.getIndex()==text.length())return date.getTime();
        }
        return -1;
    }
    static JSONObject payload(JSONObject schedule,boolean kids,boolean synthetic,long now)throws Exception{
        long at=schedule.getLong("at");
        if(at<=now+120000)throw new IOException("Date trop proche ou passée (minimum 2 minutes).");
        if(!"youtube".equals(schedule.optString("platform"))||!"public".equals(schedule.optString("visibility","public")))
            throw new IOException("Une programmation YouTube publique est requise.");
        String title=schedule.getString("title").trim();
        String full=CutStudioStore.text(schedule);
        if(title.isEmpty()||full.length()>100||title.length()>70)throw new IOException("Métadonnées Cut invalides.");
        String desc=schedule.optString("description","").trim();
        String tags=schedule.optString("hashtags","").trim();
        if(!tags.isEmpty())desc+=(desc.isEmpty()?"":"\n")+tags;
        return new JSONObject().put("snippet",new JSONObject().put("title",title).put("description",desc).put("categoryId","chknoirshadow".equals(schedule.optString("account"))?"10":"22"))
            .put("status",new JSONObject().put("privacyStatus","private").put("publishAt",iso(at))
                .put("selfDeclaredMadeForKids",kids).put("containsSyntheticMedia",synthetic));
    }
    // Upload as private first: a long transfer can never make a past publishAt go public immediately.
    static JSONObject uploadPayload(JSONObject desired)throws Exception{
        JSONObject copy=new JSONObject(desired.toString());
        copy.getJSONObject("status").remove("publishAt");return copy;
    }
    static void scheduleUploaded(String token,JSONObject video,String channelId,long at,boolean kids,boolean synthetic)throws Exception{
        JSONObject snippet=video.optJSONObject("snippet"),old=video.optJSONObject("status");
        if(snippet==null||old==null||!channelId.equals(snippet.optString("channelId"))||!"private".equals(old.optString("privacyStatus")))
            throw new IOException("La vidéo privée n'appartient pas à la chaîne attendue.");
        String previous=old.optString("publishAt","");
        if(!previous.isEmpty()){
            if(verified(video,channelId,at))return;
            throw new IOException("YouTube indique déjà une date différente : aucune modification automatique.");
        }
        if(at<=System.currentTimeMillis()+300000)throw new IOException("Date trop proche : la vidéo reste privée. Choisis une nouvelle date dans YouTube Studio.");
        String upload=old.optString("uploadStatus");
        if(!"processed".equals(upload)&&!"uploaded".equals(upload))throw new IOException("YouTube n'a pas confirmé le téléversement.");
        JSONObject status=new JSONObject().put("privacyStatus","private").put("publishAt",iso(at))
            .put("selfDeclaredMadeForKids",kids).put("containsSyntheticMedia",synthetic);
        for(String k:new String[]{"embeddable","publicStatsViewable","license"})if(old.has(k))status.put(k,old.get(k));
        JSONObject update=new JSONObject().put("id",video.getString("id")).put("status",status);
        HttpURLConnection c=open(API+"videos?part=status","PUT",token);
        byte[] body=update.toString().getBytes(StandardCharsets.UTF_8);
        try{
            c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=UTF-8");
            c.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            json(c,c.getResponseCode());
        }finally{c.disconnect();}
    }
    static JSONObject channel(String token)throws Exception{
        JSONObject response=get(API+"channels?part=id,snippet&mine=true&maxResults=50",token);
        JSONArray items=response.optJSONArray("items");
        if(items==null||items.length()!=1||response.has("nextPageToken"))
            throw new IOException("Une seule chaîne YouTube doit être sélectionnée auprès de Google.");
        JSONObject item=items.getJSONObject(0);
        String id=item.getString("id");
        if(!id.matches("UC[A-Za-z0-9_-]{22}"))throw new IOException("Identifiant de chaîne invalide.");
        return new JSONObject().put("channel_id",id).put("title",item.getJSONObject("snippet").getString("title"));
    }
    static JSONObject video(String token,String id)throws Exception{
        if(!id.matches("[A-Za-z0-9_-]{11}"))throw new IOException("Identifiant vidéo invalide.");
        JSONArray list=get(API+"videos?part=snippet,status&id="+id,token).optJSONArray("items");
        if(list==null||list.length()!=1)throw new IOException("Vidéo non retrouvée par YouTube.");
        return list.getJSONObject(0);
    }
    static boolean verified(JSONObject video,String channelId,long at){
        JSONObject snippet=video.optJSONObject("snippet"),status=video.optJSONObject("status");
        if(snippet==null||status==null||!channelId.equals(snippet.optString("channelId")))return false;
        long returned=instant(status.optString("publishAt"));
        String upload=status.optString("uploadStatus");
        return "private".equals(status.optString("privacyStatus"))&&returned>=0&&Math.abs(returned-at)<1000
            &&("uploaded".equals(upload)||"processed".equals(upload));
    }
    static boolean safeHost(URL url){
        String host=url.getHost().toLowerCase(Locale.US);
        return "https".equals(url.getProtocol())&&url.getUserInfo()==null&&(url.getPort()==-1||url.getPort()==443)
            &&(host.equals("youtube.googleapis.com")||host.equals("www.googleapis.com")||host.equals("upload.youtube.com")||host.endsWith(".googleapis.com"));
    }
    private static HttpURLConnection open(String url,String method,String token)throws Exception{
        URL target=new URL(url);if(!safeHost(target))throw new IOException("Adresse Google non autorisée.");
        HttpURLConnection c=(HttpURLConnection)target.openConnection();
        c.setRequestMethod(method);c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(60000);
        c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");
        return c;
    }
    private static JSONObject json(HttpURLConnection c,int code)throws Exception{
        if(code<200||code>=300)throw new IOException("YouTube HTTP "+code+" ("+reason(c)+")");
        try(InputStream in=c.getInputStream()){return new JSONObject(read(in));}
    }
    private static String reason(HttpURLConnection c){
        try(InputStream in=c.getErrorStream()){
            if(in==null)return "réponse non disponible";
            JSONObject err=new JSONObject(read(in)).optJSONObject("error");
            JSONArray errors=err==null?null:err.optJSONArray("errors");
            String reason=errors==null||errors.length()==0?"refus":errors.getJSONObject(0).optString("reason","refus");
            return reason.matches("[A-Za-z0-9_-]{1,80}")?reason:"refus";
        }catch(Exception e){return "refus";}
    }
    private static String read(InputStream in)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;
        while((n=in.read(buffer))!=-1){if(data.size()+n>1024*1024)throw new IOException("Réponse YouTube trop grande.");data.write(buffer,0,n);}
        return new String(data.toByteArray(),StandardCharsets.UTF_8);
    }
    private static JSONObject get(String url,String token)throws Exception{
        HttpURLConnection c=open(url,"GET",token);
        try{return json(c,c.getResponseCode());}finally{c.disconnect();}
    }
    /** No new upload session is created automatically after an uncertain I/O failure. */
    static JSONObject upload(File file,String token,JSONObject metadata,Progress progress)throws Exception{
        long length=file.length();if(length<=0)throw new IOException("MP4 vide.");
        byte[] body=metadata.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection init=open(UPLOAD,"POST",token);String session;
        try{
            init.setDoOutput(true);init.setRequestProperty("Content-Type","application/json; charset=UTF-8");
            init.setRequestProperty("X-Upload-Content-Length",Long.toString(length));init.setRequestProperty("X-Upload-Content-Type","video/mp4");
            init.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=init.getOutputStream()){out.write(body);}
            int code=init.getResponseCode();if(code!=200&&code!=201)throw new IOException("Initialisation YouTube HTTP "+code+" ("+reason(init)+")");
            session=init.getHeaderField("Location");
            if(session==null||!safeHost(new URL(session)))throw new IOException("Session YouTube non valide.");
        }finally{init.disconnect();}
        long offset=0;int failures=0;
        try(RandomAccessFile source=new RandomAccessFile(file,"r")){
            while(offset<length){
                int size=(int)Math.min(CHUNK,length-offset);HttpURLConnection put=null;
                try{
                    put=open(session,"PUT",token);put.setDoOutput(true);
                    put.setRequestProperty("Content-Type","video/mp4");
                    put.setRequestProperty("Content-Range","bytes "+offset+"-"+(offset+size-1)+"/"+length);
                    put.setFixedLengthStreamingMode(size);
                    source.seek(offset);
                    try(OutputStream out=put.getOutputStream()){
                        byte[] buffer=new byte[65536];int left=size;
                        while(left>0){int n=source.read(buffer,0,Math.min(left,buffer.length));if(n<0)throw new EOFException("MP4 modifié.");out.write(buffer,0,n);left-=n;}
                    }
                    int status=put.getResponseCode();
                    if(status==200||status==201){JSONObject result=json(put,status);progress.received(length);return result;}
                    if(status==308){long next=received(put,length);if(next<=offset)throw new IOException("Transfert sans progression.");offset=next;failures=0;progress.received(offset);continue;}
                    if(status<500)throw new Permanent("YouTube HTTP "+status+" ("+reason(put)+")");
                    throw new IOException("Incident YouTube HTTP "+status);
                }catch(Permanent e){throw e;}
                catch(IOException e){
                    if(++failures>3)throw new IOException("Transfert incertain, contrôler YouTube avant toute relance.");
                    Thread.sleep(1000L<<failures);
                    HttpURLConnection query=open(session,"PUT",token);
                    try{
                        query.setDoOutput(true);query.setRequestProperty("Content-Range","bytes */"+length);query.setFixedLengthStreamingMode(0);
                        try(OutputStream out=query.getOutputStream()){}
                        int status=query.getResponseCode();
                        if(status==200||status==201){JSONObject result=json(query,status);progress.received(length);return result;}
                        if(status==308){offset=received(query,length);progress.received(offset);}
                        else throw new IOException("État du transfert YouTube incertain (HTTP "+status+").");
                    }finally{query.disconnect();}
                }finally{if(put!=null)put.disconnect();}
            }
        }
        throw new IOException("Fin de transfert non confirmée par YouTube.");
    }
    static long received(HttpURLConnection c,long size)throws IOException{
        String range=c.getHeaderField("Range");if(range==null)return 0;
        if(!range.matches("bytes=0-[0-9]+"))throw new IOException("Plage YouTube invalide.");
        try{long n=Long.parseLong(range.substring(8))+1;if(n<0||n>size)throw new IOException("Plage YouTube hors fichier.");return n;}
        catch(NumberFormatException e){throw new IOException("Plage YouTube invalide.");}
    }
    private static final class Permanent extends IOException{Permanent(String message){super(message);}}
}
