package com.chk.agentbrowser;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Owner-authorized background WebView engine. It shares Android WebView cookies/storage
 * with the visible browser and never controls other applications.
 */
public final class BackgroundBrowser implements AgentClient.CommandHandler {
    @Override public String sessionSource(){return shared?"shared_android":"background";}
    @Override public java.util.List<WebView> browserTabs(){restore();return new java.util.ArrayList<>(tabs);}
    @Override public WebView selectedWebView(){restore();return current;}
    private static final String PREF="browser_mcp_v1";
    private static final String DEFAULT_URL="https://www.google.com/";
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final List<WebView> tabs=new ArrayList<>();
    private WebView current;
    private boolean shared;
    private final java.util.Map<WebView,String> failures=new java.util.WeakHashMap<>();
    private boolean closed;
    private final BrowserLoadQueue<WebView> loads=new BrowserLoadQueue<>(new BrowserLoadQueue.Timer(){
        public void schedule(Runnable timer){main.postDelayed(timer,10000L);}
        public void remove(Runnable timer){main.removeCallbacks(timer);}
    });
    private Uri[] pendingUploadUris;
    private AgentClient.ResultCallback pendingUploadCallback;
    private String pendingUploadSelector="";
    private WebView pendingUploadWeb;
    private final McpDownloads downloads=new McpDownloads();

    public BackgroundBrowser(Context context){
        app=context.getApplicationContext();
        current=createWebView();
        tabs.add(current);
    }

    static final class SharedTabs {
        final List<WebView> tabs;final WebView current;
        SharedTabs(List<WebView> pages,WebView selected){tabs=pages;current=selected;}
    }
    BackgroundBrowser(Context context,List<WebView> pages,WebView selected){
        app=context.getApplicationContext();shared=true;tabs.addAll(pages);
        current=tabs.contains(selected)?selected:tabs.get(0);
        for(WebView web:tabs){
            if(web.getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup)web.getParent()).removeView(web);
            web.setOnScrollChangeListener(null);web.setOnLongClickListener(null);
            if(web.getContext() instanceof android.content.MutableContextWrapper)
                ((android.content.MutableContextWrapper)web.getContext()).setBaseContext(app);
            configureWebView(web);web.onResume();
            if(BrowserWebState.pendingPopup(web))loads.begin(web,BrowserWebState.documentVersion(web)+1);
            else if(web.getUrl()!=null&&!BrowserWebState.loaded(web)&&web.getProgress()<100)
                loads.begin(web,BrowserWebState.documentVersion(web));
        }
        AgentVision.ensureMeasured(current);
    }
    SharedTabs releaseSharedTabs(){
        closed=true;loads.close();main.removeCallbacksAndMessages(null);
        downloads.cancel("Moteur web remplacé avant la confirmation du téléchargement.");
        SharedTabs state=new SharedTabs(new ArrayList<>(tabs),current);
        tabs.clear();current=null;return state;
    }
    private WebView createWebView(){
        WebView web=new WebView(new android.content.MutableContextWrapper(app));
        configureWebView(web);AgentVision.ensureMeasured(web);return web;
    }
    private void configureWebView(WebView web){
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);s.setSupportMultipleWindows(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        s.setLoadsImagesAutomatically(true);s.setBlockNetworkImage(false);
        if(Build.VERSION.SDK_INT>=26)s.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                android.webkit.WebResourceResponse blocked=TorNetworkGuard.blockedOnion(request.getUrl().toString());if(blocked!=null)return blocked;
                android.webkit.WebResourceResponse local=BrowserStreamUploader.intercept(view,request);
                return local==null?super.shouldInterceptRequest(view,request):local;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                Uri link=request.getUrl();return link==null||!BrowserPolicy.publicUrl(link.toString());
            }
            @Override public void onPageStarted(WebView view,String url,Bitmap favicon){
                BrowserWebState.remember(view,url);failures.remove(view);applyCookiePolicy(view,url);BrowserViewport.apply(app,view,url);
                loads.started(view,BrowserWebState.documentVersion(view));
            }
            @Override public void onReceivedError(WebView web,WebResourceRequest request,android.webkit.WebResourceError error){
                if(request.isForMainFrame())failures.put(web,"Erreur réseau "+error.getErrorCode()+" · "+error.getDescription());
            }
            @Override public void onPageCommitVisible(WebView view,String url){BrowserWebState.committed(view,url);}
            @Override public void onReceivedHttpError(WebView web,WebResourceRequest request,android.webkit.WebResourceResponse response){
                if(request.isForMainFrame())failures.put(web,"Page inaccessible : HTTP "+response.getStatusCode());
            }
            @Override public boolean onRenderProcessGone(WebView dead,android.webkit.RenderProcessGoneDetail detail){
                String url=BrowserWebState.url(dead);int index=tabs.indexOf(dead);boolean active=current==dead;
                loads.cancel(dead,"Onglet interrompu par Android. Aucune action envoyée.");AgentClient.get(app).browserInterrupted();
                BrowserWebState.close(dead);dead.destroy();
                if(index>=0){WebView replacement=createWebView();BrowserWebState.remember(replacement,url);tabs.set(index,replacement);if(active){current=replacement;saveLast(url);}}
                return true;
            }
            @Override public void onPageFinished(WebView view,String url){
                if(!BrowserWebState.alive(view))return;
                BrowserWebState.finished(view,url);
                applyCookiePolicy(view,url);BrowserViewport.apply(app,view,url);
                if(!BrowserWebState.loaded(view)||url==null||!url.equals(view.getUrl()))return;
                if(view==current)saveLast(url);
                long document=BrowserWebState.documentVersion(view);
                main.post(()->{
                    if(!closed&&BrowserWebState.alive(view)&&document==BrowserWebState.documentVersion(view))
                        loads.ready(view,document);
                });
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request){request.deny();}
            @Override public void onGeolocationPermissionsShowPrompt(String origin,android.webkit.GeolocationPermissions.Callback callback){callback.invoke(origin,false,false);}
            @Override public boolean onCreateWindow(WebView view,boolean isDialog,boolean isUserGesture,android.os.Message resultMsg){
                if(closed||tabs.size()>=BrowserPolicy.MAX_TABS)return false;
                WebView popup=createWebView();BrowserWebState.openPopup(popup);tabs.add(popup);
                loads.begin(popup,BrowserWebState.documentVersion(popup)+1);selectTab(popup);
                WebView.WebViewTransport transport=(WebView.WebViewTransport)resultMsg.obj;
                transport.setWebView(popup);resultMsg.sendToTarget();return true;
            }
            @Override public void onCloseWindow(WebView window){closeTab(window);}
            @Override public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> callback,FileChooserParams params){
                if(BrowserNativeUploader.offer(view,callback,params))return true;
                return deliverPendingUpload(view,callback);
            }
        });
        web.setDownloadListener((url,userAgent,disposition,mime,length)->downloads.accept(web,url,mime));
        BrowserViewport.apply(app,web,web.getUrl()==null?BrowserWebState.url(web):web.getUrl());
    }

    private void applyCookiePolicy(WebView web,String url){BrowserSiteSettings.apply(app,web,url);}

    private void saveLast(String url){
        saveSharedTabs();
        if(url!=null&&BrowserPolicy.publicUrl(url))
            app.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putString("last_page",url).apply();
    }
    private void saveSharedTabs(){
        if(!shared||tabs.isEmpty())return;
        JSONArray urls=new JSONArray();for(WebView tab:tabs)urls.put(tab.getUrl()==null?BrowserWebState.url(tab):tab.getUrl());
        app.getSharedPreferences("mobile_ui",0).edit().putString("tabs",urls.toString())
            .putInt("active_tab",Math.max(0,tabs.indexOf(current))).apply();
    }
    private void startNavigationCheck(WebView web,long before,AgentClient.ResultCallback parent){
        long deadline=android.os.SystemClock.elapsedRealtime()+20000L;
        java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable[] expiry=new Runnable[1];
        AgentClient.ResultCallback guarded=new AgentClient.ResultCallback(){
            public boolean isActive(){return !finished.get()&&parent.isActive();}
            public boolean isLocal2(){return parent.isLocal2();}
            public boolean isLocal3(){return parent.isLocal3();}
            public String inputLease(){return parent.inputLease();}
            public void finish(boolean ok,String text){if(finished.compareAndSet(false,true)){main.removeCallbacks(expiry[0]);parent.finish(ok,text);}}
        };
        expiry[0]=()->guarded.finish(false,"Navigation sans réponse JavaScript avant le délai : résultat inconnu, lire la page avant toute reprise.");
        main.postDelayed(expiry[0],20000L);
        confirmNavigation(web,before,deadline,guarded);
    }
    private void confirmNavigation(WebView web,long before,long deadline,AgentClient.ResultCallback cb){
        if(!cb.isActive())return;
        if(!BrowserWebState.alive(web)){cb.finish(false,"Onglet fermé pendant la navigation.");return;}
        if(failures.containsKey(web)){cb.finish(false,failures.get(web));return;}
        if(android.os.SystemClock.elapsedRealtime()>=deadline){cb.finish(false,"Navigation non confirmée avant le délai. Lire la page avant de recommencer.");return;}
        if(BrowserWebState.documentVersion(web)<=before||!BrowserWebState.committed(web)){
            main.postDelayed(()->confirmNavigation(web,before,deadline,cb),250L);return;
        }
        long document=BrowserWebState.documentVersion(web);
        web.evaluateJavascript("JSON.stringify({url:location.href,ready:document.readyState})",raw->{
            if(!cb.isActive())return;
            if(!BrowserWebState.alive(web)||web!=current){cb.finish(false,"Onglet remplacé pendant la navigation.");return;}
            if(failures.containsKey(web)){cb.finish(false,failures.get(web));return;}
            try{
                JSONObject page=new JSONObject(jsResult(raw));String ready=page.optString("ready");
                if(document==BrowserWebState.documentVersion(web)&&page.optString("url").equals(web.getUrl())
                    &&(ready.equals("interactive")||ready.equals("complete"))){
                    cb.finish(true,new JSONObject().put("url",web.getUrl()).put("page_loaded",true)
                        .put("ready_state",ready).put("resources_complete",BrowserWebState.loaded(web))
                        .put("visible",false).put("session_source","shared_android").toString());return;
                }
            }catch(Exception ignored){}
            main.postDelayed(()->confirmNavigation(web,before,deadline,cb),250L);
        });
    }
    // The last visible URL is recorded by AgentService. Do not force a loadUrl
    // into this autonomous WebView: that could discard a pending form or upload.
    public void restore(){
        if(closed || (current!=null && (current.getUrl()!=null||BrowserWebState.pendingPopup(current))))return;
        String url=shared&&current!=null?BrowserWebState.url(current):
            app.getSharedPreferences(PREF,Context.MODE_PRIVATE).getString("last_page",DEFAULT_URL);
        if(!BrowserPolicy.publicUrl(url))url=DEFAULT_URL;
        if(current==null){current=createWebView();tabs.add(current);}
        if(current.getUrl()==null&&!loads.loading(current)){loads.begin(current,BrowserWebState.documentVersion(current)+1);current.loadUrl(url);}
    }
    public String pageUrl(){return current==null||current.getUrl()==null?"":current.getUrl();}
    public String pageTitle(){return current==null||current.getTitle()==null?"":current.getTitle();}

    public void destroy(){
        closed=true;loads.close();main.removeCallbacksAndMessages(null);
        downloads.cancel("Moteur web remplacé avant la confirmation du téléchargement.");
        for(WebView web:new ArrayList<>(tabs)){try{BrowserWebState.close(web);web.stopLoading();web.destroy();}catch(Exception ignored){}}
        tabs.clear();current=null;
        if(pendingUploadCallback!=null)pendingUploadCallback.finish(false,"Moteur autonome arrêté pendant l'importation.");
        pendingUploadCallback=null;pendingUploadUris=null;pendingUploadWeb=null;
    }
    private void selectTab(WebView web){
        if(current!=web){WebView old=current;current=web;loads.deselect(old);}
    }
    private void closeTab(WebView web){
        if(web==null||!tabs.contains(web))return;
        loads.cancel(web,"Onglet fermé. Aucune action envoyée.");
        int index=tabs.indexOf(web);tabs.remove(web);try{BrowserWebState.close(web);web.destroy();}catch(Exception ignored){}
        if(current==web)current=tabs.isEmpty()?null:tabs.get(Math.max(0,Math.min(index-1,tabs.size()-1)));
        if(current==null&&!closed){current=createWebView();tabs.add(current);restore();}
        saveSharedTabs();
    }
    private void afterLoad(AgentClient.ResultCallback callback,Runnable task){
        WebView tab=current;
        long document=loads.expected(tab,BrowserWebState.documentVersion(tab));
        loads.submit(tab,()->{
            if(!callback.isActive())return;
            if(closed||!AgentClient.get(app).isAutonomous()||!AgentClient.get(app).commandEnabled(callback)
                ||tab!=current||!BrowserWebState.alive(tab)||BrowserWebState.pendingPopup(tab)
                ||document!=BrowserWebState.documentVersion(tab)){
                callback.finish(false,"Onglet, page ou session modifiés. Aucune action envoyée.");return;
            }
            try{task.run();}catch(RuntimeException error){
                callback.finish(false,"Action interrompue. Vérifier la page avant de recommencer.");
            }
        },reason->callback.finish(false,reason));
    }

    @Override public void onCommand(JSONObject command,AgentClient.ResultCallback callback){
        if(!callback.isActive())return;
        if(closed){callback.finish(false,"Moteur en arrière-plan arrêté.");return;}
        if(!AgentClient.get(app).isAutonomous()){callback.finish(false,"Le mode autonome doit être activé dans les réglages.");return;}
        String action=command.optString("action","");
        JSONObject args=command.optJSONObject("args");if(args==null)args=new JSONObject();
        final JSONObject parameters=args;
        if(shared&&"resume_visible_page".equals(action)){
            callback.finish(true,"L’onglet Android est déjà partagé. Aucun rechargement effectué.");return;
        }
        if(DesktopCommands.handles(action,args)){
            if(DesktopCommands.nativeTarget(command)){DesktopCommands.execute(app,null,action,args,callback);return;}
            JSONObject observation=BrowserAutomation.targetedObservation(action,args);
            if(observation!=null){
                WebView target=BrowserViewport.target(tabs,current,observation);
                if(target==null){callback.finish(false,"Onglet demandé introuvable ; liste les onglets avant de réessayer.");return;}
                BrowserAutomation.execute(app,target,observation,callback);return;
            }
            JSONObject viewport=BrowserViewport.parameters(action,args);
            if(viewport!=null){
                // An explicit ID targets the shared tab without activating a different one.
                WebView target=BrowserViewport.target(tabs,current,viewport);
                if(viewport.has("tab_id")||target!=null&&target.getUrl()!=null){
                    if(target==null){callback.finish(false,"Onglet demandé introuvable ; liste les onglets avant de réessayer.");return;}
                    BrowserAutomation.execute(app,target,viewport,callback);return;
                }
                restore();afterLoad(callback,()->BrowserAutomation.execute(app,current,viewport,callback));return;
            }
            restore();afterLoad(callback,()->DesktopCommands.execute(app,current,action,parameters,callback));return;
        }
        if(WorkspaceCommands.handles(action)){if(!AgentClient.get(app).commandEnabled(callback)){callback.finish(false,"MCP désactivé");return;}WorkspaceCommands.run(app,action,args,callback);return;}
        if(PublicationJobs.ACTION_SUBMIT.equals(action)){
            PublicationBrowserCommands.submit(app,current,args,main,callback);return;
        }
        if(KeyboardCommands.handles(action,args)){
            if(KeyboardCommands.nativeTarget(command)){KeyboardCommands.run(app,null,action,args,callback);return;}
            restore();afterLoad(callback,()->KeyboardCommands.run(app,current,action,parameters,callback));return;
        }
        if("open_url".equals(action)||"new_tab".equals(action)||"open_tab".equals(action)||"resume_visible_page".equals(action)){
            boolean resume="resume_visible_page".equals(action);
            boolean create=resume||"new_tab".equals(action)||"open_tab".equals(action)||args.optBoolean("new_tab",false);
            String url=resume?AgentService.latestVisibleUrl(app):args.optString("url",create?DEFAULT_URL:"");
            if(url.isEmpty()&&create)url=DEFAULT_URL;
            if(url.length()>2000||!BrowserPolicy.publicUrl(url)){callback.finish(false,"URL HTTP ou HTTPS publique requise.");return;}
            if(create){
                if(tabs.size()>=BrowserPolicy.MAX_TABS){callback.finish(false,"Maximum 24 onglets.");return;}
                selectTab(createWebView());tabs.add(current);
            }else if(current==null){current=createWebView();tabs.add(current);}
            long before=BrowserWebState.documentVersion(current);WebView navigated=current;
            loads.begin(current,before+1);current.loadUrl(url);saveLast(url);
            if(shared){startNavigationCheck(navigated,before,callback);return;}
            callback.finish(true,(resume?"Adresse du navigateur visible reprise dans un nouvel onglet MCP (état des formulaires non transféré) : ":
                create?"Nouvel onglet "+(tabs.size()-1)+" : ":"Navigation vers ")+url);return;
        }
        // Tab management must not depend on the target page finishing its network requests.
        if("tabs".equals(action)||"list_tabs".equals(action)||"switch_tab".equals(action)
            ||"close_tab".equals(action)||"close_popup".equals(action)){
            execute(action,parameters,callback);return;
        }
        restore();
        afterLoad(callback,()->execute(action,parameters,callback));
    }
    private static String jsResult(String value){
        try{return new JSONArray("["+value+"]").getString(0);}catch(Exception ignored){return "";}
    }

    private void execute(String action,JSONObject args,AgentClient.ResultCallback cb){
        if(!cb.isActive())return;
        if(closed||current==null||!AgentClient.get(app).commandEnabled(cb)||!AgentClient.get(app).isAutonomous()){
            cb.finish(false,"Session autonome arrêtée par le propriétaire.");return;
        }
        try{
            switch(action){
                case "tabs":case "list_tabs":{
                    JSONArray out=new JSONArray();
                    for(int index=0;index<tabs.size();index++){
                        WebView tab=tabs.get(index);JSONObject e=new JSONObject();
                        e.put("id",BrowserTabIds.id(tab));e.put("index",index);e.put("active",tab==current);
                        e.put("title",tab.getTitle()==null?"":tab.getTitle());
                        e.put("url",tab.getUrl()==null?"":tab.getUrl());out.put(e);
                    }
                    cb.finish(true,out.toString());return;
                }
                case "read_page":{
                    // A transient main-frame HTTP warning may outlive a functional SPA.
                    // Read the live DOM and report the warning instead of rejecting it.
                    final String networkWarning=failures.containsKey(current)?failures.get(current):"";
                    WebView web=current;String page=pageUrl(),title=pageTitle();
                    web.evaluateJavascript(BrowserScripts.readPage(),raw->{
                        try{JSONObject result=new JSONObject();result.put("url",page);result.put("title",title);JSONObject details=new JSONObject(jsResult(raw));result.put("text",details.optString("text"));result.put("elements",details.optJSONArray("elements"));result.put("media",details.optJSONArray("media"));result.put("document_url",details.optString("document_url"));result.put("session_source",sessionSource());result.put("tab_id",BrowserTabIds.id(web));result.put("visible",false);result.put("network_warning",networkWarning);result.put("visibility",details.optString("visibility"));result.put("forms",details.optInt("forms"));result.put("ready",details.optString("ready"));WebPdfReader.enrich(app,page,result,cb);}
                        catch(Exception e){cb.finish(false,"Lecture de page impossible.");}
                    });return;
                }
                case "collect_public_comments":{
                    PublicCommentCollector.start(app,current,args,main,cb);return;
                }
                case "scroll":{
                    BrowserScroll.run(current,args,main,cb);return;
                }
                case "click_verified":{
                    VerifiedClick.run(current,args,main,cb);
                    return;
                }
                case "click":{
                    String selector=args.optString("selector","");
                    current.evaluateJavascript(BrowserScripts.click(JSONObject.quote(selector)),raw->{String text=jsResult(raw);cb.finish("Clic effectué".equals(text),text);});return;
                }
                case "type":
                case "select_option":
                case "check":
                    BrowserFormAction.run(current,()->current,action,args,cb);return;
                case "wait_for_element":waitForElement(current,args.optString("selector",""),Math.min(30000,Math.max(500,args.optInt("timeout_ms",10000))),cb);return;
                case "get_form":current.evaluateJavascript(BrowserScripts.getForm(),raw->cb.finish(true,jsResult(raw)));return;
                case "get_page_status":current.evaluateJavascript(BrowserScripts.pageStatus(),raw->cb.finish(true,jsResult(raw)));return;
                case "switch_tab":{
                    int index=BrowserTabIds.index(tabs,args,-1);
                    if(index<0||index>=tabs.size()){cb.finish(false,"Onglet introuvable.");return;}
                    selectTab(tabs.get(index));AgentVision.ensureMeasured(current);saveSharedTabs();
                    if(shared&&current.getUrl()==null){
                        restore();
                    }
                    cb.finish(true,new JSONObject().put("selected",true).put("id",BrowserTabIds.id(current))
                        .put("tab_index",index).put("url",pageUrl()).put("page_loaded",BrowserWebState.loaded(current))
                        .put("visible",false).put("network_warning",failures.containsKey(current)?failures.get(current):"").toString());return;
                }
                case "close_popup":{
                    if(tabs.size()<=1){cb.finish(false,"Aucune fenêtre secondaire à fermer.");return;}WebView closing=current;closeTab(closing);cb.finish(true,"Fenêtre secondaire fermée.");return;
                }
                case "close_tab":{
                    int index=BrowserTabIds.index(tabs,args,tabs.indexOf(current));
                    String contains=args.optString("url_contains","");
                    if(!args.has("index")&&!args.has("id")&&!contains.isEmpty()){
                        index=-1;
                        for(int i=0;i<tabs.size();i++){String url=tabs.get(i).getUrl();
                            if(url!=null&&url.contains(contains)){index=i;break;}}
                    }
                    if(index<0||index>=tabs.size()){cb.finish(false,"Onglet introuvable.");return;}
                    closeTab(tabs.get(index));cb.finish(true,"Onglet fermé.");return;
                }
                case "translate_page":{
                    BrowserTranslator.translate(current,args.optString("direction","en-fr"),
                        (ok,message)->cb.finish(ok,message));return;
                }
                case "upload_file":startMcpUpload(current,args,cb);return;
                case "download_file":downloads.start(current,args,cb,true);return;
                case "preview":case "screenshot":preview(cb);return;
                default:cb.finish(false,"Commande inconnue.");
            }
        }catch(Exception e){cb.finish(false,"Commande impossible : "+e.getClass().getSimpleName());}
    }

    private boolean deliverPendingUpload(WebView web,ValueCallback<Uri[]> chooser){
        if(pendingUploadCallback==null||pendingUploadUris==null||pendingUploadWeb!=web)return false;
        Uri[] staged=pendingUploadUris;String selector=pendingUploadSelector;AgentClient.ResultCallback result=pendingUploadCallback;
        pendingUploadCallback=null;pendingUploadUris=null;pendingUploadWeb=null;pendingUploadSelector="";
        if(Build.VERSION.SDK_INT>=26){
            android.content.pm.PackageInfo pkg=WebView.getCurrentWebViewPackage();
            if(pkg!=null)for(Uri uri:staged)app.grantUriPermission(pkg.packageName,uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        chooser.onReceiveValue(staged);
        main.postDelayed(()->web.evaluateJavascript(BrowserScripts.fileInfo(JSONObject.quote(selector)),raw->{
            try{JSONObject info=new JSONObject(jsResult(raw));boolean ok=info.optBoolean("ok")&&info.optInt("count")==staged.length;result.finish(ok,ok?"Importation confirmée par la page : "+info.toString():"Le site n'a pas confirmé tous les fichiers : "+info.toString());}
            catch(Exception e){result.finish(false,"Impossible de confirmer les fichiers reçus par le site.");}
        }),700L);
        return true;
    }
    private void startMcpUpload(WebView web,JSONObject args,AgentClient.ResultCallback cb){
        BrowserAutomation.upload(app,web,args,cb);
    }
    /** One explicitly requested download at a time, whether the Android tab
     * is paused or already handed to the service. Never accept a stray download. */
    static final class McpDownloads {
        private WebView target;
        private long document;
        private AgentClient.ResultCallback pending;
        private JSONObject options;
        private final Runnable timeout=()->cancel("Aucun téléchargement détecté après le clic.");

        void cancel(String reason){
            AgentClient.ResultCallback cb=pending;
            clear();
            if(cb!=null)cb.finish(false,reason);
        }
        private void clear(){
            WorkspaceCommands.UI.removeCallbacks(timeout);
            pending=null;target=null;options=null;
        }
        boolean accept(WebView web,String url,String mime){
            if(pending==null||web!=target)return false;
            if(!pending.isActive()||!BrowserWebState.alive(web)||BrowserWebState.documentVersion(web)!=document){
                cancel("Onglet ou autorisation modifiés pendant le téléchargement.");return true;
            }
            AgentClient.ResultCallback cb=pending;
            JSONObject args=options;
            clear();
            if(url!=null&&url.startsWith("blob:")){
                // As before, only resolve a page's public HTTPS video source.
                web.evaluateJavascript(BrowserScripts.linkUrl(JSONObject.quote("video")),raw->{
                    String source=jsResult(raw);
                    if(BrowserPolicy.publicUrl(source)&&source.startsWith("https://"))resolved(web,source,mime,args,cb);
                    else cb.finish(false,"Téléchargement blob non disponible sans source HTTPS.");
                });
            }else resolved(web,url,mime,args,cb);
            return true;
        }
        void start(WebView web,JSONObject args,AgentClient.ResultCallback cb,boolean allowButton){
            String expected=args.optString("expected_host","");
            String host=web.getUrl()==null?null:Uri.parse(web.getUrl()).getHost();
            if(host==null||(!expected.isEmpty()&&!expected.equalsIgnoreCase(host))){
                cb.finish(false,"Destination de téléchargement différente de celle autorisée.");return;
            }
            String direct=args.optString("url","");
            if(!direct.isEmpty()){resolved(web,direct,args.optString("mime_type",""),args,cb);return;}
            String selector=args.optString("selector","");
            if(selector.isEmpty()){cb.finish(false,"URL ou sélecteur requis.");return;}
            long version=BrowserWebState.documentVersion(web);
            web.evaluateJavascript(BrowserScripts.linkUrl(JSONObject.quote(selector)),raw->{
                if(!cb.isActive())return;
                if(!BrowserWebState.alive(web)||BrowserWebState.documentVersion(web)!=version){
                    cb.finish(false,"Page modifiée avant le téléchargement.");return;
                }
                String url=jsResult(raw);
                if(!url.isEmpty()){resolved(web,url,args.optString("mime_type",""),args,cb);return;}
                if(!allowButton){cb.finish(false,"Lien de téléchargement introuvable.");return;}
                if(pending!=null){cb.finish(false,"Un autre téléchargement est déjà attendu.");return;}
                pending=cb;target=web;document=version;options=args;
                WorkspaceCommands.UI.postDelayed(timeout,30000L);
                web.evaluateJavascript(BrowserScripts.click(JSONObject.quote(selector)),clicked->{
                    if(pending==cb&&!"Clic effectué".equals(jsResult(clicked)))cancel("Bouton de téléchargement introuvable.");
                });
            });
        }
        private void resolved(WebView web,String url,String mime,JSONObject args,AgentClient.ResultCallback cb){
            if(!cb.isActive()||!BrowserWebState.alive(web))return;
            if(!BrowserPolicy.publicUrl(url)){cb.finish(false,"Adresse de téléchargement HTTP ou HTTPS publique requise.");return;}
            BrowserDownloads.start(web.getContext().getApplicationContext(),url,web.getSettings().getUserAgentString(),mime,args,cb);
        }
    }
    private void waitForElement(WebView web,String selector,int timeout,AgentClient.ResultCallback cb){
        if(selector.isEmpty()||selector.length()>=350){cb.finish(false,"Sélecteur invalide.");return;}
        long start=android.os.SystemClock.elapsedRealtime();Runnable[] poll=new Runnable[1];
        poll[0]=()->{if(!cb.isActive()||!BrowserWebState.alive(web))return;web.evaluateJavascript(BrowserScripts.exists(JSONObject.quote(selector)),raw->{if("true".equals(raw)){cb.finish(true,"Élément disponible.");return;}if(android.os.SystemClock.elapsedRealtime()-start>=timeout){cb.finish(false,"Élément absent après "+timeout+" ms.");return;}main.postDelayed(poll[0],350L);});};
        poll[0].run();
    }

    private void preview(AgentClient.ResultCallback cb){
        if(!AgentClient.get(app).isPreviewAllowed()){cb.finish(false,"Autorise l'aperçu visuel dans les réglages Android.");return;}
        try{
            WebView web=current;int width=web.getWidth(),height=web.getHeight();if(width<=0||height<=0){cb.finish(false,"WebView non dessiné.");return;}
            Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.RGB_565);Canvas canvas=new Canvas(bitmap);canvas.drawColor(android.graphics.Color.WHITE);web.draw(canvas);
            byte[] bytes=null;int quality=55;
            for(int attempt=0;attempt<4;attempt++){ByteArrayOutputStream output=new ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,quality,output);bytes=output.toByteArray();if(bytes.length<=150000)break;quality-=12;}
            bitmap.recycle();if(bytes==null||bytes.length>150000){cb.finish(false,"Capture trop volumineuse.");return;}
            JSONObject out=new JSONObject();out.put("url",pageUrl());out.put("jpeg_base64",Base64.encodeToString(bytes,Base64.NO_WRAP));cb.finish(true,out.toString());
        }catch(Exception e){cb.finish(false,"Capture non disponible : "+e.getClass().getSimpleName());}
    }
}
