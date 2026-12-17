package com.chk.agentbrowser;

import org.json.JSONObject;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import android.util.Base64;

/** HTTPS sandbox OAuth exchange; the client secret never belongs in the Android build. */
final class CutTikTokBroker {
    private CutTikTokBroker(){}
    static boolean configured(){
        try{
            URL u=new URL(BuildConfig.CUT_TIKTOK_BROKER_URL);
            return CutTikTokApi.secure(u)&&u.getQuery()==null&&!u.getHost().isEmpty()
                &&u.getPath().endsWith("/tiktok-sandbox");
        }catch(Exception e){return false;}
    }
    static String verifier(){
        byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);
        return Base64.encodeToString(bytes,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
    }
    static String challenge(String verifier)throws Exception{
        return CutTikTokApi.hex(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    }
    static JSONObject start(String verifier)throws Exception{
        JSONObject r=call("start",new JSONObject().put("challenge",challenge(verifier)));
        URL auth=new URL(r.getString("authorization_url"));
        if(!CutTikTokApi.secure(auth)||!"www.tiktok.com".equalsIgnoreCase(auth.getHost())
            ||!"/v2/auth/authorize/".equals(auth.getPath())||r.optString("session_id").isEmpty()
            ||!"sandbox".equals(r.optString("mode")))throw new IOException("Autorisation sandbox non confirmée.");
        return r;
    }
    static JSONObject poll(String session,String verifier)throws Exception{
        return call("poll",new JSONObject().put("session_id",session).put("verifier",verifier));
    }
    private static JSONObject call(String route,JSONObject body)throws Exception{
        if(!configured())throw new IOException("Relais OAuth sandbox non configuré.");
        return CutTikTokApi.request(new URL(BuildConfig.CUT_TIKTOK_BROKER_URL+"/"+route),"POST",null,body);
    }
}
