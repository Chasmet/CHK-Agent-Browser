package com.chk.agentbrowser;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.core.app.ApplicationProvider;
import android.content.Context;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.net.URL;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CutTikTokApiTest {
    @Test public void chunkRulesAndNoPublicationFields() throws Exception {
        for(long size:new long[]{1,4_000_000,20_000_000,64_000_000,64_000_001,125_838_231,4_000_000_000L}){
            JSONObject payload=CutTikTokApi.payload(size),info=payload.getJSONObject("source_info");
            assertEquals("FILE_UPLOAD",info.getString("source"));
            assertFalse(payload.has("post_info"));
            assertFalse(payload.has("publishAt"));
            long sum=0;
            int count=info.getInt("total_chunk_count");
            assertTrue(count>=1&&count<=1000);
            for(int i=0;i<count;i++)sum+=CutTikTokApi.chunkLength(size,i);
            assertEquals(size,sum);
        }
        try{CutTikTokApi.chunkSize(0);fail();}catch(java.io.IOException expected){}
    }
    @Test public void onlyTikTokHttpsUploadHostAllowed() throws Exception {
        assertTrue(CutTikTokApi.safeUpload(new URL("https://open-upload.tiktokapis.com/video/?upload_id=fake")));
        for(String url:new String[]{"http://open-upload.tiktokapis.com/video/?id=x",
            "https://open-upload.tiktokapis.com.evil.example/video/?id=x",
            "https://other.example/video/?id=x","https://name@open-upload.tiktokapis.com/video/?id=x",
            "https://open-upload.tiktokapis.com:444/video/?id=x","https://open-upload.tiktokapis.com/video/"}){
            assertFalse(CutTikTokApi.safeUpload(new URL(url)));
        }
    }
    @Test public void realStatesAreNotScheduled() throws Exception {
        assertEquals("draft_delivered",CutTikTokApi.state("SEND_TO_USER_INBOX"));
        assertEquals("posted_by_user",CutTikTokApi.state("PUBLISH_COMPLETE"));
        assertEquals("failed",CutTikTokApi.state("FAILED"));
        assertEquals("unknown",CutTikTokApi.state("scheduled"));
        try{
            CutTikTokApi.data(new JSONObject("{\"error\":{\"code\":\"scope_not_authorized\"}}"));
            fail();
        }catch(java.io.IOException expected){}
    }
    @Test public void noBrokerByDefaultAndSeparateReceiptStore() {
        if(BuildConfig.CUT_TIKTOK_BROKER_URL.isEmpty())assertFalse(CutTikTokBroker.configured());
        Context c=ApplicationProvider.getApplicationContext();
        assertNotNull(CutTikTokManager.receipts(c));
        assertEquals(0,CutTikTokManager.accounts().size());
        // Read-only access to TikTok receipts must not require or change the shared Cut planner.
        assertNotNull(CutStudioStore.all(c));
    }
}
