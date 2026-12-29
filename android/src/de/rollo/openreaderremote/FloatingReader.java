package de.rollo.openreaderremote;

import android.app.KeyguardManager;
import android.content.*;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.TreeMap;
import java.util.concurrent.*;
import org.json.*;

/** One opt-in window, owned by the existing phone playback session. */
final class FloatingReader {
    static final String OPEN_READER="floating_reader_open";
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final WindowManager wm;
    private final android.content.SharedPreferences prefs;
    private final ExecutorService loader=Executors.newSingleThreadExecutor();
    private final TreeMap<Integer,String> rows=new TreeMap<>();
    private final WordTiming.Marker marker=new WordTiming.Marker();
    private WordTiming.Span painted;
    private PhoneApi api;
    private PhonePlaybackService.Snapshot snapshot;
    private String document="",scope="";
    private int count,shown=-1;
    private long generation,retryAt;
    private boolean enabled,foreground,loading,closed;
    private LinearLayout card;
    private PreviewSentenceView text;
    private TextView title;
    private Button play;
    private WindowManager.LayoutParams params;
    private AppearanceSettings appearance;
    private Future<?> job;
    private float downX,downY;
    private int startX,startY;
    private boolean dragging,held;
    private final Runnable hold=this::openReader;
    private void openReader(){
        if(card==null||dragging)return;
        held=true;
        hide();
        Intent intent=new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(OPEN_READER,true);
        try{context.startActivity(intent);}catch(RuntimeException ignored){}
    }
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){detach();}};
    private final Runnable tick=new Runnable(){public void run(){
        if(closed||!enabled)return;
        if(!Settings.canDrawOverlays(context)){hide();return;}
        PowerManager power=(PowerManager)context.getSystemService(Context.POWER_SERVICE);
        KeyguardManager keyguard=(KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean visible=FloatingReaderPolicy.visible(enabled,foreground,power.isInteractive(),keyguard.isKeyguardLocked(),snapshot!=null&&!snapshot.doc.isEmpty(),snapshot!=null&&snapshot.finished);
        if(visible){if(card==null)attach();if(card!=null)update();}
        else detach();
        if(enabled)main.postDelayed(this,visible&&snapshot!=null&&snapshot.playing?50:500);
    }};
    FloatingReader(Context c){
        context=c;wm=(WindowManager)c.getSystemService(Context.WINDOW_SERVICE);
        prefs=c.getSharedPreferences("floating_reader",Context.MODE_PRIVATE);context.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }
    static int opacity(Context c){return FloatingReaderPolicy.opacity(c.getSharedPreferences("floating_reader",Context.MODE_PRIVATE).getInt("opacity",82));}
    static void opacity(Context c,int value){c.getSharedPreferences("floating_reader",Context.MODE_PRIVATE).edit().putInt("opacity",FloatingReaderPolicy.opacity(value)).apply();}
    boolean enabled(){return enabled;}
    boolean show(boolean playerVisible){if(closed||!Settings.canDrawOverlays(context))return false;
        foreground=playerVisible;enabled=true;main.removeCallbacks(tick);main.post(tick);return true;}
    void foreground(boolean value){foreground=value;if(value)detach();if(enabled){main.removeCallbacks(tick);main.post(tick);}}
    void updateSource(PhoneApi source,PhonePlaybackService.Snapshot s){
        snapshot=s;
        if(!s.doc.equals(document)||!s.scope.equals(scope)||s.count!=count||api!=source){
            ++generation;loading=false;if(job!=null)job.cancel(true);rows.clear();shown=-1;retryAt=0;
            document=s.doc;scope=s.scope;count=s.count;api=source;
            if(text!=null){text.setText("Loading current sentence...");painted=null;}
        }
        if(s.doc.isEmpty()||s.finished)hide();
    }
    void hide(){enabled=false;main.removeCallbacks(tick);detach();++generation;loading=false;if(job!=null)job.cancel(true);rows.clear();shown=-1;retryAt=0;}
    void close(){hide();closed=true;loader.shutdownNow();try{context.unregisterReceiver(screenOff);}catch(RuntimeException ignored){}}
    void configurationChanged(){if(card!=null){detach();if(enabled){main.removeCallbacks(tick);main.post(tick);}}}
    private int dp(float n){return Math.round(context.getResources().getDisplayMetrics().density*n);}
    private Point bounds(){Point p=new Point();wm.getDefaultDisplay().getSize(p);return p;}
    private Button button(String label,String description,Runnable click){
        Button b=new Button(context);b.setText(label);b.setContentDescription(description);b.setAllCaps(false);b.setTextSize(15);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(0,0,0,0);
        b.setTextColor(appearance.palette.accent);b.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        b.setOnClickListener(v->click.run());return b;
    }
    private void attach(){
        appearance=AppearanceSettings.load(context);
        // Follow the real word timing even when full-reader highlighting is disabled.
        appearance=new AppearanceSettings(appearance.palette,appearance.compact,appearance.readingSize,appearance.brightnessPercent,appearance.followTop,true,appearance.textColor,appearance.textStrength);
        Point screen=bounds();int width=Math.min(dp(420),Math.max(dp(160),screen.x-dp(20)));
        params=new WindowManager.LayoutParams(width,WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|(ReaderScreenSettings.keepOn(context,false)?WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON:0),PixelFormat.TRANSLUCENT);
        params.screenBrightness=BrightnessLevel.windowValue(BrightnessLevel.SYSTEM,PhonePlaybackService.sleepEnabled());params.gravity=Gravity.TOP|Gravity.LEFT;params.x=FloatingReaderPolicy.clamp(prefs.getInt("x",(screen.x-width)/2),screen.x,width);
        params.y=FloatingReaderPolicy.clamp(prefs.getInt("y",screen.y/5),screen.y,dp(180));
        card=new LinearLayout(context);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(4),dp(12),dp(10));
        android.graphics.drawable.GradientDrawable bg=appearance.box(context,FloatingReaderPolicy.background(appearance.palette.panel,opacity(context)),18);
        bg.setStroke(dp(1),appearance.palette.wordBorder());card.setBackground(bg);
        LinearLayout bar=new LinearLayout(context);bar.setGravity(Gravity.CENTER_VERTICAL);
        title=new TextView(context);title.setTextColor(appearance.palette.accent);title.setTextSize(12);title.setSingleLine(true);title.setText("READ ALONG");title.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(title,new LinearLayout.LayoutParams(0,dp(42),1));
        play=button("Ⅱ","Pause playback",()->{
            PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;
            if(!s.doc.isEmpty()&&!s.finished)context.startService(new Intent(context,PhonePlaybackService.class).setAction(s.active?PhonePlaybackService.PAUSE:PhonePlaybackService.PLAY));
        });
        bar.addView(play,new LinearLayout.LayoutParams(dp(48),dp(42)));
        bar.addView(button("×","Close floating reader",this::hide),new LinearLayout.LayoutParams(dp(42),dp(42)));
        card.addView(bar,new LinearLayout.LayoutParams(-1,-2));
        text=new PreviewSentenceView(context,appearance,dp(2));text.setLines(screen.y<dp(450)?2:3);text.setText("Loading current sentence...");
        card.addView(text,new LinearLayout.LayoutParams(-1,-2));
        View.OnTouchListener gesture=(v,event)->gesture(event);
        text.setOnTouchListener(gesture);text.setClickable(true);title.setOnTouchListener(gesture);title.setClickable(true);
        try{wm.addView(card,params);card.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(card==v&&(r-l!=or-ol||b-t!=ob-ot))clamp();});shown=-1;painted=null;}
        catch(RuntimeException e){card=null;text=null;title=null;play=null;params=null;hide();Toast.makeText(context,"Could not show floating reader. Check overlay permission.",Toast.LENGTH_LONG).show();}
    }
    private void clamp(){if(card==null||params==null)return;Point p=bounds();
        int x=FloatingReaderPolicy.clamp(params.x,p.x,card.getWidth()),y=FloatingReaderPolicy.clamp(params.y,p.y,card.getHeight());
        if(x!=params.x||y!=params.y){params.x=x;params.y=y;try{wm.updateViewLayout(card,params);}catch(RuntimeException ignored){}}
    }
    private boolean gesture(android.view.MotionEvent e){
        if(card==null||params==null)return false;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:downX=e.getRawX();downY=e.getRawY();startX=params.x;startY=params.y;dragging=false;held=false;main.removeCallbacks(hold);main.postDelayed(hold,ViewConfiguration.getLongPressTimeout());return true;
            case MotionEvent.ACTION_MOVE:
                if(held)return true;
                float dx=e.getRawX()-downX,dy=e.getRawY()-downY;
                if(FloatingReaderPolicy.isDrag(dx,dy,ViewConfiguration.get(context).getScaledTouchSlop())){dragging=true;main.removeCallbacks(hold);}
                if(dragging){Point p=bounds();params.x=FloatingReaderPolicy.clamp(startX+Math.round(dx),p.x,card.getWidth());params.y=FloatingReaderPolicy.clamp(startY+Math.round(dy),p.y,card.getHeight());try{wm.updateViewLayout(card,params);}catch(RuntimeException ignored){}}
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(hold);if(dragging)prefs.edit().putInt("x",params.x).putInt("y",params.y).apply();dragging=false;return true;
            default:return true;
        }
    }
    private void detach(){
        main.removeCallbacks(hold);dragging=false;
        if(card!=null)try{wm.removeViewImmediate(card);}catch(RuntimeException ignored){}
        card=null;text=null;title=null;play=null;params=null;shown=-1;painted=null;
    }
    private void update(){
        if(snapshot==null||text==null||api==null)return;
        int flag=WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        boolean keep=ReaderScreenSettings.keepOn(context,false);
        float brightness=BrightnessLevel.windowValue(BrightnessLevel.SYSTEM,PhonePlaybackService.sleepEnabled());
        if(keep!=((params.flags&flag)!=0)||Float.compare(params.screenBrightness,brightness)!=0){
            params.flags=keep?params.flags|flag:params.flags&~flag;params.screenBrightness=brightness;
            try{wm.updateViewLayout(card,params);}catch(RuntimeException ignored){}
        }
        final PhonePlaybackService.Snapshot s=snapshot;
        String nextTitle=s.active?"READ ALONG":"READ ALONG · PAUSED";
        if(!nextTitle.contentEquals(title.getText()))title.setText(nextTitle);
        String glyph=s.active?"Ⅱ":"▶";if(!glyph.contentEquals(play.getText())){play.setText(glyph);play.setContentDescription(s.active?"Pause playback":"Resume playback");}
        String value=rows.get(s.ordinal);
        if(value==null){
            String waiting=retryAt>SystemClock.elapsedRealtime()?"Text unavailable · waiting for audio text":"Loading current sentence...";
            if(shown!=s.ordinal||!waiting.contentEquals(text.getText())){text.setText(waiting);shown=s.ordinal;painted=null;}
            request(s);
            return;
        }
        if(shown!=s.ordinal||!value.contentEquals(text.getText())){text.setText(value);shown=s.ordinal;painted=null;}
        WordTiming.Span span=marker.resolve(s.ordinal,value,PhonePlaybackService.wordFrame(s.doc,s.ordinal));
        if(span!=painted){painted=span;text.markWord(span==null?-1:span.first,span==null?-1:span.end);}

    }
    private void request(PhonePlaybackService.Snapshot s){
        if(loading||api==null||!StoredAudio.validScope(s.scope)||s.count<=0||s.ordinal<0||s.ordinal>=s.count||SystemClock.elapsedRealtime()<retryAt)return;
        final PhoneApi source=api;final String id=s.doc,render=s.scope;final int n=s.ordinal,size=s.count;final long g=generation;
        loading=true;
        job=loader.submit(()->{
            TreeMap<Integer,String> result=null;
            try{
                JSONObject window=null;
                try{window=source.cache.textWindow(source.cacheHost,id,n,2,12);}catch(Exception ignored){}
                result=parse(window,id,render,size,n);
                if(result==null&&!source.offline)result=parse(source.textWindow(id,n),id,render,size,n);
            }catch(Exception ignored){}
            final TreeMap<Integer,String> received=result;
            main.post(()->{if(closed||g!=generation||source!=api)return;loading=false;
                if(received==null){retryAt=SystemClock.elapsedRealtime()+5000;return;}
                rows.clear();rows.putAll(received);retryAt=0;
            });
        });
    }
    private static TreeMap<Integer,String> parse(JSONObject window,String id,String render,int count,int ordinal)throws Exception{
        if(window==null||!id.equals(window.optString("documentId"))||!render.equals(window.optString("renderScope"))||window.optInt("count",-1)!=count)return null;
        JSONArray list=window.optJSONArray("segments");if(list==null||list.length()>100)return null;
        TreeMap<Integer,String> result=new TreeMap<>();
        for(int i=0;i<list.length();i++){JSONObject row=list.optJSONObject(i);if(row==null)continue;int n=row.optInt("ordinal",-1);String value=row.optString("text",null);
            if(n>=0&&n<count&&value!=null&&!value.isEmpty()&&value.length()<=200000)result.put(n,value);}
        return result.containsKey(ordinal)?result:null;
    }
}
