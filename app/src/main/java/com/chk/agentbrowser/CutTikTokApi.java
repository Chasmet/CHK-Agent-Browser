package com.chk.agentbrowser;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** TikTok Content Posting API: ONLY inbox drafts, never Direct Post or scheduling. */
final class CutTikTokApi {
    static final String USER = "https://open.tiktokapis.com/v2/user/info/?fields=open_id,display_name";
    static final String INIT = "https://open.tiktokapis.com/v2/post/publish/inbox/video/init/";
    static final String STATUS = "https://open.tiktokapis.com/v2/post/publish/status/fetch/";
    static final String SCOPE = "video.upload";
    static final long CHUNK = 10L*1024*1024;
    private static final long MAX = 4_000_000_000L;
    interface Progress { void received(long bytes) throws Exception; }
    private CutTikTokApi(){}
    static long chunkSize(long size)throws IOException {
        if(size<=0||size>MAX)throw new IOException("Taille MP4 invalide (maximum 4 Go).");
        return size<=64_000_000L?size:CHUNK;
    }
    static int chunkCount(long size)throws IOException {return (int)(size/chunkSize(size));}
    static long chunkLength(long size,int index)throws IOException {
        long chunk=chunkSize(size);int count=chunkCount(size);
        if(index<0||index>=count)throw new IOException("Index de bloc invalide.");
        return index==count-1?size-chunk*index:chunk;
    }
    static JSONObject payload(long size)throws Exception {
        return new JSONObject().put("source_info",new JSONObject().put("source","FILE_UPLOAD")
            .put("video_size",size).put("chunk_size",chunkSize(size)).put("total_chunk_count",chunkCount(size)));
    }
    /** Exact upload hosts on TikTok's API domain; no wildcard, redirect or bearer forwarding. */
    static String uploadRejection(URL u){
        if(!"https".equals(u.getProtocol()))return "upload_scheme_rejected";
        if(u.getUserInfo()!=null)return "upload_credentials_rejected";
        if(u.getRef()!=null)return "upload_fragment_rejected";
        if(u.getPort()!=-1&&u.getPort()!=443)return "upload_port_rejected";
        String host=u.getHost().toLowerCase(Locale.ROOT);
        // Official API example and the international deployment seen in TikTok API integrations.
        if(!"open-upload.tiktokapis.com".equals(host)&&!"open-upload-i18n.tiktokapis.com".equals(host))
            return host.endsWith(".tiktokapis.com")?"upload_tiktok_host_unrecognized":"upload_host_rejected";
        if(u.getQuery()==null||u.getQuery().isEmpty())return "upload_query_missing";
        try{u.toURI();}catch(URISyntaxException e){return "invalid_upload_url";}
        return "";
    }
    static boolean safeUpload(URL u){return uploadRejection(u).isEmpty();}
    static boolean secure(URL u){
        return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&u.getRef()==null
            &&(u.getPort()==-1||u.getPort()==443);
    }
    static String safeCode(String s){
        return s!=null&&s.matches("[A-Za-z0-9_]{1,100}")?s:"unknown";
    }
    /** Only structured provider codes and numeric HTTP status; never raw messages, tokens or URLs. */
    static final class Failure extends IOException {
        final String code,logId; final int http;
        Failure(String code,int http,String logId){
            super("TikTok : "+safeCode(code)+(http>0?" (HTTP "+http+")":""));
            this.code=safeCode(code);this.http=http>=100&&http<=599?http:0;
            this.logId=logId!=null&&logId.matches("[0-9A-Fa-f]{16,64}")?logId:"";
        }
    }
    static Failure responseFailure(JSONObject body,int http){
        JSONObject error=body==null?null:body.optJSONObject("error");
        return new Failure(error==null?(http>=400?"http_error":"missing_error"):error.optString("code"),http,
            error==null?"":error.optString("log_id",error.optString("logid")));
    }
    static String diagnosticCode(Exception e){
        if(e instanceof Failure)return ((Failure)e).code;
        if(e instanceof java.net.SocketTimeoutException)return "network_timeout";
        if(e instanceof java.net.UnknownHostException)return "network_dns";
        if(e instanceof javax.net.ssl.SSLException)return "network_tls";
        if(e instanceof org.json.JSONException)return "invalid_response";
        if(e instanceof IOException)return "io_error";
        return "unexpected_error";
    }
    static JSONObject data(JSONObject body)throws Exception {
        JSONObject error=body.optJSONObject("error");
        if(error==null||!"ok".equals(error.optString("code")))throw responseFailure(body,200);
        return body.getJSONObject("data");
    }
    static JSONObject profile(String token)throws Exception{
        JSONObject p=data(request(new URL(USER),"GET",token,null)).getJSONObject("user");
        if(p.optString("open_id").isEmpty()||p.optString("display_name").isEmpty())throw new IOException("Identité TikTok non confirmée.");
        return new JSONObject().put("open_id",p.getString("open_id")).put("display_name",p.getString("display_name"));
    }
    static JSONObject initialize(String token,long bytes)throws Exception{
        JSONObject p=data(request(new URL(INIT),"POST",token,payload(bytes)));
        // Preserve the returned publish_id before validating a possibly unexpected upload URL.
        // upload() independently rejects untrusted destinations before sending any bytes.
        if(p.optString("publish_id").isEmpty()||p.optString("publish_id").length()>64)
            throw new Failure("missing_publish_id",200,"");
        return p;
    }
    static String state(String status){
        switch(status){
            case "PROCESSING_UPLOAD":case "PROCESSING_DOWNLOAD":return "processing";
            case "SEND_TO_USER_INBOX":return "draft_delivered";
            case "PUBLISH_COMPLETE":return "posted_by_user";
            case "FAILED":return "failed";
            default:return "unknown";
        }
    }
    static JSONObject status(String token,String publishId)throws Exception{
        JSONObject d=data(request(new URL(STATUS),"POST",token,new JSONObject().put("publish_id",publishId)));
        JSONObject out=new JSONObject().put("state",state(d.optString("status"))).put("tiktok_status",safeCode(d.optString("status")));
        if("FAILED".equals(d.optString("status")))out.put("failure",safeCode(d.optString("fail_reason")));
        // The API cannot schedule a publication. PUBLISH_COMPLETE alone does not establish public visibility.
        out.put("remote_schedule_confirmed",false);
        if(d.optJSONArray("publicaly_available_post_id")!=null)
            out.put("public_post_ids",d.getJSONArray("publicaly_available_post_id"));
        return out;
    }
    static void upload(File file,String uploadUrl,long size,Progress progress)throws Exception{
        URL target;
        try{target=new URL(uploadUrl);}catch(MalformedURLException e){throw new Failure("invalid_upload_url",0,"");}
        String rejection=uploadRejection(target);
        if(!rejection.isEmpty())throw new Failure(rejection,0,"");
        if(file.length()!=size)throw new IOException("MP4 modifié avant transfert.");
        long offset=0;int count=chunkCount(size);
        try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
            for(int i=0;i<count;i++){
                long length=chunkLength(size,i);
                HttpURLConnection c=open(target,"PUT",null);
                try{
                    c.setDoOutput(true);c.setRequestProperty("Content-Type","video/mp4");
                    c.setRequestProperty("Content-Range","bytes "+offset+"-"+(offset+length-1)+"/"+size);
                    c.setFixedLengthStreamingMode(length);
                    try(OutputStream out=c.getOutputStream()){
                        byte[] buffer=new byte[128*1024];long left=length;
                        while(left>0){int read=in.read(buffer,0,(int)Math.min(buffer.length,left));
                            if(read<0)throw new EOFException("Fichier tronqué.");
                            out.write(buffer,0,read);left-=read;}
                    }
                    int response=c.getResponseCode();
                    if(response!=(i==count-1?201:206))throw new Failure("upload_chunk_not_confirmed",response,"");
                    offset+=length;progress.received(offset);
                }finally{c.disconnect();}
            }
        }
        if(file.length()!=size)throw new IOException("MP4 modifié pendant le transfert.");
    }
    static HttpURLConnection open(URL url,String method,String token)throws Exception{
        if(!secure(url))throw new IOException("Connexion HTTPS requise.");
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        c.setRequestMethod(method);c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);c.setReadTimeout(60000);
        c.setUseCaches(false);
        if(token!=null){if(token.isEmpty()||token.contains("\r")||token.contains("\n"))throw new IOException("Autorisation invalide.");
            c.setRequestProperty("Authorization","Bearer "+token);}
        return c;
    }
    static JSONObject request(URL url,String method,String token,JSONObject body)throws Exception{
        if(token!=null&&!"open.tiktokapis.com".equalsIgnoreCase(url.getHost()))
            throw new IOException("Destination du jeton TikTok refusée.");
        HttpURLConnection c=open(url,method,token);
        try{
            if(body!=null){byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}}
            int code=c.getResponseCode();InputStream raw=code>=200&&code<300?c.getInputStream():c.getErrorStream();
            if(raw==null)throw new Failure("empty_response",code,"");
            try(InputStream in=raw;ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int read;
                while((read=in.read(buffer))!=-1){if(bytes.size()+read>256*1024)throw new IOException("Réponse trop longue.");bytes.write(buffer,0,read);}
                JSONObject reply;
                try{reply=new JSONObject(bytes.toString("UTF-8"));}
                catch(org.json.JSONException e){throw new Failure("invalid_response",code,"");}
                if(code<200||code>=300)throw responseFailure(reply,code);
                return reply;
            }
        }finally{c.disconnect();}
    }
    static String digest(File file)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
            byte[] b=new byte[128*1024];int n;while((n=in.read(b))!=-1)sha.update(b,0,n);
        }return hex(sha.digest());
    }
    static String hex(byte[] bytes){
        StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.US,"%02x",v&255));return b.toString();
    }
}
