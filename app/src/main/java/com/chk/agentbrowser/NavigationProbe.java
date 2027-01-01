package com.chk.agentbrowser;

import android.os.Handler;
import android.os.SystemClock;
import android.webkit.ValueCallback;
import android.webkit.WebView;

/** Retry a lost, read-only WebView callback. Never issue another navigation. */
final class NavigationProbe {
    interface Active { boolean get(); }
    private NavigationProbe(){}
    private static final String READ="JSON.stringify({url:location.href,ready:document.readyState,title:document.title,css_width:innerWidth,client_width:document.documentElement?document.documentElement.clientWidth:0})";
    static void read(WebView web,Handler ui,long deadline,Active active,ValueCallback<String> reply){
        final long document=BrowserWebState.documentVersion(web);
        class Attempt implements Runnable {
            boolean done;
            int attempts;
            public void run(){
                if(done||!active.get()||SystemClock.elapsedRealtime()>=deadline)return;
                if(!BrowserWebState.alive(web)||document!=BrowserWebState.documentVersion(web)){
                    done=true;reply.onReceiveValue("null");return;
                }
                attempts++;
                if(attempts<3)ui.postDelayed(this,attempts*1200L);
                try{
                    web.evaluateJavascript(READ,raw->{
                        if(done||!active.get()||SystemClock.elapsedRealtime()>=deadline)return;
                        done=true;ui.removeCallbacks(this);reply.onReceiveValue(raw);
                    });
                }catch(RuntimeException error){
                    if(!done&&attempts>=3){done=true;reply.onReceiveValue("null");}
                }
            }
        }
        new Attempt().run();
    }
}
