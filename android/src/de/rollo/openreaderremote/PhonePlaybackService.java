package de.rollo.openreaderremote;
import android.app.*;
import android.content.*;
import android.media.*;
import android.media.audiofx.LoudnessEnhancer;
import android.widget.Toast;
import android.media.session.*;
import android.os.*;
import android.net.Uri;
import android.net.wifi.WifiManager;
import java.util.concurrent.*;
import java.util.ArrayList;
import java.util.TreeMap;
import org.json.*;

public class PhonePlaybackService extends Service {
    static final String START="start",PLAY="play",PAUSE="pause",STOP="stop",RELEASE_VOICE="release-voice",PREPARE_UPDATE="prepare-update",NEXT="next",PREVIOUS="previous",SEEK="seek",SPEED="speed",BOOST="boost";
    static final String AUDIO_PREFS="phone_audio",BOOST_DB="boost_db";static final int DEFAULT_BOOST_DB=12, MAX_BOOST_DB=18;
    static final String CHANNEL="openreader_phone_audio";static final int NOTIFY=731;
    static volatile Snapshot snapshot=new Snapshot("","",0,0,1f,"Idle",false,false,false);
    private static PhonePlaybackService instance;
    private static boolean playerVisible;
    private FloatingReader floating;
    private final ReaderScreenPolicy.Timer sleepGate=new ReaderScreenPolicy.Timer();
    static boolean sleepEnabled(){PhonePlaybackService s=instance;return s!=null&&s.sleepGate.enabled();}
    static String sleepLabel(){
        PhonePlaybackService s=instance;
        int n=s==null?0:s.sleepGate.remaining(SystemClock.elapsedRealtime());
        return n>0?"Zzz "+n+"m":"Zzz";
    }
    static boolean toggleSleep(){
        PhonePlaybackService s=instance;if(s==null||!ReaderScreenPolicy.canToggleSleep(!s.doc.isEmpty(),s.finished,s.releasingVoice,s.sleepGate.enabled()))return false;
        if(s.sleepGate.cancel()){
            if(!s.active){s.resumeWhenSaved=false;s.status=s.pausedStatus();}
        }else{
            s.sleepGate.start(SystemClock.elapsedRealtime(),ReaderScreenSettings.minutes(s),s.screenBlocked());
            if(!s.active&&!s.resumeWhenSaved&&!s.resumeGate.isWaiting())s.sleepGate.suspend();
        }
        s.applySpeed();s.publish();return true;
    }
    static void sleepSettingsChanged(int minutes){
        PhonePlaybackService s=instance;
        if(s!=null){s.sleepGate.duration(SystemClock.elapsedRealtime(),minutes,s.screenBlocked());s.applySpeed();s.publish();}
    }
    static void screenModeChanged(){PhonePlaybackService s=instance;if(s!=null){if(s.floating!=null)s.floating.configurationChanged();s.screenStateChanged(false);}}
    private boolean screenBlocked(){
        PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        KeyguardManager keyguard=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        return ReaderScreenPolicy.blocked(power.isInteractive(),keyguard.isKeyguardLocked());
    }
    private void screenStateChanged(boolean screenOff){
        if(!sleepGate.enabled())return;
        boolean blocked=screenOff||screenBlocked();
        int action=sleepGate.update(SystemClock.elapsedRealtime(),blocked,active||resumeWhenSaved||resumeGate.isWaiting());
        if(action==ReaderScreenPolicy.PAUSE){
            diagnostic("Sleep timer expired: paused until unlock");
            if(active)pauseSession(false);
            else {resumeGate.cancel();resumeWhenSaved=false;abandonFocus();status=pausedStatus();publish();}
        }else if(action==ReaderScreenPolicy.RESUME){
            diagnostic("Screen unlocked: restarted sleep timer and resumed playback");
            resumeSession();
        }
    }
    private final BroadcastReceiver screenEvents=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
        screenStateChanged(Intent.ACTION_SCREEN_OFF.equals(i.getAction()));
    }};
    static boolean floatingEnabled(){return instance!=null&&instance.floating!=null&&instance.floating.enabled();}
    static boolean showFloating(){
        PhonePlaybackService s=instance;
        if(s==null||s.doc.isEmpty()||s.finished||s.releasingVoice)return false;
        if(s.floating==null)s.floating=new FloatingReader(s);
        s.floating.updateSource(s.api,snapshot);
        return s.floating.show(playerVisible);
    }
    static void hideFloating(){PhonePlaybackService s=instance;if(s!=null&&s.floating!=null)s.floating.hide();}
    static void playerVisible(boolean value){playerVisible=value;PhonePlaybackService s=instance;if(s!=null&&s.floating!=null)s.floating.foreground(value);}
    @Override public void onConfigurationChanged(android.content.res.Configuration config){super.onConfigurationChanged(config);if(floating!=null)floating.configurationChanged();}
    private final TreeMap<Integer,WordTiming> wordTimings=new TreeMap<>();
    // Both the Activity UI and Service run on the main looper. Read actual decoder
    // media position, which already incorporates any selected playback speed.
    // Activity and service share the main looper. Close the old session before
    // the silent cursor can advance; no decoder or audio focus remains active.
    static boolean stopForRsvp(String document){
        PhonePlaybackService s=instance;
        if(s==null||s.doc.isEmpty())return true;
        if(!document.equals(s.doc)||s.releasingVoice)return false;
        s.stopAll();return true;
    }
    static boolean canSwitchMode(){return instance==null||!instance.releasingVoice;}
    static boolean switchMode(boolean explicitOffline){
        PhonePlaybackService s=instance;if(s==null||s.doc.isEmpty()||s.api==null)return true;
        if(s.releasingVoice)return false;
        return s.changeTransport(explicitOffline);
    }
    private boolean changeTransport(boolean explicitOffline){
        boolean hasRender=StoredAudio.validScope(renderScope);
        PlaybackModeHandoff handoff=PlaybackModeHandoff.choose(explicitOffline,active,pausedPlayer,hasRender,resumeWhenSaved);
        final PhoneApi previous=api, next;
        try{next=new PhoneApi(this,previous.base,previous.key,handoff.localTransport);}catch(Exception e){return false;}
        if(hasRender)previous.savePosition(doc,renderScope,ordinal);
        api=next;previous.retire();localFallback=handoff.deferredOnline;pcUnavailable=false;
        // The current decoder, ready decoder, buffer, word timing, playback
        // speed and focus remain exactly as they were. Only PC I/O is retired.
        token="";ticking=false;reconnecting=false;retryConnectAt=0;offlineMissing=-1;nextLoadAt=0;
        cancelDownload();++skipEpoch;skipLoading=false;skipAskedAt=0;skipRetryAt=0;
        savingPause=false;resumeWhenSaved=false;
        diagnostic(explicitOffline?"Offline mode enabled during playback":"Offline mode disabled during playback");
        if(handoff.restartPending){begin(ordinal);return true;}
        if(active){status=playing?playingStatus():"Opening saved audio...";publish();pumpAudio(SystemClock.elapsedRealtime());}
        else {status=pausedStatus();publish();if(handoff.resumeRequested)resumeSession();}
        return true;
    }
    static WordTiming.Frame wordFrame(String document,int ordinal){
        if(Looper.myLooper()!=Looper.getMainLooper())return null;
        PhonePlaybackService s=instance;if(s==null||!document.equals(s.doc)||s.ordinal!=ordinal||s.player==null||(!s.playing&&!s.pausedPlayer))return null;
        WordTiming timing=s.wordTimings.get(ordinal);if(timing==null)return null;
        try{return new WordTiming.Frame(timing,timing.at(Math.max(0,s.player.getCurrentPosition())));}catch(Exception e){return null;}
    }
    static final class Snapshot {
        final String doc,title,status,voice,scope;final int ordinal,count;final float speed;final boolean playing,active,interrupted,finished;
        Snapshot(String d,String t,int o,int c,float sp,String s,boolean p,boolean a,boolean interrupted){this(d,t,o,c,sp,s,p,a,interrupted,"","",false);}
        Snapshot(String d,String t,int o,int c,float sp,String s,boolean p,boolean a,boolean interrupted,String voice,String scope,boolean finished){doc=d;title=t;ordinal=o;count=c;speed=sp;status=s;playing=p;active=a;this.interrupted=interrupted;this.voice=voice;this.scope=scope;this.finished=finished;}
    }
    static final class VoiceRelease {
        final String request;final int ordinal;final boolean wasActive;
        VoiceRelease(String request,int ordinal,boolean wasActive){this.request=request;this.ordinal=ordinal;this.wasActive=wasActive;}
    }
    static volatile VoiceRelease voiceRelease;
    private boolean releasingVoice;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService network=Executors.newSingleThreadExecutor(),localControl=Executors.newSingleThreadExecutor(),segmentLoader=Executors.newFixedThreadPool(2);
    private final ExecutorService skipLoader=Executors.newSingleThreadExecutor();
    private final AutoSkipRules.Window skipWindow=new AutoSkipRules.Window();
    private SkipRuleStore skipStore;private ArrayList<String> skipRules=new ArrayList<>();
    private boolean skipLoading;private int skipWideCenter=-1;private long skipEpoch,skipAskedAt,skipRetryAt;
    private final SharedPreferences.OnSharedPreferenceChangeListener skipChanged=(prefs,key)->{
        skipRules=skipStore.active();skipRetryAt=0;skipWideCenter=-1;
        if(this.active)pumpAudio(SystemClock.elapsedRealtime());
    };
    private volatile PhoneApi api;private String playbackLocation="";private String doc="",title="",voice="",token="",status="Idle",renderScope="";private boolean finished,localFallback,pcUnavailable;private int offlineMissing=-1;
    private long lastTick,retryConnectAt,nextLoadAt,watchTime,watchProgress,watchTick,waitingSince;private int watchPosition=-1;private boolean watchScreen,watchIdle,watchExempt,watchPowerKnown;private MediaPlayer watchedPlayer;private boolean reconnecting;private int loading=-1,readyOrdinal=-1,audioSessionId;private MediaPlayer readyNext;private int ordinal=0,count=0,run=0;private float speed=1f;private boolean active,playing,ticking,foreground,pausedPlayer,pausedRefreshParked,savingPause,resumeWhenSaved;
    private PowerManager.WakeLock playbackWake;private WifiManager.WifiLock playbackWifi;private MediaPlayer player;private LoudnessEnhancer enhancer;private boolean boostUnavailable;private MediaSession session;private AudioManager audio;
    private final AudioResumeGate resumeGate=new AudioResumeGate();
    private final SegmentLookahead lookahead=new SegmentLookahead();
    private long loadEpoch,prepareEpoch,loadSince,prepareSince;
    private Future<?> downloadJob;
    private MediaPlayer preparingPlayer;
    private int preparingOrdinal=-1;
    private static final long DOWNLOAD_DEADLINE=48000,PREPARE_DEADLINE=10000;
    private void cancelDownload(){
        ++loadEpoch;loading=-1;loadSince=0;
        if(downloadJob!=null){downloadJob.cancel(true);downloadJob=null;}
    }
    private void cancelPrepare(){
        ++prepareEpoch;preparingOrdinal=-1;prepareSince=0;
        if(preparingPlayer!=null){try{preparingPlayer.release();}catch(Exception ignored){}preparingPlayer=null;}
    }
    private void clearReady(){
        if(readyNext!=null){try{readyNext.release();}catch(Exception ignored){}readyNext=null;}
        readyOrdinal=-1;
    }
    private void ensureAudio(long now){
        if(!active)return;
        if(loading>=0&&now-loadSince>=DOWNLOAD_DEADLINE){
            diagnostic("Segment download timed out; reconnecting");cancelDownload();
            token="";ticking=false;retryConnectAt=now+1000;nextLoadAt=now+1000;
            if(player==null){status="Reconnecting to PC...";publish();}
        }
        if(preparingPlayer!=null&&now-prepareSince>=PREPARE_DEADLINE){
            diagnostic("Media decoder preparation timed out; retrying same segment");
            if(api.offline){fail(run,"Saved audio decoder timed out. Retry playback or switch online.");return;}
            final int bad=preparingOrdinal;final String id=doc,scope=renderScope;final PhoneApi a=api;
            segmentLoader.submit(()->a.invalidate(id,scope,bad));
            lookahead.remove(preparingOrdinal);cancelPrepare();nextLoadAt=now+1500;
        }
        pumpAudio(now);
    }
    private AudioFocusRequest focusRequest;
    private final AudioManager.OnAudioFocusChangeListener focus=change->main.post(()->focusChanged(change));
    private void focusChanged(int change){
        if(change==AudioManager.AUDIOFOCUS_GAIN){
            if(resumeGate.consumeGain()){diagnostic("Temporary audio interruption ended; auto resume");resumeSession();}
        }else if(change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT||change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK){
            if(resumeGate.waitForGain(active)){diagnostic("Temporary audio interruption");pauseSession(true);}
        }else if(change==AudioManager.AUDIOFOCUS_LOSS){
            if(active||resumeGate.isWaiting()||sleepGate.waiting()){diagnostic("Audio focus lost permanently; manual resume");pauseSession();}
        }
    }
    private int requestFocus(){return audio.requestAudioFocus(focusRequest);}
    private void abandonFocus(){audio.abandonAudioFocusRequest(focusRequest);}
    private String pausedStatus(){return !finished&&sleepGate.waiting()?"Sleep timer ended - unlock to resume":PlaybackCompletion.pausedStatus(finished,resumeGate.isWaiting());}
    private final BroadcastReceiver noisy=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())&&(active||resumeGate.isWaiting()||sleepGate.waiting()))pauseSession();}};
    private final Runnable expirePause=()->{if(pausedPlayer)parkConnection();};
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(sleepGate.enabled())screenStateChanged(false);
        if(active){
            long now=SystemClock.elapsedRealtime();
            inspectPlayback(now);
            if(active){
                if(!token.isEmpty()&&!ticking&&now-lastTick>=2500){lastTick=now;heartbeat();}
                ensureAudio(now);
                if(!api.offline&&token.isEmpty()&&!reconnecting&&now>=retryConnectAt)reconnectCurrent();
            }
        }else{watchTime=0;watchTick=0;waitingSince=0;watchedPlayer=null;watchPowerKnown=false;}
        main.postDelayed(this,350);
    }};
    private void diagnostic(String event){
        // Fixed event descriptions only. Never log book text, server address or pairing keys.
        DiagnosticEvents.record(this,event);
    }
    private void inspectPlayback(long now){
        if(watchTick!=0&&now-watchTick>4000)diagnostic("Service timer stopped for "+((now-watchTick)/1000)+"s");
        watchTick=now;
        if(watchTime!=0&&now-watchTime<1000)return;
        watchTime=now;PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        boolean screen=power.isInteractive(),idle=power.isDeviceIdleMode(),exempt=power.isIgnoringBatteryOptimizations(getPackageName());
        if(!watchPowerKnown||screen!=watchScreen||idle!=watchIdle||exempt!=watchExempt){
            watchPowerKnown=true;watchScreen=screen;watchIdle=idle;watchExempt=exempt;
            diagnostic("Screen="+(screen?"on":"off")+" idle="+idle+" batteryExempt="+exempt+" CPUlock="+(playbackWake!=null&&playbackWake.isHeld()));
        }
        MediaPlayer p=player;
        if(p==null||!playing){
            watchedPlayer=null;
            if(waitingSince==0)waitingSince=now;
            else if(now-waitingSince>=10000){
                diagnostic("No playing audio for 10s; "+(preparingPlayer!=null?"decoder preparation":reconnecting?"reconnecting":token.isEmpty()?"no connection":loading>=0?"downloading segment":"waiting for request")+"; buffered="+lookahead.size());
                waitingSince=now;
            }
            return;
        }
        waitingSince=0;
        try{
            int pos=p.getCurrentPosition();
            if(p!=watchedPlayer||pos!=watchPosition){watchedPlayer=p;watchPosition=pos;watchProgress=now;return;}
            if(now-watchProgress<6000)return;
            watchProgress=now;
            boolean running=p.isPlaying();int duration=p.getDuration();
            if(!running&&duration>0&&pos>=duration-100){
                diagnostic("Recovered missed segment completion");
                advanceSegment(run,api,ordinal,p);return;
            }
            diagnostic("Decoder stalled; restarting at same audio position");
            if(running)p.pause();
            p.start();applySpeed();status=playingStatus();publish();
        }catch(Exception e){diagnostic("Decoder recovery failed: "+e.getClass().getSimpleName());}
    }
    @Override public void onCreate(){super.onCreate();instance=this;skipStore=new SkipRuleStore(this);skipRules=skipStore.active();skipStore.prefs.registerOnSharedPreferenceChangeListener(skipChanged);diagnostic("Playback service created");audio=(AudioManager)getSystemService(AUDIO_SERVICE);focusRequest=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(focus,main).build();NotificationManager n=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);n.createNotificationChannel(new NotificationChannel(CHANNEL,"OpenReader phone playback",NotificationManager.IMPORTANCE_LOW));registerReceiver(noisy,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));IntentFilter screenFilter=new IntentFilter();screenFilter.addAction(Intent.ACTION_SCREEN_OFF);screenFilter.addAction(Intent.ACTION_SCREEN_ON);screenFilter.addAction(Intent.ACTION_USER_PRESENT);registerReceiver(screenEvents,screenFilter);session=new MediaSession(this,"OpenReader phone");session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);session.setCallback(new MediaSession.Callback(){public void onPlay(){resumeSession();}public void onPause(){pauseSession();}public void onSkipToNext(){skip(1);}public void onSkipToPrevious(){skip(-1);}public void onStop(){stopAll();}});session.setActive(true);main.post(tick);}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent i,int flags,int startId){if(i==null)return START_NOT_STICKY;String action=i.getAction();
        if(PREPARE_UPDATE.equals(action)){prepareForUpdate(i.getLongExtra("targetVersion",0),i.getParcelableExtra("result"));return START_NOT_STICKY;}
        if(RELEASE_VOICE.equals(action)){releaseForVoice(i.getStringExtra("request"),i.getStringExtra("doc"));return START_NOT_STICKY;}
        if(releasingVoice)return START_NOT_STICKY;
        if(START.equals(action)){
        try{boolean explicit=PhoneCache.get(this).offline(),preferSaved=!explicit&&i.getBooleanExtra("preferSaved",false);PhoneApi nextApi=new PhoneApi(this,i.getStringExtra("base"),i.getStringExtra("key"),explicit||preferSaved);String id=i.getStringExtra("doc");if(id==null||!id.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Choose a book first");
            // Cancel old playback using its original API before changing credentials.
            if(active||pausedPlayer)saveAndClose();resetSkipWindow();api=nextApi;localFallback=preferSaved;pcUnavailable=preferSaved&&i.getBooleanExtra("pcUnavailable",false);doc=id;voice="";finished=false;title=i.getStringExtra("title");if(title==null)title="Current book";ordinal=i.getIntExtra("ordinal",0);count=i.getIntExtra("count",0);speed=clamp(i.getFloatExtra("speed",1f));if(sleepGate.enabled())sleepGate.restart(SystemClock.elapsedRealtime(),screenBlocked());begin(ordinal);
        }catch(Exception e){status=message(e);publish();if(foreground)stopForeground(true);stopSelf();}
    }else if(PLAY.equals(action))resumeSession();else if(PAUSE.equals(action))pauseSession();else if(STOP.equals(action))stopAll();else if(NEXT.equals(action))skip(1);else if(PREVIOUS.equals(action))skip(-1);else if(SEEK.equals(action))seek(i.getIntExtra("ordinal",ordinal));else if(SPEED.equals(action)){speed=clamp(i.getFloatExtra("speed",speed));applySpeed();publish();}else if(BOOST.equals(action)){applyBoost();}return START_NOT_STICKY;}
    private static float clamp(float s){return Math.max(0.5f,Math.min(3f,s));}
    private String message(Exception e){return PhoneApi.playbackFailure(e,PhoneCache.get(this).offline());}
    private int position(){try{return player==null?0:Math.max(0,player.getCurrentPosition());}catch(Exception e){return 0;}}
    private void releaseCurrent(){playing=false;if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    private void releasePlayer(){releaseCurrent();clearReady();cancelDownload();cancelPrepare();lookahead.clear();wordTimings.clear();releaseBoost();boostUnavailable=false;}
    private void releaseBoost(){if(enhancer!=null){try{enhancer.release();}catch(Exception ignored){}enhancer=null;}}
    private void applyBoost(){
        if(player==null)return;
        int db=Math.max(0,Math.min(MAX_BOOST_DB,getSharedPreferences(AUDIO_PREFS,MODE_PRIVATE).getInt(BOOST_DB,DEFAULT_BOOST_DB)));
        if(db==0){releaseBoost();boostUnavailable=false;return;}
        if(boostUnavailable)return;
        try{
            if(enhancer==null)enhancer=new LoudnessEnhancer(player.getAudioSessionId());
            enhancer.setTargetGain(db*100);
            if(enhancer.setEnabled(true)!=0)throw new IllegalStateException("Effect unavailable");
        }catch(Exception e){releaseBoost();boostUnavailable=true;Toast.makeText(this,"Volume boost unavailable on this audio output",Toast.LENGTH_LONG).show();}
    }
    private float effectiveSpeed(){return ReaderScreenPolicy.playbackSpeed(speed,sleepGate.enabled(),ReaderScreenSettings.slowPlayback(this));}
    private void applySpeed(){if(player!=null&&playing){try{player.setPlaybackParams(new PlaybackParams().setSpeed(effectiveSpeed()).setPitch(1f));}catch(Exception e){status="Speed change not supported by device";}}}
    private void begin(int target){begin(target,true);}
    private void begin(int target,boolean allowFallback){if(api==null||doc.isEmpty())return;finished=false;resumeGate.cancel();diagnostic("Start playback session");nextLoadAt=0;watchedPlayer=null;main.removeCallbacks(expirePause);pausedPlayer=false;savingPause=false;resumeWhenSaved=false;final int generation=++run;final PhoneApi a=api;final String id=doc;final String old=token;playbackLocation=a.cache.selectedLocation();token="";renderScope="";offlineMissing=-1;releasePlayer();audioSessionId=audio.generateAudioSessionId();active=true;ticking=false;reconnecting=true;retryConnectAt=0;ordinal=Math.max(0,Math.min(count>0?count-1:Integer.MAX_VALUE,target));status=a.offline?"Preparing saved audio...":"Preparing PC audio...";publish();ensureForeground();
        if(requestFocus()!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){fail(generation,"Could not obtain audio focus");return;}
        final int start=ordinal;
        final String label=title;final boolean wasFallback=localFallback,wasUnavailable=pcUnavailable;
        (a.offline?localControl:network).submit(()->{try{
            if(!old.isEmpty())safeStop(a,old);
            JSONObject result;PhoneApi chosen=a;boolean fallback=wasFallback,unavailable=wasUnavailable;
            try{result=a.offline?a.cache.info(a.cacheHost,id):a.post("/v1/phone/start",PhoneApi.data("documentId",id,"ordinal",start));}
            catch(Exception e){
                if(!allowFallback||a.offline||!PhoneApi.connectionUnavailable(e))throw e;
                JSONObject saved=a.cache.info(a.cacheHost,id);
                String savedScope=saved.optString("renderScope","");
                if(!OfflineModePolicy.useSaved(false,true,a.cache.read(a.cacheHost,id,savedScope,start)!=null))throw e;
                chosen=new PhoneApi(this,a.base,a.key,true);result=saved;fallback=true;unavailable=true;
            }
            final PhoneApi effective=chosen;final JSONObject r=result;final boolean usingFallback=fallback,usingUnavailable=unavailable;
            String t=effective.offline?"":r.getString("token");if(!effective.offline&&!t.matches("[A-Za-z0-9_-]{32}"))throw new Exception("Invalid phone session");
            int c=r.getInt("count"),o=effective.offline?Math.max(0,Math.min(c-1,start)):r.getInt("ordinal");
            String scope=r.optString("renderScope","");
            if(a==api)effective.rememberBook(id,label,r);
            main.post(()->{if(!PlaybackModeHandoff.acceptResponse(generation,run,a==api,active)){if(!t.isEmpty())closeLateSession(effective,t);return;}
                api=effective;localFallback=usingFallback;pcUnavailable=usingUnavailable;if(usingUnavailable)diagnostic("PC unavailable; playing saved audio");
                reconnecting=false;token=t;renderScope=scope;voice=r.optString("voice",voice);ordinal=o;count=c;lastTick=0;effective.cache.finished(effective.cacheHost,id,scope,false);UpdateCheckpointStore.clearMatching(this,effective.base,id);pumpAudio(SystemClock.elapsedRealtime());});
        }catch(Exception e){main.post(()->{if(a==api)fail(generation,!allowFallback&&PhoneApi.connectionUnavailable(e)?"Saved audio ends here. PC unavailable; resume when connected.":message(e));});}});
    }
    // Auto-skip is decided on the service thread before the decoder starts,
    // independently of whether the reader UI is open. Missing text is fail-open.
    private void resetSkipWindow(){++skipEpoch;skipLoading=false;skipAskedAt=0;skipRetryAt=0;skipWideCenter=-1;skipWindow.clear();}
    private void requestSkipText(int n,long now){
        if(skipLoader.isShutdown()||skipLoading||skipRules.isEmpty()||api==null||n<0||n>=count||now<skipRetryAt)return;
        skipLoading=true;skipAskedAt=now;final boolean wide=skipWindow.needsBlockLookahead(n,count,skipRules);if(wide)skipWideCenter=n;final long generation=++skipEpoch;final PhoneApi a=api;final String id=doc;final int size=count;
        skipLoader.submit(()->{try{
            JSONObject response=a.offline?a.cache.textWindow(a.cacheHost,id,n,wide?0:2,wide?100:20):a.textWindow(id,wide?(int)Math.min((long)size-1,(long)n+20):n);
            if(!id.equals(response.optString("documentId"))||response.optInt("count",-1)!=size)throw new Exception("Text plan changed");
            JSONArray rows=response.getJSONArray("segments");TreeMap<Integer,String> text=new TreeMap<>();
            if(rows.length()>100)throw new Exception("Invalid text window");
            for(int k=0;k<rows.length();k++){
                JSONObject row=rows.getJSONObject(k);int ordinal=row.getInt("ordinal");
                if(ordinal>=0&&ordinal<size&&row.has("text")&&!row.isNull("text"))text.put(ordinal,row.getString("text"));
            }
            if(!text.containsKey(n))throw new Exception("Text unavailable");
            main.post(()->{if(generation!=skipEpoch||!id.equals(doc)||a!=api)return;
                skipLoading=false;skipAskedAt=0;skipRetryAt=0;skipWindow.replace(text);
                if(active)pumpAudio(SystemClock.elapsedRealtime());
            });
        }catch(Exception e){main.post(()->{if(generation!=skipEpoch)return;
            skipLoading=false;skipAskedAt=0;skipRetryAt=SystemClock.elapsedRealtime()+15000;
            diagnostic("Auto-skip text unavailable; playing normally");
            if(active)pumpAudio(SystemClock.elapsedRealtime());
        });}});
    }
    // Return true only if this ordinal can safely be decoded/played now.
    private boolean allowCurrentSentence(long now){
        if(skipRules.isEmpty())return true;
        if(!skipWindow.has(ordinal)){
            if(!api.offline&&token.isEmpty()&&readyNext==null)return false;
            if(now<skipRetryAt)return true;
            requestSkipText(ordinal,now);
            if(skipLoading&&now-skipAskedAt>=3500){
                // Don't let text lookup stall the audiobook. A late successful response can still help.
                skipRetryAt=now+15000;diagnostic("Auto-skip text delayed; playing normally");return true;
            }
            if(!skipLoading)return true;
            return false;
        }
        // A matched opener near the window edge may need one wider lookup
        // before skipping its verified continuation. On failure retain only
        // the original literal-match behavior instead of losing story prose.
        if(skipWindow.needsBlockLookahead(ordinal,count,skipRules)&&now>=skipRetryAt){
            if(skipWideCenter!=ordinal)requestSkipText(ordinal,now);
            if(skipLoading&&now-skipAskedAt<3500)return false;
        }
        int next=skipWindow.skipTo(ordinal,count,skipRules);
        if(next==ordinal)return true;
        if(!api.offline&&token.isEmpty())return false; // wait for the in-flight session/cursor before jumping
        diagnostic("Auto-skip matched "+(next-ordinal)+" sentence(s)");
        if(next>=count){
            // Preserve a valid cursor at the book's end even for a long skipped tail.
            if(count-1-ordinal>SegmentLookahead.AHEAD){begin(count-1);return false;}
            ordinal=count-1;finishBook();return false;
        }
        if(next-ordinal>SegmentLookahead.AHEAD)begin(next);else moveForward(next);
        return false;
    }
    private String playingStatus(){return localFallback&&pcUnavailable?"Playing saved audio (PC unavailable)":api.offline?"Playing saved audio":"Playing on phone";}
    private boolean switchToSaved(PhoneApi failed){
        if(!active||failed!=api||failed.offline||failed.cache.offline()||!StoredAudio.validScope(renderScope))return false;
        try{
            api=new PhoneApi(this,failed.base,failed.key,true);failed.retire();localFallback=true;pcUnavailable=true;token="";ticking=false;reconnecting=false;offlineMissing=-1;
            cancelDownload();resetSkipWindow();nextLoadAt=0;status=player==null?"Opening saved audio...":playingStatus();
            diagnostic("PC connection lost; using saved audio");publish();pumpAudio(SystemClock.elapsedRealtime());return true;
        }catch(Exception ignored){return false;}
    }
    private void savedGap(){
        api.savePosition(doc,renderScope,ordinal);
        if(OfflineModePolicy.tryPcAtGap(localFallback,api.cache.offline())){
            try{PhoneApi old=api;api=new PhoneApi(this,old.base,old.key,false);old.retire();localFallback=false;pcUnavailable=false;begin(ordinal,false);return;}catch(Exception ignored){}
        }
        fail(run,"Saved audio ends here. Switch to online mode to continue.");
    }
    // Keep four upcoming numbered MP3s in RAM; prepare no more than one decoder ahead.
    private void reservePlaybackWindow(){
        PhoneApi a=api;
        PlaybackRefreshGuard.INSTANCE.window(a==null?"":a.cacheHost,playbackLocation,doc,renderScope,ordinal,a!=null&&!doc.isEmpty()&&PlaybackRefreshGuard.held(active,pausedPlayer,pausedRefreshParked));
    }
    private void pumpAudio(long now){
        reservePlaybackWindow();
        if(!active||api.offline&&reconnecting)return;
        lookahead.prune(ordinal);wordTimings.headMap(ordinal,false).clear();wordTimings.tailMap(ordinal+SegmentLookahead.AHEAD,false).clear();
        if(!skipRules.isEmpty()){
            // A 100-sentence window is warmed up before the current one runs out.
            if(player!=null&&!skipWindow.has(Math.min(count-1,ordinal+12)))requestSkipText(Math.min(count-1,ordinal+12),now);
            if(player==null){
                int requested=ordinal,generation=run;
                if(!allowCurrentSentence(now)){
                    // For local playback, fetch the immutable audio while the
                    // independent auto-skip text lookup is pending. Decoding
                    // and starting it still require an allowed sentence;
                    // a skipped/changed cursor discards the old load as usual.
                    if(active&&api.offline&&!reconnecting&&run==generation&&ordinal==requested
                        &&skipLoading&&loading<0&&readyOrdinal!=ordinal&&preparingOrdinal!=ordinal
                        &&lookahead.get(ordinal)==null&&offlineMissing!=ordinal&&now>=nextLoadAt)
                        loadSegment(run,api,token,ordinal);
                    return;
                }
            }
        }
        if(player==null&&readyNext!=null&&readyOrdinal==ordinal){
            MediaPlayer next=readyNext;readyNext=null;readyOrdinal=-1;startSegment(run,api,ordinal,next);
        }
        if(!active)return;
        int need=player==null?ordinal:ordinal+1;
        if(preparingPlayer==null&&need<count&&readyOrdinal!=need&&now>=nextLoadAt){
            byte[] bytes=lookahead.get(need);
            if(bytes!=null)prepareSegment(run,api,need,bytes);
        }
        if(api.offline&&player==null&&offlineMissing==ordinal){savedGap();return;}
        if((!token.isEmpty()||api.offline&&!reconnecting)&&loading<0&&now>=nextLoadAt){
            int next=lookahead.nextMissing(ordinal,player!=null,readyOrdinal,count);
            if(next>=0&&next!=offlineMissing)loadSegment(run,api,token,next);
        }
    }
    private void loadSegment(int g,PhoneApi a,String t,int n){
        if(g!=run||loading>=0||n<0||n>=count||t.isEmpty()&&!a.offline)return;
        loading=n;loadSince=SystemClock.elapsedRealtime();final long serial=++loadEpoch,requestedAt=loadSince;
        final String id=doc,scope=renderScope;
        downloadJob=segmentLoader.submit(()->{try{
            PhoneApi.AudioSegment segment=a.segment(t,n,id,scope);
            main.post(()->{
                if(g!=run||serial!=loadEpoch||!t.equals(token))return;
                loading=-1;downloadJob=null;loadSince=0;
                long elapsed=SystemClock.elapsedRealtime()-requestedAt;
                if(elapsed>8000)diagnostic("Audio download took "+(elapsed/1000)+"s");
                if(segment.stored&&n==ordinal)diagnostic("Reusing saved phone audio");
                lookahead.offer(ordinal,n,segment.audio);if(n>=ordinal&&n<=ordinal+SegmentLookahead.AHEAD){if(segment.timing==null)wordTimings.remove(n);else wordTimings.put(n,segment.timing);}
                pumpAudio(SystemClock.elapsedRealtime());
            });
        }catch(Exception e){main.post(()->{
            if(g!=run||serial!=loadEpoch||!t.equals(token))return;
            loading=-1;downloadJob=null;loadSince=0;nextLoadAt=SystemClock.elapsedRealtime()+1500;
            if(e instanceof PhoneApi.NotSaved){offlineMissing=n;pumpAudio(SystemClock.elapsedRealtime());return;}
            diagnostic("Audio download failed: "+e.getClass().getSimpleName());
            if(PhoneApi.connectionUnavailable(e)&&switchToSaved(a))return;
            if(active&&n==ordinal&&player==null){token="";ticking=false;retryConnectAt=SystemClock.elapsedRealtime()+1000;status="Reconnecting to PC...";publish();}
        });}});
    }
    private void prepareSegment(int g,PhoneApi a,int n,byte[] bytes){
        if(preparingPlayer!=null)return;
        MediaPlayer mp=null;final long serial=++prepareEpoch;
        preparingOrdinal=n;prepareSince=SystemClock.elapsedRealtime();
        try{
            mp=new MediaPlayer();preparingPlayer=mp;
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            if(audioSessionId>0)mp.setAudioSessionId(audioSessionId);
            mp.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(new MediaDataSource(){
                @Override public int readAt(long pos,byte[] out,int offset,int size){if(pos>=bytes.length)return -1;int amount=Math.min(size,bytes.length-(int)pos);System.arraycopy(bytes,(int)pos,out,offset,amount);return amount;}
                @Override public long getSize(){return bytes.length;}
                @Override public void close(){}
            });
            mp.setOnPreparedListener(p->{
                if(g!=run||serial!=prepareEpoch||p!=preparingPlayer||(!active&&!pausedPlayer)){try{p.release();}catch(Exception ignored){}return;}
                preparingPlayer=null;preparingOrdinal=-1;prepareSince=0;lookahead.remove(n);
                if((n==ordinal&&player==null&&active)||n==ordinal+1){clearReady();readyNext=p;readyOrdinal=n;}
                else try{p.release();}catch(Exception ignored){}
                pumpAudio(SystemClock.elapsedRealtime());
            });
            mp.setOnErrorListener((p,what,extra)->{
                if(g!=run){try{p.release();}catch(Exception ignored){}return true;}
                if(api.offline&&(p==player||p==readyNext||p==preparingPlayer)){fail(g,"Saved audio could not be decoded. Retry playback or switch online.");return true;}
                if(p==player){
                    diagnostic("Current decoder error; retrying segment");
                    if(pausedPlayer){saveAndClose();return true;}
                    releaseCurrent();status="Retrying audio segment...";publish();
                }else if(p==readyNext){clearReady();diagnostic("Buffered decoder error; retrying segment");}
                else if(p==preparingPlayer&&serial==prepareEpoch){cancelPrepare();diagnostic("Decoder preparation error; retrying segment");}
                else {try{p.release();}catch(Exception ignored){}return true;}
                lookahead.remove(n);final String id=doc,scope=renderScope;
                segmentLoader.submit(()->a.invalidate(id,scope,n));nextLoadAt=SystemClock.elapsedRealtime()+1500;
                return true;
            });
            mp.setOnCompletionListener(p->advanceSegment(g,a,n,p));
            mp.prepareAsync();
        }catch(Exception e){
            diagnostic("Decoder preparation failed: "+e.getClass().getSimpleName());
            lookahead.remove(n);cancelPrepare();nextLoadAt=SystemClock.elapsedRealtime()+1500;
        }
    }
    private void moveForward(int next){
        releaseCurrent();watchedPlayer=null;
        if(loading>=0&&loading<next)cancelDownload();
        if(preparingPlayer!=null&&preparingOrdinal<next)cancelPrepare();
        if(readyNext!=null&&readyOrdinal<next)clearReady();
        ordinal=next;lookahead.prune(ordinal);wordTimings.headMap(ordinal,false).clear();wordTimings.tailMap(ordinal+SegmentLookahead.AHEAD,false).clear();lastTick=0;
        status="Preparing next sentence...";publish();
        pumpAudio(SystemClock.elapsedRealtime());
        if(!api.offline&&token.isEmpty())reconnectCurrent();
    }
    private void finishBook(){
        sleepGate.cancel();finished=true;if(api!=null){api.savePosition(doc,renderScope,Math.max(0,count-1));api.cache.finished(api.cacheHost,doc,renderScope,true);}
        saveAndClose();
    }
    private void advanceSegment(int g,PhoneApi a,int n,MediaPlayer p){
        if(g!=run||p!=player||!active)return;
        if(n+1>=count){finishBook();return;}
        moveForward(n+1);
    }
    private void startSegment(int g,PhoneApi a,int n,MediaPlayer p){
        if(g!=run||!active){try{p.release();}catch(Exception ignored){}return;}
        if(sleepGate.enabled()){
            screenStateChanged(false);
            if(!active||g!=run){try{p.release();}catch(Exception ignored){}return;}
        }
        player=p;ordinal=n;watchedPlayer=null;
        try{if(audioSessionId<=0)releaseBoost();applyBoost();p.start();playing=true;RsvpProgressStore.audio(this,a.base,doc,count,n);a.savePosition(doc,renderScope,n);status=playingStatus();applySpeed();publish();}
        catch(Exception e){diagnostic("Decoder start failed; retrying same segment");releaseCurrent();status="Retrying audio segment...";nextLoadAt=SystemClock.elapsedRealtime()+1500;publish();}
    }
    private void heartbeat(){
        final String t=token;final int g=run,n=ordinal;final PhoneApi a=api;ticking=true;
        network.submit(()->{try{a.heartbeat(PhoneApi.data("token",t,"ordinal",n));main.post(()->{if(g==run&&t.equals(token))ticking=false;});}catch(Exception e){main.post(()->{if(g==run&&t.equals(token)){diagnostic("PC heartbeat failed: "+e.getClass().getSimpleName());if(PhoneApi.connectionUnavailable(e)&&switchToSaved(a))return;ticking=false;token="";cancelDownload();if(active){status=player==null?"Reconnecting to PC...":"Playing on phone";retryConnectAt=SystemClock.elapsedRealtime()+1000;publish();}}});}});
    }
    private void fail(int g,String why){if(g!=run)return;sleepGate.cancel();resumeGate.cancel();diagnostic("Playback failed; player="+(player!=null)+" loading="+(loading>=0));if(pausedPlayer){saveAndClose();return;}main.removeCallbacks(expirePause);pausedPlayer=false;savingPause=false;resumeWhenSaved=false;reconnecting=false;String t=token;PhoneApi a=api;final int n=ordinal;++run;token="";active=false;ticking=false;releasePlayer();abandonFocus();status=why;publish();if(a!=null&&!t.isEmpty())network.submit(()->{saveSegment(a,t,n);safeStop(a,t);});}
    private void saveSegment(PhoneApi a,String t,int n){try{a.post("/v1/phone/segment-tick",PhoneApi.data("token",t,"ordinal",n));}catch(Exception ignored){}}
    private void closeLateSession(PhoneApi a,String t){
        if(!a.cache.offline()&&!network.isShutdown())try{network.submit(()->safeStop(a,t));}catch(RejectedExecutionException ignored){}
    }
    private void safeStop(PhoneApi a,String t){try{a.post("/v1/phone/stop",PhoneApi.data("token",t));}catch(Exception ignored){}}
    private void prepareForUpdate(long target,ResultReceiver result){
        if(result==null)return;
        if(target<1||target>2100000000||releasingVoice){result.send(0,null);return;}
        if(doc.isEmpty()){result.send(1,null);return;}
        // Persist locally before stopping so even an offline PC or immediate APK
        // replacement cannot lose the audible sentence. Server closure is best effort.
        if(api==null||!UpdateCheckpointStore.save(this,target,api.base,doc,ordinal)){result.send(0,null);return;}
        sleepGate.cancel();if(active||pausedPlayer||!token.isEmpty())saveAndClose();else pauseSession();
        if(floating!=null)floating.hide();diagnostic("Playback paused for verified app update");result.send(1,null);
    }
    private void pauseSession(){
        if(sleepGate.suspend()&&!active){resumeWhenSaved=false;status=pausedStatus();publish();}
        pauseSession(false);
    }
    private void pauseSession(boolean keepFocus){
        if(!keepFocus){boolean waiting=resumeGate.cancel();resumeWhenSaved=false;if(waiting&&!active){abandonFocus();status="Paused";publish();}}
        if(!active)return;diagnostic("Pause playback");
        // A short pause keeps the native decoder at the exact audio frame.
        // Do not tear down the stream or start another one just to resume.
        if(playing&&player!=null){
            try{position();player.pause();playing=false;active=false;pausedPlayer=true;pausedRefreshParked=false;
                if(!keepFocus)abandonFocus();status=pausedStatus();publish();
                if(!ticking&&!token.isEmpty())heartbeat();
                main.removeCallbacks(expirePause);main.postDelayed(expirePause,20000);
                return;
            }catch(Exception ignored){}
        }
        saveAndClose(keepFocus);
    }
    private void parkConnection(){
        if(!pausedPlayer)return;
        // The native decoder is retained for frame-exact resume, but its
        // bytes/timing are independent of disk. Long pauses must not block
        // the refresh queue. Any outstanding loader remains separately leased.
        pausedRefreshParked=true;
        final PhoneApi a=api;final String old=token;final int n=ordinal;
        token="";cancelDownload();ticking=false;
        if(!old.isEmpty()&&a!=null)network.submit(()->{saveSegment(a,old,n);safeStop(a,old);});
        status=resumeGate.isWaiting()||sleepGate.waiting()?pausedStatus():"Paused (audio saved on phone)";publish();
    }
    private void reconnectCurrent(){
        if(reconnecting||!active||api==null||api.offline||doc.isEmpty()||!token.isEmpty())return;
        diagnostic("Reconnecting to PC");reconnecting=true;final int g=run,n=ordinal;final String id=doc;final PhoneApi a=api;
        network.submit(()->{try{
            JSONObject response=a.post("/v1/phone/start",PhoneApi.data("documentId",id,"ordinal",n));String fresh=response.getString("token");
            if(!fresh.matches("[A-Za-z0-9_-]{32}"))throw new Exception("Invalid phone session");
            int c=response.getInt("count");String freshScope=response.optString("renderScope","");a.rememberBook(id,title,response);
            main.post(()->{
                if(!PlaybackModeHandoff.acceptResponse(g,run,a==api,active||pausedPlayer)){closeLateSession(a,fresh);return;}
                if(!freshScope.equals(renderScope)||c!=count){
                    // Never mix bytes from different renders after a reconnect.
                    token=fresh;reconnecting=false;begin(Math.min(Math.max(0,c-1),ordinal));return;
                }
                diagnostic("PC connection restored");reconnecting=false;token=fresh;voice=response.optString("voice",voice);count=c;lastTick=0;nextLoadAt=0;
                // The buffered decoder might have advanced while reconnecting.
                // Keep its actual numbered segment and never reset its position.
                if(pausedPlayer){main.removeCallbacks(expirePause);main.postDelayed(expirePause,20000);return;}
                pumpAudio(SystemClock.elapsedRealtime());
                publish();
            });
        }catch(Exception e){main.post(()->{if(g==run&&a==api){diagnostic("PC reconnect failed: "+e.getClass().getSimpleName());if(PhoneApi.connectionUnavailable(e)&&switchToSaved(a))return;reconnecting=false;retryConnectAt=SystemClock.elapsedRealtime()+2000;if(active&&player==null){status="Reconnecting to PC...";publish();}}});}});
    }
    private void saveAndClose(){saveAndClose(false);}
    private void saveAndClose(boolean keepFocus){
        if(!keepFocus)resumeGate.cancel();
        main.removeCallbacks(expirePause);
        final int pos=position(),fallback=ordinal;final String t=token;final PhoneApi a=api;final int g=++run;
        token="";active=false;pausedPlayer=false;ticking=false;reconnecting=false;releasePlayer();if(!keepFocus)abandonFocus();
        savingPause=a!=null&&!t.isEmpty();resumeWhenSaved=false;status=finished?"Finished":savingPause&&!resumeGate.isWaiting()&&!sleepGate.waiting()?"Saving position...":pausedStatus();publish();
        if(savingPause)network.submit(()->{
            int o=fallback;
            saveSegment(a,t,fallback);
            try{o=a.post("/v1/phone/stop",PhoneApi.data("token",t)).optInt("ordinal",o);}catch(Exception ignored){}
            final int finalO=o;
            main.post(()->{if(g!=run||a!=api)return;ordinal=PlaybackCompletion.acknowledgedOrdinal(finished,count,finalO);savingPause=false;status=pausedStatus();
                boolean resume=resumeWhenSaved;resumeWhenSaved=false;publish();if(resume)resumeSession();});
        });
    }
    private void resumeSession(){
        if(releasingVoice||active||api==null||doc.isEmpty()||finished)return;
        if(sleepGate.waiting()&&screenBlocked()){status=pausedStatus();publish();return;}
        if(sleepGate.waiting()||sleepGate.suspended())sleepGate.restart(SystemClock.elapsedRealtime(),screenBlocked());
        resumeGate.cancel();diagnostic("Resume playback");watchedPlayer=null;
        if(pausedPlayer&&player!=null){
            main.removeCallbacks(expirePause);
            if(requestFocus()!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){status="Could not obtain audio focus";publish();main.postDelayed(expirePause,20000);return;}
            try{player.start();pausedPlayer=false;active=true;playing=true;status=playingStatus();applySpeed();publish();pumpAudio(SystemClock.elapsedRealtime());if(!api.offline&&token.isEmpty())reconnectCurrent();return;}
            catch(Exception e){saveAndClose();if(savingPause){resumeWhenSaved=true;return;}}
        }
        if(savingPause){resumeWhenSaved=true;status="Resuming once position is saved...";publish();return;}
        begin(ordinal);
    }
    private void seek(int target){
        if(releasingVoice)return;if(!active)sleepGate.suspend();
        finished=false;if(api!=null){api.cache.finished(api.cacheHost,doc,renderScope,false);UpdateCheckpointStore.clearMatching(this,api.base,doc);}
        if(count>0)target=Math.max(0,Math.min(count-1,target));
        if(api!=null)RsvpProgressStore.audio(this,api.base,doc,count,target);
        if(active){
            if(lookahead.canSeekForward(ordinal,target,readyOrdinal,loading,preparingOrdinal,count)){
                diagnostic("Forward seek reusing buffered session");moveForward(target);
            }else begin(target);
            return;
        }
        if(pausedPlayer)saveAndClose();else if(resumeGate.cancel())abandonFocus();
        // An intentional seek supersedes any asynchronous pause-position update.
        ++run;savingPause=false;resumeWhenSaved=false;ordinal=target;if(api!=null)api.savePosition(doc,renderScope,target);status="Paused";publish();
    }
    private void skip(int direction){if(!doc.isEmpty())seek(ordinal+direction);}
    private void stopAll(){if(releasingVoice)return;sleepGate.cancel();if(api!=null)UpdateCheckpointStore.clearMatching(this,api.base,doc);resetSkipWindow();if(active||pausedPlayer)saveAndClose();else if(resumeGate.cancel())abandonFocus();++run;savingPause=false;resumeWhenSaved=false;doc="";title="";voice="";finished=false;status="Idle";active=false;playing=false;publish();stopForeground(true);foreground=false;stopSelf();}
    /**
     * Release playback before a confirmed per-document voice edit. Old decoded
     * audio is dropped, the exact sentence is saved, and the activity waits
     * for the serialized network queue (including late session starts).
     */
    private void releaseForVoice(String request,String expectedDoc){
        if(releasingVoice||request==null||!request.matches("[A-Za-z0-9-]{36}")||doc.isEmpty()||!doc.equals(expectedDoc))return;
        releasingVoice=true;sleepGate.cancel();
        final boolean wasActive=active;final int n=ordinal;final String old=token;final PhoneApi a=api;
        ++run;token="";active=false;playing=false;pausedPlayer=false;ticking=false;reconnecting=false;savingPause=false;resumeWhenSaved=false;
        main.removeCallbacks(expirePause);resumeGate.cancel();abandonFocus();resetSkipWindow();releasePlayer();
        status="Closing old voice session...";publish();
        network.submit(()->{
            if(a!=null&&!old.isEmpty()){saveSegment(a,old,n);safeStop(a,old);}
            // Main-thread replies from every older network task are ahead of
            // this reply. Their stale-session cleanup tasks enter the queue
            // before the second barrier, so the new voice cannot race them.
            main.post(()->{if(!releasingVoice)return;network.submit(()->main.post(()->{
                if(!releasingVoice)return;
                doc="";title="";voice="";finished=false;status="Idle";publish();stopForeground(true);foreground=false;
                releasingVoice=false;stopSelf();
                voiceRelease=new VoiceRelease(request,n,wasActive);
            }));});
        });
    }
    private PendingIntent action(String act,int code){Intent i=new Intent(this,PhonePlaybackService.class).setAction(act);return PendingIntent.getService(this,code,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private Notification notification(){Intent open=new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);PendingIntent content=PendingIntent.getActivity(this,100,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title.isEmpty()?"OpenReader":title).setContentText(status+" • Sentence "+(ordinal+1)).setContentIntent(content).setOngoing(active).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,"Previous",action(PREVIOUS,1)).build()).addAction(new Notification.Action.Builder(finished?android.R.drawable.ic_media_next:active||sleepGate.waiting()?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,finished?"Choose book":active?"Pause":sleepGate.waiting()?"Stay paused":"Resume",finished?content:action(active||sleepGate.waiting()?PAUSE:PLAY,2)).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,"Next",action(NEXT,3)).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop",action(STOP,4)).build()).setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2)).build();}
    private void ensureForeground(){startForeground(NOTIFY,notification());foreground=true;}
    private void syncPlaybackPower(){
        // Hold across the entire active playback session, including MP3 boundaries,
        // waiting for PC audio and reconnects. A MediaPlayer lock alone ends at completion.
        if(active){
            if(playbackWake==null){
                PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
                playbackWake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OpenReaderRemote:Playback");
                playbackWake.setReferenceCounted(false);
            }
            if(!playbackWake.isHeld())playbackWake.acquire();
            try{
                if(playbackWifi==null){
                    WifiManager wifi=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
                    if(wifi!=null){playbackWifi=wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"OpenReaderRemote:Streaming");playbackWifi.setReferenceCounted(false);}
                }
                if(playbackWifi!=null&&!playbackWifi.isHeld())playbackWifi.acquire();
            }catch(RuntimeException ignored){/* Cellular playback does not need a Wi-Fi lock. */}
        }else releasePlaybackPower();
    }
    private void releasePlaybackPower(){
        if(playbackWake!=null&&playbackWake.isHeld())playbackWake.release();
        if(playbackWifi!=null&&playbackWifi.isHeld())playbackWifi.release();
    }
    private void publish(){reservePlaybackWindow();syncPlaybackPower();snapshot=new Snapshot(doc,title,ordinal,count,speed,status,playing,active,resumeGate.isWaiting()||sleepGate.waiting(),voice,renderScope,finished);if(floating!=null)floating.updateSource(api,snapshot);if(session!=null){session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title).build());session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_STOP).setState(finished?PlaybackState.STATE_STOPPED:playing?PlaybackState.STATE_PLAYING:active?PlaybackState.STATE_BUFFERING:PlaybackState.STATE_PAUSED,position(),playing?effectiveSpeed():0).build());}if(foreground)((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFY,notification());}
    @Override public void onDestroy(){if(instance==this)instance=null;if(floating!=null){floating.close();floating=null;}if(skipStore!=null)skipStore.prefs.unregisterOnSharedPreferenceChangeListener(skipChanged);resetSkipWindow();skipLoader.shutdownNow();diagnostic("Playback service destroyed");main.removeCallbacks(tick);main.removeCallbacks(expirePause);final PhoneApi a=api;final String t=token;final int n=ordinal;token="";active=false;releasePlaybackPower();++run;releasePlayer();if(a!=null&&!t.isEmpty())network.submit(()->{saveSegment(a,t,n);safeStop(a,t);});network.shutdown();localControl.shutdownNow();segmentLoader.shutdownNow();resumeGate.cancel();abandonFocus();try{unregisterReceiver(noisy);}catch(Exception ignored){}try{unregisterReceiver(screenEvents);}catch(Exception ignored){}sleepGate.cancel();if(session!=null)session.release();pausedPlayer=false;reservePlaybackWindow();snapshot=new Snapshot("","",0,0,1f,"Idle",false,false,false);super.onDestroy();}
}