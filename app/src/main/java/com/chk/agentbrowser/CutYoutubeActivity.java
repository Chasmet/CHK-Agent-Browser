package com.chk.agentbrowser;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.widget.*;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.text.DateFormat;
import java.util.Date;

/** Native Google consent and explicit channel binding; no passwords or API tokens are entered into Cut. */
public final class CutYoutubeActivity extends Activity {
    private static final int PICK_ACCOUNT=9101,CONSENT=9102;
    private LinearLayout root,profiles,entries;
    private TextView status;
    private String pendingAlias="";
    private boolean authorizing;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayList<Choice> choices=new ArrayList<>();
    private Spinner kids,synthetic;
    private static final class Choice{
        final JSONObject row;final CheckBox check;
        Choice(JSONObject row,CheckBox check){this.row=row;this.check=check;}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);if(state!=null){pendingAlias=state.getString("alias","");authorizing=state.getBoolean("authorizing");}
        ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16),dp(12),dp(16),dp(22));root.setBackgroundColor(0xff111414);scroll.addView(root);setContentView(scroll);
        button(root,"‹   YOUTUBE API",()->finish());
        line(root,"Programmer sur YouTube",22);
        line(root,"Associe chaque profil Cut à sa vraie chaîne Google. Les MP4 restent dans Cut jusqu'à un envoi expressément demandé. Le serveur YouTube publie à la date confirmée.",14);
        profiles=column(root);status=line(root,"Lecture des états…",14);
        line(root,"Déclarations pour les vidéos sélectionnées",16);
        kids=spinner("Public destiné aux enfants ?");
        synthetic=spinner("Contenu réaliste altéré ou synthétique ?");
        line(root,"Sélectionne les programmations locales à envoyer. Vérifie le profil, la date et les déclarations avant de lancer.",14);
        entries=column(root);button(root,"PROGRAMMER LES VIDÉOS SÉLECTIONNÉES",this::submit);
        button(root,"ACTUALISER LES FICHES",this::render);
        render();
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putString("alias",pendingAlias);b.putBoolean("authorizing",authorizing);}
    @Override protected void onResume(){super.onResume();handler.post(tick);}
    @Override protected void onPause(){handler.removeCallbacks(tick);super.onPause();}
    private final Runnable tick=new Runnable(){@Override public void run(){refreshStatus();handler.postDelayed(this,2500);}};
    private LinearLayout column(LinearLayout parent){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);parent.addView(c);return c;}
    private TextView line(LinearLayout parent,String text,int size){
        TextView t=new TextView(this);t.setText(text);t.setTextColor(Color.WHITE);t.setTextSize(size);t.setPadding(0,dp(9),0,dp(5));parent.addView(t);return t;
    }
    private void button(LinearLayout parent,String text,Runnable run){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);parent.addView(b);b.setOnClickListener(v->run.run());
    }
    private Spinner spinner(String question){
        line(root,question,14);Spinner s=new Spinner(this);
        ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"À renseigner","Oui","Non"});
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);root.addView(s);return s;
    }
    private void showError(String value){if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle("YouTube").setMessage(value).setPositiveButton("OK",null).show();}
    private void render(){
        try{
            JSONObject report=CutYoutubeManager.status(this),links=report.getJSONObject("profiles"),receipts=report.getJSONObject("receipts");
            profiles.removeAllViews();
            for(String alias:new String[]{"chknoirshadow","qg"}){
                JSONObject link=links.getJSONObject(alias);
                line(profiles,CutYoutubeManager.label(alias),17);
                line(profiles,link.optString("channel_title","Aucune chaîne liée")+(link.optBoolean("authorized_in_session")?" · autorisée":" · autorisation requise"),14);
                button(profiles,"AUTORISER "+alias.toUpperCase(java.util.Locale.ROOT),()->pick(alias));
                if(link.has("channel_id"))button(profiles,"DISSOCIER CE PROFIL",()->new AlertDialog.Builder(this)
                    .setMessage("Dissocier ce profil de Cut ne supprime pas les vidéos programmées sur YouTube. Tu peux aussi retirer l'accès de CHK dans les paramètres de ton compte Google.")
                    .setNegativeButton("Annuler",null).setPositiveButton("Dissocier",(d,w)->{
                        try{CutYoutubeManager.disconnect(this,alias);render();}catch(Exception e){showError(e.getMessage());}
                    }).show());
            }
            entries.removeAllViews();choices.clear();String path=getIntent().getStringExtra("video_path");
            for(JSONObject row:CutStudioStore.list(this)){
                if(!"youtube".equals(row.optString("platform"))||row.optBoolean("published")||(path!=null&&!path.equals(row.optString("path"))))continue;
                JSONObject receipt=receipts.optJSONObject(row.optString("id"));
                if(receipt!=null&&!"failed_before_upload".equals(receipt.optString("state"))){
                    line(entries,row.optString("title")+" · "+CutYoutubeManager.label(row.optString("account"))+" · YouTube : "+receipt.optString("state"),14);
                    if(receipt.has("video_id")){
                        button(entries,"VÉRIFIER "+receipt.optString("video_id"),()->verify(row.optString("id")));
                        if("uploaded_unverified".equals(receipt.optString("state")))button(entries,"REPRENDRE LA PROGRAMMATION SANS RENVOYER",()->resumeSchedule(row.optString("id")));
                    }
                    continue;
                }
                if(row.optLong("at")<=System.currentTimeMillis()+120000)continue;
                CheckBox check=new CheckBox(this);check.setTextColor(Color.WHITE);
                check.setText(row.optString("title")+"\n"+CutYoutubeManager.label(row.optString("account"))+" · "+DateFormat.getDateTimeInstance().format(new Date(row.optLong("at"))));
                entries.addView(check);choices.add(new Choice(row,check));
            }
            if(entries.getChildCount()==0)line(entries,"Aucune programmation YouTube future dans Cut. Crée d'abord une fiche locale.",14);
            refreshStatus();
        }catch(Exception e){showError("Impossible de lire les fiches Cut YouTube.");}
    }
    private void refreshStatus(){
        try{
            JSONObject report=CutYoutubeManager.status(this);JSONObject receipts=report.getJSONObject("receipts");
            int scheduled=0,uploaded=0,unknown=0,published=0;long sent=0,total=0;
            java.util.Iterator<String> ids=receipts.keys();
            while(ids.hasNext()){
                JSONObject r=receipts.getJSONObject(ids.next());String st=r.optString("state");
                if("scheduled".equals(st))scheduled++;if("published".equals(st))published++;
                if("uploaded_unverified".equals(st))uploaded++;if("unknown".equals(st))unknown++;
                if("uploading".equals(st)){sent+=r.optLong("sent_bytes");total+=r.optLong("total_bytes");}
            }
            status.setText((report.optBoolean("busy")?"Transfert/Vérification en cours"+(total>0?" · "+(100*sent/total)+" %":""):"YouTube : prêt")+"\n"
                +scheduled+" programmées sur YouTube · "+published+" publiées\n"+uploaded+" envoyées non vérifiées · "+unknown+" incertaines");
        }catch(Exception e){status.setText("État YouTube non disponible.");}
    }
    private void pick(String alias){
        if(authorizing||!CutYoutubeManager.alias(alias))return;
        pendingAlias=alias;authorizing=true;
        try{
            Intent i=AccountManager.newChooseAccountIntent(null,null,new String[]{"com.google"},null,null,null,null);
            startActivityForResult(i,PICK_ACCOUNT);
        }catch(Exception e){authorizing=false;showError("Sélecteur de compte Google indisponible.");}
    }
    private void authorize(Account account){
        AuthorizationRequest request=AuthorizationRequest.builder().setAccount(account)
            .setRequestedScopes(Arrays.asList(new Scope(CutYoutubeApi.SCOPE))).build();
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener(this,result->{
                if(result.hasResolution()){
                    try{startIntentSenderForResult(result.getPendingIntent().getIntentSender(),CONSENT,null,0,0,0);}
                    catch(Exception e){authorizing=false;showError("Autorisation Google non ouverte.");}
                }else accept(result);
            })
            .addOnFailureListener(this,e->{authorizing=false;showError("Autorisation Google impossible. Vérifie la configuration OAuth Android du projet et Google Play Services.");});
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=PICK_ACCOUNT&&requestCode!=CONSENT)return;
        if(resultCode!=RESULT_OK||data==null){authorizing=false;return;}
        if(requestCode==PICK_ACCOUNT){
            String name=data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
            String type=data.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE);
            if(name==null||!"com.google".equals(type)){authorizing=false;showError("Compte Google non sélectionné.");return;}
            authorize(new Account(name,type));
        }else{
            try{accept(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}
            catch(Exception e){authorizing=false;showError("Autorisation Google non confirmée.");}
        }
    }
    private void accept(AuthorizationResult result){
        final String token=result.getAccessToken(),alias=pendingAlias;
        if(token==null||token.isEmpty()||!CutYoutubeManager.alias(alias)){
            authorizing=false;showError("Accès YouTube non autorisé.");return;
        }
        new Thread(()->{
            try{
                JSONObject channel=CutYoutubeApi.channel(token);
                runOnUiThread(()->{
                    authorizing=false;if(isFinishing()||isDestroyed())return;
                    new AlertDialog.Builder(this).setTitle("Vérifier la chaîne YouTube")
                        .setMessage("Associer "+CutYoutubeManager.label(alias)+" à la chaîne :\n"+channel.optString("title")+"\n"+channel.optString("channel_id")+"\nCette autorisation permet les envois demandés depuis Cut ou ChatGPT via le serveur MCP connecté.")
                        .setNegativeButton("Annuler",null).setPositiveButton("Associer",(d,w)->{
                            try{CutYoutubeManager.link(this,alias,token,channel);render();}
                            catch(Exception e){showError(e.getMessage());}
                        }).show();
                });
            }catch(Exception ex){runOnUiThread(()->{authorizing=false;showError("Impossible de confirmer la chaîne YouTube. Vérifie que le compte dispose d'une chaîne et que l'API est activée.");});}
        },"cut-youtube-channel").start();
    }
    private void verify(String id){
        try{CutYoutubeManager.command(this,new JSONObject().put("operation","verify").put("schedule_id",id).toString());refreshStatus();}
        catch(Exception e){showError(e.getMessage());}
    }
    private void resumeSchedule(String id){
        new AlertDialog.Builder(this).setTitle("Reprendre la programmation")
            .setMessage("Configurer la date de la vidéo privée déjà envoyée, sans créer de doublon ?")
            .setNegativeButton("Annuler",null).setPositiveButton("Programmer",(d,w)->{
                try{CutYoutubeManager.command(this,new JSONObject().put("operation","schedule_existing").put("schedule_id",id).toString());refreshStatus();}
                catch(Exception e){showError(e.getMessage());}
            }).show();
    }
    private void submit(){
        if(kids.getSelectedItemPosition()==0||synthetic.getSelectedItemPosition()==0){showError("Renseigne les deux déclarations YouTube.");return;}
        try{
            JSONArray selected=new JSONArray();
            for(Choice c:choices)if(c.check.isChecked()){
                selected.put(new JSONObject().put("schedule_id",c.row.getString("id")).put("made_for_kids",kids.getSelectedItemPosition()==1)
                    .put("synthetic_media",synthetic.getSelectedItemPosition()==1));
            }
            if(selected.length()==0){showError("Sélectionne au moins une fiche.");return;}
            new AlertDialog.Builder(this).setTitle("Programmer sur YouTube")
                .setMessage("Téléverser "+selected.length()+" vidéo(s) privée(s) avec leur date de publication ? YouTube les rendra publiques à cette date après confirmation de son API.")
                .setNegativeButton("Annuler",null).setPositiveButton("Programmer",(d,w)->{
                    try{CutYoutubeManager.command(this,new JSONObject().put("operation","schedule").put("entries",selected).toString());render();}
                    catch(Exception e){showError(e.getMessage());}
                }).show();
        }catch(Exception e){showError("Sélection YouTube invalide.");}
    }
}
