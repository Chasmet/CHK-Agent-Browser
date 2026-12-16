package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** No network, app account, or live session required. */
@RunWith(AndroidJUnit4.class)
public final class BrowserTabShelfTest {
    @Test public void groupsSurviveRestartAndRendererReplacementWithoutLoadingPages(){
        Instrumentation instrument=InstrumentationRegistry.getInstrumentation();
        Context context=instrument.getTargetContext();
        SharedPreferences prefs=context.getSharedPreferences("tab_shelf_test",Context.MODE_PRIVATE);
        instrument.runOnMainSync(()->{
            WebView a=new WebView(context),b=new WebView(context),replacement=new WebView(context);
            try{
                List<WebView> tabs=Arrays.asList(a,b);
                String urls="[\"https://example.com/\",\"https://example.com/\"]";
                BrowserTabShelf.assign(a,"Personnel");
                BrowserTabShelf.assign(b,"Travail");
                BrowserTabShelf.saveGroups(prefs.edit(),tabs,urls).apply();
                BrowserTabShelf.assign(a,null);BrowserTabShelf.assign(b,null);
                BrowserTabShelf.restoreGroups(prefs,tabs,"[]");
                assertEquals("",BrowserTabShelf.group(a));
                assertEquals("",BrowserTabShelf.group(b));
                BrowserTabShelf.restoreGroups(prefs,tabs,urls);
                assertEquals("Personnel",BrowserTabShelf.group(a));
                assertEquals("Travail",BrowserTabShelf.group(b));
                BrowserTabShelf.replace(b,replacement);
                assertEquals("",BrowserTabShelf.group(b));
                assertEquals("Travail",BrowserTabShelf.group(replacement));
                assertNull(a.getUrl());
                assertNull(replacement.getUrl());
                prefs.edit().putString("tab_groups","{oops").apply();
                BrowserTabShelf.restoreGroups(prefs,tabs,urls);
                assertEquals("Personnel",BrowserTabShelf.group(a));
            }finally{
                prefs.edit().clear().apply();
                a.destroy();b.destroy();replacement.destroy();
            }
        });
    }
}
