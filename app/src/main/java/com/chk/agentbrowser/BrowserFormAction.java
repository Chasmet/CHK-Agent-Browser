package com.chk.agentbrowser;

import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import org.json.JSONArray;
import org.json.JSONObject;

/** One mutation followed only by reads of the original tab and document. */
final class BrowserFormAction {
    private static final Handler UI=new Handler(Looper.getMainLooper());
    interface Current { WebView selected(); }
    private final WebView web;
    private final long version;
    private final Current current;
    private final AgentClient.ResultCallback callback;
    private final String proof,success;
    private BrowserFormAction(WebView web, Current current, AgentClient.ResultCallback callback,
                              String proof, String success) {
        this.web=web;
        this.version=BrowserWebState.documentVersion(web);
        this.current=current;
        this.callback=callback;
        this.proof=proof;
        this.success=success;
    }

    static void run(WebView web, Current current, String action, JSONObject args, AgentClient.ResultCallback cb) {
        String selector=JSONObject.quote(args.optString("selector",""));
        final String write,proof,success;
        switch(action){
            case "check":
                boolean checked=args.optBoolean("checked",true);
                write=BrowserScripts.check(selector,checked);
                proof=BrowserScripts.checkedMatches(selector,checked);
                success="État confirmé";
                break;
            case "select_option":
                String value=JSONObject.quote(args.optString("value",""));
                String label=JSONObject.quote(args.optString("label",""));
                int index=args.optInt("index",-1);
                write=BrowserScripts.select(selector,value,label,index);
                proof=BrowserScripts.selectedMatches(selector,value,label,index);
                success="Option sélectionnée";
                break;
            case "type":
                String content=args.optString("text","");
                if(content.length()>8000){cb.finish(false,"Texte trop long.");return;}
                write=BrowserScripts.type(selector,JSONObject.quote(content));
                proof=BrowserScripts.valueMatches(selector,JSONObject.quote(content));
                success="Saisie effectuée";
                break;
            default:cb.finish(false,"Action de formulaire inconnue.");return;
        }
        new BrowserFormAction(web,current,cb,proof,success).apply(write);
    }

    private boolean valid(){
        if(!callback.isActive())return false;
        if(!BrowserWebState.alive(web)||current.selected()!=web||version!=BrowserWebState.documentVersion(web)){
            callback.finish(false,"Page ou onglet modifié. Résultat non confirmé.");
            return false;
        }
        return true;
    }

    private void apply(String write){
        if(!valid())return;
        web.evaluateJavascript(write,raw->{
            if(!valid())return;
            String result;
            try{result=new JSONArray("["+raw+"]").getString(0);}
            catch(Exception e){callback.finish(false,"Réponse du formulaire indisponible.");return;}
            // A reactive editor can render after execCommand returns. Retry only
            // the read, never the mutation, including on an initial mismatch.
            boolean pending=("État confirmé".equals(success)&&"État non confirmé".equals(result))
                ||("Saisie effectuée".equals(success)&&"Saisie riche non confirmée".equals(result));
            if(!pending&&!success.equals(result)&&!("Option sélectionnée".equals(success)&&result.startsWith(success+" : "))){
                callback.finish(false,result);return;
            }
            UI.postDelayed(()->verify(pending?success:result,0),200L);
        });
    }

    private void verify(String message,int attempt){
        if(!valid())return;
        web.evaluateJavascript(proof,raw->{
            if(!valid())return;
            if("true".equals(raw)){
                callback.finish(true,"Saisie effectuée".equals(success)
                    ?"Saisie confirmée par lecture du champ.":message);
                return;
            }
            if(attempt<2)UI.postDelayed(()->verify(message,attempt+1),250L);
            else callback.finish(false,"Saisie effectuée".equals(success)
                ?"Saisie exécutée mais valeur non confirmée. Aucune saisie répétée."
                :"État non confirmé après relecture du champ. Aucune action répétée.");
        });
    }
}
