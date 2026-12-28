package de.rollo.openreaderremote;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;
import org.json.*;

/** One user-started, resumable foreground download, separate from listening. */
public final class PhoneDownloadService extends Service {
    static final String START="download-start",CANCEL="download-cancel",PREFS="offline_download";
    private static final String CHANNEL="openreader_downloads";private static final int NOTICE=732;
    static final class Snapshot {
        final boolean running;final String title,status;final int done,total;
        Snapshot(boolean running,String title,String status,int done,int total){this.running=running;this.title=title;this.status=status;this.done=done;this.total=total;}
    }
    static volatile Snapshot snapshot=new Snapshot(false,"","No active download",0,0);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean cancelled,destroyed;private PowerManager.WakeLock wake;
    private DownloadRange range;private String title="";
    private NotificationManager notifications;
    @Override public void onCreate(){super.onCreate();notifications=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"Offline book downloads",NotificationManager.IMPORTANCE_LOW));}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null)return START_NOT_STICKY;
        if(CANCEL.equals(intent.getAction())){cancelled=true;Snapshot s=snapshot;if(s.running)publish(true,"Stopping download...",s.done,s.total);return START_NOT_STICKY;}
        if(!START.equals(intent.getAction())||snapshot.running)return START_NOT_STICKY;
        title=intent.getStringExtra("label");if(title==null)title="Saved audio";
        try{
            final PhoneApi api=new PhoneApi(this,intent.getStringExtra("base"),intent.getStringExtra("key"),false);
            final JSONObject plan=new JSONObject(intent.getStringExtra("plan"));
            final String book=intent.getStringExtra("book"),id=plan.getString("documentId"),scope=plan.getString("renderScope");
            final String location=intent.getStringExtra("location");
            if(!StoredAudio.validScope(id)||!StoredAudio.validScope(scope)||book==null||location==null||!location.equals(api.cache.selectedLocation()))throw new Exception("Invalid download selection");
            range=new DownloadRange(plan.getInt("start"),plan.getInt("end"),plan.getInt("count"));
            cancelled=false;snapshot=new Snapshot(true,title,"Preparing download...",0,range.total());startForeground(NOTICE,notification(snapshot));
            PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OpenReaderRemote:OfflineDownload");wake.setReferenceCounted(false);wake.acquire(12L*60*60*1000);
            final JSONObject savedRequest=PhoneApi.data("host",api.cacheHost,"location",location,"book",book,"label",title,"plan",plan);
            getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString("last",savedRequest.toString()).apply();
            worker.submit(()->runDownload(api,plan,id,scope,book,location));
        }catch(Exception e){publish(false,"Download could not start",0,0);stopSelf();}
        return START_NOT_STICKY;
    }
    private void runDownload(PhoneApi api,JSONObject plan,String id,String scope,String book,String location){
        int done=0;String token="",result="Download paused";long lastUpdate=0;
        try{
            // A saved request must still match the same plan/render after a restart.
            JSONObject fresh=api.post("/v1/phone/download-plan",PhoneApi.data("documentId",id,"start",range.start,"end",range.end));
            if(!scope.equals(fresh.optString("renderScope"))||fresh.optInt("count")!=plan.getInt("count")||fresh.optInt("start")!=range.start||fresh.optInt("end")!=range.end)throw new Exception("Book or voice changed. Choose the download again.");
            if(!api.cache.remember(api.cacheHost,id,book,fresh,true))throw new Exception("Not enough storage for book information.");
            JSONObject chapters=api.get("/v1/chapters/"+id);
            if(!api.cache.rememberChapters(api.cacheHost,id,chapters,true))throw new Exception("Could not save chapter information.");
            for(int n=range.start;n<range.end;n++){
                if(cancelled||destroyed)break;
                if(!location.equals(api.cache.selectedLocation()))throw new Exception("Storage destination changed.");
                if(api.cache.read(api.cacheHost,id,scope,n)==null){
                    if(api.cache.remaining()<4096)throw new Exception("Storage limit reached. Increase the limit and resume.");
                    if(token.isEmpty())token=waitForSession(api,id,scope,n);
                    if(cancelled||destroyed||token.isEmpty())break;
                    boolean saved=false;
                    for(int attempt=0;attempt<3&&!cancelled&&!destroyed;attempt++){
                        try{api.downloadSegment(token,n,id,scope);saved=true;break;}
                        catch(PhoneApi.HttpError e){
                            if(e.status==404||e.status==409||e.status==410){
                                // Listening may have superseded the canonical session.
                                // Do not steal it back; keep all completed files.
                                throw new Exception("Download interrupted by playback or PC restart. Resume when ready.");
                            }
                            if(e.status==503&&attempt<2){Thread.sleep(1500);continue;}throw e;
                        }
                    }
                    if(!saved)break;
                }
                done++;
                long now=SystemClock.elapsedRealtime();
                if(done==range.total()||now-lastUpdate>=700){lastUpdate=now;publish(true,"Saving audio",done,range.total());}
            }
            if(done==range.total()){result="Download complete";getSharedPreferences(PREFS,MODE_PRIVATE).edit().remove("last").apply();}
            else result="Download paused; saved sentences retained";
        }catch(Exception e){result=cancelled?"Download paused; saved sentences retained":(e.getMessage()==null?"Download interrupted; saved sentences retained":e.getMessage());}
        finally{
            if(!token.isEmpty())try{api.post("/v1/phone/stop",PhoneApi.data("token",token));}catch(Exception ignored){}
            final int completed=done;final String finalResult=result;main.post(()->{if(destroyed)return;publish(false,finalResult,completed,range.total());stopForeground(false);stopSelf();});
        }
    }
    private String waitForSession(PhoneApi api,String id,String scope,int start)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+300000;
        while(!cancelled&&!destroyed){
            try{
                JSONObject r=api.post("/v1/phone/download-start",PhoneApi.data("documentId",id,"start",start,"end",range.end,"renderScope",scope));
                String token=r.getString("token");
                if(!token.matches("[A-Za-z0-9_-]{32}"))throw new Exception("Invalid download session");
                if(!scope.equals(r.optString("renderScope"))){try{api.post("/v1/phone/stop",PhoneApi.data("token",token));}catch(Exception ignored){}throw new Exception("The reading plan changed.");}
                return token;
            }catch(PhoneApi.HttpError e){
                if(e.status==404)throw new Exception("Update the PC bridge before downloading.");
                if(e.status!=423)throw e;
                if(SystemClock.elapsedRealtime()>=deadline)throw new Exception("Playback is still active. Pause it and resume the download.");
                publish(true,"Waiting for playback to pause",start-range.start,range.total());Thread.sleep(4000);
            }
        }
        return "";
    }
    private void publish(boolean running,String status,int done,int total){
        Snapshot s=new Snapshot(running,title,status,done,total);snapshot=s;
        if(notifications!=null)notifications.notify(NOTICE,notification(s));
    }
    private Notification notification(Snapshot s){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content=PendingIntent.getActivity(this,732,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(s.title).setContentText(s.status+(s.total>0?" ("+s.done+"/"+s.total+")":"")).setStyle(new Notification.BigTextStyle().bigText(s.status+(s.total>0?" \\u2014 "+s.done+" of "+s.total+" sentences":""))).setContentIntent(content).setOnlyAlertOnce(true).setOngoing(s.running);
        if(s.running){
            PendingIntent cancel=PendingIntent.getService(this,733,new Intent(this,PhoneDownloadService.class).setAction(CANCEL),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            b.setProgress(Math.max(1,s.total),s.done,false).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Pause",cancel).build());
        }else b.setAutoCancel(true);
        return b.build();
    }
    @Override public void onDestroy(){destroyed=true;cancelled=true;worker.shutdownNow();if(wake!=null&&wake.isHeld())wake.release();Snapshot s=snapshot;if(s.running)snapshot=new Snapshot(false,s.title,"Download paused; saved sentences retained",s.done,s.total);super.onDestroy();}
}
