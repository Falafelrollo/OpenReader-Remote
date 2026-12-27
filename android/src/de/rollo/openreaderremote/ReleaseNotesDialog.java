package de.rollo.openreaderremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Offline release notes plus a read-only, independent bridge compatibility check. */
final class ReleaseNotesDialog {
    private final int FG,MUTED,ACCENT,WARNING;
    private final Activity host;
    private final SharedPreferences prefs;
    private final ReleaseNotesHistory history;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private AlertDialog dialog;
    private boolean closed;
    private int generation;
    private long versionCode;
    private String versionName="";
    private long firstInstall,lastUpdate;
    ReleaseNotesDialog(Activity host){
        this.host=host;AppearancePalette palette=AppearanceSettings.load(host).palette;FG=palette.fg;MUTED=palette.muted;ACCENT=palette.accent;WARNING=palette.warning;prefs=host.getSharedPreferences("release_notes",Context.MODE_PRIVATE);
        history=new ReleaseNotesHistory(loadNotes());
        try{
            PackageInfo p=host.getPackageManager().getPackageInfo(host.getPackageName(),0);
            versionCode=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;versionName=p.versionName==null?"":p.versionName;
            firstInstall=p.firstInstallTime;lastUpdate=p.lastUpdateTime;
        }catch(Exception ignored){}
    }
    private String loadNotes(){
        try{
            int id=host.getResources().getIdentifier("release_notes","raw",host.getPackageName());
            if(id==0)return "";
            try(InputStream in=host.getResources().openRawResource(id);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] data=new byte[4096];int n;while((n=in.read(data))!=-1){if(out.size()+n>262144)throw new Exception("Release notes too large");out.write(data,0,n);}
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }catch(Exception ignored){return "";}
    }
    private int dp(float v){return (int)(host.getResources().getDisplayMetrics().density*v+0.5f);}
    private void seen(){if(versionCode>0)prefs.edit().putLong("seenCode",versionCode).putString("seenName",versionName).apply();}
    /** True when the upgrade dialog was shown; do not stack first-pairing UI over it. */
    boolean showOnUpgrade(PhoneApi api){
        long previous=prefs.getLong("seenCode",-1);
        if(ReleaseNotesHistory.showUpgrade(previous,versionCode,firstInstall,lastUpdate)){
            String previousName=prefs.getString("seenName","");
            show(api,true,history.since(previousName,versionName));seen();return true;
        }
        if(previous<versionCode)seen();return false;
    }
    void showHistory(PhoneApi api){show(api,false,history.all());}
    private String minimum(){return "New features such as spoken-word highlighting require bridge v"+history.minimumBridge+" or newer. Older bridges still support normal phone playback.";}
    private String migration(){return minimum()+" Install the new Windows manager on your PC once to enable these features. Your bridge pairing and reading positions stay the same.";}
    private TextView label(String value,int color,int size,boolean bold){
        TextView t=new TextView(host);t.setText(value);t.setTextColor(color);t.setTextSize(size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private void show(PhoneApi api,boolean upgrade,String notes){
        if(closed||host.isFinishing()||host.isDestroyed())return;
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
        final int request=++generation;
        ScrollView scroll=new ScrollView(host);LinearLayout content=new LinearLayout(host);content.setOrientation(1);content.setPadding(dp(20),dp(10),dp(20),dp(15));scroll.addView(content);
        TextView section=label("PC BRIDGE",ACCENT,12,true);content.addView(section);
        final TextView compatibility=label(api==null?"No PC paired. "+minimum():"Checking the PC bridge... "+minimum(),MUTED,14,false);
        compatibility.setPadding(0,dp(6),0,dp(18));content.addView(compatibility);
        content.addView(label(upgrade?"WHAT'S NEW":"RELEASE HISTORY",ACCENT,12,true));
        TextView entries=label(notes,FG,15,false);entries.setPadding(0,dp(8),0,0);entries.setLineSpacing(dp(2),1.1f);content.addView(entries);
        AlertDialog current=new AlertDialog.Builder(host).setTitle(upgrade?"What's new in v"+versionName:"Changelog (v"+versionName+")").setView(scroll).setPositiveButton("Done",null).create();
        dialog=current;current.setOnDismissListener(d->{if(dialog==current){dialog=null;++generation;}});current.show();
        if(api!=null)worker.submit(()->{
            String message;boolean compatible=false;
            try{
                JSONObject response=api.bridgeHealth();
                String actual=response.optString("version","");
                if(!response.optBoolean("ok")||!ReleaseNotesHistory.validVersion(actual))message="Could not confirm the PC bridge version. "+minimum();
                else if(history.bridgeNeedsUpdate(actual))message="PC bridge v"+actual+" needs an update for the new features. "+migration();
                else {message="PC bridge v"+actual+" is compatible. No bridge version update is required for these features.";compatible=true;}
            }catch(PhoneApi.HttpError e){message=e.status==404?"An older PC bridge was detected. "+migration():"Could not check the PC bridge. "+minimum();}
            catch(Exception e){message="Could not check the PC bridge. "+minimum();}
            final String result=message;
            postCompatibility(request,current,compatibility,result,false);
            if(compatible){
                try{
                    AuthorizationNotice notice=PhoneApi.authorizationNotice(api.authorizationStatus());
                    if(notice.actionRequired())postCompatibility(request,current,compatibility,result+"\n\n"+notice.warning(),true);
                }catch(Exception ignored){/* Older endpoints or an offline manager are not proof of missing authorization. */}
            }
        });
    }
    private void postCompatibility(int request,AlertDialog current,TextView compatibility,String text,boolean warning){
        host.runOnUiThread(()->{
            if(!closed&&!host.isFinishing()&&!host.isDestroyed()&&request==generation&&dialog==current&&current.isShowing()){
                compatibility.setText(text);
                compatibility.setTextColor(warning?WARNING:MUTED);
            }
        });
    }
    void close(){closed=true;++generation;worker.shutdownNow();if(dialog!=null&&dialog.isShowing())dialog.dismiss();}
}
