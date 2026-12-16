package com.chk.agentbrowser;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import java.net.URL;

@RunWith(AndroidJUnit4.class)
public final class CutYoutubeApiTest {
    @Test public void metadataPrivateBeforePublicTimeAndChannelVerification()throws Exception{
        long now=1797435000000L,at=now+86400000;
        JSONObject row=new JSONObject().put("platform","youtube").put("account","chknoirshadow")
            .put("visibility","public").put("title","Néon").put("description","Extrait").put("hashtags","#RapFR").put("at",at);
        JSONObject request=CutYoutubeApi.payload(row,false,true,now),status=request.getJSONObject("status");
        assertEquals("private",status.getString("privacyStatus"));
        assertEquals(at,CutYoutubeApi.instant(status.getString("publishAt")));
        assertFalse(CutYoutubeApi.uploadPayload(request).getJSONObject("status").has("publishAt"));
        assertEquals("private",CutYoutubeApi.uploadPayload(request).getJSONObject("status").getString("privacyStatus"));
        assertFalse(status.getBoolean("selfDeclaredMadeForKids"));
        assertTrue(status.getBoolean("containsSyntheticMedia"));
        assertEquals("10",request.getJSONObject("snippet").getString("categoryId"));
        String channel="UC1234567890123456789012";
        JSONObject video=new JSONObject().put("snippet",new JSONObject().put("channelId",channel))
            .put("status",new JSONObject(status.toString()).put("uploadStatus","processed"));
        assertTrue(CutYoutubeApi.verified(video,channel,at));
        assertFalse(CutYoutubeApi.verified(video,"UCabcdefghijklmnopqrstuv",at));
        assertFalse(CutYoutubeApi.verified(video,channel,at+3600000));
        row.put("at",now);
        try{CutYoutubeApi.payload(row,false,true,now);fail("Past date accepted");}catch(java.io.IOException expected){}
        row.put("at",at).put("account","qg");assertEquals("22",CutYoutubeApi.payload(row,false,false,now).getJSONObject("snippet").getString("categoryId"));
    }
    @Test public void uploadOriginMustBeOfficialGoogleHttps()throws Exception{
        assertTrue(CutYoutubeApi.safeHost(new URL("https://youtube.googleapis.com/upload/youtube/v3/videos")));
        assertFalse(CutYoutubeApi.safeHost(new URL("https://youtube.googleapis.com.evil.example/a")));
        assertFalse(CutYoutubeApi.safeHost(new URL("http://youtube.googleapis.com/a")));
        assertFalse(CutYoutubeApi.safeHost(new URL("https://youtube.googleapis.com:444/a")));
        assertTrue(CutYoutubeManager.alias("chknoirshadow"));
        assertTrue(CutYoutubeManager.alias("qg"));
        assertFalse(CutYoutubeManager.alias("random"));
    }
    @Test public void mcpRejectsUnknownScheduleWithoutRemoteEffects()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        JSONObject status=CutYoutubeManager.command(c,"{\"operation\":\"status\"}");
        assertFalse(status.getBoolean("busy"));
        assertTrue(status.getJSONObject("profiles").has("qg"));
        try{
            CutYoutubeManager.command(c,"{\"operation\":\"schedule\",\"entries\":[{\"schedule_id\":\"inexistant\",\"made_for_kids\":false,\"synthetic_media\":false}]}");
            fail("Unknown schedule accepted");
        }catch(java.io.IOException expected){}
    }
}
