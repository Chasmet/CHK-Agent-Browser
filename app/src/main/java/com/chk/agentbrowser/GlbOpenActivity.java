package com.chk.agentbrowser;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Public Android entry point. Never accepts private workspace paths or arbitrary extras. */
public final class GlbOpenActivity extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        try{
            Intent incoming=getIntent();
            String action=incoming.getAction();
            Uri uri=Intent.ACTION_SEND.equals(action)?incoming.getParcelableExtra(Intent.EXTRA_STREAM):incoming.getData();
            if(!Intent.ACTION_VIEW.equals(action)&&!Intent.ACTION_SEND.equals(action))
                throw new IllegalArgumentException("Choisis un fichier GLB à ouvrir.");
            if(uri==null||!"content".equalsIgnoreCase(uri.getScheme()))
                throw new IllegalArgumentException("Le fichier doit être partagé par le sélecteur Android.");
            // External callers cannot use this bridge to read CHK private providers.
            if((getPackageName()+".browserfiles").equals(uri.getAuthority())
                ||(getPackageName()+".apks").equals(uri.getAuthority()))
                throw new IllegalArgumentException("Ouvre ce modèle depuis l’onglet Fichiers de CHK.");
            Intent viewer=new Intent(this,GlbViewerActivity.class).setDataAndType(uri,"model/gltf-binary")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            viewer.setClipData(ClipData.newRawUri("Modèle GLB",uri));
            startActivity(viewer);
        }catch(RuntimeException error){
            Toast.makeText(this,error.getMessage()==null?"Fichier GLB inaccessible":error.getMessage(),Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
