package de.rollo.openreaderremote;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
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
    private PhoneApi api;
    private Release latest,verified;
    private boolean running;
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
    void connect(String base,String key){
        try{
            if(api!=null&&api.base.equals(base)&&api.key.equals(key))return;
            api=new PhoneApi(base,key);latest=null;verified=null;check(false);
        }catch(Exception e){api=null;latest=null;verified=null;button.setText("Check for app updates");}
    }
    private String currentVersion(){try{return "v"+installed().versionName;}catch(Exception e){return "installed version";}}
    private void label(){if(!alive())return;button.setEnabled(!running);button.setText(running?"Checking / downloading update...":verified!=null?"Install update "+verified.name:latest!=null?"Update to "+latest.name:"Check for app updates ("+currentVersion()+")");}
    private void toast(String message){if(alive())Toast.makeText(host,message,Toast.LENGTH_LONG).show();}
    private void check(boolean manual){
        if(running)return;if(api==null){if(manual)toast("Connect to your PC first");return;}
        running=true;label();final PhoneApi a=api;
        WORK.submit(()->{try{
            JSONObject j=a.updateInfo();Release r=j.optBoolean("available")?new Release(j):null;
            final Release result=r!=null&&r.code>code(installed())?r:null;
            host.runOnUiThread(()->{running=false;if(api!=a){label();return;}latest=result;verified=null;label();if(manual&&result==null)toast("You're up to date ("+currentVersion()+")");if(manual&&result!=null)promptDownload(result);});
        }catch(Exception e){host.runOnUiThread(()->{running=false;label();if(manual)toast("No update connection. Check your PC bridge and Tailscale.");});}});
    }
    private void click(){if(running)return;if(verified!=null){install(verified);return;}if(latest!=null){promptDownload(latest);return;}check(true);}
    private void promptDownload(Release r){
        if(!alive())return;
        new AlertDialog.Builder(host).setTitle("Update to "+r.name).setMessage("Download the signed update from your private PC connection? Installing will close the player; your connection settings and bookmarks stay.")
            .setPositiveButton("Download",(d,w)->download(r)).setNegativeButton("Cancel",null).show();
    }
    private void download(Release r){
        if(running||api==null)return;running=true;label();final PhoneApi a=api;
        WORK.submit(()->{
            File target=UpdateFileProvider.file(host,r.digest),tmp=null;
            try{
                if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException("Cannot create update cache");
                tmp=File.createTempFile("update-",".apk",target.getParentFile());
                HttpURLConnection c=(HttpURLConnection)new URL(a.base+"/v1/update/apk/"+r.digest).openConnection();
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(30000);c.setRequestProperty("Authorization","Bearer "+a.key);
                try{
                    if(c.getResponseCode()!=200||c.getContentLengthLong()!=r.size)throw new IOException("Update download unavailable");
                    MessageDigest hash=MessageDigest.getInstance("SHA-256");long n=0;
                    try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){
                        byte[] buf=new byte[8192];int k;while((k=in.read(buf))!=-1){n+=k;if(n>r.size||n>MAX_APK)throw new IOException("APK size mismatch");hash.update(buf,0,k);out.write(buf,0,k);}
                    }
                    StringBuilder hex=new StringBuilder();for(byte b:hash.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
                    if(n!=r.size||!r.digest.equals(hex.toString()))throw new IOException("APK hash mismatch");
                }finally{c.disconnect();}
                verify(tmp,r);
                if(!tmp.renameTo(target))throw new IOException("Cannot save update");
                host.runOnUiThread(()->{running=false;if(api!=a){label();return;}verified=r;label();if(alive())install(r);});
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
        if(PhonePlaybackService.snapshot.active){
            new AlertDialog.Builder(host).setTitle("Pause playback first").setMessage("Pause your audiobook, then tap Install update. This prevents losing your current sentence.").setPositiveButton("OK",null).show();return;
        }
        try{
            File f=UpdateFileProvider.file(host,r.digest);verify(f,r);
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFileProvider.uri(r.digest),UpdateFileProvider.MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            host.startActivity(i);
        }catch(Exception e){toast("Update could not be opened by Android installer.");}
    }
}
