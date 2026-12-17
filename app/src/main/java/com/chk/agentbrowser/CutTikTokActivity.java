package com.chk.agentbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Sandbox testing screen. A draft can only be sent after explicit on-device approval. */
public final class CutTikTokActivity extends Activity {
    private LinearLayout root;
    private String session="",verifier="";
    private CutTikTokManager.Account selected;
    private boolean busy;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        ScrollView s=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff111414);root.setPadding(dp(16),dp(12),dp(16),dp(20));s.addView(root);setContentView(s);
        render();
    }
    private void label(String text,int size){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(Color.WHITE);
        t.setPadding(0,dp(9),0,dp(5));root.addView(t);
    }
    private void button(String text,Runnable run,boolean enabled){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setEnabled(enabled&&!busy);root.addView(b);
        b.setOnClickListener(v->run.run());
    }
    private void error(String text){
        if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle("TikTok API").setMessage(text).setPositiveButton("OK",null).show();
    }
    private void render(){
        if(isFinishing()||isDestroyed())return;
        root.removeAllViews();
        button("‹ Retour à Cut",this::finish,true);
        label("TikTok API · Sandbox",22);
        label("Tests de brouillons avec autorisation officielle. TikTok ne propose pas de programmation distante via cette API. Aucun accès public ni publication automatique.",14);
        if(busy)label("Opération en cours. Ne relance pas le transfert.",14);
        boolean configured=CutTikTokBroker.configured();
        label(configured?"Relais sandbox configuré. L'accès reste soumis au consentement du compte TikTok de test.":
            "Non activé : aucun relais OAuth de test configuré dans cette APK. Il faut enregistrer un sandbox TikTok, autoriser video.upload et configurer le relais sécurisé existant.",14);
        button("PORTAIL DÉVELOPPEURS TIKTOK",()->open("https://developers.tiktok.com/"),true);
        button("OUVRIR TIKTOK STUDIO DANS CHK",()->startActivity(new Intent(this,MainActivity.class).putExtra("cutstudio_url","https://www.tiktok.com/upload")),true);
        button("ASSOCIER UN COMPTE DE TEST",this::connect,configured&&session.isEmpty());
        if(!session.isEmpty()){
            label("Après le consentement dans TikTok, reviens ici et vérifie l'association.",14);
            button("VÉRIFIER L'AUTORISATION",this::poll,configured);
            button("ANNULER L'ASSOCIATION",()->{session="";verifier="";render();},true);
        }
        List<CutTikTokManager.Account> accounts=CutTikTokManager.accounts();
        if(selected!=null&&!accounts.contains(selected))selected=null;
        label("Comptes autorisés dans cette session",17);
        if(accounts.isEmpty())label("Aucun compte API autorisé. Les sessions Web et YouTube ne sont pas des autorisations TikTok API.",14);
        for(CutTikTokManager.Account a:accounts){
            label(a.name+" · identité : "+a.openId,13);
            button((a==selected?"✓ Compte choisi : ":"Choisir ")+a.name,()->{selected=a;render();},configured);
            button("Dissocier "+a.name,()->{CutTikTokManager.disconnect(a.openId);if(selected==a)selected=null;render();},true);
        }
        label("Fiches TikTok dans Cut",17);
        String path=getIntent().getStringExtra("video_path");
        try{
            int count=0;
            for(JSONObject row:CutStudioStore.list(this)){
                if(!"tiktok".equals(row.optString("platform"))||row.optBoolean("published")||(path!=null&&!path.equals(row.optString("path"))))continue;
                count++;
                label(row.optString("title")+" · profil Cut : "+row.optString("account")+
                    "\n"+CutStudioStore.text(row)+"\nRappel local : "+DateFormat.getDateTimeInstance().format(new Date(row.optLong("at"))),14);
                button("COPIER LA MÉTA",()->copy(CutStudioStore.text(row)),true);
                button("ENVOYER UN BROUILLON DE TEST",()->confirm(row),configured&&selected!=null);
            }
            if(count==0)label("Aucune fiche TikTok. Crée une fiche locale depuis la bibliothèque Cut.",14);
            label("Reçus TikTok (distincts des programmations YouTube)",17);
            JSONObject receipts=CutTikTokManager.receipts(this);
            java.util.Iterator<String> it=receipts.keys();
            while(it.hasNext()){
                String key=it.next();JSONObject receipt=receipts.getJSONObject(key);
                label(receipt.optString("path")+" · "+receipt.optString("display_name")+"\n"+receipt.optString("state")+
                    (receipt.has("publish_id")?" · ID "+receipt.optString("publish_id"):" · Aucun identifiant TikTok enregistré")+
                    (receipt.has("diagnostic_code")?"\nDiagnostic : "+receipt.optString("diagnostic_stage")+" / "+
                        CutTikTokApi.safeCode(receipt.optString("diagnostic_code"))+
                        (receipt.has("diagnostic_http")?" (HTTP "+receipt.optInt("diagnostic_http")+")":""):""),13);
                if(receipt.has("publish_id"))button("VÉRIFIER CE REÇU",()->verify(key),configured&&selected!=null&&selected.openId.equals(receipt.optString("open_id")));
            }
        }catch(Exception e){label("Fiches ou reçus TikTok illisibles. Aucun transfert autorisé.",14);}
    }
    private void open(String url){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(Exception e){error("Navigateur indisponible.");}
    }
    private void copy(String meta){
        ClipboardManager c=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        if(c!=null){c.setPrimaryClip(ClipData.newPlainText("Méta TikTok Cut",meta));Toast.makeText(this,"Méta copiée. Colle-la dans TikTok.",Toast.LENGTH_SHORT).show();}
    }
    interface Job{void run()throws Exception;}
    private void work(Job job,String fallback){
        if(busy)return;busy=true;render();
        new Thread(()->{
            try{job.run();runOnUiThread(()->{busy=false;render();});}
            catch(Exception e){
                String detail=e instanceof CutTikTokManager.TransferFailure?e.getMessage()+"\n\nReçu conservé. Ne renvoie pas la vidéo à l’aveugle.":
                    e instanceof CutTikTokApi.Failure?e.getMessage()+"\n\n"+fallback:fallback;
                runOnUiThread(()->{busy=false;render();error(detail);});
            }
        },"cut-tiktok-sandbox").start();
    }
    private void connect(){
        work(()->{
            String v=CutTikTokBroker.verifier();JSONObject r=CutTikTokBroker.start(v);
            runOnUiThread(()->{if(isFinishing()||isDestroyed())return;
                verifier=v;session=r.optString("session_id");open(r.optString("authorization_url"));
            });
        },"Relais OAuth indisponible ou sandbox non configuré.");
    }
    private void poll(){
        final String current=session,secret=verifier;
        work(()->{
            JSONObject response=CutTikTokBroker.poll(current,secret);
            if("pending".equals(response.optString("state"))){
                runOnUiThread(()->error("Consentement TikTok encore en attente."));return;
            }
            if(!"authorized".equals(response.optString("state"))){
                runOnUiThread(()->{session="";verifier="";error("Autorisation non accordée ou expirée.");});return;
            }
            CutTikTokManager.Account a=CutTikTokManager.authorize(response);
            runOnUiThread(()->{
                session="";verifier="";if(isFinishing()||isDestroyed())return;
                new AlertDialog.Builder(this).setTitle("Confirmer le compte TikTok")
                    .setMessage(a.name+"\nIdentifiant API : "+a.openId+"\nAssocier ce compte de test pour cette session seulement ?")
                    .setNegativeButton("Annuler",null).setPositiveButton("Associer",(d,w)->{
                        CutTikTokManager.remember(a);selected=a;render();
                    }).show();
            });
        },"Impossible de confirmer l'autorisation TikTok. Recommence le consentement si nécessaire.");
    }
    private void confirm(JSONObject row){
        final CutTikTokManager.Account a=selected;
        if(a==null||!a.valid()){error("Choisis un compte TikTok de test autorisé.");return;}
        new AlertDialog.Builder(this).setTitle("Envoyer un brouillon de test")
            .setMessage("Compte réel : "+a.name+"\n"+a.openId+"\nVidéo : "+row.optString("path")+
                "\n\nLa vidéo sera envoyée dans la messagerie TikTok. La méta doit être ajoutée dans TikTok et la publication confirmée par toi. Aucune date ne sera programmée.")
            .setNegativeButton("Annuler",null).setPositiveButton("Envoyer le brouillon",(d,w)->
                work(()->{CutTikTokManager.upload(getApplicationContext(),a,row);},
                    "Transfert non confirmé. Consulte les reçus, ne renvoie pas la vidéo à l'aveugle.")
            ).show();
    }
    private void verify(String key){
        final CutTikTokManager.Account a=selected;if(a==null)return;
        work(()->CutTikTokManager.verify(getApplicationContext(),a,key),"Vérification TikTok impossible. Aucun nouvel envoi déclenché.");
    }
}
