package com.chk.agentbrowser;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.pdf.PdfRenderer;
import android.os.*;
import android.util.LruCache;
import java.io.File;
import java.util.concurrent.*;

/** Bounded shared cache and two decoders, independent of workspace command I/O. */
final class ThumbnailLoader {
    enum Kind { IMAGE, VIDEO, APK, PDF }
    interface Result {boolean current();void ready(Bitmap bitmap);}
    private static final ExecutorService DECODERS=Executors.newFixedThreadPool(2);
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final LruCache<String,Bitmap> CACHE=new LruCache<String,Bitmap>(12*1024*1024){
        protected int sizeOf(String key,Bitmap b){return b.getAllocationByteCount();}
    };
    static Kind kindFor(String name,String mime){
        String ext=FileFormats.extension(name);
        if("apk".equals(ext)||"application/vnd.android.package-archive".equals(mime))return Kind.APK;
        if("pdf".equals(ext)||"application/pdf".equals(mime))return Kind.PDF;
        if(mime.startsWith("video/"))return Kind.VIDEO;
        if(mime.startsWith("image/"))return Kind.IMAGE;
        return null;
    }
    static void load(Context context,String path,long at,boolean video,Result result){
        load(context,path,at,video?Kind.VIDEO:Kind.IMAGE,result);
    }
    static void load(Context context,String path,long at,Kind kind,Result result){
        if(kind==null)return;
        final Context app=context.getApplicationContext();
        DECODERS.execute(()->{
            if(!result.current())return;
            try{
                File file=new WorkspaceStore(app).file(path);
                if(!file.isFile())return;
                String key=path+":"+file.lastModified()+":"+file.length()+":"+at+":"+kind;
                Bitmap b=CACHE.get(key);
                if(b==null){
                    switch(kind){
                        case APK:b=apkIcon(app,file);break;
                        case PDF:b=pdfCover(file);break;
                        case VIDEO:b=MediaInspection.thumbnail(file,at,240);break;
                        default:
                            BitmapFactory.Options o=new BitmapFactory.Options();
                            o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
                            o.inSampleSize=1;
                            while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>360)o.inSampleSize*=2;
                            o.inJustDecodeBounds=false;b=BitmapFactory.decodeFile(file.getPath(),o);
                    }
                    if(b!=null)CACHE.put(key,b);
                }
                Bitmap ready=b;
                if(ready!=null)MAIN.post(()->{if(result.current())result.ready(ready);});
            }catch(Exception ignored){/* Keep the type-specific placeholder for damaged or unreadable files. */}
        });
    }
    /** Read only the archive's Android resources; never install or run the package. */
    static Bitmap apkIcon(Context context,File file)throws android.content.pm.PackageManager.NameNotFoundException{
        PackageInfo info=context.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),0);
        if(info==null||info.applicationInfo==null||info.applicationInfo.icon==0)return null;
        ApplicationInfo app=info.applicationInfo;
        app.sourceDir=file.getAbsolutePath();
        app.publicSourceDir=file.getAbsolutePath();
        Drawable icon=context.getPackageManager().getResourcesForApplication(app).getDrawable(app.icon,null);
        if(icon==null)return null;
        Bitmap image=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,image.getWidth(),image.getHeight());
        icon.draw(new Canvas(image));
        return image;
    }
    /** Render only the first page at a bounded size, without loading the complete PDF into memory. */
    static Bitmap pdfCover(File file)throws java.io.IOException{
        try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer renderer=new PdfRenderer(fd)){
            if(renderer.getPageCount()==0)return null;
            try(PdfRenderer.Page page=renderer.openPage(0)){
                float scale=320f/Math.max(page.getWidth(),page.getHeight());
                int width=Math.max(1,Math.round(page.getWidth()*scale));
                int height=Math.max(1,Math.round(page.getHeight()*scale));
                Bitmap cover=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                cover.eraseColor(Color.WHITE);
                page.render(cover,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return cover;
            }
        }
    }
}
