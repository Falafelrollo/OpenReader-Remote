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
        final boolean running;final String title,status,doc,host,location,scope;final int done,total;
        Snapshot(boolean running,String title,String status,int done,int total){this(running,title,status,done,total,"","","","");}
        Snapshot(boolean running,String title,String status,int done,int total,String doc,String host,String location,String scope){this.running=running;this.title=title;this.status=status;this.done=done;this.total=total;this.doc=doc;this.host=host;this.location=location;this.scope=scope;}
        boolean matches(String host,String doc,String location){return this.host.equals(host)&&this.doc.equals(doc)&&this.location.equals(location);}

    }
    static volatile Snapshot snapshot=new Snapshot(false,"","No active download",0,0);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean cancelled,destroyed;private PowerManager.WakeLock wake;
    private DownloadRange range;private String title="",jobDoc="",jobHost="",jobLocation="";private volatile String jobScope="";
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
            final JSONObject plan=new JSONObject(intent.getStringExtra("plan"));final boolean automatic=intent.getBooleanExtra("automatic",false);
            final String book=intent.getStringExtra("book"),id=plan.getString("documentId"),scope=plan.getString("renderScope");
            final String location=intent.getStringExtra("location");
            if(!StoredAudio.validScope(id)||!automatic&&!StoredAudio.validScope(scope)||book==null||location==null||!location.equals(api.cache.selectedLocation()))throw new Exception("Invalid download selection");
            range=new DownloadRange(plan.getInt("start"),plan.getInt("end"),plan.getInt("count"));
            jobDoc=id;jobHost=api.cacheHost;jobLocation=location;jobScope=scope;
            cancelled=false;snapshot=new Snapshot(true,title,"Preparing download...",0,range.total(),jobDoc,jobHost,jobLocation,jobScope);startForeground(NOTICE,notification(snapshot));
            PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OpenReaderRemote:OfflineDownload");wake.setReferenceCounted(false);wake.acquire(12L*60*60*1000);
            worker.submit(()->runDownload(api,plan,id,scope,book,location,automatic));
        }catch(Exception e){publish(false,"Download could not start",0,0);stopSelf();}
        return START_NOT_STICKY;
    }
    private void runDownload(PhoneApi api,JSONObject plan,String id,String scope,String book,String location,boolean automatic){
        int done=0;String token="",result="Download paused";long lastUpdate=0;boolean background=false;
        try{
            // A saved request must still match the same plan/render after a restart.
            JSONObject fresh=api.post("/v1/phone/download-plan",PhoneApi.data("documentId",id,"start",automatic?JSONObject.NULL:range.start,"end",automatic?JSONObject.NULL:range.end));
            if(!automatic&&(!scope.equals(fresh.optString("renderScope"))||fresh.optInt("count")!=plan.getInt("count")||fresh.optInt("start")!=range.start||fresh.optInt("end")!=range.end))throw new Exception("Book or voice changed. Choose the download again.");
            scope=fresh.getString("renderScope");jobScope=scope;if(!StoredAudio.validScope(scope))throw new Exception("Invalid download identity.");
            range=new DownloadRange(fresh.getInt("start"),fresh.getInt("end"),fresh.getInt("count"));
            background=range.start==0&&range.end==fresh.getInt("count");publish(true,"Preparing download...",0,range.total());
            JSONObject savedRequest=PhoneApi.data("host",api.cacheHost,"location",location,"book",book,"label",title,"plan",fresh);
            getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString("last",savedRequest.toString()).apply();
            if(api.cache.complete(api.cacheHost,id,scope,range.start,range.end)){
                done=range.total();result="Download complete";getSharedPreferences(PREFS,MODE_PRIVATE).edit().remove("last").apply();return;
            }
            if(!api.cache.remember(api.cacheHost,id,book,fresh,true))throw new Exception("Not enough storage for book information.");
            JSONObject chapters=api.get("/v1/chapters/"+id);
            if(!api.cache.rememberChapters(api.cacheHost,id,chapters,true))throw new Exception("Could not save chapter information.");
            for(int n=range.start;n<range.end;n++){
                if(cancelled||destroyed)break;
                if(!location.equals(api.cache.selectedLocation()))throw new Exception("Storage destination changed.");
                if(api.cache.read(api.cacheHost,id,scope,n)==null){
                    if(api.cache.remaining()<4096)throw new Exception("Storage limit reached. Increase the limit and resume.");
                    boolean saved=false;
                    for(int attempt=0;attempt<(background?8:3)&&!cancelled&&!destroyed;attempt++){
                        try{
                            if(token.isEmpty())token=background?waitForBackground(api,id,scope,done):waitForSession(api,id,scope,n);
                            if(cancelled||destroyed||token.isEmpty())break;
                            if(background&&!waitForRendered(api,token,n,done))break;
                            if(background)api.backgroundSegment(token,n,id,scope);else api.downloadSegment(token,n,id,scope);
                            saved=true;break;
                        }catch(PhoneApi.HttpError e){
                            if(background&&(e.status==404||e.status==410)&&attempt<7){
                                token="";publish(true,"Reconnecting to background render",done,range.total());Thread.sleep(3000);continue;
                            }
                            if(!background&&(e.status==404||e.status==409||e.status==410))throw new Exception("Download interrupted by playback or PC restart. Resume when ready.");
                            if((e.status==503||e.status==429)&&attempt<(background?7:2)){Thread.sleep(background?3000:1500);continue;}throw e;
                        }catch(java.net.SocketTimeoutException|java.net.ConnectException|java.net.UnknownHostException e){
                            if(!background||attempt>=7)throw e;publish(true,"Waiting for PC connection",done,range.total());Thread.sleep(5000);
                        }
                    }
                    if(!saved)break;
                }
                done++;
                long now=SystemClock.elapsedRealtime();
                if(done==range.total()||now-lastUpdate>=700){lastUpdate=now;publish(true,"Saving audio",done,range.total());}
            }
            if(done==range.total()){api.cache.markComplete(api.cacheHost,id,scope,range.start,range.end);result="Download complete";getSharedPreferences(PREFS,MODE_PRIVATE).edit().remove("last").apply();}
            else result="Download paused; saved sentences retained";
        }catch(Exception e){result=cancelled?"Download paused; saved sentences retained":(e.getMessage()==null?"Download interrupted; saved sentences retained":e.getMessage());}
        finally{
            if(!token.isEmpty())try{api.post(background?"/v1/phone/background-stop":"/v1/phone/stop",PhoneApi.data("token",token));}catch(Exception ignored){}
            final int completed=done;final String finalResult=result;main.post(()->{if(destroyed)return;publish(false,finalResult,completed,range.total());stopForeground(false);stopSelf();});
        }
    }
    private String waitForBackground(PhoneApi api,String id,String scope,int done)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+300000;
        while(!cancelled&&!destroyed){
            try{
                JSONObject r=api.post("/v1/phone/background-start",PhoneApi.data("documentId",id,"renderScope",scope));
                String token=r.getString("token");if(!token.matches("[A-Za-z0-9_-]{32}")||!scope.equals(r.optString("renderScope")))throw new Exception("Invalid background render session");
                publish(true,"PC rendering whole book",done,range.total());return token;
            }catch(PhoneApi.HttpError e){
                if(e.status==404)throw new Exception("Update the PC bridge to use simultaneous rendering.");
                if(e.status!=423||SystemClock.elapsedRealtime()>=deadline)throw e;
                publish(true,"Waiting for a safe render session",done,range.total());Thread.sleep(3000);
            }
        }
        return "";
    }
    private boolean waitForRendered(PhoneApi api,String token,int ordinal,int done)throws Exception{
        while(!cancelled&&!destroyed){
            JSONObject r=api.post("/v1/phone/background-ready",PhoneApi.data("token",token,"ordinal",ordinal));
            if(r.optBoolean("ready"))return true;
            publish(true,"PC rendered "+r.optInt("rendered",0)+"/"+range.total()+"; saving when ready",done,range.total());
            Thread.sleep(2000);
        }
        return false;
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
        Snapshot s=new Snapshot(running,title,status,done,total,jobDoc,jobHost,jobLocation,jobScope);snapshot=s;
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
    @Override public void onDestroy(){destroyed=true;cancelled=true;worker.shutdownNow();if(wake!=null&&wake.isHeld())wake.release();Snapshot s=snapshot;if(s.running)snapshot=new Snapshot(false,s.title,"Download paused; saved sentences retained",s.done,s.total,s.doc,s.host,s.location,s.scope);super.onDestroy();}
}
