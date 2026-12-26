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
import org.json.*;

public class PhonePlaybackService extends Service {
    static final String START="start",PLAY="play",PAUSE="pause",STOP="stop",NEXT="next",PREVIOUS="previous",SEEK="seek",SPEED="speed",BOOST="boost";
    static final String AUDIO_PREFS="phone_audio",BOOST_DB="boost_db";static final int DEFAULT_BOOST_DB=12, MAX_BOOST_DB=18;
    static final String CHANNEL="openreader_phone_audio";static final int NOTIFY=731;
    static volatile Snapshot snapshot=new Snapshot("","",0,0,1f,"Idle",false,false,false);
    static final class Snapshot {
        final String doc,title,status;final int ordinal,count;final float speed;final boolean playing,active,interrupted;
        Snapshot(String d,String t,int o,int c,float sp,String s,boolean p,boolean a,boolean interrupted){doc=d;title=t;ordinal=o;count=c;speed=sp;status=s;playing=p;active=a;this.interrupted=interrupted;}
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService network=Executors.newSingleThreadExecutor(),segmentLoader=Executors.newFixedThreadPool(2);
    private PhoneApi api;private String doc="",title="",token="",status="Idle";
    private long lastTick,retryConnectAt,nextLoadAt,watchTime,watchProgress,watchTick,waitingSince;private int watchPosition=-1;private boolean watchScreen,watchIdle,watchExempt,watchPowerKnown;private MediaPlayer watchedPlayer;private boolean reconnecting;private int loading=-1,readyOrdinal=-1,audioSessionId;private MediaPlayer readyNext;private int ordinal=0,count=0,run=0;private float speed=1f;private boolean active,playing,ticking,foreground,pausedPlayer,savingPause,resumeWhenSaved;
    private PowerManager.WakeLock playbackWake;private WifiManager.WifiLock playbackWifi;private MediaPlayer player;private LoudnessEnhancer enhancer;private boolean boostUnavailable;private MediaSession session;private AudioManager audio;
    private final AudioResumeGate resumeGate=new AudioResumeGate();
    private AudioFocusRequest focusRequest;
    private final AudioManager.OnAudioFocusChangeListener focus=change->main.post(()->focusChanged(change));
    private void focusChanged(int change){
        if(change==AudioManager.AUDIOFOCUS_GAIN){
            if(resumeGate.consumeGain()){diagnostic("Temporary audio interruption ended; auto resume");resumeSession();}
        }else if(change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT||change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK){
            if(resumeGate.waitForGain(active)){diagnostic("Temporary audio interruption");pauseSession(true);}
        }else if(change==AudioManager.AUDIOFOCUS_LOSS){
            if(active||resumeGate.isWaiting()){diagnostic("Audio focus lost permanently; manual resume");pauseSession();}
        }
    }
    private int requestFocus(){return audio.requestAudioFocus(focusRequest);}
    private void abandonFocus(){audio.abandonAudioFocusRequest(focusRequest);}
    private String pausedStatus(){return resumeGate.isWaiting()?"Paused for other audio; will resume":"Paused";}
    private final BroadcastReceiver noisy=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())&&(active||resumeGate.isWaiting()))pauseSession();}};
    private final Runnable expirePause=()->{if(pausedPlayer)parkConnection();};
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(active){
            long now=SystemClock.elapsedRealtime();
            inspectPlayback(now);
            if(active){
                if(token.isEmpty()){if(!reconnecting&&now>=retryConnectAt)reconnectCurrent();}
                else{
                    if(!ticking&&now-lastTick>=2500){lastTick=now;heartbeat();}
                    if(loading<0&&now>=nextLoadAt){
                        if(player==null&&readyNext!=null&&readyOrdinal==ordinal){
                            MediaPlayer next=readyNext;readyNext=null;readyOrdinal=-1;startSegment(run,api,token,ordinal,next);
                        }else if(player==null)loadSegment(run,api,token,ordinal);
                        else if(readyNext==null)loadSegment(run,api,token,ordinal+1);
                    }
                }
            }
        }else{watchTime=0;watchTick=0;waitingSince=0;watchedPlayer=null;watchPowerKnown=false;}
        main.postDelayed(this,350);
    }};
    private void diagnostic(String event){
        // Fixed event descriptions only. Never log book text, server address or pairing keys.
        SharedPreferences p=getSharedPreferences("playback_diagnostics",MODE_PRIVATE);
        String old=p.getString("events","");
        String line=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US).format(new java.util.Date())+" "+event+"\n";
        String all=old+line;
        if(all.length()>12000){int cut=all.indexOf('\n',all.length()-12000);all=all.substring(cut>=0?cut+1:all.length()-12000);}
        p.edit().putString("events",all).apply();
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
                diagnostic("No playing audio for 10s; "+(reconnecting?"reconnecting":token.isEmpty()?"no connection":loading>=0?"waiting for segment":"waiting for decoder"));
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
            p.start();applySpeed();status="Playing on phone";publish();
        }catch(Exception e){diagnostic("Decoder recovery failed: "+e.getClass().getSimpleName());}
    }
    @Override public void onCreate(){super.onCreate();diagnostic("Playback service created");audio=(AudioManager)getSystemService(AUDIO_SERVICE);focusRequest=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(focus,main).build();NotificationManager n=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);n.createNotificationChannel(new NotificationChannel(CHANNEL,"OpenReader phone playback",NotificationManager.IMPORTANCE_LOW));registerReceiver(noisy,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));session=new MediaSession(this,"OpenReader phone");session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);session.setCallback(new MediaSession.Callback(){public void onPlay(){resumeSession();}public void onPause(){pauseSession();}public void onSkipToNext(){skip(1);}public void onSkipToPrevious(){skip(-1);}public void onStop(){stopAll();}});session.setActive(true);main.post(tick);}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent i,int flags,int startId){if(i==null)return START_NOT_STICKY;String action=i.getAction();if(START.equals(action)){
        try{PhoneApi nextApi=new PhoneApi(i.getStringExtra("base"),i.getStringExtra("key"));String id=i.getStringExtra("doc");if(id==null||!id.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Choose a book first");
            // Cancel old playback using its original API before changing credentials.
            if(active||pausedPlayer)saveAndClose();api=nextApi;doc=id;title=i.getStringExtra("title");if(title==null)title="Current book";ordinal=i.getIntExtra("ordinal",0);count=i.getIntExtra("count",0);speed=clamp(i.getFloatExtra("speed",1f));begin(ordinal);
        }catch(Exception e){status=message(e);publish();if(foreground)stopForeground(true);stopSelf();}
    }else if(PLAY.equals(action))resumeSession();else if(PAUSE.equals(action))pauseSession();else if(STOP.equals(action))stopAll();else if(NEXT.equals(action))skip(1);else if(PREVIOUS.equals(action))skip(-1);else if(SEEK.equals(action))seek(i.getIntExtra("ordinal",ordinal));else if(SPEED.equals(action)){speed=clamp(i.getFloatExtra("speed",speed));applySpeed();publish();}else if(BOOST.equals(action)){applyBoost();}return START_NOT_STICKY;}
    private static float clamp(float s){return Math.max(0.5f,Math.min(3f,s));}
    private static String message(Exception e){return e.getMessage()==null?"Playback unavailable":e.getMessage();}
    private int position(){try{return player==null?0:Math.max(0,player.getCurrentPosition());}catch(Exception e){return 0;}}
    private void releaseCurrent(){playing=false;if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    private void releasePlayer(){releaseCurrent();if(readyNext!=null){try{readyNext.release();}catch(Exception ignored){}readyNext=null;}loading=-1;readyOrdinal=-1;releaseBoost();boostUnavailable=false;}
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
    private void applySpeed(){if(player!=null&&playing){try{player.setPlaybackParams(new PlaybackParams().setSpeed(speed).setPitch(1f));}catch(Exception e){status="Speed change not supported by device";}}}
    private void begin(int target){if(api==null||doc.isEmpty())return;resumeGate.cancel();diagnostic("Start playback session");nextLoadAt=0;watchedPlayer=null;main.removeCallbacks(expirePause);pausedPlayer=false;savingPause=false;resumeWhenSaved=false;final int generation=++run;final PhoneApi a=api;final String id=doc;final String old=token;token="";releasePlayer();audioSessionId=audio.generateAudioSessionId();active=true;ticking=false;reconnecting=true;retryConnectAt=0;ordinal=Math.max(0,Math.min(count>0?count-1:Integer.MAX_VALUE,target));status="Preparing PC audio...";publish();ensureForeground();
        if(requestFocus()!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){fail(generation,"Could not obtain audio focus");return;}
        final int start=ordinal;
        network.submit(()->{try{if(!old.isEmpty())safeStop(a,old);JSONObject r=a.post("/v1/phone/start",PhoneApi.data("documentId",id,"ordinal",start));String t=r.getString("token");if(!t.matches("[A-Za-z0-9_-]{32}"))throw new Exception("Invalid phone session");int o=r.getInt("ordinal"),c=r.getInt("count");main.post(()->{if(generation!=run||!active){network.submit(()->safeStop(a,t));return;}reconnecting=false;token=t;ordinal=o;count=c;loadSegment(generation,a,t,ordinal);});}catch(Exception e){main.post(()->fail(generation,message(e)));}});
    }
    // One finite numbered MP3 per OpenReader reading segment, prebuffer the next.
    private void loadSegment(int g,PhoneApi a,String t,int n){
        if(g!=run||loading>=0||n<0||n>=count||t.isEmpty())return;
        loading=n;final long requestedAt=SystemClock.elapsedRealtime();
        segmentLoader.submit(()->{try{
            byte[] bytes=a.segment(t,n);
            main.post(()->{if(g!=run||!t.equals(token))return;long elapsed=SystemClock.elapsedRealtime()-requestedAt;if(elapsed>8000)diagnostic("Audio download took "+(elapsed/1000)+"s");prepareSegment(g,a,t,n,bytes);});
        }catch(Exception e){main.post(()->{if(g!=run||!t.equals(token))return;loading=-1;nextLoadAt=SystemClock.elapsedRealtime()+2000;diagnostic("Audio download failed: "+e.getClass().getSimpleName());if(active&&n==ordinal){token="";retryConnectAt=SystemClock.elapsedRealtime()+1500;status="Reconnecting to PC...";publish();}});}});
    }
    private void prepareSegment(int g,PhoneApi a,String t,int n,byte[] bytes){
        MediaPlayer mp=null;
        try{
            mp=new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            if(audioSessionId>0)mp.setAudioSessionId(audioSessionId);
            mp.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(new MediaDataSource(){
                @Override public int readAt(long pos,byte[] out,int offset,int size){if(pos>=bytes.length)return -1;int amount=Math.min(size,bytes.length-(int)pos);System.arraycopy(bytes,(int)pos,out,offset,amount);return amount;}
                @Override public long getSize(){return bytes.length;}
                @Override public void close(){}
            });
            mp.setOnPreparedListener(p->{
                if(g!=run||!t.equals(token)||(!active&&!pausedPlayer)){p.release();return;}
                loading=-1;
                if(n==ordinal&&player==null&&active){startSegment(g,a,t,n,p);}
                else if(n==ordinal+1){readyNext=p;readyOrdinal=n;}
                else p.release();
            });
            mp.setOnErrorListener((p,what,extra)->{if(g==run&&p==player){loading=-1;fail(g,"Audio segment interrupted. Press Play to resume.");}else if(g==run&&t.equals(token)){loading=-1;if(n==ordinal)fail(g,"Audio segment interrupted. Press Play to resume.");else{try{p.release();}catch(Exception ignored){}if(p==readyNext){readyNext=null;readyOrdinal=-1;}}}else try{p.release();}catch(Exception ignored){}return true;});
            mp.setOnCompletionListener(p->advanceSegment(g,a,n,p));
            mp.prepareAsync();
        }catch(Exception e){if(mp!=null)try{mp.release();}catch(Exception ignored){}loading=-1;if(g==run&&n==ordinal)fail(g,message(e));}
    }
    private void advanceSegment(int g,PhoneApi a,int n,MediaPlayer p){
        if(g!=run||p!=player||!active)return;
        releaseCurrent();watchedPlayer=null;
        if(n+1>=count){status="End of book";saveAndClose();return;}
        ordinal=n+1;status="Preparing next sentence...";publish();
        if(readyNext!=null&&readyOrdinal==ordinal){MediaPlayer next=readyNext;readyNext=null;readyOrdinal=-1;startSegment(g,a,token,ordinal,next);}
        else if(!token.isEmpty())loadSegment(g,a,token,ordinal);else reconnectCurrent();
    }
    private void startSegment(int g,PhoneApi a,String t,int n,MediaPlayer p){
        if(g!=run||!active){p.release();return;}
        player=p;ordinal=n;watchedPlayer=null;
        try{if(audioSessionId<=0)releaseBoost();applyBoost();p.start();playing=true;status="Playing on phone";applySpeed();publish();if(!token.isEmpty())loadSegment(g,a,token,n+1);else reconnectCurrent();}
        catch(Exception e){fail(g,message(e));}
    }
    private void heartbeat(){
        final String t=token;final int g=run,n=ordinal;final PhoneApi a=api;ticking=true;
        network.submit(()->{try{a.heartbeat(PhoneApi.data("token",t,"ordinal",n));main.post(()->{if(g==run&&t.equals(token))ticking=false;});}catch(Exception e){main.post(()->{if(g==run&&t.equals(token)){diagnostic("PC heartbeat failed: "+e.getClass().getSimpleName());ticking=false;token="";loading=-1;if(active){status=player==null?"Reconnecting to PC...":"Playing on phone";retryConnectAt=SystemClock.elapsedRealtime()+1000;publish();}}});}});
    }
    private void fail(int g,String why){if(g!=run)return;resumeGate.cancel();diagnostic("Playback failed; player="+(player!=null)+" loading="+(loading>=0));if(pausedPlayer){saveAndClose();return;}main.removeCallbacks(expirePause);pausedPlayer=false;savingPause=false;resumeWhenSaved=false;reconnecting=false;String t=token;PhoneApi a=api;final int n=ordinal;++run;token="";active=false;ticking=false;releasePlayer();abandonFocus();status=why;publish();if(a!=null&&!t.isEmpty())network.submit(()->{saveSegment(a,t,n);safeStop(a,t);});}
    private void saveSegment(PhoneApi a,String t,int n){try{a.post("/v1/phone/segment-tick",PhoneApi.data("token",t,"ordinal",n));}catch(Exception ignored){}}
    private void safeStop(PhoneApi a,String t){try{a.post("/v1/phone/stop",PhoneApi.data("token",t));}catch(Exception ignored){}}
    private void pauseSession(){pauseSession(false);}
    private void pauseSession(boolean keepFocus){
        if(!keepFocus){boolean waiting=resumeGate.cancel();resumeWhenSaved=false;if(waiting&&!active){abandonFocus();status="Paused";publish();}}
        if(!active)return;diagnostic("Pause playback");
        // A short pause keeps the native decoder at the exact audio frame.
        // Do not tear down the stream or start another one just to resume.
        if(playing&&player!=null){
            try{position();player.pause();playing=false;active=false;pausedPlayer=true;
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
        final PhoneApi a=api;final String old=token;final int n=ordinal;
        token="";loading=-1;ticking=false;
        if(!old.isEmpty()&&a!=null)network.submit(()->{saveSegment(a,old,n);safeStop(a,old);});
        status=resumeGate.isWaiting()?pausedStatus():"Paused (audio saved on phone)";publish();
    }
    private void reconnectCurrent(){
        if(reconnecting||!active||api==null||doc.isEmpty()||!token.isEmpty())return;
        diagnostic("Reconnecting to PC");reconnecting=true;final int g=run,n=ordinal;final String id=doc;final PhoneApi a=api;
        network.submit(()->{try{
            JSONObject response=a.post("/v1/phone/start",PhoneApi.data("documentId",id,"ordinal",n));String fresh=response.getString("token");
            if(!fresh.matches("[A-Za-z0-9_-]{32}"))throw new Exception("Invalid phone session");
            int c=response.getInt("count");
            main.post(()->{
                if(g!=run||(!active&&!pausedPlayer)){network.submit(()->safeStop(a,fresh));return;}
                diagnostic("PC connection restored");reconnecting=false;token=fresh;count=c;lastTick=0;nextLoadAt=0;
                // The buffered decoder might have advanced while reconnecting.
                // Keep its actual numbered segment and never reset its position.
                if(pausedPlayer){main.removeCallbacks(expirePause);main.postDelayed(expirePause,20000);return;}
                if(player==null)loadSegment(g,a,fresh,ordinal);
                else if(readyNext==null)loadSegment(g,a,fresh,ordinal+1);
                publish();
            });
        }catch(Exception e){main.post(()->{if(g==run){diagnostic("PC reconnect failed: "+e.getClass().getSimpleName());reconnecting=false;retryConnectAt=SystemClock.elapsedRealtime()+2000;if(active&&player==null){status="Reconnecting to PC...";publish();}}});}});
    }
    private void saveAndClose(){saveAndClose(false);}
    private void saveAndClose(boolean keepFocus){
        if(!keepFocus)resumeGate.cancel();
        main.removeCallbacks(expirePause);
        final int pos=position(),fallback=ordinal;final String t=token;final PhoneApi a=api;final int g=++run;
        token="";active=false;pausedPlayer=false;ticking=false;reconnecting=false;releasePlayer();if(!keepFocus)abandonFocus();
        savingPause=a!=null&&!t.isEmpty();resumeWhenSaved=false;status=savingPause&&!resumeGate.isWaiting()?"Saving position...":pausedStatus();publish();
        if(savingPause)network.submit(()->{
            int o=fallback;
            saveSegment(a,t,fallback);
            try{o=a.post("/v1/phone/stop",PhoneApi.data("token",t)).optInt("ordinal",o);}catch(Exception ignored){}
            final int finalO=o;
            main.post(()->{if(g!=run)return;ordinal=finalO;savingPause=false;status=pausedStatus();
                boolean resume=resumeWhenSaved;resumeWhenSaved=false;publish();if(resume)begin(ordinal);});
        });
    }
    private void resumeSession(){
        if(active||api==null||doc.isEmpty())return;resumeGate.cancel();diagnostic("Resume playback");watchedPlayer=null;
        if(pausedPlayer&&player!=null){
            main.removeCallbacks(expirePause);
            if(requestFocus()!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){status="Could not obtain audio focus";publish();main.postDelayed(expirePause,20000);return;}
            try{player.start();pausedPlayer=false;active=true;playing=true;status="Playing on phone";applySpeed();publish();if(token.isEmpty())reconnectCurrent();else if(readyNext==null)loadSegment(run,api,token,ordinal+1);return;}
            catch(Exception e){saveAndClose();if(savingPause){resumeWhenSaved=true;return;}}
        }
        if(savingPause){resumeWhenSaved=true;status="Resuming once position is saved...";publish();return;}
        begin(ordinal);
    }
    private void seek(int target){
        if(count>0)target=Math.max(0,Math.min(count-1,target));
        if(active){begin(target);return;}
        if(pausedPlayer)saveAndClose();else if(resumeGate.cancel())abandonFocus();
        // An intentional seek supersedes any asynchronous pause-position update.
        ++run;savingPause=false;resumeWhenSaved=false;ordinal=target;status="Paused";publish();
    }
    private void skip(int direction){if(!doc.isEmpty())seek(ordinal+direction);}
    private void stopAll(){if(active||pausedPlayer)saveAndClose();else if(resumeGate.cancel())abandonFocus();++run;savingPause=false;resumeWhenSaved=false;doc="";title="";status="Idle";active=false;playing=false;publish();stopForeground(true);foreground=false;stopSelf();}
    private PendingIntent action(String act,int code){Intent i=new Intent(this,PhonePlaybackService.class).setAction(act);return PendingIntent.getService(this,code,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private Notification notification(){Intent open=getPackageManager().getLaunchIntentForPackage(getPackageName());open.putExtra("showPhone",true);PendingIntent content=PendingIntent.getActivity(this,100,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title.isEmpty()?"OpenReader":title).setContentText(status+" • Sentence "+(ordinal+1)).setContentIntent(content).setOngoing(active).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,"Previous",action(PREVIOUS,1)).build()).addAction(new Notification.Action.Builder(active?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,active?"Pause":"Resume",action(active?PAUSE:PLAY,2)).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,"Next",action(NEXT,3)).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop",action(STOP,4)).build()).setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2)).build();}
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
    private void publish(){syncPlaybackPower();snapshot=new Snapshot(doc,title,ordinal,count,speed,status,playing,active,resumeGate.isWaiting());if(session!=null){session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title).build());session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_STOP).setState(playing?PlaybackState.STATE_PLAYING:active?PlaybackState.STATE_BUFFERING:PlaybackState.STATE_PAUSED,position(),playing?speed:0).build());}if(foreground)((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFY,notification());}
    @Override public void onDestroy(){diagnostic("Playback service destroyed");main.removeCallbacks(tick);main.removeCallbacks(expirePause);final PhoneApi a=api;final String t=token;final int n=ordinal;token="";active=false;releasePlaybackPower();++run;releasePlayer();if(a!=null&&!t.isEmpty())network.submit(()->{saveSegment(a,t,n);safeStop(a,t);});network.shutdown();segmentLoader.shutdownNow();resumeGate.cancel();abandonFocus();try{unregisterReceiver(noisy);}catch(Exception ignored){}if(session!=null)session.release();snapshot=new Snapshot("","",0,0,1f,"Idle",false,false,false);super.onDestroy();}
}