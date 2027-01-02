package de.rollo.openreaderremote;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;
import org.json.*;

/** One user-started, resumable foreground download, separate from listening. */
public final class PhoneDownloadService extends Service {
    static final String START="download-start",QUEUE="download-queue",RECOVER="download-recover",CANCEL="download-cancel",PAUSE_OFFLINE="download-pause-offline",RESUME_ONLINE="download-resume-online",PREFS="offline_download";
    private static final String CHANNEL="openreader_downloads";private static final int NOTICE=732;
    static final class Snapshot {
        final boolean running,whole,refresh;final String title,status,doc,host,location,scope,book;final int done,total;
        Snapshot(boolean running,String title,String status,int done,int total){this(running,title,status,done,total,"","","","","",false);}
        Snapshot(boolean running,String title,String status,int done,int total,String doc,String host,String location,String scope,String book,boolean whole){this(running,title,status,done,total,doc,host,location,scope,book,whole,false);}
        Snapshot(boolean running,String title,String status,int done,int total,String doc,String host,String location,String scope,String book,boolean whole,boolean refresh){this.refresh=refresh;this.running=running;this.title=title;this.status=status;this.done=done;this.total=total;this.doc=doc;this.host=host;this.location=location;this.scope=scope;this.book=book;this.whole=whole;}
        String percent(){return total>0?RefreshQueueJob.percent(done,total)+"%":"...";}
        boolean matches(String host,String doc,String location){return this.host.equals(host)&&this.doc.equals(doc)&&this.location.equals(location);}

    }
    static volatile Snapshot snapshot=new Snapshot(false,"","No active download",0,0);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean cancelled,destroyed;private boolean offlinePause;private PowerManager.WakeLock wake;
    private DownloadRange range;private String title="",jobDoc="",jobHost="",jobLocation="",jobBook="";private volatile String jobScope="";private volatile boolean jobWhole,jobRefresh;
    private NotificationManager notifications;
    @Override public void onCreate(){super.onCreate();notifications=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"Offline book downloads",NotificationManager.IMPORTANCE_LOW));}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null)return START_NOT_STICKY;
        if(CANCEL.equals(intent.getAction())||PAUSE_OFFLINE.equals(intent.getAction())){
            Snapshot s=snapshot;boolean byMode=PAUSE_OFFLINE.equals(intent.getAction());
            if(byMode&&s.running&&!cancelled){
                offlinePause=DownloadRecovery.suspendForOffline(this,s.host,s.location);
                diagnostic(offlinePause?"Paused for Offline mode; will resume online":"Offline pause could not save resume intent");
            }else if(!byMode){offlinePause=false;DownloadRecovery.clearOffline(this);diagnostic("Pause requested");}
            cancelled=true;DownloadRecovery.clear(this);
            if(s.running){try{new DownloadQueueStore(this,s.host,s.location).pause();}catch(Exception ignored){}publish(true,s.refresh?"Stopping refresh after current sentence...":"Stopping download...",s.done,s.total);}
            else stopSelf();
            return START_NOT_STICKY;
        }
        boolean recovering=RECOVER.equals(intent.getAction()),returningOnline=RESUME_ONLINE.equals(intent.getAction());
        if(snapshot.running){if(recovering)DownloadRecovery.handled(this);return START_NOT_STICKY;}
        if(!START.equals(intent.getAction())&&!QUEUE.equals(intent.getAction())&&!recovering&&!returningOnline)return START_NOT_STICKY;
        try{
            if(recovering||returningOnline){
                DownloadRecovery.Request r=DownloadRecovery.request(this,returningOnline);
                if(r==null){if(recovering)DownloadRecovery.handled(this);stopSelf();return START_NOT_STICKY;}
                if(r.queued!=null){
                    DownloadQueueStore queue=new DownloadQueueStore(this,r.api.cacheHost,r.location);
                    if(returningOnline&&!queue.resume())throw new Exception("Could not resume queue");
                    try{
                        if(returningOnline&&r.job!=null&&!r.queued.refresh)begin(r.api,r.job.getJSONObject("plan"),r.job.getString("book"),r.job.getString("label"),r.location,r.job.optBoolean("automatic"),true,true);
                        else beginQueued(r.api,r.location,r.queued,true);
                    }catch(Exception e){if(returningOnline)queue.pause();throw e;}
                }else begin(r.api,r.job.getJSONObject("plan"),r.job.getString("book"),r.job.getString("label"),r.location,r.job.optBoolean("automatic"),false,true);
                if(returningOnline){DownloadRecovery.clearOffline(this);diagnostic("Automatically resumed on return online");}
                if(recovering)DownloadRecovery.handled(this);return START_NOT_STICKY;
            }
            DownloadRecovery.clearOffline(this);
            PhoneApi api=new PhoneApi(this,intent.getStringExtra("base"),intent.getStringExtra("key"),false);
            String location=intent.getStringExtra("location");
            if(location==null||!location.equals(api.cache.selectedLocation()))throw new Exception("Invalid download storage");
            if(QUEUE.equals(intent.getAction())){
                DownloadQueueStore queue=new DownloadQueueStore(this,api.cacheHost,location);
                if(!queue.resume())throw new Exception("Could not save queue");
                DownloadQueue.Item first=queue.next();if(first==null){stopSelf();return START_NOT_STICKY;}
                beginQueued(api,location,first,false);
            }else{
                JSONObject plan=new JSONObject(intent.getStringExtra("plan"));
                for(DownloadQueue.Item item:new DownloadQueueStore(this,api.cacheHost,location).items())if(item.refresh&&item.doc.equals(plan.optString("documentId")))throw new Exception("Book already queued for refresh");
                begin(api,plan,intent.getStringExtra("book"),intent.getStringExtra("label"),location,intent.getBooleanExtra("automatic",false),false,false);
            }
        }catch(Exception e){diagnostic("Could not start: "+failureLabel(e));DownloadRecovery.clear(this);if(recovering)DownloadRecovery.handled(this);if(returningOnline)DownloadRecovery.clearOffline(this);publish(false,"Download could not start",0,0);stopSelf();}
        return START_NOT_STICKY;
    }
    private void beginQueued(PhoneApi api,String location,DownloadQueue.Item item,boolean recovering)throws Exception{
        JSONObject placeholder=PhoneApi.data("documentId",item.doc,"start",0,"end",1,"count",1,"renderScope","");
        begin(api,placeholder,item.title,item.title,location,true,true,recovering,item.refresh);
    }
    private void begin(PhoneApi api,JSONObject plan,String book,String label,String location,boolean automatic,boolean queued,boolean recovering)throws Exception{
        begin(api,plan,book,label,location,automatic,queued,recovering,false);
    }
    private void begin(PhoneApi api,JSONObject plan,String book,String label,String location,boolean automatic,boolean queued,boolean recovering,boolean refresh)throws Exception{
        if(destroyed||!location.equals(api.cache.selectedLocation()))throw new Exception("Storage destination changed.");
        if(api.cache.offline())throw new Exception("Switch online before downloading.");
        final String id=plan.getString("documentId"),scope=plan.getString("renderScope");
        if(!StoredAudio.validScope(id)||!automatic&&!StoredAudio.validScope(scope)||book==null)throw new Exception("Invalid download selection");
        range=new DownloadRange(plan.getInt("start"),plan.getInt("end"),plan.getInt("count"));
        title=label==null?book:label;jobBook=book;jobDoc=id;jobHost=api.cacheHost;jobLocation=location;jobScope=scope;
        jobWhole=automatic||range.start==0&&range.end==plan.getInt("count");jobRefresh=refresh;
        if(!DownloadRecovery.remember(this,api,location,book,title,plan,automatic,queued))throw new Exception("Could not save download recovery state.");
        cancelled=false;offlinePause=false;snapshot=new Snapshot(true,title,refresh?"Preparing refresh...":recovering?"Resuming download...":"Preparing download...",0,automatic?0:range.total(),jobDoc,jobHost,jobLocation,jobScope,jobBook,jobWhole,jobRefresh);
        diagnostic(refresh?"Preparing queued refresh":recovering?"Recovering download":queued?"Preparing queued book":"Preparing download");
        startForeground(NOTICE,notification(snapshot));
        if(wake==null||!wake.isHeld()){
            PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OpenReaderRemote:OfflineDownload");wake.setReferenceCounted(false);wake.acquire(12L*60*60*1000);
        }
        if(refresh)worker.submit(()->runRefresh(api,id,location));
        else worker.submit(()->runDownload(api,plan,id,scope,book,location,automatic,queued,recovering));
    }
    private boolean refreshAllowed(PhoneApi api,String id,String location){
        return !cancelled&&!destroyed&&!api.cache.offline()&&location.equals(api.cache.selectedLocation());
    }
    private void runRefresh(PhoneApi api,String id,String location){
        int attempts=0,outages=0;boolean success=false;String result="Refresh paused; corrections retained";
        try{
            while(refreshAllowed(api,id,location)){
                try{
                    RefreshQueueJob.Result r=RefreshQueueJob.run(new RefreshQueueJob.Source(){
                        public void preview(PronunciationRefreshPlan p)throws Exception{api.refreshPreviewPage(id,p);jobScope=p.scope;}
                        public RefreshQueueJob.Render render(PronunciationRefreshPlan p,int ordinal)throws Exception{return api.refreshSaved(id,location,p,ordinal,()->refreshAllowed(api,id,location));}
                    },new RefreshQueueJob.Control(){
                        public boolean proceed(){return refreshAllowed(api,id,location);}
                        private long lastUpdate;
                        private Boolean lastPhase;
                        private boolean waitingForPlayback;
                        public void awaitPlayback(int done,int total,int phone)throws InterruptedException{
                            if(!waitingForPlayback){
                                publish(true,"Waiting for buffered playback to advance",done,total);
                                waitingForPlayback=true;
                            }
                            if(proceed())retrySleep(api,location,1000L,true);
                        }
                        public void progress(boolean scanning,int done,int total,int phone){
                            long now=SystemClock.elapsedRealtime();
                            if(!cancelled&&!destroyed&&(waitingForPlayback||lastPhase==null||lastPhase!=scanning||done==0||done==total||now-lastUpdate>=700)){
                                waitingForPlayback=false;lastPhase=scanning;lastUpdate=now;publish(true,scanning?"Scanning pronunciation":"Refreshing audio",done,total);
                            }
                        }
                    });
                    if(r.complete){success=true;result=r.total==0?"Refresh complete: no affected sentences":"Refresh complete: "+r.phone+" phone sentences verified";publish(true,result,r.done,r.total);}
                    break;
                }catch(Exception e){
                    if(!refreshAllowed(api,id,location))break;
                    boolean outage=e instanceof PhoneApi.HttpError?RefreshQueueJob.waitForPc(((PhoneApi.HttpError)e).status,e.getMessage()):e instanceof java.io.IOException&&DownloadRetryPolicy.network((java.io.IOException)e);
                    boolean retry=outage||e instanceof PhoneApi.HttpError&&(((PhoneApi.HttpError)e).status==423||
                        ((PhoneApi.HttpError)e).status==409&&"Refresh selection expired. Scan the book again.".equals(e.getMessage())||
                        DownloadRetryPolicy.http(((PhoneApi.HttpError)e).status,e.getMessage(),true))&&++attempts<DownloadRetryPolicy.ATTEMPTS;
                    if(!retry)throw e;
                    // A preview response may have been lost after the PC advanced.
                    // Never replay an ambiguous page: obtain a new verified plan.
                    int seconds=DownloadRetryPolicy.backoffSeconds(outage?++outages:attempts);
                    Snapshot s=snapshot;publish(true,"Refresh waiting for PC; retry in "+seconds+"s",s.done,s.total);
                    retrySleep(api,location,seconds*1000L,outages>8);
                }
            }
        }catch(Exception e){
            diagnostic("Refresh stopped: "+failureLabel(e));result=cancelled?"Refresh paused; corrections retained":"Refresh paused: "+refreshFailure(e)+"; corrections retained";
        }finally{
            final Snapshot s=snapshot;final String finalResult=result;final boolean completed=success;
            main.post(()->finishJob(api,id,location,s.done,s.total,finalResult,true,completed));
        }
    }
    private static String refreshFailure(Exception e){
        if(e instanceof PhoneApi.HttpError){
            int status=((PhoneApi.HttpError)e).status;
            String message=e.getMessage();
            if(status==404||status==405||status==409&&message!=null&&message.startsWith("Selective refresh requires"))return "compatible PC bridge and Desktop required";
            if(status==507)return "PC storage is full or unavailable";
            if(status==409)return "book, voice or refresh selection changed";
        }
        if("Could not replace the saved sentence. Original kept.".equals(e.getMessage()))return "could not save to phone storage";
        return failureLabel(e);
    }
    private boolean downloadAllowed(PhoneApi api,String location){
        return !cancelled&&!destroyed&&!api.cache.offline()&&location.equals(api.cache.selectedLocation());
    }
    private boolean prepareDownloadPronunciation(PhoneApi api,String id,String location,String scope,int count)throws Exception{
        int attempts=0,outages=0;
        while(downloadAllowed(api,location)){
            try{
                DownloadPronunciationJob.Result check=DownloadPronunciationJob.run(new DownloadPronunciationJob.Source(){
                    public boolean preview(PronunciationRefreshPlan p)throws Exception{
                        try{api.refreshPreviewPage(id,p);return true;}
                        catch(PhoneApi.HttpError e){
                            if(p.token.isEmpty()&&p.offset==0&&DownloadPronunciationJob.unsupported(e.status,e.getMessage()))return false;
                            throw e;
                        }
                    }
                    public boolean missing(int n){return api.cache.read(api.cacheHost,id,scope,n)==null;}
                    public void correct(PronunciationRefreshPlan p,int n)throws Exception{api.refreshOnPc(location,p,n);}
                },new DownloadPronunciationJob.Control(){
                    private long lastUpdate;
                    private Boolean lastPhase;
                    public boolean proceed(){return downloadAllowed(api,location);}
                    public void progress(boolean scan,int done,int total){
                        long now=SystemClock.elapsedRealtime();
                        if(proceed()&&(lastPhase==null||lastPhase!=scan||done==0||done==total||now-lastUpdate>=700)){
                            lastPhase=scan;lastUpdate=now;publish(true,scan?"Checking pronunciation":"Preparing corrected audio",done,total);
                        }
                    }
                },scope,count,range.start,range.end);
                if(check==DownloadPronunciationJob.Result.UNSUPPORTED)diagnostic("Selective pronunciation not supported by this PC; normal download");
                return check!=DownloadPronunciationJob.Result.PAUSED;
            }catch(Exception e){
                if(!downloadAllowed(api,location))return false;
                boolean outage=e instanceof PhoneApi.HttpError?RefreshQueueJob.waitForPc(((PhoneApi.HttpError)e).status,e.getMessage()):e instanceof java.io.IOException&&DownloadRetryPolicy.network((java.io.IOException)e);
                boolean retry=outage||e instanceof PhoneApi.HttpError&&(((PhoneApi.HttpError)e).status==423||
                    ((PhoneApi.HttpError)e).status==409&&"Refresh selection expired. Scan the book again.".equals(e.getMessage())||
                    DownloadRetryPolicy.http(((PhoneApi.HttpError)e).status,e.getMessage(),true))&&++attempts<DownloadRetryPolicy.ATTEMPTS;
                if(!retry)throw e;
                // Rescan after an ambiguous response. Verified PC corrections are reusable.
                int seconds=DownloadRetryPolicy.backoffSeconds(outage?++outages:attempts);
                Snapshot s=snapshot;publish(true,"Pronunciation check waiting for PC; retry in "+seconds+"s",s.done,s.total);
                retrySleep(api,location,seconds*1000L,outages>8);
            }
        }
        return false;
    }
    private void runDownload(PhoneApi api,JSONObject plan,String id,String scope,String book,String location,boolean automatic,boolean queued,boolean recovering){
        int done=0;String token="",result="Download paused";long lastUpdate=0;boolean background=false;
        try{
            // A saved request must still match the same plan/render after a restart.
            JSONObject fresh=readPlan(api,id,automatic);
            if(!automatic&&(!scope.equals(fresh.optString("renderScope"))||fresh.optInt("count")!=plan.getInt("count")||fresh.optInt("start")!=range.start||fresh.optInt("end")!=range.end))throw new Exception("Book or voice changed. Choose the download again.");
            scope=fresh.getString("renderScope");jobScope=scope;if(!StoredAudio.validScope(scope))throw new Exception("Invalid download identity.");
            range=new DownloadRange(fresh.getInt("start"),fresh.getInt("end"),fresh.getInt("count"));
            background=range.start==0&&range.end==fresh.getInt("count");jobWhole=background;publish(true,"Preparing download...",0,range.total());
            JSONObject savedRequest=PhoneApi.data("host",api.cacheHost,"location",location,"book",book,"label",title,"plan",fresh);
            getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString("last",savedRequest.toString()).apply();
            // After the canonical plan is known, keep the exact rendered voice
            // and range for a standalone job. Main-thread ordering prevents
            // a worker from rewriting recovery state after a manual Pause.
            final JSONObject canonical=fresh;
            main.post(()->{if(!cancelled&&!destroyed&&snapshot.running&&jobDoc.equals(id)&&jobLocation.equals(location))DownloadRecovery.remember(this,api,location,book,title,canonical,false,queued);});
            if(api.cache.complete(api.cacheHost,id,scope,range.start,range.end)){
                done=range.total();result="Download complete";getSharedPreferences(PREFS,MODE_PRIVATE).edit().remove("last").apply();return;
            }
            if(!api.cache.remember(api.cacheHost,id,book,fresh,true))throw new Exception("Not enough storage for book information.");
            JSONObject chapters=retryMetadata(api,"chapters",()->api.get("/v1/chapters/"+id));
            if(!api.cache.rememberChapters(api.cacheHost,id,chapters,true))throw new Exception("Could not save chapter information.");
            // Normal re-downloads must not silently reuse the pre-fix PC clips.
            // Prepare corrected PC overlays only for missing affected sentences;
            // current phone playback and existing saved audio remain untouched.
            if(!prepareDownloadPronunciation(api,id,location,scope,fresh.getInt("count"))){result="Download paused; saved sentences retained";return;}
            publish(true,"Preparing download...",0,range.total());
            for(int n=range.start;n<range.end;n++){
                if(cancelled||destroyed||api.cache.offline())break;
                if(!location.equals(api.cache.selectedLocation()))throw new Exception("Storage destination changed.");
                if(api.cache.read(api.cacheHost,id,scope,n)==null){
                    if(!api.cache.canFetch(api.cacheHost,id,scope,n))throw new Exception("Storage limit reached. Increase the limit and resume.");
                    boolean saved=false;
                    int attempts=DownloadRetryPolicy.ATTEMPTS,ordinaryFailures=0,outages=0,renewals=0,exportRestarts=0;
                    while(!cancelled&&!destroyed&&!api.cache.offline()){
                        if(!location.equals(api.cache.selectedLocation()))throw new Exception("Storage destination changed.");
                        try{
                            if(token.isEmpty())token=background?waitForBackground(api,id,scope,done):waitForSession(api,id,scope,n);
                            if(cancelled||destroyed||api.cache.offline()||token.isEmpty())break;
                            if(background&&!waitForRendered(api,token,n,done))break;
                            if(background)api.backgroundSegment(token,n,id,scope);else api.downloadSegment(token,n,id,scope);
                            saved=true;break;
                        }catch(PhoneApi.HttpError e){
                            if(DownloadRetryPolicy.keepWaiting(cancelled||destroyed,api.cache.offline(),location.equals(api.cache.selectedLocation()),DownloadRetryPolicy.waitForPc(e.status,e.getMessage()))){
                                awaitPc(api,location,done,++outages,"HTTP "+e.status);continue;
                            }
                            if(DownloadRetryPolicy.renewBackground(e.status,!token.isEmpty())&&DownloadRetryPolicy.retry(renewals++,attempts,cancelled||destroyed,api.cache.offline(),true)){
                                token="";diagnostic("Reconnecting transfer: HTTP "+e.status);publish(true,"Reconnecting to PC render",done,range.total());retrySleep(api,location,3000,false);continue;
                            }
                            if(background&&DownloadRetryPolicy.restartInterruptedExport(e.status,e.getMessage())&&exportRestarts++<3){
                                token="";diagnostic("Restarting interrupted PC export");publish(true,"Resuming interrupted PC render",done,range.total());retrySleep(api,location,5000,false);continue;
                            }
                            if(!background&&(e.status==404||e.status==409||e.status==410))throw new Exception("Download interrupted by playback or PC restart. Resume when ready.");
                            boolean recoverable=DownloadRetryPolicy.http(e.status,e.getMessage(),background&&e.status==409);
                            if(DownloadRetryPolicy.retry(ordinaryFailures++,attempts,cancelled||destroyed,api.cache.offline(),recoverable)){
                                diagnostic("Segment retry "+(ordinaryFailures+1)+"/"+attempts+": HTTP "+e.status);publish(true,"Retrying PC download",done,range.total());retrySleep(api,location,3000,false);continue;
                            }throw e;
                        }catch(java.io.IOException e){
                            if(!DownloadRetryPolicy.keepWaiting(cancelled||destroyed,api.cache.offline(),location.equals(api.cache.selectedLocation()),DownloadRetryPolicy.network(e)))throw e;
                            awaitPc(api,location,done,++outages,failureLabel(e));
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
        }catch(Exception e){
            diagnostic((cancelled||destroyed?"Interrupted by pause":"Download stopped")+": "+failureLabel(e)+" at "+done+"/"+range.total());
            result=cancelled?"Download paused; saved sentences retained":
                e instanceof java.io.IOException&&!(e instanceof PhoneApi.HttpError)&&DownloadRetryPolicy.network((java.io.IOException)e)?
                    "PC connection lost; saved sentences retained":(e.getMessage()==null?"Download interrupted; saved sentences retained":e.getMessage());
        }
        finally{
            if(!token.isEmpty())try{api.closeDownload(token,background);}catch(Exception e){diagnostic("Transfer close not confirmed: "+failureLabel(e));}
            if(done==range.total()&&"Download complete".equals(result)&&location.equals(api.cache.selectedLocation()))
                api.cache.libraryStatus(api.cacheHost,id);
            final int completed=done,total=range.total();final String finalResult=result;final boolean whole=background;
            main.post(()->finishJob(api,id,location,completed,total,finalResult,whole,completed==total&&"Download complete".equals(finalResult)));
        }
    }
    private void finishJob(PhoneApi api,String id,String location,int completed,int total,String result,boolean whole,boolean success){
        if(destroyed)return;
        DownloadQueueStore queue=new DownloadQueueStore(this,api.cacheHost,location);
        if(success)diagnostic((jobRefresh?"Refresh completed ":"Completed ")+completed+"/"+total+" sentences");
        if(success&&whole&&!queue.remove(id)){queue.pause();result=(jobRefresh?"Refresh":"Download")+" complete; could not update the queue";diagnostic("Could not persist completed queue item");}
        else if(DownloadQueue.shouldAdvance(success,cancelled,queue.paused())&&!api.cache.offline()&&location.equals(api.cache.selectedLocation())){
            DownloadQueue.Item next=queue.next();
            if(next!=null)try{diagnostic("Queue advancing to next book");beginQueued(api,location,next,false);return;}
            catch(Exception e){diagnostic("Queue handoff failed: "+failureLabel(e));result="Queue paused; could not start next book";}
        }
        if(!success||cancelled||!queue.items().isEmpty()){queue.pause();diagnostic(jobRefresh?"Queue paused; corrections retained":"Queue paused; saved sentences retained");}
        if(offlinePause){
            // A transfer can finish while the mode confirmation is being
            // processed. Never requeue the completed standalone job.
            if(success&&(!DownloadRecovery.offlineQueued(this)||queue.items().isEmpty()))DownloadRecovery.clearOffline(this);
            else result="Paused for Offline mode - resumes online";
        }
        DownloadRecovery.clear(this);publish(false,result,completed,total);stopForeground(false);stopSelf();
    }
    private void diagnostic(String message){DiagnosticEvents.record(this,"Download: "+message);}
    private static String failureLabel(Exception e){
        if(e instanceof PhoneApi.HttpError){
            PhoneApi.HttpError h=(PhoneApi.HttpError)e;
            String detail=h.getMessage(),reason=DownloadRetryPolicy.PREPARING.equals(detail)?" (book preparing)":
                "OpenReader background rendering made no progress for 10 minutes. Resume the download.".equals(detail)?" (PC render stalled)":
                "Chapter audio export made no progress for 15 minutes. Resume the download.".equals(detail)?" (PC chapter export stalled)":"";
            return "HTTP "+h.status+reason;
        }
        // Fixed local messages only; raw exception messages can contain an address or book data.
        String message=e.getMessage();
        if("Storage limit reached. Increase the limit and resume.".equals(message)||"Saved audio storage is full or unavailable.".equals(message)||"Not enough storage for book information.".equals(message))return "Storage limit";
        if("Could not save this sentence. Check phone storage and retry.".equals(message)||"Could not save chapter information.".equals(message))return "Could not save locally";
        if("Book or voice changed. Choose the download again.".equals(message)||"The PC returned a different render identity. Choose the download again.".equals(message))return "Render identity changed";
        if("Download interrupted by playback or PC restart. Resume when ready.".equals(message))return "Session interrupted";
        return e.getClass().getSimpleName();
    }
    private JSONObject readPlan(PhoneApi api,String id,boolean automatic)throws Exception{
        return retryMetadata(api,"reading plan",()->api.post("/v1/phone/download-plan",PhoneApi.data("documentId",id,"start",automatic?JSONObject.NULL:range.start,"end",automatic?JSONObject.NULL:range.end)));
    }
    private JSONObject retryMetadata(PhoneApi api,String stage,Callable<JSONObject> request)throws Exception{
        int ordinary=0,outages=0;final String location=jobLocation;
        while(!cancelled&&!destroyed&&!api.cache.offline()&&location.equals(api.cache.selectedLocation())){
            try{return request.call();}
            catch(PhoneApi.HttpError e){
                if(DownloadRetryPolicy.keepWaiting(cancelled||destroyed,api.cache.offline(),location.equals(api.cache.selectedLocation()),DownloadRetryPolicy.waitForPc(e.status,e.getMessage()))){
                    awaitPc(api,location,0,++outages,"HTTP "+e.status);continue;
                }
                if(!DownloadRetryPolicy.retry(ordinary++,DownloadRetryPolicy.ATTEMPTS,cancelled||destroyed,api.cache.offline(),DownloadRetryPolicy.http(e.status,e.getMessage(),true)))throw e;
                diagnostic("Retry "+stage+" "+(ordinary+1)+"/"+DownloadRetryPolicy.ATTEMPTS+": HTTP "+e.status);
            }catch(java.io.IOException e){
                if(DownloadRetryPolicy.keepWaiting(cancelled||destroyed,api.cache.offline(),location.equals(api.cache.selectedLocation()),DownloadRetryPolicy.network(e))){
                    awaitPc(api,location,0,++outages,failureLabel(e));continue;
                }
                if(!DownloadRetryPolicy.retry(ordinary++,DownloadRetryPolicy.ATTEMPTS,cancelled||destroyed,api.cache.offline(),!(e instanceof javax.net.ssl.SSLException)))throw e;
                diagnostic("Retry "+stage+" "+(ordinary+1)+"/"+DownloadRetryPolicy.ATTEMPTS+": "+failureLabel(e));
            }
            publish(true,"Preparing PC download / "+stage,0,range.total());retrySleep(api,location,5000,false);
        }
        throw new Exception("Download paused");
    }
    private void awaitPc(PhoneApi api,String location,int done,int failures,String reason)throws InterruptedException{
        int seconds=DownloadRetryPolicy.backoffSeconds(failures);
        diagnostic("PC unavailable: "+reason+"; retry in "+seconds+"s");
        publish(true,"Waiting for PC connection - retry in "+seconds+"s",done,range.total());
        // Metadata GETs and segment relays are normally passive/validated
        // reads. Only the live queue can send explicit demand on an outage.
        if(DownloadRetryPolicy.requestDesktopRecovery(reason,cancelled||destroyed,api.cache.offline(),
            location.equals(api.cache.selectedLocation())))api.requestDesktopRecovery();

        // After sustained outages allow Android to sleep between the slower
        // attempts rather than holding the processor awake indefinitely.
        retrySleep(api,location,seconds*1000L,failures>8);
    }
    private void retrySleep(PhoneApi api,String location,long millis,boolean conserveBattery)throws InterruptedException{
        if(conserveBattery)releaseWaitWake();
        try{
            long deadline=SystemClock.elapsedRealtime()+millis;
            while(!cancelled&&!destroyed&&!api.cache.offline()&&location.equals(api.cache.selectedLocation())){
                long remaining=deadline-SystemClock.elapsedRealtime();if(remaining<=0)break;
                Thread.sleep(Math.min(remaining,500L));
            }
        }finally{if(conserveBattery&&!cancelled&&!destroyed&&!api.cache.offline())restoreWaitWake();}
    }
    private synchronized void releaseWaitWake(){if(wake!=null&&wake.isHeld())wake.release();}
    private synchronized void restoreWaitWake(){if(!destroyed&&!cancelled&&wake!=null&&!wake.isHeld())wake.acquire(12L*60*60*1000);}
    private String waitForBackground(PhoneApi api,String id,String scope,int done)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+300000;
        while(!cancelled&&!destroyed&&!api.cache.offline()){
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
        while(!cancelled&&!destroyed&&!api.cache.offline()){
            JSONObject r=api.post("/v1/phone/background-ready",PhoneApi.data("token",token,"ordinal",ordinal));
            if(r.optBoolean("ready"))return true;
            publish(true,r.optBoolean("queued")?"Waiting in PC render queue":"PC rendered "+r.optInt("rendered",0)+"/"+range.total()+"; saving when ready",done,range.total());
            Thread.sleep(2000);
        }
        return false;
    }
    private String waitForSession(PhoneApi api,String id,String scope,int start)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+300000;
        while(!cancelled&&!destroyed&&!api.cache.offline()){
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
        Snapshot s=new Snapshot(running,title,status,done,total,jobDoc,jobHost,jobLocation,jobScope,jobBook,jobWhole,jobRefresh);snapshot=s;
        if(notifications!=null)notifications.notify(NOTICE,notification(s));
    }
    private Notification notification(Snapshot s){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content=PendingIntent.getActivity(this,732,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(s.title).setContentText(s.status+(s.total>0?" ("+s.percent()+", "+s.done+"/"+s.total+")":"")).setStyle(new Notification.BigTextStyle().bigText(s.status+(s.total>0?" ("+s.percent()+", "+s.done+" of "+s.total+" sentences)":""))).setContentIntent(content).setOnlyAlertOnce(true).setOngoing(s.running);
        if(s.running){
            PendingIntent cancel=PendingIntent.getService(this,733,new Intent(this,PhoneDownloadService.class).setAction(CANCEL),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            b.setProgress(Math.max(1,s.total),s.done,s.total<=0).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Pause",cancel).build());
        }else b.setAutoCancel(true);
        return b.build();
    }
    @Override public void onDestroy(){destroyed=true;cancelled=true;worker.shutdownNow();releaseWaitWake();Snapshot s=snapshot;if(s.running)snapshot=new Snapshot(false,s.title,s.refresh?"Refresh paused; corrections retained":"Download paused; saved sentences retained",s.done,s.total,s.doc,s.host,s.location,s.scope,s.book,s.whole,s.refresh);super.onDestroy();}
}
