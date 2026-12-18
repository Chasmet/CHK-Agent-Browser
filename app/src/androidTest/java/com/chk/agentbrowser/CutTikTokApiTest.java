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
        assertTrue(CutTikTokApi.safeUpload(new URL("https://open-upload-i18n.tiktokapis.com/upload?upload_id=fake&upload_token=fake")));
        assertTrue(CutTikTokApi.safeUpload(new URL("https://OPEN-UPLOAD-I18N.TIKTOKAPIS.COM:443/upload?upload_id=fake")));
        for(String url:new String[]{"http://open-upload.tiktokapis.com/video/?id=x",
            "https://open-upload.tiktokapis.com.evil.example/video/?id=x",
            "https://open-upload-i18n.tiktokapis.com.evil.example/upload?id=x",
            "https://other.example/video/?id=x","https://name@open-upload.tiktokapis.com/video/?id=x",
            "https://open-upload-i18n.tiktokapis.com@evil.example/upload?id=x",
            "https://other.tiktokapis.com/upload?id=x","https://open.tiktokapis.com/upload?id=x",
            "https://tiktokapis.com/upload?id=x","https://open-upload-i18n.tiktokapis.com:444/upload?id=x",
            "https://open-upload.tiktokapis.com:444/video/?id=x","https://open-upload.tiktokapis.com/video/",
            "https://open-upload-i18n.tiktokapis.com/upload?","https://open-upload-i18n.tiktokapis.com/upload?id=x#fragment",
            "https://open-upload-i18n.tiktokapis.com/upload?id=bad space"}){
            assertFalse(url,CutTikTokApi.safeUpload(new URL(url)));
        }
        assertEquals("upload_tiktok_host_unrecognized",CutTikTokApi.uploadRejection(new URL("https://other.tiktokapis.com/upload?id=fake")));
        assertEquals("upload_host_rejected",CutTikTokApi.uploadRejection(new URL("https://evil.example/upload?id=fake")));
        assertEquals("upload_query_missing",CutTikTokApi.uploadRejection(new URL("https://open-upload.tiktokapis.com/video/")));
        assertEquals("upload_scheme_rejected",CutTikTokApi.uploadRejection(new URL("http://open-upload-i18n.tiktokapis.com/upload?id=fake")));
        assertEquals("upload_credentials_rejected",CutTikTokApi.uploadRejection(new URL("https://name@open-upload-i18n.tiktokapis.com/upload?id=fake")));
        assertEquals("upload_port_rejected",CutTikTokApi.uploadRejection(new URL("https://open-upload-i18n.tiktokapis.com:444/upload?id=fake")));
        assertEquals("upload_fragment_rejected",CutTikTokApi.uploadRejection(new URL("https://open-upload-i18n.tiktokapis.com/upload?id=fake#secret")));
        assertEquals("invalid_upload_url",CutTikTokApi.uploadRejection(new URL("https://open-upload-i18n.tiktokapis.com/upload?id=bad space")));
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
    @Test public void safeDiagnosticsNeverExposeRawProviderMessage() throws Exception {
        JSONObject error=new JSONObject().put("code","scope_not_authorized")
            .put("message","secret-token=https://example.invalid/?access_token=secret")
            .put("log_id","202210112248442CB9319E1FB30C1073F3");
        CutTikTokApi.Failure failure=CutTikTokApi.responseFailure(new JSONObject().put("error",error),401);
        assertEquals("scope_not_authorized",failure.code);
        assertEquals(401,failure.http);
        assertEquals("202210112248442CB9319E1FB30C1073F3",failure.logId);
        assertFalse(failure.getMessage().contains("secret"));
        CutTikTokManager.TransferFailure diagnostic=new CutTikTokManager.TransferFailure("initialisation",failure);
        assertTrue(diagnostic.getMessage().contains("scope_not_authorized"));
        assertTrue(diagnostic.getMessage().contains("HTTP 401"));
        assertFalse(diagnostic.getMessage().contains("secret"));
        assertEquals("network_timeout",CutTikTokApi.diagnosticCode(new java.net.SocketTimeoutException("secret")));
        assertEquals("io_error",CutTikTokApi.diagnosticCode(new java.io.IOException("https://secret")));
        assertEquals("",new CutTikTokApi.Failure("unsafe?token=secret",0,"https://secret").logId);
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
