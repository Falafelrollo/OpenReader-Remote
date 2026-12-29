package de.rollo.openreaderremote;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.provider.Settings;
import android.widget.Button;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

// The phone initiates update checks. No GitHub token is stored on the phone.
final class AppUpdater {
    private static final long MAX_APK=32*1024*1024;
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private final Activity host;
    private final Button button;
    private Release latest,verified;
    private boolean running;private int installGeneration;
    private static final class Release {
        final long code,size;final String name,digest,commit;
        Release(JSONObject j)throws Exception{
            code=j.getLong("versionCode");size=j.getLong("size");name=j.getString("versionName");digest=j.getString("sha256");commit=j.getString("commit");
            if(!"de.rollo.openreaderremote".equals(j.getString("package"))||code<1||code>2100000000||size<=0||size>MAX_APK||!name.matches("[0-9]+(?:\\.[0-9]+){1,3}")||!digest.matches("[a-f0-9]{64}")||!commit.matches("[a-f0-9]{40}"))throw new IOException("Invalid update metadata");
        }
    }
    AppUpdater(Activity activity,Button button){this.host=activity;this.button=button;button.setOnClickListener(v->click());}
    private boolean alive(){return !host.isFinishing()&&!host.isDestroyed();}
    private PackageInfo installed()throws Exception{return host.getPackageManager().getPackageInfo(host.getPackageName(),signatureFlags());}
    private static int signatureFlags(){return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;}
    private static long code(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    private static Signature[] signers(PackageInfo p){return Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;}
    void checkOnOpen(){check(false);}
    private String currentVersion(){try{return "v"+installed().versionName;}catch(Exception e){return "installed version";}}
    private void label(){if(!alive())return;button.setEnabled(!running);button.setText(running?"Checking / downloading update...":verified!=null?"Install update "+verified.name:latest!=null?"Update to "+latest.name:"Check for app updates ("+currentVersion()+")");}
    private void toast(String message){if(alive())Toast.makeText(host,message,Toast.LENGTH_LONG).show();}
    private void check(boolean manual){
        if(running)return;
        running=true;label();
        WORK.submit(()->{try{
            JSONObject j=new JSONObject(GitHubUpdateSource.metadata());Release r=new Release(j);
            final Release result=r!=null&&r.code>code(installed())?r:null;
            host.runOnUiThread(()->{running=false;latest=result;verified=null;label();if(manual&&result==null)toast("You're up to date ("+currentVersion()+")");if(manual&&result!=null)promptDownload(result);});
        }catch(Exception e){host.runOnUiThread(()->{running=false;label();if(manual)toast("Could not check GitHub Releases. Check your internet connection.");});}});
    }
    private void click(){if(running)return;if(verified!=null){install(verified);return;}if(latest!=null){promptDownload(latest);return;}check(true);}
    private void promptDownload(Release r){
        if(!alive())return;
        new AlertDialog.Builder(host).setTitle("Update to "+r.name).setMessage("Download the signed update from GitHub Releases? Playback continues during the download, then pauses and saves your sentence before installation. Your connection settings and bookmarks stay. Active book downloads resume after installation; paused downloads stay paused.")
            .setPositiveButton("Download",(d,w)->download(r)).setNegativeButton("Cancel",null).show();
    }
    private void download(Release r){
        if(running)return;running=true;label();
        WORK.submit(()->{
            File target=UpdateFileProvider.file(host,r.digest),tmp=null;
            try{
                if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException("Cannot create update cache");
                tmp=File.createTempFile("update-",".apk",target.getParentFile());
                HttpURLConnection c=GitHubUpdateSource.apk(r.name);
                try{
                    if(c.getResponseCode()!=200||(c.getContentLengthLong()>=0&&c.getContentLengthLong()!=r.size))throw new IOException("Update download unavailable");
                    MessageDigest hash=MessageDigest.getInstance("SHA-256");long n=0;
                    try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){
                        byte[] buf=new byte[8192];int k;while((k=in.read(buf))!=-1){n+=k;if(n>r.size||n>MAX_APK)throw new IOException("APK size mismatch");hash.update(buf,0,k);out.write(buf,0,k);}
                    }
                    StringBuilder hex=new StringBuilder();for(byte b:hash.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
                    if(n!=r.size||!r.digest.equals(hex.toString()))throw new IOException("APK hash mismatch");
                }finally{c.disconnect();}
                verify(tmp,r);
                if(!tmp.renameTo(target))throw new IOException("Cannot save update");
                host.runOnUiThread(()->{running=false;verified=r;label();if(alive())install(r);});
            }catch(Exception e){host.runOnUiThread(()->{running=false;label();toast("Update rejected or download failed.");});}
            finally{if(tmp!=null&&tmp.exists())tmp.delete();}
        });
    }
    private void verify(File apk,Release r)throws Exception{
        PackageInfo old=installed(),incoming=host.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(),signatureFlags());
        Signature[] a=signers(old),b=incoming==null?null:signers(incoming);
        if(incoming==null||!host.getPackageName().equals(incoming.packageName)||code(incoming)!=r.code||code(incoming)<=code(old)||!r.name.equals(incoming.versionName)||a==null||b==null||a.length==0||!new HashSet<>(Arrays.asList(a)).equals(new HashSet<>(Arrays.asList(b))))throw new SecurityException("APK package/signature/version mismatch");
    }
    private void install(Release r){
        if(!alive())return;
        if(!host.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(host).setTitle("Allow app updates").setMessage("Android requires permission for OpenReader Remote to install a downloaded update. Enable Allow from this source, return, then tap Install update.")
                .setPositiveButton("Open settings",(d,w)->{try{host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+host.getPackageName())));}catch(Exception e){toast("Open Android settings and allow installs from this app.");}}).setNegativeButton("Cancel",null).show();return;
        }
        try{
            File f=UpdateFileProvider.file(host,r.digest);verify(f,r);
            if(PhonePlaybackService.snapshot.doc.isEmpty()){launchInstaller(r);return;}
            // The service saves the actual audible sentence before acknowledging.
            // Never interrupt playback for a failed or unverified download.
            final int operation=++installGeneration;running=true;button.setEnabled(false);button.setText("Saving listening position...");
            Handler ui=new Handler(Looper.getMainLooper());
            ResultReceiver receiver=new ResultReceiver(ui){@Override protected void onReceiveResult(int result,Bundle data){
                if(operation!=installGeneration)return;++installGeneration;running=false;label();
                if(!alive())return;
                if(result!=1||PhonePlaybackService.snapshot.active||PhonePlaybackService.snapshot.interrupted){toast("Could not save listening position. Tap Install update to retry.");return;}
                launchInstaller(r);
            }};
            Intent pause=new Intent(host,PhonePlaybackService.class).setAction(PhonePlaybackService.PREPARE_UPDATE).putExtra("targetVersion",r.code).putExtra("result",receiver);
            host.startService(pause);
            ui.postDelayed(()->{if(operation==installGeneration){++installGeneration;running=false;label();toast("Playback is still preparing for the update. Tap Install update to retry.");}},10000);
        }catch(Exception e){++installGeneration;running=false;label();toast("Update could not be opened by Android installer.");}
    }
    private void launchInstaller(Release r){
        if(!alive())return;
        try{
            File f=UpdateFileProvider.file(host,r.digest);verify(f,r);
            // Keep the system package installer out of the reader task, like a
            // Downloads/My Files installation. It can then launch a clean reader
            // task after package replacement, rather than returning to its old stack.
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFileProvider.uri(r.digest),UpdateFileProvider.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
            DiagnosticEvents.record(host,"Opening system installer in separate task");
            host.startActivity(i);
        }catch(Exception e){toast("Update could not be opened by Android installer.");}
    }
}
