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
    private boolean closed,inFlight,installRequested,confirmingInstall,managerStatusRetry;
    private final BridgeUpdateState.OpeningCheck openingCheck=new BridgeUpdateState.OpeningCheck();
    private final BridgeUpdateState.ManagerProbe managerProbe=new BridgeUpdateState.ManagerProbe();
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
            .setPositiveButton("Done",null).setNegativeButton("Done",null).create();
        dialog.setOnDismissListener(d->close());
        dialog.setOnShowListener(d->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(canInstall())confirmInstall();else close();});
            buttons();request(null);
        });
        dialog.show();
    }
    private void check(){
        try{
            installVersion="";checkUntil=SystemClock.elapsedRealtime()+60000;watchUntil=checkUntil;
            request(PhoneApi.data("action","check"));
        }catch(Exception e){openingCheck.timeout();buttons();}
    }
    private boolean canInstall(){
        return !inFlight&&!installRequested&&!confirmingInstall&&openingCheck.canOfferInstall(state);
    }
    private boolean downloadingHere(){
        PhoneDownloadService.Snapshot d=PhoneDownloadService.snapshot;
        return d.running&&api.cacheHost.equals(d.host);
    }
    private void pauseDownloadMessage(){
        new AlertDialog.Builder(host).setTitle("Pause downloads first")
            .setMessage("A book is downloading through this PC. Pause the download in Library or Options, then install the bridge update. Your saved audio and queue will stay intact.")
            .setPositiveButton("OK",null).show();
    }
    private void confirmInstall(){
        if(!canInstall())return;
        if(downloadingHere()){pauseDownloadMessage();return;}
        final String version=state.available;
        confirmingInstall=true;ui.removeCallbacks(poll);
        AlertDialog confirm=new AlertDialog.Builder(host).setTitle("Install PC bridge v"+version+"?")
            .setMessage("The PC manager verifies and installs the signed update. It waits until phone playback and downloads are idle, restarts only the bridge, and rolls back if the new bridge fails. You can close this dialog to pause playback. No Windows restart is required.")
            .setNegativeButton("Cancel",null).setPositiveButton("Install",(d,w)->{
                if(closed||inFlight||installRequested||!openingCheck.canOfferInstall(state)||!version.equals(state.available))return;
                if(downloadingHere()){pauseDownloadMessage();return;}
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
        else if(openingCheck.waiting()&&!installRequested){description.setText("Checking GitHub Releases on the PC...");progress.setVisibility(View.VISIBLE);}
        worker.submit(()->{
            try{
                JSONObject raw=api.bridgeUpdate(command);
                final boolean pendingPresent=raw.has("requestPending");
                final boolean pendingKnown=raw.opt("requestPending") instanceof Boolean;
                final boolean pending=pendingKnown&&raw.optBoolean("requestPending",false);
                // Old bridges omit this field. Explicit null/malformed state
                // is different: do not offer a mutation until it is known.
                final boolean statusKnown=!raw.has("statusKnown")||Boolean.TRUE.equals(raw.opt("statusKnown"));
                BridgeUpdateState next=new BridgeUpdateState(raw.optBoolean("managed"),raw.optBoolean("managerOnline"),
                    raw.optString("version",""),raw.optString("state",""),raw.isNull("availableVersion")?"":raw.optString("availableVersion",""),raw.optString("message",""),
                    statusKnown,!pendingPresent||pendingKnown,pending);
                ui.post(()->{if(closed)return;inFlight=false;render(next,command==null,pendingKnown,pending);});
            }catch(Exception e){
                ui.post(()->{if(closed)return;inFlight=false;unavailable(e,command!=null);});
            }
        });
    }
    private void render(BridgeUpdateState next,boolean authoritative,boolean pendingKnown,boolean pending){
        long now=SystemClock.elapsedRealtime();
        // Older bridges reported a transient Windows replacement/read error
        // as managed=false. Probe GET only, before beginning or timing out the
        // opening check. A failed status can never offer Install.
        managerStatusRetry=managerProbe.shouldRetry(next);
        if(managerStatusRetry){
            state=null;heading.setText("Reading PC manager status...");
            description.setText("The manager status is temporarily unavailable. Checking again.");
            buttons();ui.postDelayed(poll,350);return;
        }
        state=next;
        if(!openingCheck.started()){
            boolean submit=openingCheck.begin(next);
            if(submit){heading.setText(next.version.isEmpty()?"PC bridge":"PC bridge v"+next.version);check();return;}
            if(openingCheck.waiting()){checkUntil=now+60000;watchUntil=checkUntil;}
        }else openingCheck.observe(next,authoritative,pendingKnown,pending);
        if(openingCheck.waiting()&&now>=checkUntil)openingCheck.timeout();
        if(next.busy()&&!openingCheck.waiting()&&!openingCheck.timedOut())watchUntil=Math.max(watchUntil,now+180000);
        if(!next.statusKnown||!next.requestKnown||!next.managed){
            if(installRequested&&now<watchUntil){
                heading.setText("Reconnecting to the updated bridge...");
                description.setText("The Windows manager may still be verifying its new bridge. Please keep playback paused.");
            }else{
                installRequested=false;openingCheck.timeout();watchUntil=0;
                if(!next.statusKnown||!next.requestKnown){
                    heading.setText("PC manager status temporarily unavailable");
                    description.setText("The PC manager's status could not be read. Reopen this screen to retry. Do not start another update while one may be running.");
                }else{
                    heading.setText("Bridge manager not detected");
                    description.setText("Install or open the Windows setup manager on your PC. It must own the running bridge. The Android app update is separate.");
                }
            }
        }else if(!next.online){
            if(!installRequested)openingCheck.timeout();
            heading.setText("PC manager is offline");
            description.setText("Open the OpenReader Remote manager on the PC (including the tray icon). The bridge may still be reachable.");
        }else{
            heading.setText(next.version.isEmpty()?"PC bridge":"PC bridge v"+next.version);
            String summary;
            switch(next.state){
                case "checking":summary="Checking GitHub Releases on the PC...";break;
                case "available":summary=openingCheck.canOfferInstall(next)?"Update available: v"+next.available:"No confirmed newer bridge release.";break;
                case "waiting":summary="Update queued. Pause phone playback and book downloads, then leave them paused until the bridge reconnects. You may close this dialog.";break;
                case "installing":summary="Installing on the PC. A short connection interruption is normal.";break;
                case "complete":summary=next.completed(installVersion)?"Bridge update completed.":"Waiting for the requested bridge version to be confirmed.";break;
                case "error":summary="Bridge manager reported a problem.";break;
                case "idle":summary=openingCheck.confirmed()?"Your PC bridge is up to date.":"No bridge update in progress.";break;
                default:summary="Waiting for bridge manager status.";break;
            }
            if("error".equals(next.state)||next.completed(installVersion)){
                installRequested=false;if(!openingCheck.waiting())watchUntil=0;
            }
            // The request acknowledgement is synthesized before the PC manager
            // polls its command file. A subsequent GET may briefly still say
            // "available"; it is not evidence that an install was completed.
            if(openingCheck.waiting()&&!installRequested){
                summary="Checking GitHub Releases on the PC... Please wait for the fresh result.";
            }else if(openingCheck.timedOut()&&!installRequested){
                summary="The fresh bridge check could not be confirmed. Reopen this screen to try again.";
            }
            if(!next.message.isEmpty()&&!openingCheck.waiting()&&!openingCheck.timedOut()){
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
        managerStatusRetry=false;
        boolean watching=installRequested||openingCheck.waiting()||(state!=null&&state.busy()&&!openingCheck.timedOut())||SystemClock.elapsedRealtime()<watchUntil;
        boolean oldBridge=failure instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)failure).status==404;
        boolean unauthorized=failure instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)failure).status==401;
        if(submitted&&failure instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)failure).status==409){
            installRequested=false;openingCheck.timeout();state=null;
            heading.setText("Update request not accepted");
            description.setText("The PC manager rejected this request because its status changed, or another request is already queued. Refreshing status...");
            ui.postDelayed(poll,1800);buttons();return;
        }
        if(oldBridge&&!watching){heading.setText("Older PC bridge");description.setText("Install the new Windows setup manager on the paired PC. Your phone APK updates are independent.");state=null;}
        else if(unauthorized){heading.setText("PC rejected pairing");description.setText("Check the pairing address and key in Options.");state=null;installRequested=false;openingCheck.timeout();watchUntil=0;}
        else if(watching&&!unauthorized){
            state=null;heading.setText("Reconnecting to PC...");
            description.setText("The bridge or manager is temporarily unavailable. Status will refresh automatically. "+
                (submitted?"The request may have been accepted; it will not be sent again.":"Please keep playback paused if an install is queued."));
        }else{
            heading.setText("PC bridge unavailable");description.setText("Check Tailscale and the Windows bridge, then close and reopen this screen.");state=null;
        }
        if(watching&&!unauthorized&&SystemClock.elapsedRealtime()<watchUntil)ui.postDelayed(poll,1000);
        else if(!unauthorized){
            if(watching){heading.setText("Still waiting for the PC");description.setText("The connection has not come back yet. Reopen this screen to check the update's actual status; the installation may still be running.");}
            installRequested=false;openingCheck.timeout();state=null;watchUntil=0;
        }
        buttons();
    }
    private void schedule(){
        if(closed||confirmingInstall)return;
        ui.removeCallbacks(poll);
        if(openingCheck.waiting()){
            // Catch the PC manager's actual "checking" state, even for a
            // quick check. A POST acknowledgement alone is not authoritative.
            ui.postDelayed(poll,openingCheck.sawChecking()?900:250);
        }else if(!openingCheck.timedOut()&&state!=null&&(state.busy()||installRequested))ui.postDelayed(poll,2000);
        else if(installRequested&&SystemClock.elapsedRealtime()<watchUntil)ui.postDelayed(poll,2500);
    }
    private void buttons(){
        if(dialog==null||!dialog.isShowing())return;
        boolean offer=canInstall();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(offer?"Install":"Done");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setVisibility(offer?View.VISIBLE:View.GONE);
        progress.setVisibility(inFlight||managerStatusRetry||installRequested||openingCheck.waiting()||state!=null&&state.busy()&&!openingCheck.timedOut()?View.VISIBLE:View.GONE);
    }
    void close(){
        if(closed)return;closed=true;ui.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
    }
}
