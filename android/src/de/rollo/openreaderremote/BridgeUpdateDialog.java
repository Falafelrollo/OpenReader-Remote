package de.rollo.openreaderremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Checks and installs Windows bridge updates through the authenticated bridge.
 * No update archive is downloaded to the phone. While the bridge restarts the
 * phone only polls read-only status; it never repeats an uncertain install.
 */
final class BridgeUpdateDialog {
    private final Activity host;
    private final PhoneApi api;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private AlertDialog dialog;
    private TextView heading,description;
    private ProgressBar progress;
    private BridgeUpdateState state;
    private boolean closed,inFlight,installRequested,checkRequested,confirmingInstall;
    private String installVersion="";
    private long watchUntil,checkUntil;
    private final Runnable poll=()->request(null);
    BridgeUpdateDialog(Activity host,PhoneApi api){this.host=host;this.api=api;}
    private int dp(float v){return (int)(host.getResources().getDisplayMetrics().density*v+0.5f);}
    void show(){
        if(closed)return;
        AppearancePalette p=AppearanceSettings.load(host).palette;LinearLayout form=new LinearLayout(host);form.setOrientation(1);form.setPadding(dp(20),dp(10),dp(20),dp(10));
        heading=new TextView(host);heading.setTextColor(p.fg);heading.setTextSize(17);heading.setText("Reading PC bridge status...");
        description=new TextView(host);description.setTextSize(14);description.setTextColor(p.muted);description.setPadding(0,dp(9),0,dp(10));
        progress=new ProgressBar(host);progress.setIndeterminate(true);
        form.addView(heading);form.addView(description);form.addView(progress,new LinearLayout.LayoutParams(dp(32),dp(32)));
        dialog=new AlertDialog.Builder(host).setTitle("PC bridge updates").setView(form)
            .setPositiveButton("Install",null).setNeutralButton("Check",null).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->close());
        dialog.setOnShowListener(d->{
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->check());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(done())close();else confirmInstall();});
            buttons();request(null);
        });
        dialog.show();
    }
    private void check(){
        if(state==null||!state.canCheck()||inFlight||installRequested||checkRequested)return;
        try{
            installVersion="";checkRequested=true;checkUntil=SystemClock.elapsedRealtime()+15000;watchUntil=SystemClock.elapsedRealtime()+120000;request(PhoneApi.data("action","check"));
        }catch(Exception ignored){}
    }
    private void confirmInstall(){
        if(state==null||!state.canInstall()||inFlight||installRequested||checkRequested)return;
        final String version=state.available;
        confirmingInstall=true;ui.removeCallbacks(poll);
        AlertDialog confirm=new AlertDialog.Builder(host).setTitle("Install PC bridge v"+version+"?")
            .setMessage("The PC manager verifies and installs the signed update. It waits until phone playback is stopped or paused, restarts only the bridge, and rolls back if the new bridge fails. You can close this dialog to pause playback. No Windows restart is required.")
            .setNegativeButton("Cancel",null).setPositiveButton("Install",(d,w)->{
                if(closed||inFlight||state==null||!state.canInstall()||!version.equals(state.available)||checkRequested)return;
                try{
                    installRequested=true;installVersion=version;watchUntil=SystemClock.elapsedRealtime()+180000;
                    request(PhoneApi.data("action","install","version",version));
                }catch(Exception e){installRequested=false;buttons();}
            }).create();
        confirm.setOnDismissListener(d->{confirmingInstall=false;if(!inFlight)schedule();});
        confirm.show();
    }
    private void request(JSONObject command){
        if(closed||inFlight||command==null&&confirmingInstall)return;
        ui.removeCallbacks(poll);inFlight=true;buttons();
        if(state==null){heading.setText("Connecting to PC bridge...");progress.setVisibility(View.VISIBLE);}
        worker.submit(()->{
            try{
                JSONObject raw=api.bridgeUpdate(command);
                BridgeUpdateState next=new BridgeUpdateState(raw.optBoolean("managed"),raw.optBoolean("managerOnline"),
                    raw.optString("version",""),raw.optString("state",""),raw.isNull("availableVersion")?"":raw.optString("availableVersion",""),raw.optString("message",""));
                ui.post(()->{if(closed)return;inFlight=false;render(next);});
            }catch(Exception e){
                ui.post(()->{if(closed)return;inFlight=false;unavailable(e,command!=null);});
            }
        });
    }
    private void render(BridgeUpdateState next){
        state=next;
        long now=SystemClock.elapsedRealtime();
        if(next.busy())watchUntil=Math.max(watchUntil,now+180000);
        if(checkRequested&&("available".equals(next.state)||"error".equals(next.state)||"complete".equals(next.state)||now>=checkUntil))checkRequested=false;
        if(!next.managed){
            if(installRequested&&now<watchUntil){
                heading.setText("Reconnecting to the updated bridge...");
                description.setText("The Windows manager may still be verifying its new bridge. Please keep playback paused.");
            }else{
                installRequested=false;checkRequested=false;watchUntil=0;heading.setText("Bridge manager not installed");
                description.setText("Install or open the new Windows setup manager on your PC. Your existing bridge can keep running until you migrate it. The Android app update is separate.");
            }
        }else if(!next.online){
            heading.setText("PC manager is offline");
            description.setText("Open the OpenReader Remote manager on the PC (including the tray icon). The bridge may still be reachable.");
        }else{
            heading.setText(next.version.isEmpty()?"PC bridge":"PC bridge v"+next.version);
            String summary;
            switch(next.state){
                case "checking":summary="Checking GitHub Releases on the PC...";break;
                case "available":summary=next.canInstall()?"Update available: v"+next.available:"No compatible newer bridge release listed.";break;
                case "waiting":summary="Update queued. Pause or stop phone playback, then leave it paused until the bridge reconnects. You may close this dialog.";break;
                case "installing":summary="Installing on the PC. A short connection interruption is normal.";break;
                case "complete":summary=next.completed(installVersion)?"Bridge update completed.":"Waiting for the requested bridge version to be confirmed.";break;
                case "error":summary="Bridge manager reported a problem.";break;
                case "idle":summary="Check for a newer bridge release.";break;
                default:summary="Waiting for bridge manager status.";break;
            }
            if("error".equals(next.state)||next.completed(installVersion)){
                installRequested=false;checkRequested=false;watchUntil=0;
            }
            // The request acknowledgement is synthesized before the PC manager
            // polls its command file. A subsequent GET may briefly still say
            // "available"; it is not evidence that an install was completed.
            if(!next.message.isEmpty()){
                String message=next.message.length()>450?next.message.substring(0,450)+"...":next.message;
                summary+="\n\n"+message;
            }
            if(installRequested&&!next.busy())summary+="\n\nWaiting for the Windows manager to complete your install request.";
            if(installRequested&&now>=watchUntil&&!next.busy()){
                installRequested=false;summary+="\n\nInstall was not confirmed. Check current status before requesting another install.";
            }
            description.setText(summary);
        }
        buttons();schedule();
    }
    private void unavailable(Exception failure,boolean submitted){
        boolean watching=installRequested||(state!=null&&state.busy())||SystemClock.elapsedRealtime()<watchUntil;
        boolean oldBridge=failure instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)failure).status==404;
        boolean unauthorized=failure instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)failure).status==401;
        if(submitted&&failure instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)failure).status==409){
            installRequested=false;checkRequested=false;
            heading.setText("Update request not accepted");
            description.setText("The PC manager rejected this request because its status changed, or another request is already queued. Refreshing status...");
            ui.postDelayed(poll,1800);buttons();return;
        }
        if(oldBridge&&!watching){heading.setText("Older PC bridge");description.setText("Install the new Windows setup manager on the paired PC. Your phone APK updates are independent.");state=null;}
        else if(unauthorized){heading.setText("PC rejected pairing");description.setText("Check the pairing address and key in Options.");state=null;installRequested=false;checkRequested=false;watchUntil=0;}
        else if(watching&&!unauthorized){
            state=null;heading.setText("Reconnecting to PC...");
            description.setText("The bridge or manager is temporarily unavailable. Status will refresh automatically. "+
                (submitted?"The request may have been accepted; it will not be sent again.":"Please keep playback paused if an install is queued."));
        }else{
            heading.setText("PC bridge unavailable");description.setText("Check Tailscale and the Windows bridge, then close and reopen this screen.");state=null;
        }
        if(watching&&!unauthorized&&SystemClock.elapsedRealtime()<watchUntil)ui.postDelayed(poll,2300);
        else if(!unauthorized){
            if(watching){heading.setText("Still waiting for the PC");description.setText("The connection has not come back yet. Reopen this screen to check the update's actual status; the installation may still be running.");}
            installRequested=false;checkRequested=false;state=null;watchUntil=0;
        }
        buttons();
    }
    private void schedule(){
        if(closed||confirmingInstall)return;
        ui.removeCallbacks(poll);
        if(state!=null&&(state.busy()||installRequested||checkRequested||!state.online&&state.managed))ui.postDelayed(poll,2000);
        else if(SystemClock.elapsedRealtime()<watchUntil&&state!=null&&("idle".equals(state.state)||"available".equals(state.state)))ui.postDelayed(poll,2500);
    }
    private boolean done(){return !inFlight&&!installRequested&&!checkRequested&&state!=null&&state.completed(installVersion);}
    private void buttons(){
        if(dialog==null||!dialog.isShowing())return;
        boolean finished=done();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(finished?"Done":"Install");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(finished||!inFlight&&!installRequested&&!checkRequested&&state!=null&&state.canInstall());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setVisibility(finished?View.GONE:View.VISIBLE);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!inFlight&&!installRequested&&!checkRequested&&state!=null&&state.canCheck());
        progress.setVisibility(inFlight||installRequested||checkRequested||state!=null&&state.busy()?View.VISIBLE:View.GONE);
    }
    void close(){
        if(closed)return;closed=true;ui.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
    }
}
