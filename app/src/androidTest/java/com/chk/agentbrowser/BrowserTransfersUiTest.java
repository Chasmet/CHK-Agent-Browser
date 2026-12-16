package com.chk.agentbrowser;

import android.app.Dialog;
import android.app.DownloadManager;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import static org.junit.Assert.*;

/** Real Activity, transfer strip, sheet, filters and Android completion. Only the
 * intermediate 50% sample is injected, so this test never depends on network speed. */
@RunWith(AndroidJUnit4.class)
public final class BrowserTransfersUiTest {
    private final Instrumentation inst=InstrumentationRegistry.getInstrumentation();

    private <T> T onUi(Callable<T> code)throws Exception{
        FutureTask<T> task=new FutureTask<>(code);
        inst.runOnMainSync(task);
        return task.get();
    }
    private void await(String message,Callable<Boolean> check)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+15000;
        while(SystemClock.elapsedRealtime()<deadline){
            if(onUi(check))return;
            SystemClock.sleep(120);
        }
        fail(message);
    }
    private static Dialog sheet(MainActivity a)throws Exception{
        Field f=MainActivity.class.getDeclaredField("transfers");f.setAccessible(true);
        Field s=BrowserTransfers.class.getDeclaredField("sheet");s.setAccessible(true);
        return (Dialog)s.get(f.get(a));
    }
    private static <T extends View> T find(View root,Class<T> cls,String text){
        if(cls.isInstance(root)&&(text==null||root instanceof TextView&&text.contentEquals(((TextView)root).getText())))return cls.cast(root);
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                T match=find(group.getChildAt(i),cls,text);
                if(match!=null)return match;
            }
        }
        return null;
    }
    private static View panel(MainActivity a)throws Exception{
        Dialog d=sheet(a);
        assertNotNull(d);
        assertTrue(d.isShowing());
        return d.getWindow().getDecorView();
    }

    @SuppressWarnings("deprecation")
    @Test public void toolbarOpensSearchablePanelAndFollowsVerification()throws Exception{
        Context app=inst.getTargetContext();
        SharedPreferences updates=app.getSharedPreferences("update_monitor",0);
        boolean saved=updates.contains("enabled"),wasEnabled=updates.getBoolean("enabled",true);
        String id="ui-"+UUID.randomUUID(),fileName="Étoile-"+id+".txt";
        File root=app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        assertNotNull(root);root.mkdirs();
        File file=new File(root,fileName),journal=DownloadJournal.file(app,id);
        DownloadManager dm=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
        JSONObject state=new JSONObject().put("id",id).put("filename",fileName)
                .put("created_at",System.currentTimeMillis()+60000).put("host","transfert.example")
                .put("state","downloading").put("bytes_received",2L).put("bytes_total",4L);
        long nativeId=-1;
        MainActivity activity=null;
        try{
            updates.edit().putBoolean("enabled",false).commit();
            DownloadJournal.publish(state);
            final MainActivity a=(MainActivity)inst.startActivitySync(new Intent(app,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            activity=a;
            Field current=MainActivity.class.getDeclaredField("current");current.setAccessible(true);
            Object before=onUi(()->current.get(a));
            assertNotNull(before);
            await("The toolbar never rendered 50% for the pending file",()->{
                TextView text=a.findViewById(R.id.transfer_caption);
                ProgressBar bar=a.findViewById(R.id.transfer_progress);
                return a.findViewById(R.id.transfer_strip).isShown()&&text.getText().toString().contains(id)
                    &&!bar.isIndeterminate()&&bar.getProgress()==50;
            });
            onUi(()->{
                assertTrue(a.findViewById(R.id.transfer_strip).performClick());
                View rootView=panel(a);
                EditText search=find(rootView,EditText.class,null);
                ListView list=find(rootView,ListView.class,null);
                search.setText("etoile "+id+" transfert.example");
                assertTrue(find(rootView,TextView.class,"En cours").performClick());
                assertEquals(1,list.getCount());
                assertTrue(find(rootView,TextView.class,"Envois").performClick());
                assertEquals(0,list.getCount());
                assertTrue(find(rootView,TextView.class,"Terminés").performClick());
                assertEquals(0,list.getCount());
                return null;
            });
            try(FileOutputStream out=new FileOutputStream(file)){out.write(new byte[]{1,2,3,4});}
            nativeId=dm.addCompletedDownload(fileName,"CHK UI test",false,"text/plain",file.getAbsolutePath(),file.length(),false);
            DownloadJournal.save(journal,state.put("download_id",nativeId));
            assertTrue(BrowserDownloads.status(app,id).getBoolean("verified"));
            await("The open panel did not update its filtered results",()->{
                View rootView=panel(a);
                ListView list=find(rootView,ListView.class,null);
                return list.getCount()==1&&list.getChildCount()>0&&list.getChildAt(0).isShown();
            });
            onUi(()->{
                View view=panel(a);
                EditText search=find(view,EditText.class,null);
                search.setText("no-such-file-"+id);
                assertEquals(0,find(view,ListView.class,null).getCount());
                assertTrue(find(view,TextView.class,"Fermer").performClick());
                return null;
            });
            await("Sheet did not close",()->sheet(a)==null);
            onUi(()->{
                assertSame("The transfer sheet must preserve the current tab",before,current.get(a));
                assertTrue(a.findViewById(R.id.menu).performLongClick());
                assertEquals("",find(panel(a),EditText.class,null).getText().toString());
                sheet(a).dismiss();
                return null;
            });
        }finally{
            if(activity!=null)inst.runOnMainSync(activity::finish);
            if(nativeId!=-1)dm.remove(nativeId);
            file.delete();journal.delete();
            if(saved)updates.edit().putBoolean("enabled",wasEnabled).commit();
            else updates.edit().remove("enabled").commit();
        }
    }
}
