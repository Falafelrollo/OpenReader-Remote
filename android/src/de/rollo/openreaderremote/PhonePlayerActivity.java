package de.rollo.openreaderremote;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import java.util.ArrayList;
import java.util.TreeMap;
import java.util.concurrent.*;
import org.json.*;

public class PhonePlayerActivity extends Activity {
    // Keep the original activity preference file independent of the launcher class.
    private SharedPreferences playerPreferences(){return getSharedPreferences("PhonePlayerActivity",MODE_PRIVATE);}
    private final LaunchDialogGate launchDialogGate=new LaunchDialogGate();private boolean startupRefreshed,launchResumed,launchFocused;private AppearanceSettings appearance;private boolean appearanceRefresh;private int BG,PANEL,INSET_CONTROL,FG,MUTED,ACCENT,ON_ACCENT,WARNING;
    private final Handler h=new Handler(Looper.getMainLooper());private final ExecutorService worker=Executors.newSingleThreadExecutor(),libraryLoader=Executors.newSingleThreadExecutor();private LibraryPanel libraryPanel;
    private final ExecutorService authorizationWorker=Executors.newSingleThreadExecutor();private int authorizationGeneration;private PhoneApi authorizationApi;private long authorizationStarted;
    private String lastAutomaticBook="";private PhoneApi api;private ConnectionStore connection;private RemotePanel remote;private LinearLayout shell,settingsRoot;private FrameLayout content;private ScrollView playerView,optionsView;private PlayerIconButton[] tabs;private int currentTab=0;private TextView connectionStatus;private Button connectionButton,skipButton,downloadButton;private SkipRuleStore skipStore;private String doc="",name="",voice="",base="",key="",renderScope="";private boolean bookFinished;private int ordinal=0,count=0,pcOrdinal=-1,phoneResume=-1;private float speed=1f;private boolean busy,resumed,selectedReady,changingVoice;private volatile long taskGeneration;private boolean preparedFromSaved,preparedPcUnavailable,preparedWholeSaved,offlineSwitchPending,resumeCancelledOffline;private Toast errorToast;private Switch offlineButton,keepScreenOn;private Button playerSleep;private boolean floatingPermissionPending,openFromFloating;private final ExecutorService offlineWorker=Executors.newSingleThreadExecutor();
    private LinearLayout playerRoot,playerHeading,playerMetrics,playerTransport,playerSpeedRow,playerTools;
    private LinearLayout listeningCard;private TextView title,subtitle,status,detail,percent,speedLabel,boostLabel,batteryStatus;
    private PreviewSentenceView previewText;private PlayerIconButton playerMore;
    private boolean playerWide;private Boolean brightnessSleepState;
    private TabSwipeGesture tabSwipe;
    private final int[] swipeLocation=new int[2];
    private boolean hit(View view,float x,float y){
        if(view.getVisibility()!=View.VISIBLE||!view.isShown())return false;
        view.getLocationOnScreen(swipeLocation);
        return x>=swipeLocation[0]&&x<swipeLocation[0]+view.getWidth()
            &&y>=swipeLocation[1]&&y<swipeLocation[1]+view.getHeight();
    }
    private boolean swipeControlAt(View view,float x,float y){
        if(!hit(view,x,y))return false;
        // Never steal drags from sliders, switches, editable text or horizontal scrollers.
        if(view instanceof AbsSeekBar||view instanceof CompoundButton||view instanceof EditText
            ||view instanceof HorizontalScrollView||view.canScrollHorizontally(-1)||view.canScrollHorizontally(1))return true;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=group.getChildCount()-1;i>=0;i--)
                if(swipeControlAt(group.getChildAt(i),x,y))return true;
        }
        return false;
    }
    private boolean swipePageAvailable(){
        return content!=null&&reader==null&&resumed&&hasWindowFocus()&&(currentTab==0||currentTab==2);
    }
    private void cancelSwipeChild(MotionEvent event){
        MotionEvent cancel=MotionEvent.obtain(event);
        try{cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(tabSwipe==null)tabSwipe=new TabSwipeGesture(dp(68),ViewConfiguration.get(this).getScaledTouchSlop());
        int action=event.getActionMasked();float x=event.getRawX(),y=event.getRawY();long now=event.getEventTime();
        if(action==MotionEvent.ACTION_DOWN){
            boolean allowed=swipePageAvailable()&&hit(content,x,y);
            if(allowed){
                content.getLocationOnScreen(swipeLocation);
                float left=swipeLocation[0],right=left+content.getWidth();
                // Respect the system back gesture on both sides.
                allowed=x>=left+dp(24)&&x<=right-dp(24)&&!swipeControlAt(content,x,y);
            }
            tabSwipe.down(currentTab,x,y,now,allowed);
        }else if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){
            tabSwipe.invalidate();if(tabSwipe.captured())return true;
        }else if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){
            if(!swipePageAvailable())tabSwipe.invalidate();
            boolean was=tabSwipe.captured();
            if(tabSwipe.move(x,y,now)){
                if(!was)cancelSwipeChild(event);
                if(action==MotionEvent.ACTION_UP){
                    int target=tabSwipe.finish(currentTab,x,y,now,swipePageAvailable());
                    if(target!=TabSwipeGesture.NONE)showTab(target);
                }
                return true;
            }
            if(action==MotionEvent.ACTION_UP)tabSwipe.reset();
        }else if(action==MotionEvent.ACTION_CANCEL){
            boolean was=tabSwipe.captured();tabSwipe.reset();if(was)return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private final WordTiming.Marker previewMarker=new WordTiming.Marker();
    private WordTiming.Span paintedPreviewWord;private String previewDocument="";private int previewOrdinal=-1;
    private final Runnable previewWordTick=new Runnable(){public void run(){
        if(!resumed||currentTab!=0||reader!=null||!appearance.wordHighlight)return;
        if(same()&&!busy&&ordinal!=PhonePlaybackService.snapshot.ordinal)render();
        else updatePreviewWord();
        h.removeCallbacks(this);h.postDelayed(this,PhonePlaybackService.snapshot.playing?32:180);
    }};private ProgressBar progress;private final ExecutorService previewLoader=Executors.newSingleThreadExecutor();private final PlayerScreenModel.Preview preview=new PlayerScreenModel.Preview();private PhoneApi previewApi;private boolean previewLoading;private long previewRetryAt;private TransportButton play,previous,next;private Button slower,faster,books,chapters,bookmarks,readAlong;private ReaderPanel reader;private BridgeUpdateDialog bridgeUpdateDialog;private ReleaseNotesDialog releaseNotes;
    private final Runnable tick=new Runnable(){@Override public void run(){if(resumed){if(resumeCancelledOffline&&!PhoneDownloadService.snapshot.running&&!PhoneCache.get(PhonePlayerActivity.this).offline()){resumeCancelledOffline=false;DownloadRecovery.tryOfflineResume(PhonePlayerActivity.this);}render();openFloatingReaderReturn();h.postDelayed(this,reader!=null&&reader.following?350:800);}}};
    @Override public void onCreate(Bundle state){appearance=AppearanceSettings.load(this);appearance.apply(this);super.onCreate(state);DiagnosticEvents.record(this,"Launcher activity created");AppearancePalette p=appearance.palette;BG=p.bg;PANEL=p.panel;INSET_CONTROL=p.inset;FG=p.fg;MUTED=p.muted;ACCENT=p.accent;ON_ACCENT=p.onAccent;WARNING=p.warning;appearance.bars(getWindow());connection=new ConnectionStore(this);loadApi();skipStore=new SkipRuleStore(this);releaseNotes=new ReleaseNotesDialog(this);
        speed=playerPreferences().getFloat("speed",1f);
        shell=new LinearLayout(this);shell.setOrientation(LinearLayout.VERTICAL);shell.setBackgroundColor(BG);
        content=new FrameLayout(this);shell.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=new LinearLayout(this);nav.setOrientation(LinearLayout.HORIZONTAL);nav.setPadding(dp(8),dp(4),dp(8),dp(4));nav.setBackgroundColor(PANEL);
        View divider=new View(this);divider.setBackgroundColor(INSET_CONTROL);shell.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
        tabs=new PlayerIconButton[3];String[] labels={"Player","Remote","Options"};PlayerIconButton.Icon[] icons={PlayerIconButton.Icon.HEADPHONES,PlayerIconButton.Icon.MONITOR,PlayerIconButton.Icon.SETTINGS};
        for(int i=0;i<tabs.length;i++){
            final int tab=i;PlayerIconButton b=iconButton(icons[i],labels[i]);b.setTextSize(12);
            nav.addView(b,new LinearLayout.LayoutParams(0,dp(58),1));tabs[i]=b;b.setOnClickListener(v->showTab(tab));
        }
        shell.addView(nav,new LinearLayout.LayoutParams(-1,-2));setContentView(shell);
        playerView=new ScrollView(this);playerView.setFillViewport(true);playerView.setClipToPadding(false);LinearLayout root=new LinearLayout(this);playerRoot=root;root.setOrientation(1);root.setPadding(dp(18),dp(8),dp(18),dp(12));playerView.addView(root);
        LinearLayout heading=new LinearLayout(this);playerHeading=heading;heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView headingText=text("Now listening",16,FG,true);heading.addView(headingText,new LinearLayout.LayoutParams(0,-2,1));playerSleep=sleepButton();heading.addView(playerSleep,new LinearLayout.LayoutParams(dp(72),dp(40)));
        PlayerIconButton more=iconButton(PlayerIconButton.Icon.MORE,"");playerMore=more;more.setContentDescription("More playback actions");more.setTooltipText("More playback actions");heading.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));more.setOnClickListener(v->playbackActions());add(root,heading,-2,12);
        title=text("No book selected",26,FG,true);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);add(root,title,-2,2);
        subtitle=text("",15,MUTED,false);subtitle.setMaxLines(2);subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);add(root,subtitle,-2,8);
        status=text("Choose a book",14,ACCENT,true);add(root,status,-2,16);
        LinearLayout card=new LinearLayout(this);listeningCard=card;card.setOrientation(1);tintButton(card,PANEL);card.setPadding(dp(16),dp(12),dp(16),dp(6));card.setOnClickListener(v->openReader());card.setFocusable(true);card.setTooltipText("Read along");
        add(card,text("CURRENT SENTENCE",11,ACCENT,true),-2,6);
        previewText=new PreviewSentenceView(this,appearance,dp(2));setPreviewText("Choose a book to begin.");add(card,previewText,-2,0);
        readAlong=button("Read along  \u2192",false);readAlong.setTextColor(ACCENT);readAlong.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);readAlong.setPadding(0,0,dp(8),0);flatButton(readAlong,PANEL);readAlong.setOnClickListener(v->{if(bookFinished)finishedActions();else openReader();});add(card,readAlong,44,0);add(root,card,-2,18);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(10000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(INSET_CONTROL));progress.setContentDescription("Book sentence progress");add(root,progress,7,5);
        LinearLayout metrics=new LinearLayout(this);playerMetrics=metrics;metrics.setGravity(Gravity.CENTER_VERTICAL);detail=text("No book selected",13,FG,false);detail.setMaxLines(1);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);metrics.addView(detail,new LinearLayout.LayoutParams(0,-2,1));percent=text("",13,FG,true);metrics.addView(percent,new LinearLayout.LayoutParams(-2,-2));add(root,metrics,-2,16);
        LinearLayout transport=new LinearLayout(this);playerTransport=transport;transport.setGravity(Gravity.CENTER_VERTICAL|Gravity.CENTER_HORIZONTAL);
        previous=transportButton(TransportButton.Icon.PREVIOUS,"Previous sentence",false,30);
        play=transportButton(TransportButton.Icon.PLAY,"Play on phone",true,34);
        next=transportButton(TransportButton.Icon.NEXT,"Next sentence",false,30);
        flatButton(previous,BG);flatButton(next,BG);circleButton(play,ACCENT);
        transport.addView(previous,new LinearLayout.LayoutParams(0,dp(64),1));
        transport.addView(play,new LinearLayout.LayoutParams(dp(82),dp(82)));
        transport.addView(next,new LinearLayout.LayoutParams(0,dp(64),1));
        add(root,transport,-2,12);
        LinearLayout speedRow=new LinearLayout(this);playerSpeedRow=speedRow;speedRow.setGravity(Gravity.CENTER_VERTICAL);GradientDrawable pill=box(PANEL);pill.setCornerRadius(dp(24));pill.setStroke(dp(1),INSET_CONTROL);speedRow.setBackground(pill);
        slower=button("-",false);slower.setContentDescription("Slower playback");faster=button("+",false);faster.setContentDescription("Faster playback");
        for(Button b:new Button[]{slower,faster}){flatButton(b,PANEL);b.setTextSize(20);b.setPadding(0,0,0,0);b.setMinWidth(0);b.setTextColor(FG);}
        speedLabel=text("1.0x",19,FG,true);speedLabel.setGravity(Gravity.CENTER);
        speedRow.addView(slower,new LinearLayout.LayoutParams(dp(52),dp(48)));speedRow.addView(speedLabel,new LinearLayout.LayoutParams(dp(82),dp(48)));speedRow.addView(faster,new LinearLayout.LayoutParams(dp(52),dp(48)));
        LinearLayout.LayoutParams speedParams=new LinearLayout.LayoutParams(-2,-2);speedParams.gravity=Gravity.CENTER_HORIZONTAL;speedParams.bottomMargin=dp(12);root.addView(speedRow,speedParams);
        // Keep the tool row visually quiet; all three have full-size tap targets.
        LinearLayout tools=new LinearLayout(this);playerTools=tools;tools.setGravity(Gravity.CENTER_VERTICAL);
        books=iconButton(PlayerIconButton.Icon.LIBRARY,"Library");chapters=iconButton(PlayerIconButton.Icon.CHAPTERS,"Chapters");bookmarks=iconButton(PlayerIconButton.Icon.BOOKMARK,"Bookmarks");
        for(Button b:new Button[]{books,chapters,bookmarks})tools.addView(b,new LinearLayout.LayoutParams(0,dp(64),1));
        add(root,tools,-2,0);layoutPlayer(getResources().getConfiguration());
        // Secondary settings live in one place, not in the playback controls.
        optionsView=new ScrollView(this);optionsView.setFillViewport(true);
        settingsRoot=new LinearLayout(this);settingsRoot.setOrientation(1);settingsRoot.setPadding(dp(18),dp(16),dp(18),dp(14));optionsView.addView(settingsRoot);
        add(settingsRoot,text("Options",27,FG,true),-2,16);
        add(settingsRoot,text("APPEARANCE",12,ACCENT,true),-2,8);
        Button appearanceButton=button("Appearance: "+appearance.palette.label,false);add(settingsRoot,appearanceButton,50,8);appearanceButton.setOnClickListener(v->showAppearance());
        Button floatingOptions=button("Floating read along",false);add(settingsRoot,floatingOptions,50,8);floatingOptions.setOnClickListener(v->floatingSettings());
        Button rsvpAppearanceButton=button("RSVP text appearance",false);add(settingsRoot,rsvpAppearanceButton,50,16);rsvpAppearanceButton.setOnClickListener(v->new RsvpAppearanceDialog(this,appearance).show());
        RsvpAppearance.load(this,appearance); // migrate the previous inherited style once
        add(settingsRoot,text("SCREEN",12,ACCENT,true),-2,8);
        keepScreenOn=screenSwitch("Keep screen on");add(settingsRoot,keepScreenOn,54,4);
        add(settingsRoot,text("Keep the display awake while the player, reader or floating reader is visible. The Zzz timer temporarily allows the normal Android screen timeout.",13,MUTED,false),-2,16);
        keepScreenOn.setOnClickListener(v->setScreenMode(keepScreenOn.isChecked()?ReaderScreenPolicy.KEEP_ON:ReaderScreenPolicy.SYSTEM));
        refreshScreenMode();
        add(settingsRoot,text("CONNECTION",12,ACCENT,true),-2,8);
        connectionStatus=text("",14,MUTED,false);add(settingsRoot,connectionStatus,-2,8);
        connectionButton=button("Connection settings",false);add(settingsRoot,connectionButton,50,16);connectionButton.setOnClickListener(v->configure());
        add(settingsRoot,text("AUDIO",12,ACCENT,true),-2,8);
        int savedBoost=Math.max(0,Math.min(PhonePlaybackService.MAX_BOOST_DB,getSharedPreferences(PhonePlaybackService.AUDIO_PREFS,MODE_PRIVATE).getInt(PhonePlaybackService.BOOST_DB,PhonePlaybackService.DEFAULT_BOOST_DB)));
        boostLabel=text(boostText(savedBoost),18,FG,true);boostLabel.setGravity(Gravity.CENTER);add(settingsRoot,boostLabel,40,2);
        SeekBar boost=new SeekBar(this);boost.setMax(PhonePlaybackService.MAX_BOOST_DB);boost.setProgress(savedBoost);
        boost.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));boost.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        boost.setContentDescription("Phone narration volume boost in decibels");
        boost.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int db,boolean fromUser){if(!fromUser)return;boostLabel.setText(boostText(db));getSharedPreferences(PhonePlaybackService.AUDIO_PREFS,MODE_PRIVATE).edit().putInt(PhonePlaybackService.BOOST_DB,db).apply();if(!PhonePlaybackService.snapshot.doc.isEmpty())send(PhonePlaybackService.BOOST);}
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });add(settingsRoot,boost,48,2);add(settingsRoot,text("Default +12 dB. Adjust from 0 to +18 dB; lower if too loud or distorted.",13,MUTED,false),-2,16);
        skipButton=button("Auto-skip rules",false);add(settingsRoot,skipButton,50,16);skipButton.setOnClickListener(v->manageSkipRules());refreshSkipRules();
        add(settingsRoot,text("SAVED AUDIO",12,ACCENT,true),-2,8);
        offlineButton=new Switch(this);offlineButton.setText(OfflineModePolicy.label(PhoneCache.get(this).offline()));
        offlineButton.setTextColor(FG);offlineButton.setTextSize(15);offlineButton.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        offlineButton.setPadding(dp(16),0,dp(16),0);offlineButton.setGravity(Gravity.CENTER_VERTICAL);
        offlineButton.setBackground(appearance.box(this,PANEL,14));
        int[][] switchStates={{android.R.attr.state_checked},{}};
        offlineButton.setThumbTintList(new android.content.res.ColorStateList(switchStates,new int[]{ACCENT,MUTED}));
        offlineButton.setTrackTintList(new android.content.res.ColorStateList(switchStates,new int[]{INSET_CONTROL,BG}));
        offlineButton.setChecked(PhoneCache.get(this).offline());add(settingsRoot,offlineButton,54,8);
        offlineButton.setOnClickListener(v->{PhoneCache storage=PhoneCache.get(this);offlineButton.setChecked(storage.offline());switchOffline(storage);});
        Button savedAudio=button("Saved audio & storage",false);add(settingsRoot,savedAudio,50,8);savedAudio.setOnClickListener(v->showSavedAudio());
        downloadButton=button("Download chapters or book",false);add(settingsRoot,downloadButton,50,16);downloadButton.setOnClickListener(v->showDownloadOptions());
        add(settingsRoot,text("BACKGROUND PLAYBACK",12,ACCENT,true),-2,8);
        batteryStatus=text("",13,MUTED,false);add(settingsRoot,batteryStatus,-2,8);
        Button background=button("Allow background playback",false);add(settingsRoot,background,48,8);
        background.setOnClickListener(v->backgroundSettings());
        add(settingsRoot,text("APP & SUPPORT",12,ACCENT,true),-2,8);
        Button updates=button("Check for app updates",false);add(settingsRoot,updates,48,8);new AppUpdater(this,updates).checkOnOpen();
        Button changelog=button("Changelog",false);add(settingsRoot,changelog,48,8);changelog.setOnClickListener(v->releaseNotes.showHistory(api));
        Button bridgeUpdates=button("PC bridge updates",false);add(settingsRoot,bridgeUpdates,48,8);
        bridgeUpdates.setOnClickListener(v->openBridgeUpdates());
        Button diagnostics=button("Playback diagnostics",false);add(settingsRoot,diagnostics,48,8);
        diagnostics.setOnClickListener(v->{
            SharedPreferences prefs=getSharedPreferences(PlaybackLog.PREFS,MODE_PRIVATE);
            String log=PlaybackLog.trim(prefs.getString(PlaybackLog.EVENTS,""));
            new AlertDialog.Builder(this).setTitle("Playback diagnostics").setMessage(log.isEmpty()?"No diagnostic events yet. Oldest entries are removed automatically.":log).setPositiveButton("Copy",(d,w)->{
                android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("OpenReader diagnostics",log));
                Toast.makeText(this,"Diagnostics copied",Toast.LENGTH_SHORT).show();
            }).setNeutralButton("Clear log",(d,w)->{
                DiagnosticEvents.clear(this);
                Toast.makeText(this,"Diagnostics cleared",Toast.LENGTH_SHORT).show();
            }).setNegativeButton("Close",null).show();
        });
        play.setOnClickListener(v->{if(same()&&PhonePlaybackService.snapshot.active)send(PhonePlaybackService.PAUSE);else play();});
        previous.setOnClickListener(v->skip(-1));next.setOnClickListener(v->skip(1));slower.setOnClickListener(v->rate(-0.1f));faster.setOnClickListener(v->rate(0.1f));books.setOnClickListener(v->selectBooks());chapters.setOnClickListener(v->locations(false));bookmarks.setOnClickListener(v->locations(true));
        remote=new RemotePanel(this,connection);refreshConnectionStatus();
        boolean refreshed=state!=null&&state.getBoolean("appearance_refresh",false);
        if(refreshed&&state.getBoolean("appearance_ready",false)&&api!=null){doc=state.getString("appearance_doc","");name=state.getString("appearance_name","");voice=state.getString("appearance_voice","");renderScope=state.getString("appearance_scope","");bookFinished=state.getBoolean("appearance_finished");ordinal=state.getInt("appearance_ordinal");count=state.getInt("appearance_count");pcOrdinal=state.getInt("appearance_pc");phoneResume=state.getInt("appearance_resume",-1);selectedReady=!doc.isEmpty();}
        showTab(refreshed?2:api==null?2:0);if(api!=null&&!selectedReady)restoreBook();render();
        openFromFloating=getIntent().getBooleanExtra(FloatingReader.OPEN_READER,false);if(state!=null)floatingPermissionPending=state.getBoolean("floating_permission_pending");
        startupRefreshed=refreshed;
    }
    private void showStartupDialogsWhenFocused(){
        if(!launchDialogGate.take(resumed,hasWindowFocus(),isFinishing()||isDestroyed()))return;
        boolean openedNotes=releaseNotes.showOnUpgrade(api);if(api==null&&!openedNotes&&!startupRefreshed)configure();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)return;
        if(!launchFocused){launchFocused=true;DiagnosticEvents.record(this,"Launcher window focused");}
        h.post(this::showStartupDialogsWhenFocused);
    }
    /** Reparent the existing controls, preserving all listeners, playback and preview state. */
    private void layoutPlayer(Configuration config){
        boolean wide=config.orientation==Configuration.ORIENTATION_LANDSCAPE;
        if(playerRoot==null)return;
        playerWide=wide;
        View[] sections={playerHeading,title,subtitle,status,listeningCard,progress,playerMetrics,playerTransport,playerSpeedRow,playerTools};
        for(View v:sections)if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
        playerRoot.removeAllViews();
        playerRoot.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        playerRoot.setPadding(dp(18),dp(wide?4:8),dp(18),dp(wide?6:12));
        title.setTextSize(wide?22:26);subtitle.setTextSize(wide?13:15);status.setTextSize(wide?13:14);
        playerMore.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(wide?40:48)));
        int lines=PlayerScreenModel.previewLines(wide,config.screenHeightDp);
        previewText.setLines(lines);
        listeningCard.setPadding(dp(wide?12:16),dp(wide?8:12),dp(wide?12:16),dp(wide?2:6));
        readAlong.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(wide?40:44)));
        previous.setLayoutParams(new LinearLayout.LayoutParams(0,dp(wide?56:64),1));
        next.setLayoutParams(new LinearLayout.LayoutParams(0,dp(wide?56:64),1));
        int playSize=wide?64:82;play.setLayoutParams(new LinearLayout.LayoutParams(dp(playSize),dp(playSize)));
        int speedHeight=wide?44:48;slower.setLayoutParams(new LinearLayout.LayoutParams(dp(52),dp(speedHeight)));
        speedLabel.setLayoutParams(new LinearLayout.LayoutParams(dp(82),dp(speedHeight)));
        faster.setLayoutParams(new LinearLayout.LayoutParams(dp(52),dp(speedHeight)));
        for(Button b:new Button[]{books,chapters,bookmarks})b.setLayoutParams(new LinearLayout.LayoutParams(0,dp(wide?54:64),1));
        LinearLayout info=playerRoot,controls=playerRoot;
        if(wide){
            info=new LinearLayout(this);info.setOrientation(1);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1.15f);lp.rightMargin=dp(18);lp.gravity=Gravity.CENTER_VERTICAL;playerRoot.addView(info,lp);
            controls=new LinearLayout(this);controls.setOrientation(1);
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0,-2,1f);rp.gravity=Gravity.CENTER_VERTICAL;playerRoot.addView(controls,rp);
        }
        add(info,playerHeading,-2,wide?2:12);add(info,title,-2,2);add(info,subtitle,-2,wide?2:8);add(info,status,-2,wide?6:16);
        add(info,listeningCard,-2,wide?6:18);add(info,progress,7,wide?2:5);add(info,playerMetrics,-2,wide?0:16);
        add(controls,playerTransport,-2,wide?8:12);
        LinearLayout.LayoutParams speedParams=new LinearLayout.LayoutParams(-2,-2);speedParams.gravity=Gravity.CENTER_HORIZONTAL;speedParams.bottomMargin=dp(wide?6:12);controls.addView(playerSpeedRow,speedParams);
        add(controls,playerTools,-2,0);
        updatePlayerNav();playerView.scrollTo(0,0);
    }
    private void updatePlayerNav(){
        if(tabs==null)return;
        for(PlayerIconButton b:tabs)b.setLayoutParams(new LinearLayout.LayoutParams(0,dp(playerWide&&currentTab==0?48:58),1));
    }
    private void setPreviewText(String value){
        if(android.text.TextUtils.equals(previewText.getText(),value))return;
        paintedPreviewWord=null;previewText.setText(value);
    }
    private void updatePreviewWord(){
        if(previewText==null||!appearance.wordHighlight)return;
        int n=currentOrdinal();String value=preview.matches(doc,count)?preview.get(n):null;
        WordTiming.Frame frame=selectedReady&&!busy&&same()&&value!=null&&android.text.TextUtils.equals(value,previewText.getText())?PhonePlaybackService.wordFrame(doc,n):null;
        WordTiming.Span span=previewMarker.resolve(n,value,frame);
        if(span==paintedPreviewWord)return;
        paintedPreviewWord=span;previewText.markWord(span==null?-1:span.first,span==null?-1:span.end);
    }
    private void refreshPreviewWordUpdates(){
        h.removeCallbacks(previewWordTick);
        if(resumed&&currentTab==0&&reader==null&&appearance.wordHighlight)h.post(previewWordTick);
    }
    private Switch screenSwitch(String label){
        Switch sw=new Switch(this);sw.setText(label);sw.setTextColor(FG);sw.setTextSize(15);sw.setTypeface(Typeface.DEFAULT,Typeface.BOLD);sw.setPadding(dp(16),0,dp(16),0);sw.setGravity(Gravity.CENTER_VERTICAL);sw.setBackground(appearance.box(this,PANEL,14));
        int[][] states={{android.R.attr.state_checked},{}};sw.setThumbTintList(new android.content.res.ColorStateList(states,new int[]{ACCENT,MUTED}));sw.setTrackTintList(new android.content.res.ColorStateList(states,new int[]{INSET_CONTROL,BG}));return sw;
    }
    private void setScreenMode(int mode){ReaderScreenSettings.save(this,mode);refreshScreenMode();PhonePlaybackService.screenModeChanged();}
    private void refreshScreenMode(){
        int mode=ReaderScreenSettings.mode(this);
        if(keepScreenOn!=null)keepScreenOn.setChecked(mode==ReaderScreenPolicy.KEEP_ON);
        refreshSleepButton(playerSleep);if(reader!=null)refreshSleepButton(reader.sleepButton);
        ReaderScreenSettings.window(this,getWindow(),false);
        if(reader!=null)ReaderScreenSettings.window(this,reader.dialog.getWindow(),reader.rsvpMode&&reader.rsvpRunning);
        // Only reapply when sleep mode changes, not on every refresh: the
        // Appearance dialog must retain its live normal-brightness preview.
        boolean dim=PhonePlaybackService.sleepEnabled();
        if(brightnessSleepState==null||brightnessSleepState!=dim){
            brightnessSleepState=dim;appearance.brightness(getWindow());
            if(reader!=null)appearance.brightness(reader.dialog.getWindow());
        }
    }
    private Button sleepButton(){
        Button b=button("Zzz",false);b.setTextSize(12);b.setPadding(dp(3),0,dp(3),0);b.setMinWidth(0);b.setMinimumWidth(0);b.setSingleLine(true);b.setAllCaps(false);
        b.setOnClickListener(v->{if(!PhonePlaybackService.toggleSleep())Toast.makeText(this,"Start phone playback first.",Toast.LENGTH_SHORT).show();render();});
        b.setOnLongClickListener(v->{showSleepTimer();return true;});
        refreshSleepButton(b);return b;
    }
    private void refreshSleepButton(Button b){
        if(b==null)return;
        boolean on=PhonePlaybackService.sleepEnabled();
        String label=PhonePlaybackService.sleepLabel();
        if(!android.text.TextUtils.equals(label,b.getText()))b.setText(label);
        if(b.getTag()==null||!Boolean.valueOf(on).equals(b.getTag())){
            b.setTag(on);b.setTextColor(on?ON_ACCENT:ACCENT);b.setBackground(appearance.box(this,on?ACCENT:PANEL,12));
        }
        String info=on?"Sleep mode enabled. Tap to turn off; hold for duration.":"Sleep mode off. Tap to enable; hold for duration.";
        b.setContentDescription(info);b.setTooltipText(info);
    }
    private void showSleepTimer(){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(20),dp(8),dp(20),dp(12));
        add(panel,text("Audio plays for the selected time even if the screen turns off. Unlocking resets the countdown and resumes only timer-paused audio.",14,MUTED,false),-2,8);
        NumberPicker picker=new NumberPicker(this);picker.setMinValue(1);picker.setMaxValue(ReaderScreenPolicy.MINUTE_CHOICES);picker.setWrapSelectorWheel(false);
        String[] times=new String[ReaderScreenPolicy.MINUTE_CHOICES];for(int i=0;i<times.length;i++)times[i]=String.valueOf(ReaderScreenPolicy.fromMinuteIndex(i+1));
        picker.setDisplayedValues(times);picker.setValue(ReaderScreenPolicy.minuteIndex(ReaderScreenSettings.minutes(this)));picker.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);picker.setContentDescription("Sleep duration in five-minute increments");
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(160),dp(150));lp.gravity=Gravity.CENTER;panel.addView(picker,lp);
        TextView minutes=text("Minutes",14,FG,true);minutes.setGravity(Gravity.CENTER);add(panel,minutes,-2,4);
        Switch slow=screenSwitch("Reduce playback speed by 0.2");slow.setChecked(ReaderScreenSettings.slowPlayback(this));add(panel,slow,52,4);
        AlertDialog timerDialog=new AlertDialog.Builder(this).setTitle("Sleep timer").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
            picker.clearFocus();int value=ReaderScreenPolicy.fromMinuteIndex(picker.getValue());ReaderScreenSettings.minutes(this,value);ReaderScreenSettings.slowPlayback(this,slow.isChecked());PhonePlaybackService.sleepSettingsChanged(value);render();
        }).create();timerDialog.show();appearance.brightness(timerDialog.getWindow());
    }
    private void showAppearance(){
        if(busy||changingVoice){Toast.makeText(this,"Wait for the current book operation to finish.",Toast.LENGTH_SHORT).show();return;}
        new AppearanceDialog(this,appearance,next->{
            if(next.same(appearance))return;
            if(busy||changingVoice){Toast.makeText(this,"Wait for the current book operation to finish.",Toast.LENGTH_SHORT).show();return;}
            next.save(this);if(next.sameVisual(appearance)){appearance=next;appearance.brightness(getWindow());return;}appearanceRefresh=true;recreate();
        }).show();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);state.putBoolean("floating_permission_pending",floatingPermissionPending);
        if(appearanceRefresh){state.putBoolean("appearance_refresh",true);state.putBoolean("appearance_ready",selectedReady);state.putString("appearance_doc",doc);state.putString("appearance_name",name);state.putString("appearance_voice",voice);state.putString("appearance_scope",renderScope);state.putBoolean("appearance_finished",bookFinished);state.putInt("appearance_ordinal",currentOrdinal());state.putInt("appearance_count",count);state.putInt("appearance_pc",pcOrdinal);state.putInt("appearance_resume",phoneResume);}
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);DiagnosticEvents.record(this,"Launcher intent delivered to existing activity");setIntent(intent);openFromFloating=intent.getBooleanExtra(FloatingReader.OPEN_READER,false);showTab(api==null?2:0);if(openFromFloating)h.post(this::openFloatingReaderReturn);}
    private void openFloatingReaderReturn(){
        if(!openFromFloating||!resumed||busy||changingVoice||api==null)return;
        openFromFloating=false;getIntent().removeExtra(FloatingReader.OPEN_READER);
        PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;if(s.doc.isEmpty()||s.finished)return;
        if(reader!=null)reader.close();restoreBook();showTab(0);render();openReader();
    }
    private void floatingSettings(){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(20),dp(8),dp(20),dp(8));
        TextView info=text("Follow the spoken sentence over other apps. Drag to move; hold to return here. Close with × without stopping playback.",14,MUTED,false);add(panel,info,-2,12);
        TextView label=text("Background opacity: "+FloatingReader.opacity(this)+"%",16,FG,true);add(panel,label,-2,4);
        SeekBar slider=new SeekBar(this);slider.setMax(65);slider.setProgress(FloatingReader.opacity(this)-35);slider.setContentDescription("Floating reader background opacity");slider.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));slider.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));add(panel,slider,48,0);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int n,boolean user){label.setText("Background opacity: "+(n+35)+"%");}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Floating read along").setView(panel).setPositiveButton("Show overlay",(d,w)->{FloatingReader.opacity(this,35+slider.getProgress());requestFloatingReader();}).setNegativeButton("Cancel",null);
        if(PhonePlaybackService.floatingEnabled())b.setNeutralButton("Hide overlay",(d,w)->PhonePlaybackService.hideFloating());b.show();
    }
    private void requestFloatingReader(){
        PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;
        if(s.doc.isEmpty()||s.finished||changingVoice||(reader!=null&&reader.rsvpMode)){
            Toast.makeText(this,"Start audio playback first.",Toast.LENGTH_SHORT).show();return;
        }
        if(!android.provider.Settings.canDrawOverlays(this)){
            new AlertDialog.Builder(this).setTitle("Allow floating read along?").setMessage("Android requires permission to display the reading card over other apps. OpenReader does not inspect or record those apps. Enable the permission for OpenReader Remote, then return here.").setPositiveButton("Open settings",(d,w)->{
                floatingPermissionPending=true;
                try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:"+getPackageName())));}catch(RuntimeException e){floatingPermissionPending=false;Toast.makeText(this,"Overlay permission unavailable.",Toast.LENGTH_LONG).show();}
            }).setNegativeButton("Cancel",null).show();return;
        }
        if(PhonePlaybackService.showFloating()){if(reader!=null)reader.close();moveTaskToBack(true);}
        else Toast.makeText(this,"Start audio playback first.",Toast.LENGTH_SHORT).show();
    }
    private void showSavedAudio(){
        if(busy||changingVoice)return;
        final PhoneCache storage=PhoneCache.get(this);
        worker.submit(()->{long bytes=storage.usage();runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            String summary=String.format(Locale.US,"%s: %.1f MB saved / %d MB limit",storage.locationLabel(),bytes/(double)PhoneCache.MB,storage.limit());
            String[] options={storage.enabled()?"Automatic saving: On":"Automatic saving: Off","Storage location","Storage limit",storage.autoWhole()?"Auto-download whole book: On":"Auto-download whole book: Off","Clear saved audio"};
            new AlertDialog.Builder(this).setTitle("Saved audio").setMessage(summary+"\nAlready streamed sentences are stored with text and timings when available. Saving stops at the limit; nothing is automatically deleted. Offline mode plays only saved audio. Bridge 2.47+ supports rendering and downloading the whole book while listening.")
            .setPositiveButton("Manage",(d,w)->new PopupLists.Builder(this,appearance).setTitle("Manage saved audio").setItems(options,(dialog,i)->{
                if(i==0){storage.enabled(!storage.enabled());showSavedAudio();}
                else if(i==1){showStorageLocations();}
                else if(i==2){String[] labels={"256 MB","512 MB","1 GB","2 GB","4 GB","8 GB","16 GB","32 GB","64 GB","128 GB"};int[] values={256,512,1024,2048,4096,8192,16384,32768,65536,131072};new PopupLists.Builder(this,appearance).current(java.util.Arrays.binarySearch(values,storage.limit())).setTitle("Storage limit").setItems(labels,(q,k)->{storage.limit(values[k]);showSavedAudio();}).setNegativeButton("Cancel",null).show();}
                else if(i==3){
                    if(storage.autoWhole()){storage.autoWhole(false);lastAutomaticBook="";showSavedAudio();}
                    else new AlertDialog.Builder(this).setTitle("Automatically save whole books?").setMessage("When you start listening online, the PC will render the entire selected book as fast as OpenReader allows and the phone will save completed chapters. This may use substantial storage, PC resources and mobile data, so use Wi-Fi and set a suitable storage limit. Only one phone download runs at a time. Pausing the download keeps the PC render running.").setNegativeButton("Cancel",null).setPositiveButton("Enable",(q,k)->{storage.autoWhole(true);lastAutomaticBook="";if(same()&&PhonePlaybackService.snapshot.active)maybeAutoDownload();showSavedAudio();}).show();
                }
                else{if(PhonePlaybackService.snapshot.active||PhoneDownloadService.snapshot.running){Toast.makeText(this,"Pause playback and downloads before clearing saved audio.",Toast.LENGTH_LONG).show();return;}new AlertDialog.Builder(this).setTitle("Clear saved audio?").setMessage("Remove saved audio and text from the selected storage location? Other locations and PC books are unchanged.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(q,k)->worker.submit(()->{boolean ok=storage.clear();runOnUiThread(()->{Toast.makeText(this,ok?"Saved audio cleared":"Some files could not be removed",Toast.LENGTH_SHORT).show();showSavedAudio();});})).show();}
            }).setNegativeButton("Close",null).show()).setNegativeButton("Close",null).show();
        });});
    }
    private void switchOffline(PhoneCache storage){
        if(changingVoice||!PhonePlaybackService.canSwitchMode()){Toast.makeText(this,"Finish the voice change before switching modes.",Toast.LENGTH_LONG).show();return;}
        if(!storage.offline()&&PhoneDownloadService.snapshot.running){
            new AlertDialog.Builder(this).setTitle("Pause downloads and go offline?")
                .setMessage("Only the download transfer needs to pause. Playback continues with available saved audio. Your download resumes automatically when you switch back online.")
                .setNegativeButton("Cancel",null).setPositiveButton("Pause and switch",(d,w)->{
                    offlineSwitchPending=true;resumeCancelledOffline=false;
                    startService(new Intent(this,PhoneDownloadService.class).setAction(PhoneDownloadService.PAUSE_OFFLINE));
                    AlertDialog waiting=new AlertDialog.Builder(this).setTitle("Pausing downloads").setMessage("Waiting for the current transfer to close...").setNegativeButton("Cancel switch",null).create();
                    waiting.setOnDismissListener(dismissed->{if(offlineSwitchPending){offlineSwitchPending=false;resumeCancelledOffline=true;}});
                    waiting.show();waitOffline(storage,waiting,SystemClock.elapsedRealtime()+150000);
                }).show();return;
        }
        applyOffline(storage,!storage.offline());
    }
    private void waitOffline(PhoneCache storage,AlertDialog waiting,long deadline){
        if(isDestroyed()||isFinishing()||!waiting.isShowing())return;
        if(!PhoneDownloadService.snapshot.running){
            offlineSwitchPending=false;waiting.dismiss();if(!storage.offline())applyOffline(storage,true);return;
        }
        if(SystemClock.elapsedRealtime()>=deadline){
            waiting.dismiss();Toast.makeText(this,"Download is still stopping. Offline mode has not changed.",Toast.LENGTH_LONG).show();return;
        }
        h.postDelayed(()->waitOffline(storage,waiting,deadline),300);
    }
    private void applyOffline(PhoneCache storage,boolean value){
        if(changingVoice||!PhonePlaybackService.canSwitchMode()||value&&PhoneDownloadService.snapshot.running)return;
        boolean previousMode=storage.offline();if(previousMode==value)return;
        if(!storage.offline(value)){new AlertDialog.Builder(this).setTitle("Mode not changed").setMessage("Could not save your listening mode. Please try again.").setPositiveButton("OK",null).show();return;}
        if(!PhonePlaybackService.switchMode(value)){
            storage.offline(previousMode);render();Toast.makeText(this,"Could not switch listening mode. Try again.",Toast.LENGTH_LONG).show();return;
        }
        ++taskGeneration;busy=false;if(errorToast!=null)errorToast.cancel();
        if(libraryPanel!=null)libraryPanel.close();
        loadApi();preview.reset(doc,count);preparedFromSaved=false;preparedPcUnavailable=false;preparedWholeSaved=false;
        refreshConnectionStatus();
        // Keep the live or paused service snapshot; don't reprepare or seek the
        // book just because its transport changed. A different selection can be
        // prepared independently without touching the service.
        if(same())render();
        else if(api!=null&&!doc.isEmpty()){selectedReady=false;prepare(doc,name);}else render();
        if(offlineButton!=null){offlineButton.setChecked(storage.offline());offlineButton.setText(OfflineModePolicy.label(storage.offline()));}
        if(!value)DownloadRecovery.tryOfflineResume(this);
        errorToast=Toast.makeText(this,OfflineModePolicy.message(storage.offline()),Toast.LENGTH_LONG);errorToast.show();
    }
    private void showStorageLocations(){
        if(PhonePlaybackService.snapshot.active||PhoneDownloadService.snapshot.running){Toast.makeText(this,"Pause playback and downloads before switching storage.",Toast.LENGTH_LONG).show();return;}
        PhoneCache storage=PhoneCache.get(this);ArrayList<PhoneCache.Location> locations=storage.locations();String[] labels=new String[locations.size()];int selected=0;
        for(int i=0;i<locations.size();i++){PhoneCache.Location l=locations.get(i);labels[i]=l.label+" ("+String.format(Locale.US,"%.1f GB free",l.root.getParentFile().getUsableSpace()/(1024.0*PhoneCache.MB))+")";if(l.id.equals(storage.selectedLocation()))selected=i;}
        new PopupLists.Builder(this,appearance).setTitle("Storage location").setSingleChoiceItems(labels,selected,(d,i)->{
            PhoneCache.Location chosen=locations.get(i);if(chosen.id.equals(storage.selectedLocation())){d.dismiss();return;}
            d.dismiss();new AlertDialog.Builder(this).setTitle("Use "+chosen.label+"?").setMessage("New audio will be saved here. Existing audio stays in its original location. Switch back to access it. App-specific files are removed if the app is uninstalled.")
                .setNegativeButton("Cancel",null).setPositiveButton("Use location",(q,w)->{
                    if(PhonePlaybackService.snapshot.active||PhoneDownloadService.snapshot.running)return;
                    if(!PhonePlaybackService.snapshot.doc.isEmpty())send(PhonePlaybackService.STOP);
                    if(!storage.selectLocation(chosen.id)){Toast.makeText(this,"Storage unavailable",Toast.LENGTH_LONG).show();return;}
                    preview.reset(doc,count);selectedReady=false;if(api!=null&&!doc.isEmpty())prepare(doc,name);else render();
                    Toast.makeText(this,"Using "+chosen.label,Toast.LENGTH_SHORT).show();
                }).show();
        }).setNegativeButton("Close",null).show();
    }
    private JSONObject lastDownload(){
        try{
            JSONObject request=new JSONObject(getSharedPreferences(PhoneDownloadService.PREFS,MODE_PRIVATE).getString("last",""));
            if(api==null||!api.cacheHost.equals(request.optString("host"))||!api.cache.selectedLocation().equals(request.optString("location")))return null;
            return request;
        }catch(Exception e){return null;}
    }
    private void showDownloadOptions(){
        PhoneDownloadService.Snapshot s=PhoneDownloadService.snapshot;
        if(s.running){new AlertDialog.Builder(this).setTitle(s.title).setMessage(s.status+"\n"+s.done+" / "+s.total+" sentences saved. Progress is also shown in your notifications.")
            .setPositiveButton("Close",null).setNegativeButton("Pause",(d,w)->startService(new Intent(this,PhoneDownloadService.class).setAction(PhoneDownloadService.CANCEL))).show();return;}
        if(api==null||api.offline){
            if(api!=null&&DownloadRecovery.offlinePending(this,api.cacheHost,api.cache.selectedLocation()))
                new AlertDialog.Builder(this).setTitle("Download paused for Offline mode").setMessage("It will resume automatically when you switch online. Keep paused if you do not want that.")
                    .setPositiveButton("Done",null).setNegativeButton("Keep paused",(d,w)->DownloadRecovery.clearOffline(this)).show();
            else Toast.makeText(this,"Switch to online mode to download more audio.",Toast.LENGTH_LONG).show();return;
        }
        JSONObject last=lastDownload();
        if(!selectedReady&&last==null){Toast.makeText(this,"Choose a book in Library first.",Toast.LENGTH_LONG).show();return;}
        ArrayList<String> options=new ArrayList<>();
        if(selectedReady){options.add("Download current chapter");options.add("Choose chapter to download");options.add("Download whole book");}
        if(last!=null)options.add("Resume last download");
        new PopupLists.Builder(this,appearance).setTitle("Download for offline listening").setItems(options.toArray(new String[0]),(d,i)->{
            String option=options.get(i);
            if(option.equals("Resume last download")){try{JSONObject plan=last.getJSONObject("plan");confirmDownload(last.getString("book"),last.getString("label"),plan);}catch(Exception e){error(e);}return;}
            final String id=doc,book=name;final int total=count,current=currentOrdinal();
            if(option.equals("Download whole book")){planDownload(id,book,book,null,null);return;}
            task("Loading chapters...",()->api.get("/v1/chapters/"+id),j->{
                JSONArray list=j.optJSONArray("data");if(list==null||list.length()==0)throw new Exception("No chapters are available.");
                String[] labels=new String[list.length()];int[] starts=new int[list.length()];
                for(int k=0;k<list.length();k++){JSONObject row=list.getJSONObject(k);labels[k]=row.optString("title","Chapter "+(k+1));starts[k]=row.optInt("startOrdinal",-1);}
                int selected=ChapterIndex.current(starts,current);
                DialogInterface.OnClickListener choice=(dialog,k)->{
                    try{JSONObject row=list.getJSONObject(k);DownloadRange range=DownloadRange.chapter(row.getInt("startOrdinal"),row.getInt("endOrdinal"),total);
                        planDownload(id,book,labels[k],range.start,range.end);
                    }catch(Exception e){error(e);}
                };
                if(option.equals("Download current chapter")){if(selected<0)throw new Exception("No current chapter.");choice.onClick(null,selected);}
                else showCurrentList("Download chapter","chapter",labels,selected,choice);
            });
        }).setNegativeButton("Close",null).show();
    }
    private void planDownload(String id,String book,String label,Integer start,Integer end){
        task("Preparing download estimate...",()->api.post("/v1/phone/download-plan",PhoneApi.data("documentId",id,"start",start==null?JSONObject.NULL:start,"end",end==null?JSONObject.NULL:end)),plan->confirmDownload(book,label,plan));
    }
    private void confirmDownload(String book,String label,JSONObject plan){
        if(api==null||api.offline||PhoneDownloadService.snapshot.running)return;
        final PhoneApi a=api;final String location=a.cache.selectedLocation();
        worker.submit(()->{long remaining=a.cache.remaining();String where=a.cache.locationLabel();runOnUiThread(()->{
            if(isDestroyed()||isFinishing()||api!=a||!location.equals(a.cache.selectedLocation()))return;
            int n=plan.optInt("end")-plan.optInt("start");long estimate=plan.optLong("estimatedBytes");
            String message=String.format(Locale.US,"%,d sentences\nEstimated total: %.0f MB (already saved audio will be reused)\n%s: %.0f MB available within your storage limit.",n,estimate/(double)PhoneCache.MB,where,remaining/(double)PhoneCache.MB);
            if(estimate>remaining)message+="\nThe full download may exceed the current limit. You can increase it in Saved audio.";
            boolean whole=plan.optInt("start")==0&&plan.optInt("end")==plan.optInt("count");
            message+=whole?"\n\nThe PC renders the whole book at full available speed while you listen. Completed chapters are saved as they become available. Pausing the phone download leaves the PC rendering. Use Wi-Fi for large downloads.":"\n\nUse Wi-Fi for large downloads. Chapter-only downloads wait for playback to pause. Progress stays in your notifications.";
            new AlertDialog.Builder(this).setTitle("Download "+label+"?").setMessage(message).setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{
                if(api!=a||PhoneDownloadService.snapshot.running||!location.equals(a.cache.selectedLocation()))return;
                Intent i=new Intent(this,PhoneDownloadService.class).setAction(PhoneDownloadService.START).putExtra("base",a.base).putExtra("key",a.key).putExtra("plan",plan.toString()).putExtra("book",book).putExtra("label",label).putExtra("location",location);startForegroundService(i);
                Toast.makeText(this,"Download started",Toast.LENGTH_SHORT).show();
            }).show();
        });});
    }
    private void loadApi(){
        if(api!=null)api.retire();base=connection.base;key=connection.pairKey;try{api=new PhoneApi(this,base,key,PhoneCache.get(this).offline());}catch(Exception e){api=null;}
    }
    private void refreshConnectionStatus(){
        final PhoneApi a=api;long now=SystemClock.elapsedRealtime();
        if(a!=null&&a==authorizationApi&&currentTab==2&&now-authorizationStarted<1000)return;
        final int request=++authorizationGeneration;
        connectionStatus.setTextColor(MUTED);
        connectionStatus.setText(a==null?"Not paired. Connect Tailscale and enter the PC address and pairing key.":"Private Tailscale connection configured");
        if(a!=null&&a.offline){connectionStatus.setText("Offline mode: PC connection disabled for phone playback");return;}
        if(a==null||currentTab!=2||authorizationWorker.isShutdown())return;
        authorizationApi=a;authorizationStarted=now;
        authorizationWorker.submit(()->{
            try{
                AuthorizationNotice notice=PhoneApi.authorizationNotice(a.authorizationStatus());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()||api!=a||request!=authorizationGeneration)return;
                    String summary="Private Tailscale connection configured";
                    if(notice.actionRequired()){
                        connectionStatus.setTextColor(WARNING);
                        summary+="\n\n"+notice.warning();
                    }else if("ready".equals(notice.status))summary+="\nOpenReader authorization ready.";
                    connectionStatus.setText(summary);
                });
            }catch(Exception ignored){/* Keep the neutral connection label if authorization cannot be checked. */}
        });
    }
    private void showTab(int tab){
        if(tabs==null)return;currentTab=tab;content.removeAllViews();
        View page=tab==0?playerView:tab==1?remote.view:optionsView;
        content.addView(page,new FrameLayout.LayoutParams(-1,-1));
        for(int i=0;i<tabs.length;i++){
            boolean active=i==tab;flatButton(tabs[i],PANEL);tabs[i].setIconColor(active?ACCENT:FG);tabs[i].setTextColor(active?ACCENT:FG);tabs[i].setSelected(active);
        }
        updatePlayerNav();refreshPreviewWordUpdates();if(remote!=null)remote.setVisible(resumed&&tab==1);if(tab==2)refreshConnectionStatus();else if(tab==0)render();
    }
    private void restoreBook(){
        PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;
        if(!s.doc.isEmpty()){doc=s.doc;name=s.title;ordinal=s.ordinal;count=s.count;speed=s.speed;voice=s.voice;renderScope=s.scope;bookFinished=s.finished;selectedReady=true;pcOrdinal=-1;phoneResume=ordinal;return;}
        SharedPreferences p=playerPreferences();
        String saved=base.equals(p.getString("last_base",""))?p.getString("last_doc",""):"";
        if(saved.matches("[a-f0-9]{64}")){prepare(saved,p.getString("last_title","Current book"));return;}
        if(api.offline)return; // No PC reader lookup is needed to open the saved library.
        task("Connecting to PC...",()->api.get("/v1/reader"),j->{
            JSONObject d=j.optJSONObject("document");if(d!=null&&d.optString("id").matches("[a-f0-9]{64}"))prepare(d.optString("id"),d.optString("name","Current book"));
        });
    }
    private void playbackActions(){
        ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        if(selectedReady&&!busy){if(api!=null&&!api.offline){labels.add("Change voice"+(voice.isEmpty()?"":" ("+voice+")"));actions.add(()->chooseVoice());labels.add("Use PC position");actions.add(()->task("Loading PC position...",()->api.post("/v1/phone/prepare",PhoneApi.data("documentId",doc)),r->selectPosition(r.getInt("ordinal"))));}if(phoneResume>=0){labels.add("Resume saved phone position");actions.add(()->selectPosition(phoneResume));}}
        PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;
        if(!s.doc.isEmpty()&&!changingVoice){labels.add("Floating read along");actions.add(()->floatingSettings());if(s.interrupted){labels.add("Stay paused");actions.add(()->send(PhonePlaybackService.PAUSE));}labels.add("Stop phone playback");actions.add(()->send(PhonePlaybackService.STOP));}
        if(labels.isEmpty()){Toast.makeText(this,"Choose a book first",Toast.LENGTH_SHORT).show();return;}
        new PopupLists.Builder(this,appearance).setTitle("Playback actions").setItems(labels.toArray(new String[0]),(d,i)->actions.get(i).run()).setNegativeButton("Cancel",null).show();
    }
    private void openBridgeUpdates(){
        if(api==null){Toast.makeText(this,"Set your PC connection first",Toast.LENGTH_SHORT).show();return;}if(api.offline){Toast.makeText(this,"Switch online to update the PC bridge.",Toast.LENGTH_SHORT).show();return;}
        if(bridgeUpdateDialog!=null)bridgeUpdateDialog.close();
        bridgeUpdateDialog=new BridgeUpdateDialog(this,api);bridgeUpdateDialog.show();
    }
    private void chooseVoice(){
        if(api==null||doc.isEmpty()||!selectedReady||busy)return;
        final String id=doc;final PhoneApi a=api;
        task("Loading voices...",()->{
            try{return a.voiceInfo(id);}catch(PhoneApi.HttpError e){if(e.status==404)throw new Exception("Install the new Windows bridge manager on the PC to change voices.");throw e;}
        },j->{
            if(api!=a||!doc.equals(id))return;
            voice=voiceLabel(j);
            if(j.optBoolean("needsAuthorization",false)){
                new AlertDialog.Builder(this).setTitle("Authorize voice changes")
                    .setMessage("Open the OpenReader Remote manager on your PC, choose Authorize and approve document write access in your browser. Existing pairing and reading positions stay the same.")
                    .setPositiveButton("OK",null).show();return;
            }
            if(!"kokoro".equals(j.optString("provider"))||!j.optBoolean("editable",false)){
                new AlertDialog.Builder(this).setTitle("Voice selection unavailable")
                    .setMessage("Phone voice changes currently support an editable local Kokoro voice. Check OpenReader Desktop.")
                    .setPositiveButton("OK",null).show();return;
            }
            JSONArray choices=j.optJSONArray("voices");
            ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
            String current=j.optString("voice","");
            if(choices!=null)for(int k=0;k<choices.length();k++){
                JSONObject row=choices.optJSONObject(k);if(row==null)continue;
                String choice=row.optString("id","");if(choice.isEmpty()||ids.contains(choice))continue;
                String label=row.optString("name",choice);
                ids.add(choice);labels.add(label+(choice.equals(current)?" (current)":""));
            }
            if(ids.isEmpty()){Toast.makeText(this,"No local voices returned",Toast.LENGTH_SHORT).show();return;}
            final Object override=j.isNull("override")?JSONObject.NULL:j.opt("override");
            new PopupLists.Builder(this,appearance).current(ids.indexOf(current)).setTitle("Voice for this book")
                .setItems(labels.toArray(new String[0]),(d,n)->{
                    String choice=ids.get(n);if(choice.equals(current))return;
                    if(api!=a||!doc.equals(id)||busy)return;
                    String label=labels.get(n);
                    new AlertDialog.Builder(this).setTitle("Use "+label+"?")
                        .setMessage("Changes this book's voice on your PC and phone, not your default voice. Playback restarts from the current sentence if it is playing.")
                        .setPositiveButton("Change voice",(confirm,w)->changeVoice(a,id,choice,override))
                        .setNegativeButton("Cancel",null).show();
                }).setNegativeButton("Cancel",null).show();
        });
    }
    private static String voiceLabel(JSONObject response){
        String label=response.optString("voiceName","");return label.isEmpty()?response.optString("voice",""):label;
    }
    private void changeVoice(PhoneApi a,String id,String choice,Object expectedOverride){
        if(busy||api!=a||!doc.equals(id)||!selectedReady)return;
        PhoneDownloadService.Snapshot download=PhoneDownloadService.snapshot;
        if(download.running&&download.host.equals(a.cacheHost)&&download.doc.equals(id)){
            Toast.makeText(this,"Pause this book's download before changing its voice.",Toast.LENGTH_LONG).show();return;
        }
        PhonePlaybackService.Snapshot snapshot=PhonePlaybackService.snapshot;
        final boolean hasSession=id.equals(snapshot.doc);
        final int selected=hasSession?snapshot.ordinal:ordinal;
        final int previousCount=count,previousPhoneResume=phoneResume;
        final String request=java.util.UUID.randomUUID().toString();
        // Selection is confirmed; only now may playback be closed.
        changingVoice=true;busy=true;ordinal=selected;status.setText("Changing book voice...");render();
        if(hasSession)try{
            startService(new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.RELEASE_VOICE)
                .putExtra("request",request).putExtra("doc",id));
        }catch(Exception e){changingVoice=false;busy=false;error(e);render();return;}
        worker.submit(()->{
            int target=selected;boolean resume=false,accepted=false;JSONObject prepared=null,changed=null;Exception failure=null;
            try{
                if(hasSession){
                    long deadline=SystemClock.elapsedRealtime()+35000;
                    while(true){
                        PhonePlaybackService.VoiceRelease release=PhonePlaybackService.voiceRelease;
                        if(release!=null&&request.equals(release.request)){target=release.ordinal;resume=release.wasActive;break;}
                        if(SystemClock.elapsedRealtime()>=deadline)throw new Exception("The old audio session is still closing. Try again once it has stopped.");
                        Thread.sleep(100);
                    }
                }
                JSONObject body=PhoneApi.data("voice",choice,"expectedOverride",expectedOverride==null?JSONObject.NULL:expectedOverride);
                // Only retry a rejection known to be an active old session;
                // never replay an uncertain write or a stale override.
                for(int attempt=0;;attempt++){
                    try{changed=a.changeVoice(id,body);accepted=true;break;}
                    catch(PhoneApi.HttpError e){
                        if(!e.isSessionActive()||attempt>=4||!hasSession)throw e;
                        Thread.sleep(650);
                    }
                }
                prepared=a.post("/v1/phone/prepare",PhoneApi.data("documentId",id));a.rememberBook(id,name,prepared);
                if(prepared.optInt("count",0)<=0)throw new Exception("The new reading plan is unavailable");
            }catch(Exception e){failure=e;}
            final int newPosition=target;final boolean restart=resume,applied=accepted;
            final JSONObject result=prepared,voiceResult=changed;final Exception problem=failure;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||api!=a||!doc.equals(id))return;
                changingVoice=false;busy=false;
                if(result!=null&&result.optInt("count",0)>0){
                    count=result.optInt("count",previousCount);renderScope=result.optString("renderScope",renderScope);bookFinished=false;pcOrdinal=result.optInt("ordinal",pcOrdinal);
                    phoneResume=result.isNull("phoneResume")?previousPhoneResume:result.optInt("phoneResume",previousPhoneResume);
                    if(phoneResume>=count)phoneResume=-1;
                }
                ordinal=Math.max(0,Math.min(Math.max(0,count-1),newPosition));
                if(applied){preparedFromSaved=false;preparedPcUnavailable=false;preparedWholeSaved=false; if(voiceResult!=null)voice=voiceLabel(voiceResult);}
                selectedReady=true;render();
                if(problem!=null){
                    String message=applied?"Voice saved but preparation failed. Press Play to retry.":problem instanceof PhoneApi.HttpError&&"BACKGROUND_TRANSFER_ACTIVE".equals(((PhoneApi.HttpError)problem).code)
                        ?"Pause this book's background download before changing the voice. Your reading position is kept.":problem instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)problem).status==409
                        ?"Voice change could not be completed. Reload the voice list and try again. Your sentence position is kept."
                        :problem instanceof PhoneApi.HttpError&&"VOICE_AUTH_REQUIRED".equals(((PhoneApi.HttpError)problem).code)
                        ?"Open the Windows manager and Authorize OpenReader again to grant document voice changes."
                        :problem instanceof PhoneApi.HttpError&&((PhoneApi.HttpError)problem).status==404
                        ?"Install the new Windows bridge manager on your PC."
                        :"Voice change not confirmed. Your sentence position is kept. Reload voices before retrying.";
                    new AlertDialog.Builder(this).setTitle("Voice change").setMessage(message).setPositiveButton("OK",null).show();
                    return;
                }
                if(restart&&resumed){
                    try{play();}catch(Exception e){Toast.makeText(this,"Voice saved. Press Play to resume.",Toast.LENGTH_LONG).show();}
                }else Toast.makeText(this,"Voice saved for this book.",Toast.LENGTH_SHORT).show();
            });
        });
    }
    private void configure(){
        if(busy){Toast.makeText(this,"Wait for the current book request to finish.",Toast.LENGTH_SHORT).show();return;}
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setPadding(dp(20),dp(8),dp(20),dp(8));
        EditText address=new EditText(this);address.setSingleLine(true);address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);address.setHint("https://pc-name.tailnet.ts.net");address.setText(base);
        EditText password=new EditText(this);password.setSingleLine(true);password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setHint("Pairing key shown on PC");password.setText(key);layout.addView(address);layout.addView(password);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Private bridge").setMessage("Use the Tailscale Serve HTTPS address printed by the PC. Enter its pairing key.").setView(layout).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{
            String b=address.getText().toString().trim().replaceAll("/+$",""),k=password.getText().toString().trim();
            if(!ConnectionStore.validBase(b)){address.setError("Use a private https://.ts.net address");return;}
            if(!k.matches("[A-Za-z0-9_-]{32,128}")){password.setError("Enter the full PC pairing key");return;}
            if(b.equals(base)&&k.equals(key)){dialog.dismiss();return;}
            if(PhoneDownloadService.snapshot.running){Toast.makeText(this,"Pause downloads before changing the paired PC.",Toast.LENGTH_LONG).show();return;}
            java.util.function.BiConsumer<Boolean,String> apply=(samePc,identity)->{try{
                if(PhoneDownloadService.snapshot.running){Toast.makeText(this,"Pause downloads before changing the paired PC.",Toast.LENGTH_LONG).show();return;}
                boolean wasPlaying=!PhonePlaybackService.snapshot.doc.isEmpty();
                connection.save(b,k,samePc,identity);loadApi();if(wasPlaying)send(PhonePlaybackService.STOP);
                SharedPreferences prefs=playerPreferences();
                if(samePc&&prefs.getString("last_doc","").matches("[a-f0-9]{64}"))prefs.edit().putString("last_base",b).apply();
                else prefs.edit().remove("last_base").remove("last_doc").remove("last_title").apply();
                doc="";name="";count=0;ordinal=0;phoneResume=-1;voice="";renderScope="";bookFinished=false;selectedReady=false;
                remote.close();remote=new RemotePanel(this,connection);refreshConnectionStatus();dialog.dismiss();showTab(0);render();
                if(!wasPlaying)restoreBook();
            }catch(Exception e){password.setError("Could not save credentials or verify the stored PC identity.");}};
            java.util.function.Consumer<Boolean> verify=samePc->{
                final String known=base.isEmpty()||key.isEmpty()?"":ConnectionStore.knownBridge(this,base,key);
                if(samePc&&!StoredAudio.validScope(known)){
                    password.setError("Keep the old connection, update its PC bridge to v2.72 and open Options online before changing the key/address. Or choose Different PC; existing files stay.");
                    return;
                }
                if(PhoneCache.get(this).offline()){
                    if(samePc){password.setError("Switch online to verify the PC before reusing saved audio.");return;}
                    apply.accept(false,"");return;
                }
                dialog.getButton(-1).setEnabled(false);
                authorizationWorker.submit(()->{
                    String verified="";
                    try{verified=new PhoneApi(this,b,k,false).probeBridgeIdentity();}catch(Exception ignored){}
                    final String id=verified;
                    runOnUiThread(()->{
                        if(isDestroyed()||!dialog.isShowing())return;dialog.getButton(-1).setEnabled(true);
                        if(samePc&&!CacheIdentity.sameBridge(known,id)){password.setError("The same PC could not be verified. Existing audio was not changed.");return;}
                        apply.accept(samePc,id);
                    });
                });
            };
            if(!base.isEmpty()&&!key.isEmpty()){
                new AlertDialog.Builder(this).setTitle("Is this the same PC?")
                    .setMessage("Same PC keeps its existing saved audio and queue only after verifying the previously known PC identity. Different PC keeps storage separate. Existing files are never deleted or moved. Changing the connection stops current playback.")
                    .setPositiveButton("Same PC",(d,i)->verify.accept(true))
                    .setNeutralButton("Different PC",(d,i)->verify.accept(false)).setNegativeButton("Cancel",null).show();
            }else verify.accept(false);
        }));dialog.show();
    }
    private void refreshSkipRules(){
        if(skipButton!=null)skipButton.setText("Auto-skip rules ("+skipStore.active().size()+" active)");
        if(reader!=null){reader.rules=skipStore.active();reader.adapter.notifyDataSetChanged();}
    }
    private void addSkipRule(String sample,int selectedOrdinal,boolean returnToOptions){
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(18),dp(8),dp(18),dp(8));
        EditText prefix=new EditText(this);prefix.setSingleLine(true);prefix.setHint("Example: TL note: or #separator");prefix.setText(AutoSkipRules.suggest(sample));prefix.setSelectAllOnFocus(true);form.addView(prefix);
        TextView explanation=text("Matches the start of a sentence, ignoring capitalization, brackets and spaces around the colon. Use #number for standalone markers like #123 and #separator for punctuation/symbol-only lines like ...... or ***. Only matching sentences are skipped, across all books on this phone. Saving a rule enables auto-skip.",14,MUTED,false);form.addView(explanation);
        TextView preview=text("",14,FG,false);preview.setPadding(0,dp(8),0,0);form.addView(preview);
        Runnable previewRule=()->{
            String rule=AutoSkipRules.prefix(prefix.getText().toString());
            String result=sample==null?"Enter a label ending in ':', #number or #separator.":AutoSkipRules.matches(sample,rule)?"This sentence matches.":"This sentence does not match.";
            if(AutoSkipRules.NUMBER_MARKER.equals(rule))result+=" Skips only standalone # followed by digits (e.g. #123, #456).";
            else if(AutoSkipRules.SEPARATOR.equals(rule))result+=" Skips standalone punctuation or symbols only; sentences with letters or numbers stay.";
            else if(!rule.isEmpty()&&!rule.endsWith(":"))result+=" A word-only prefix may also match ordinary story text.";
            preview.setText(result);
        };
        prefix.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){previewRule.run();}public void afterTextChanged(android.text.Editable e){}});
        previewRule.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Auto-skip matching sentences?").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save rule",null).create();
        dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{
            try{String rule=AutoSkipRules.prefix(prefix.getText().toString());if(rule.isEmpty()){prefix.setError("Enter a prefix, #number or #separator");return;}
                if(sample!=null&&!AutoSkipRules.matches(sample,rule)){prefix.setError("Rule must match the selected sentence");return;}
                skipStore.add(rule);refreshSkipRules();dialog.dismiss();
                if(selectedOrdinal>=0&&selectedOrdinal==currentOrdinal()&&selectedReady&&!busy){
                    if(selectedOrdinal+1<count)selectPosition(selectedOrdinal+1);
                    else if(same())selectPosition(selectedOrdinal); // let the service end a matched final sentence
                }
                Toast.makeText(this,"Auto-skip rule saved",Toast.LENGTH_SHORT).show();if(returnToOptions)manageSkipRules();
            }catch(Exception e){prefix.setError(e.getMessage()==null?"Could not save rule":e.getMessage());}
        }));dialog.show();
    }
    private void manageSkipRules(){
        ArrayList<SkipRuleStore.Rule> rules=skipStore.read();String[] labels=new String[rules.size()];
        for(int i=0;i<labels.length;i++)labels[i]=rules.get(i).prefix+(rules.get(i).enabled?" (on)":" (off)");
        AlertDialog.Builder builder=new PopupLists.Builder(this,appearance).setTitle(skipStore.enabled()?"Auto-skip rules":"Auto-skip rules (paused)");
        if(labels.length==0)builder.setMessage("Long-press a sentence in Read along to create a rule, or add a prefix, #number or #separator here.");
        else builder.setItems(labels,(d,i)->{
            SkipRuleStore.Rule rule=rules.get(i);
            new PopupLists.Builder(this,appearance).setTitle(rule.prefix).setItems(new String[]{rule.enabled?"Disable rule":"Enable rule","Delete rule"},(which,j)->{
                try{skipStore.change(rule.prefix,j==1?null:!rule.enabled);refreshSkipRules();manageSkipRules();}catch(Exception e){error(e);}
            }).setNegativeButton("Cancel",(d2,w)->manageSkipRules()).show();
        });
        builder.setPositiveButton("Add rule",(d,w)->addSkipRule(null,-1,true))
            .setNeutralButton(skipStore.enabled()?"Pause all":"Enable all",(d,w)->{skipStore.setEnabled(!skipStore.enabled());refreshSkipRules();manageSkipRules();})
            .setNegativeButton("Close",null).show();
    }
    private void backgroundSettings(){
        PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        boolean exempt=power.isIgnoringBatteryOptimizations(getPackageName());
        new AlertDialog.Builder(this).setTitle("Background audio")
            .setMessage(exempt?"OpenReader Remote is already exempt. In Android battery settings, also allow Tailscale to run in the background.":"Android currently optimizes this app. Allow unrestricted background playback to help keep narration streaming with the screen locked. Also allow Tailscale in Android battery settings. This can increase battery use.")
            .setPositiveButton(exempt?"Open settings":"Continue",(d,w)->{
                try{
                    Intent i=exempt?new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS):new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,android.net.Uri.parse("package:"+getPackageName()));
                    startActivity(i);
                }catch(ActivityNotFoundException|SecurityException e){
                    try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));}
                    catch(Exception ignored){Toast.makeText(this,"Open Android Settings > Apps > OpenReader Remote > Battery",Toast.LENGTH_LONG).show();}
                }
            }).setNegativeButton("Cancel",null).show();
    }
    private int dp(float v){return (int)(getResources().getDisplayMetrics().density*v+0.5f);}private GradientDrawable box(int c){return appearance.box(this,c,14);}
    private TextView text(String s,int size,int c,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(c);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    // Flat rounded controls retain tactile ripple feedback without framework
    // elevation casting dark outlines on the surrounding dark cards.
    private void tintButton(View b,int color){
        b.setStateListAnimator(null);b.setElevation(0f);b.setTranslationZ(0f);
        int ripple=appearance.ripple(color==ACCENT);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ripple),box(color),null));
    }
    private void flatButton(View v,int surface){
        v.setStateListAnimator(null);v.setElevation(0f);v.setTranslationZ(0f);
        v.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(appearance.ripple(false)),null,box(Color.WHITE)));
    }
    private void circleButton(View v,int color){
        v.setStateListAnimator(null);v.setElevation(0f);v.setTranslationZ(0f);
        GradientDrawable shape=new GradientDrawable();shape.setShape(GradientDrawable.OVAL);shape.setColor(color);
        v.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(appearance.ripple(true)),shape,null));
    }
    private PlayerIconButton iconButton(PlayerIconButton.Icon icon,String label){
        PlayerIconButton b=new PlayerIconButton(this,icon,label,FG);flatButton(b,BG);return b;
    }
    private TransportButton transportButton(TransportButton.Icon icon,String label,boolean primary,int size){TransportButton b=new TransportButton(this,icon,label,size);tintButton(b,primary?ACCENT:PANEL);b.setTextColor(primary?ON_ACCENT:FG);return b;}
    private Button button(String s,boolean primary){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(15);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);tintButton(b,primary?ACCENT:PANEL);b.setTextColor(primary?ON_ACCENT:FG);return b;}
    private void add(LinearLayout root,View v,int height,int gap){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(gap);root.addView(v,lp);}
    private void row(LinearLayout root,Button a,Button b){LinearLayout r=new LinearLayout(this);r.setOrientation(0);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(54),1);p.rightMargin=dp(8);r.addView(a,p);r.addView(b,new LinearLayout.LayoutParams(0,dp(54),1));add(root,r,-2,12);}
    @Override protected void onResume(){super.onResume();resumed=true;if(!launchResumed){launchResumed=true;DiagnosticEvents.record(this,"Launcher activity resumed");}h.post(this::showStartupDialogsWhenFocused);refreshScreenMode();PhonePlaybackService.playerVisible(true);if(floatingPermissionPending){floatingPermissionPending=false;if(android.provider.Settings.canDrawOverlays(this))h.post(this::requestFloatingReader);}DownloadRecovery.tryStart(this,false);if(!offlineSwitchPending)DownloadRecovery.tryOfflineResume(this);if(currentTab==2)refreshConnectionStatus();if(remote!=null)remote.setVisible(currentTab==1);if(batteryStatus!=null){PowerManager p=(PowerManager)getSystemService(POWER_SERVICE);batteryStatus.setText(p.isIgnoringBatteryOptimizations(getPackageName())?"Background battery: unrestricted":"Background battery: optimized (may interrupt locked-screen streaming)");}if(reader!=null&&!reader.rsvpMode&&same()&&PhonePlaybackService.snapshot.active){reader.setFollowing(true);reader.current=-1;reader.jumpOnUpdate=true;}if(reader!=null)reader.startWordUpdates();refreshPreviewWordUpdates();h.removeCallbacks(tick);h.post(tick);} @Override protected void onPause(){super.onPause();resumed=false;PhonePlaybackService.playerVisible(false);h.removeCallbacks(previewWordTick);if(reader!=null){reader.stopWordUpdates();reader.pauseRsvp();}if(remote!=null)remote.setVisible(false);h.removeCallbacks(tick);} @Override protected void onDestroy(){if(reader!=null)reader.close();if(libraryPanel!=null)libraryPanel.close();libraryLoader.shutdownNow();if(remote!=null)remote.close();if(bridgeUpdateDialog!=null)bridgeUpdateDialog.close();if(releaseNotes!=null)releaseNotes.close();++authorizationGeneration;authorizationWorker.shutdownNow();worker.shutdownNow();offlineWorker.shutdownNow();previewLoader.shutdownNow();if(errorToast!=null)errorToast.cancel();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);layoutPlayer(config);if(reader!=null)reader.layoutReader();}
    private boolean same(){return !(reader!=null&&reader.rsvpMode)&&!doc.isEmpty()&&doc.equals(PhonePlaybackService.snapshot.doc);}
    private void render(){
        if(title==null)return;
        refreshScreenMode();
        if(downloadButton!=null){PhoneDownloadService.Snapshot d=PhoneDownloadService.snapshot;downloadButton.setText(d.running?"Download: "+d.done+"/"+d.total:("Download complete".equals(d.status)?"Download complete - "+d.total+" sentences":"Download chapters or book"));}
        PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;boolean same=same(),active=same&&s.active;
        if(same&&!busy){ordinal=s.ordinal;count=s.count;speed=s.speed;selectedReady=true;bookFinished=s.finished;if(!s.scope.isEmpty())renderScope=s.scope;if(!s.voice.isEmpty())voice=s.voice;status.setText(s.status);}
        else if(!busy)status.setText(api==null?"Connect your PC in Options":selectedReady?(bookFinished?"Finished":api.offline?"Ready to listen offline":preparedFromSaved?"Ready to play saved audio":"Ready to listen"):(api.offline?"Choose a saved book":"Choose a book"));
        if(offlineButton!=null){boolean mode=PhoneCache.get(this).offline();offlineButton.setChecked(mode);offlineButton.setText(OfflineModePolicy.label(mode));}
        if(api!=null&&api.offline&&!status.getText().toString().startsWith("Offline mode ON"))status.setText("Offline mode ON  \u00b7  "+status.getText());
        PlayerScreenModel.BookTitle book=PlayerScreenModel.title(name);
        title.setText(book.title);subtitle.setText(book.subtitle+(voice.isEmpty()?"":(book.subtitle.isEmpty()?"":"  \u00b7  ")+voice));subtitle.setVisibility(subtitle.getText().length()==0?View.GONE:View.VISIBLE);
        detail.setText(selectedReady?String.format(Locale.US,"%,d / %,d sentences",Math.min(count,ordinal+1),count):"Select a book to begin.");
        int progressValue=selectedReady?PlayerScreenModel.progress(ordinal,count):0;progress.setProgress(progressValue);percent.setText(selectedReady?((progressValue+50)/100)+"%":"");
        boolean sleepSlow=PhonePlaybackService.sleepEnabled()&&ReaderScreenSettings.slowPlayback(this);
        float shownSpeed=ReaderScreenPolicy.playbackSpeed(speed,PhonePlaybackService.sleepEnabled(),sleepSlow);
        speedLabel.setText(String.format(Locale.US,"%.1fx",shownSpeed));
        String rateInfo=sleepSlow?String.format(Locale.US,"Sleep playback speed %.1fx; normal speed %.1fx",shownSpeed,speed):String.format(Locale.US,"Playback speed %.1fx",speed);
        speedLabel.setContentDescription(rateInfo);speedLabel.setTooltipText(rateInfo);
        play.setIcon(active?TransportButton.Icon.PAUSE:bookFinished?TransportButton.Icon.NEXT:TransportButton.Icon.PLAY,active?"Pause phone playback":bookFinished?"Choose next book":same?"Resume phone playback":"Play on phone");
        String link=bookFinished?"Choose next book  \u2192":"Read along  \u2192";if(!android.text.TextUtils.equals(readAlong.getText(),link))readAlong.setText(link);
        boolean ready=api!=null&&!busy&&selectedReady;
        play.setEnabled(!changingVoice&&(ready||active));previous.setEnabled(ready&&ordinal>0);next.setEnabled(ready&&(count<=0||ordinal<count-1));
        books.setEnabled(api!=null&&!busy);chapters.setEnabled(ready);bookmarks.setEnabled(ready);readAlong.setEnabled(ready);listeningCard.setEnabled(ready);
        slower.setEnabled(!changingVoice&&speed>0.51f);faster.setEnabled(!changingVoice&&speed<2.99f);connectionButton.setEnabled(!busy);
        for(Button b:new Button[]{play,previous,next,books,chapters,bookmarks,slower,faster,readAlong})b.setAlpha(b.isEnabled()?1f:0.45f);
        if(reader!=null)reader.update();
        else if(currentTab==0){renderPreview(api!=null&&selectedReady);updatePreviewWord();}
    }
    private void renderPreview(boolean ready){
        if(previewApi!=api||!preview.matches(doc,count)){previewApi=api;preview.reset(doc,count);previewRetryAt=0;}
        if(!ready){previewOrdinal=-1;setPreviewText(busy?"Preparing book...":"Choose a book to begin.");return;}
        final int n=currentOrdinal();String sentence=preview.get(n);
        if(sentence!=null){
            if(previewOrdinal!=n||!previewDocument.equals(doc)){
                previewOrdinal=n;previewDocument=doc;previewText.resetPosition();paintedPreviewWord=null;
            }
            setPreviewText(sentence);return;
        }
        previewOrdinal=-1;
        setPreviewText(previewRetryAt>SystemClock.elapsedRealtime()?"Text unavailable. Tap to read along.":"Loading current sentence...");
        if(!resumed||previewLoading||SystemClock.elapsedRealtime()<previewRetryAt||n<0||n>=count||api==null)return;
        final PhoneApi a=api;final String id=doc,scope=renderScope;final int total=count;final boolean saved=preparedFromSaved;previewLoading=true;
        previewLoader.submit(()->{try{
            JSONObject response=null;
            if(saved&&!a.offline)try{
                JSONObject window=a.cache.textWindow(a.cacheHost,id,n,2,20);
                if(scope.equals(window.optString("renderScope"))){JSONArray local=window.optJSONArray("segments");if(local!=null)for(int k=0;k<local.length();k++)if(local.getJSONObject(k).optInt("ordinal",-1)==n){response=window;break;}}
            }catch(Exception ignored){}
            if(response==null)response=a.textWindow(id,n);if(!id.equals(response.optString("documentId"))||response.optInt("count",-1)!=total)throw new Exception("Text plan changed");
            JSONArray data=response.getJSONArray("segments");if(data.length()>100)throw new Exception("Invalid text window");TreeMap<Integer,String> rows=new TreeMap<>();
            for(int i=0;i<data.length();i++){JSONObject item=data.getJSONObject(i);int index=item.getInt("ordinal");if(index>=0&&index<total&&!item.isNull("text"))rows.put(index,item.getString("text"));}
            if(!rows.containsKey(n))throw new Exception("Current sentence unavailable");
            runOnUiThread(()->{previewLoading=false;if(isDestroyed()||isFinishing())return;if(a==api&&id.equals(doc)&&total==count){preview.replace(id,total,rows);previewRetryAt=0;}if(currentTab==0&&reader==null&&resumed)render();});
        }catch(Exception e){runOnUiThread(()->{previewLoading=false;if(isDestroyed()||isFinishing())return;if(a==api&&id.equals(doc)&&total==count)previewRetryAt=SystemClock.elapsedRealtime()+8000;if(currentTab==0&&reader==null&&resumed)render();});}});
    }
    interface Job{JSONObject work()throws Exception;}interface Done{void receive(JSONObject j)throws Exception;}
    private boolean currentTask(long generation,PhoneApi request){return !isFinishing()&&!isDestroyed()&&OfflineModePolicy.current(generation,taskGeneration,api==request,request.offline,request.cache.offline());}
    private void task(String label,Job job,Done done){
        if(busy||api==null)return;final PhoneApi request=api;final long generation=++taskGeneration;
        busy=true;status.setText(label);render();
        (request.offline?offlineWorker:worker).submit(()->{
            try{if(generation!=taskGeneration)return;JSONObject j=job.work();runOnUiThread(()->{if(!currentTask(generation,request))return;busy=false;try{done.receive(j);}catch(Exception e){error(e);}render();});}
            catch(Exception e){runOnUiThread(()->{if(!currentTask(generation,request))return;busy=false;error(e);render();});}
        });
    }
    private void error(Exception e){
        boolean offline=PhoneCache.get(this).offline();
        String m=PhoneApi.playbackFailure(e,offline);
        if(errorToast!=null)errorToast.cancel();
        errorToast=Toast.makeText(this,m,Toast.LENGTH_LONG);errorToast.show();
    }
    private int prepareResume(PhoneApi source,String id,JSONObject r,int size,boolean localOnly)throws Exception{
        int saved=r.isNull("phoneResume")?-1:r.optInt("phoneResume",-1);
        int local=localOnly?-1:source.savedPosition(id,r.optString("renderScope",""),size);if(local>=0){saved=local;r.put("phoneResume",saved);}
        int updateResume=UpdateCheckpointStore.position(this,source.base,id,size);if(updateResume>=0){saved=updateResume;r.put("phoneResume",saved);}
        RsvpCursor silent=RsvpProgressStore.load(this,source.base,id,size);if(silent!=null){saved=silent.ordinal;r.put("phoneResume",saved);}
        return saved;
    }
    private void prepare(String id,String label){if(busy)return;doc=id;name=label;selectedReady=false;phoneResume=-1;bookFinished=false;renderScope="";preparedFromSaved=false;preparedPcUnavailable=false;preparedWholeSaved=false;final PhoneApi source=api;task("Preparing book...",()->{
        // Stored audio can start without preparing a redundant PC render. Only
        // trust the exact intended sentence, never a later cached substitute.
        if(!source.offline)try{
            JSONObject local=source.cache.prepareLocalStart(source.cacheHost,id);
            int size=local.getInt("count"),saved=prepareResume(source,id,local,size,true);
            int wanted=OfflineResume.normalStart(saved,local.optInt("offlineStart",0),size);
            if(source.cache.exactSavedSentence(source.cacheHost,id,local.getString("renderScope"),size,wanted))
                return local.put("preferredOrdinal",wanted).put("localFallback",true).put("pcUnavailable",false);
        }catch(Exception ignored){/* Missing/corrupt local start follows normal PC preparation. */}
        JSONObject r=source.preparePhone(id);boolean localOnly=source.offline||r.optBoolean("localFallback");
        int size=r.getInt("count"),pc=r.optInt("ordinal",0);
        source.rememberBook(id,label,r);
        int saved=prepareResume(source,id,r,size,localOnly);
        ArrayList<ChapterStart.Entry> starts=new ArrayList<>();
        if(!ChapterStart.valid(saved,size)&&!localOnly){
            try{
                JSONArray rows=(localOnly?source.cache.chapters(source.cacheHost,id):source.phoneChapters(id)).optJSONArray("data");
                if(rows!=null)for(int k=0;k<rows.length();k++){
                    JSONObject row=rows.optJSONObject(k);if(row!=null)starts.add(new ChapterStart.Entry(row.optString("title",""),row.optInt("startOrdinal",-1)));
                }
            }catch(Exception ignored){/* A book with no usable chapter metadata still opens normally. */}
        }
        r.put("preferredOrdinal",localOnly?(ChapterStart.valid(saved,size)?saved:r.optInt("offlineStart",pc)):ChapterStart.choose(pc,saved,size,starts));
        r.put("finished",source.cache.finished(source.cacheHost,id,r.optString("renderScope","")));return r;
    },r->{count=r.getInt("count");pcOrdinal=r.optInt("ordinal",0);phoneResume=r.isNull("phoneResume")?-1:r.optInt("phoneResume",-1);ordinal=r.optInt("preferredOrdinal",pcOrdinal);voice=r.optString("voice","");renderScope=r.optString("renderScope","");bookFinished=r.optBoolean("finished");preparedFromSaved=r.optBoolean("localFallback");preparedPcUnavailable=r.optBoolean("pcUnavailable");preparedWholeSaved=r.optBoolean("wholeSavedHint");selectedReady=true;playerPreferences().edit().putString("last_base",base).putString("last_doc",id).putString("last_title",label).apply();});}
    private void send(String action){startService(new Intent(this,PhonePlaybackService.class).setAction(action));}
    private void finishedActions(){
        new AlertDialog.Builder(this).setTitle("Book finished").setMessage("Choose another book from Library, or replay this one from its first chapter.")
            .setPositiveButton("Choose next book",(d,w)->{if(reader!=null)reader.close();selectBooks();})
            .setNeutralButton("Replay book",(d,w)->task("Finding first chapter...",()->api.phoneChapters(doc),r->{
                ArrayList<ChapterStart.Entry> entries=new ArrayList<>();JSONArray chapters=r.optJSONArray("data");
                if(chapters!=null)for(int i=0;i<chapters.length();i++){JSONObject x=chapters.optJSONObject(i);if(x!=null)entries.add(new ChapterStart.Entry(x.optString("title",""),x.optInt("startOrdinal",-1)));}
                selectPosition(ChapterStart.choose(0,-1,count,entries));if(same())send(PhonePlaybackService.PLAY);else play();
            })).setNegativeButton("Close",null).show();
    }
    private void play(){if(api==null||!selectedReady||busy)return;if(bookFinished){finishedActions();return;}if(same()){send(PhonePlaybackService.PLAY);maybeAutoDownload();return;}Intent i=new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.START).putExtra("base",api.base).putExtra("key",api.key).putExtra("doc",doc).putExtra("title",name).putExtra("ordinal",ordinal).putExtra("count",count).putExtra("speed",speed).putExtra("offline",api.offline).putExtra("preferSaved",preparedFromSaved).putExtra("pcUnavailable",preparedPcUnavailable);startForegroundService(i);status.setText(api.offline||preparedFromSaved?"Opening saved audio...":"Connecting to PC audio...");maybeAutoDownload();}
    private void maybeAutoDownload(){
        if(api==null||api.offline||preparedPcUnavailable||preparedFromSaved&&preparedWholeSaved||!selectedReady||!api.cache.autoWhole()||PhoneDownloadService.snapshot.running||count<=0)return;
        if(!new DownloadQueueStore(this,api.cacheHost,api.cache.selectedLocation()).items().isEmpty())return;
        String request=api.cacheHost+":"+doc+":"+api.cache.selectedLocation();
        if(request.equals(lastAutomaticBook))return;
        try{
            JSONObject plan=PhoneApi.data("documentId",doc,"start",0,"end",count,"count",count,"renderScope","");
            Intent i=new Intent(this,PhoneDownloadService.class).setAction(PhoneDownloadService.START).putExtra("base",api.base).putExtra("key",api.key)
                .putExtra("book",name).putExtra("label",name).putExtra("plan",plan.toString()).putExtra("location",api.cache.selectedLocation()).putExtra("automatic",true);
            startForegroundService(i);lastAutomaticBook=request;
        }catch(Exception e){/* Normal audiobook playback is always independent. */}
    }
    private void selectPosition(int n){bookFinished=false;if(api!=null){api.cache.finished(api.cacheHost,doc,renderScope,false);UpdateCheckpointStore.clearMatching(this,api.base,doc);}ordinal=Math.max(0,Math.min(count-1,n));if(reader!=null&&reader.rsvpMode){reader.seekRsvp(ordinal);return;}if(api!=null)RsvpProgressStore.audio(this,api.base,doc,count,ordinal);if(same())startService(new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.SEEK).putExtra("ordinal",ordinal));render();}
    private void skip(int n){if(same())send(n<0?PhonePlaybackService.PREVIOUS:PhonePlaybackService.NEXT);else selectPosition(ordinal+n);}
    private static String boostText(int db){return db==0?"Volume boost: off":"Volume boost: +"+db+" dB";}
    private void rate(float d){speed=Math.max(0.5f,Math.min(3f,Math.round((speed+d)*10f)/10f));playerPreferences().edit().putFloat("speed",speed).apply();if(same())startService(new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.SPEED).putExtra("speed",speed));else render();}
    private void selectBooks(){selectBooks(true);}
    private void selectBooks(boolean followCurrent){
        final PhoneApi source=api;if(source==null)return;
        task(source.offline?"Loading saved library...":"Loading library...",()->{JSONObject result=source.phoneLibrary(null);source.cache.warmLibraryStatus(source.cacheHost,result.optJSONArray("data"));return result;},j->{
            showLibraryResult(source,j,false,followCurrent);
        });
    }
    private void showLibraryResult(PhoneApi source,JSONObject j,boolean serverSearch)throws Exception{showLibraryResult(source,j,serverSearch,!serverSearch);}
    private void showLibraryResult(PhoneApi source,JSONObject j,boolean serverSearch,boolean followCurrent)throws Exception{
        if(source!=api)return;
        JSONArray rows=j.optJSONArray("data");if(rows==null)throw new Exception("Invalid library response");
        String[] ids=new String[rows.length()],labels=new String[rows.length()];
        for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);ids[i]=row.optString("id");labels[i]=row.optString("name","Untitled");}
        if(libraryPanel!=null)libraryPanel.close();
        libraryPanel=new LibraryPanel(source,ids,labels,PlayerScreenModel.currentBook(ids,doc),j.optBoolean("more"),serverSearch,j.optBoolean("localFallback"),followCurrent);
        libraryPanel.show();
    }
    /** Book text selects playback; the trailing icon independently downloads
     * that book. Refresh only local file counts, not PC reading plans. */
    private final class LibraryPanel {
        final PhoneApi source;final String[] ids,labels;final int selected;final String location;final DownloadQueueStore queue;
        final LibraryDownloadStatus[] stored;final boolean[] known;final boolean more,serverSearch,savedOnly;final ArrayList<Integer> visibleBooks=new ArrayList<>();
        final ArrayList<LibraryFolders.Folder> visibleFolders=new ArrayList<>();
        final LibraryFolderStore folderStore;LibraryFolders folders;String folderId;
        final java.util.HashMap<String,Integer> folderCounts=new java.util.HashMap<>();
        final java.util.HashMap<String,Long> folderRowIds=new java.util.HashMap<>();long nextFolderRowId=-1;
        private ArrayList<DownloadQueue.Item> queued=new ArrayList<>();AlertDialog dialog;BaseAdapter adapter;ListView list;EditText search;TextView libraryInfo,folderTitle;Button folderBack;
        volatile boolean closed;boolean loading,initial=true;String lastJob="";PhoneDownloadService.Snapshot previous;
        int focusEpoch,scrollState=AbsListView.OnScrollListener.SCROLL_STATE_IDLE;
        final Runnable refresh=()->refreshStorage();
        LibraryPanel(PhoneApi a,String[] ids,String[] labels,int selected,boolean more,boolean serverSearch,boolean fallback,boolean followCurrent){
            savedOnly=a.offline||fallback;
            this.source=a;this.ids=ids;this.labels=labels;this.selected=selected;this.more=more;this.serverSearch=serverSearch;
            location=a.cache.selectedLocation();queue=new DownloadQueueStore(PhonePlayerActivity.this,a.cacheHost,location);queued=queue.items();
            folderStore=new LibraryFolderStore(PhonePlayerActivity.this,a.cacheHost);folders=folderStore.read();
            folderId=folders.openingFolder(ids,selected,followCurrent&&!serverSearch);
            // Keep the displayed folder and in-memory model aligned for later
            // management actions. Opening Library alone changes no preferences.
            if(!serverSearch)folders.open(folderId);
            rebuild("");
            stored=new LibraryDownloadStatus[ids.length];known=new boolean[ids.length];
            for(int i=0;i<ids.length;i++){LibraryDownloadStatus cached=a.cache.cachedLibraryStatus(a.cacheHost,ids[i],location);known[i]=cached!=null;stored[i]=cached==null?LibraryDownloadStatus.EMPTY:cached;}
        }
        int rowCount(){return visibleFolders.size()+visibleBooks.size();}
        void show(){
            adapter=new BaseAdapter(){
                public int getCount(){return rowCount();}
                public Object getItem(int i){return i<visibleFolders.size()?visibleFolders.get(i):ids[visibleBooks.get(i-visibleFolders.size())];}
                public long getItemId(int i){
                    if(i>=visibleFolders.size())return visibleBooks.get(i-visibleFolders.size());
                    String id=visibleFolders.get(i).id;Long n=folderRowIds.get(id);if(n==null){n=nextFolderRowId--;folderRowIds.put(id,n);}return n;
                }
                public boolean hasStableIds(){return true;}
                public View getView(int position,View unused,ViewGroup parent){
                    if(position<visibleFolders.size())return folderRow(visibleFolders.get(position));
                    final int i=visibleBooks.get(position-visibleFolders.size());
                    final boolean current=i==selected;
                    final LibraryDownloadStatus local=stored[i];PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;
                    boolean active=job.running&&job.matches(source.cacheHost,ids[i],location);
                    boolean matching=!active||job.scope.isEmpty()||local.scope.equals(job.scope);
                    boolean complete=known[i]&&local.stored()&&!active;int queueIndex=queueIndex(ids[i]);boolean checking=!known[i]&&!active&&queueIndex<0;
                    String progress=active&&job.scope.isEmpty()?"...":matching?local.label():"0%";
                    if(active&&local.stored()&&matching)progress="99%"; // icon appears only when transfer is finished
                    int fore=current?ON_ACCENT:FG;
                    // Separate each book from the dialog surface, as in the Library preview.
                    // Keep the full label and grow for long titles; the download target stays independent.
                    LinearLayout row=new LinearLayout(PhonePlayerActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);row.setOrientation(0);row.setPadding(dp(12),dp(3),dp(6),dp(3));row.setMinimumHeight(dp(62));
                    row.setBackground(PopupLists.card(PhonePlayerActivity.this,appearance,current,0,0));
                    LinearLayout nameColumn=new LinearLayout(PhonePlayerActivity.this);nameColumn.setOrientation(1);nameColumn.setPadding(0,dp(6),dp(8),dp(6));
                    TextView nameView=text(labels[i],16,fore,current);nameView.setGravity(Gravity.CENTER_VERTICAL);
                    nameView.setContentDescription((current?"Current book: ":"")+labels[i]);nameColumn.addView(nameView);
                    String reading=local.readingLabel();
                    if(current&&selectedReady){reading=bookFinished?"Finished":Math.min(99,(int)(100L*currentOrdinal()/Math.max(1,count)))+"% read";}
                    if(current&&reading.isEmpty())reading="Current";
                    String member=folders.folder(ids[i]);
                    if((serverSearch||LibraryFolders.ROOT.equals(folderId)&&search!=null&&!search.getText().toString().trim().isEmpty())&&!LibraryFolders.ROOT.equals(member)){
                        reading+=(reading.isEmpty()?"":"  \u00b7  ")+folders.label(member);
                    }
                    if(!reading.isEmpty()){TextView subtitle=text(reading,12,current?ON_ACCENT:MUTED,false);nameColumn.addView(subtitle);}
                    nameColumn.setOnClickListener(v->select(i));nameColumn.setOnLongClickListener(v->{bookActions(i);return true;});
                    row.addView(nameColumn,new LinearLayout.LayoutParams(0,-2,1));
                    String caption=complete?"":active?progress:queueIndex>=0?"Q"+(queueIndex+1):local.partial()?progress:"";
                    PlayerIconButton action=new PlayerIconButton(PhonePlayerActivity.this,checking?PlayerIconButton.Icon.CHECKING:complete?PlayerIconButton.Icon.STORED:PlayerIconButton.Icon.DOWNLOAD,caption,fore);
                    action.setTextSize(12);action.setTypeface(Typeface.DEFAULT,Typeface.BOLD);flatButton(action,current?ACCENT:BG);action.setIconColor(fore);action.setTextColor(fore);
                    action.setContentDescription(checking?"Checking saved audio: "+labels[i]:complete?"Stored offline: "+labels[i]:active?"Download progress "+progress+": "+labels[i]:queueIndex>=0?"Queued "+(queueIndex+1)+": "+labels[i]:local.partial()?"Resume download, "+progress+" saved: "+labels[i]:"Download whole book: "+labels[i]);
                    action.setOnClickListener(v->download(i));row.addView(action,new LinearLayout.LayoutParams(dp(60),dp(56)));
                    row.setOnClickListener(v->select(i));row.setOnLongClickListener(v->{bookActions(i);return true;});return row;
                }
            };
            LinearLayout panel=new LinearLayout(PhonePlayerActivity.this);panel.setOrientation(1);panel.setPadding(dp(16),dp(4),dp(16),0);panel.setFocusableInTouchMode(true);
            LinearLayout folderBar=new LinearLayout(PhonePlayerActivity.this);folderBar.setGravity(Gravity.CENTER_VERTICAL);folderBar.setOrientation(0);
            folderBack=button("\u2039",false);folderBack.setTextSize(24);folderBack.setMinWidth(0);folderBack.setMinimumWidth(0);folderBack.setPadding(0,0,0,0);folderBack.setContentDescription("Return to main library");
            folderBack.setOnClickListener(v->{if(serverSearch)selectBooks(false);else enterFolder(LibraryFolders.ROOT);});folderBar.addView(folderBack,new LinearLayout.LayoutParams(dp(48),dp(44)));
            folderTitle=text("",15,FG,true);folderTitle.setPadding(dp(4),0,dp(8),0);folderTitle.setMaxLines(2);folderTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);folderBar.addView(folderTitle,new LinearLayout.LayoutParams(0,-2,1));
            Button manage=button("Manage",false);manage.setTextSize(13);manage.setContentDescription("Manage library folders");manage.setOnClickListener(v->manageFolders());
            folderBar.addView(manage,new LinearLayout.LayoutParams(-2,dp(44)));add(panel,folderBar,-2,8);
            search=new EditText(PhonePlayerActivity.this);search.setSingleLine(true);search.setHint("Search books");search.setTextSize(15);search.setTextColor(FG);search.setHintTextColor(MUTED);search.setSelectAllOnFocus(true);
            GradientDrawable searchIdle=appearance.box(PhonePlayerActivity.this,BG,10);searchIdle.setStroke(dp(1),appearance.palette.border);
            GradientDrawable searchFocus=appearance.box(PhonePlayerActivity.this,BG,10);searchFocus.setStroke(dp(1),ACCENT);
            android.graphics.drawable.StateListDrawable searchSurface=new android.graphics.drawable.StateListDrawable();
            searchSurface.addState(new int[]{android.R.attr.state_focused},searchFocus);searchSurface.addState(new int[]{},searchIdle);
            search.setBackground(searchSurface);search.setPadding(dp(12),0,dp(12),0);search.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);add(panel,search,48,8);
            libraryInfo=text("",12,MUTED,false);add(panel,libraryInfo,-2,8);updateLibraryInfo();updateFolderBar();
            if(savedOnly&&!source.offline){
                Button retry=button("Retry PC connection",false);add(panel,retry,42,4);
                retry.setOnClickListener(v->{source.retryPc();selectBooks();});
            }
            if(more&&!savedOnly){
                Button searchPc=button("Search all books on PC",false);add(panel,searchPc,42,4);
                searchPc.setOnClickListener(v->{String q=search.getText().toString().trim();if(q.isEmpty()){Toast.makeText(PhonePlayerActivity.this,"Enter a search term first.",Toast.LENGTH_SHORT).show();return;}
                    task("Searching PC library...",()->{JSONObject result=source.phoneLibrary(q);source.cache.warmLibraryStatus(source.cacheHost,result.optJSONArray("data"));return result;},j->showLibraryResult(source,j,true));});
            }
            int nextPart=bookFinished?PlayerScreenModel.nextPart(name,labels):-1;
            if(nextPart>=0){Button suggestion=button("Next part: "+labels[nextPart],true);suggestion.setSingleLine(true);suggestion.setEllipsize(android.text.TextUtils.TruncateAt.END);add(panel,suggestion,48,6);suggestion.setOnClickListener(v->select(nextPart));}
            list=new ListView(PhonePlayerActivity.this);list.setAdapter(adapter);
            PopupLists.configure(list);
            list.setOnScrollListener(new AbsListView.OnScrollListener(){
                public void onScroll(AbsListView v,int first,int visible,int total){}
                public void onScrollStateChanged(AbsListView v,int state){scrollState=state;if(state!=SCROLL_STATE_IDLE)++focusEpoch;}
            });
            int height=Math.max(100,Math.min(420,getResources().getConfiguration().screenHeightDp-272-(more&&!savedOnly||savedOnly&&!source.offline?46:0)-(nextPart>=0?54:0)));add(panel,list,height,0);
            list.setOnItemClickListener((parent,view,i,id)->{if(i>=0&&i<rowCount()){if(i<visibleFolders.size())enterFolder(visibleFolders.get(i).id);else select(visibleBooks.get(i-visibleFolders.size()));}});
            list.setOnItemLongClickListener((parent,view,i,id)->{if(i>=0&&i<rowCount()){if(i<visibleFolders.size())folderActions(visibleFolders.get(i).id);else bookActions(visibleBooks.get(i-visibleFolders.size()));}return true;});
            search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){filter(s.toString());}public void afterTextChanged(android.text.Editable e){}});
            dialog=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(savedOnly?(source.offline?"Saved library":"Saved library - PC unavailable"):"Library")
                .setView(panel).setNeutralButton("Queue books",null).setNegativeButton("Close",null).create();
            dialog.setOnDismissListener(d->close());
            dialog.setOnShowListener(v->{dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w->showQueue());updateQueueButton();
                if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                panel.requestFocus();postCurrentFocus(true);
            });
            dialog.show();
        }
        boolean rootFolder(){return !serverSearch&&LibraryFolders.ROOT.equals(folderId);}
        boolean insideFolder(){return !serverSearch&&!LibraryFolders.ROOT.equals(folderId);}
        void rebuild(String query){
            visibleFolders.clear();visibleBooks.clear();folderCounts.clear();
            for(String id:ids){String member=folders.folder(id);if(!LibraryFolders.ROOT.equals(member))folderCounts.put(member,folderCounts.getOrDefault(member,0)+1);}
            visibleBooks.addAll(folders.visible(ids,labels,folderId,query,serverSearch));
            if(rootFolder())for(LibraryFolders.Folder folder:folders.list())if(PlayerScreenModel.matchesBook(folder.name,query))visibleFolders.add(folder);
        }
        void updateFolderBar(){
            if(folderTitle!=null)folderTitle.setText(serverSearch?"PC search results":insideFolder()?folders.label(folderId):"Folders & books");
            if(folderBack!=null)folderBack.setVisibility(serverSearch||insideFolder()?View.VISIBLE:View.GONE);
            if(search!=null)search.setHint(insideFolder()?"Search this folder":serverSearch?"Filter results":"Search all books");
        }
        void updateLibraryInfo(){
            if(libraryInfo==null)return;
            boolean searching=search!=null&&!search.getText().toString().trim().isEmpty();
            String summary=insideFolder()?visibleBooks.size()+" books in folder":serverSearch?visibleBooks.size()+" matching books":visibleBooks.size()+(searching?" matching books":" unfiled books")+"  |  "+visibleFolders.size()+" folders";
            String hint=insideFolder()&&visibleBooks.isEmpty()&&!searching?"  |  Manage > Add books here":"  |  Hold to manage";
            libraryInfo.setText(summary+(more?" (more on PC)":"")+hint);
        }
        void filter(String query){
            ++focusEpoch;rebuild(query);updateLibraryInfo();updateFolderBar();if(adapter!=null)adapter.notifyDataSetChanged();if(rowCount()>0&&list!=null)list.setSelection(0);
        }
        void postCurrentFocus(boolean initialOpen){
            if(list==null||closed)return;
            final int epoch=++focusEpoch,row=folders.focusRow(ids,selected,visibleBooks,visibleFolders);
            list.post(()->{
                if(closed)return;
                if(epoch!=focusEpoch||row<0){
                    if(initialOpen)refreshStorage();return;
                }
                list.setSelectionFromTop(row,dp(8));
                if(!initialOpen)return;
                // Wait for this requested position to be laid out. Otherwise a
                // fast cache-summary update can capture row zero and undo it.
                ViewTreeObserver observer=list.getViewTreeObserver();
                if(!observer.isAlive()){refreshStorage();return;}
                observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
                    public boolean onPreDraw(){
                        ViewTreeObserver live=list.getViewTreeObserver();
                        if(live.isAlive())live.removeOnPreDrawListener(this);
                        if(!closed)list.post(()->{if(!closed)refreshStorage();});
                        return true;
                    }
                });
            });
        }
        boolean saveFolders(LibraryFolders updated){
            if(closed||source!=api)return false;
            if(!folderStore.save(updated)){Toast.makeText(PhonePlayerActivity.this,"Could not save library folders.",Toast.LENGTH_LONG).show();return false;}
            folders=updated;folderId=folders.last();filter(search==null?"":search.getText().toString());return true;
        }
        void enterFolder(String id){
            if(closed||source!=api)return;
            LibraryFolders next=folders.copy();if(!next.open(id)||!saveFolders(next))return;
            if(serverSearch){selectBooks(false);return;}
            if(search!=null)search.setText("");else filter("");
            postCurrentFocus(false);
        }
        View folderRow(LibraryFolders.Folder folder){
            int available=folderCounts.getOrDefault(folder.id,0),assigned=folders.assigned(folder.id);
            boolean current=selected>=0&&folder.id.equals(folders.folder(ids[selected]));int fg=current?ON_ACCENT:FG;
            LinearLayout row=new LinearLayout(PhonePlayerActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);row.setOrientation(0);row.setPadding(dp(10),dp(4),dp(12),dp(4));row.setMinimumHeight(dp(62));
            row.setBackground(PopupLists.card(PhonePlayerActivity.this,appearance,current,0,0));
            PlayerIconButton glyph=new PlayerIconButton(PhonePlayerActivity.this,PlayerIconButton.Icon.FOLDER,"",current?ON_ACCENT:ACCENT);flatButton(glyph,current?ACCENT:BG);
            glyph.setClickable(false);glyph.setFocusable(false);glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(glyph,new LinearLayout.LayoutParams(dp(42),dp(48)));
            LinearLayout title=new LinearLayout(PhonePlayerActivity.this);title.setOrientation(1);title.setPadding(dp(4),dp(6),dp(8),dp(6));
            title.addView(text(folder.name,16,fg,true));
            title.addView(text(available+" "+(available==1?"book":"books")+(available!=assigned?" available / "+assigned+" assigned":"")+(current?"  \u00b7  Current book":""),12,current?ON_ACCENT:MUTED,false));
            row.addView(title,new LinearLayout.LayoutParams(0,-2,1));TextView arrow=text("\u203a",24,fg,false);row.addView(arrow);
            row.setContentDescription("Folder "+folder.name+", "+available+" available books"+(current?", contains current book":""));
            row.setOnClickListener(v->enterFolder(folder.id));row.setOnLongClickListener(v->{folderActions(folder.id);return true;});return row;
        }
        void bookActions(int i){
            if(closed||source!=api||i<0||i>=ids.length)return;
            new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle(labels[i]).setItems(new String[]{"Move to folder","Manage saved audio","Refresh affected audio"},(d,n)->{
                if(n==0){ArrayList<Integer> one=new ArrayList<>();one.add(i);chooseDestination(one);}else if(n==1)showStorage(i);else scanRefresh(i);
            }).setNegativeButton("Close",null).show();
        }
        void manageFolders(){
            if(closed||source!=api)return;
            ArrayList<String> choices=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
            choices.add("Create folder");actions.add(()->createFolder(id->{if(serverSearch)pickAddBooks(id);else{enterFolder(id);pickAddBooks(id);}}));
            if(insideFolder()){
                final String id=folderId;choices.add("Add books here");actions.add(()->pickAddBooks(id));
                choices.add("Rename folder");actions.add(()->renameFolder(id));
                choices.add("Remove folder");actions.add(()->removeFolder(id));
            }
            if(!visibleBooks.isEmpty()){
                choices.add("Select books to move");actions.add(()->pickBooks("Select books to move",new ArrayList<>(visibleBooks),this::chooseDestination));
            }
            if(!savedOnly){choices.add("Refresh affected audio in books");actions.add(this::pickRefreshBooks);}
            new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle("Manage library").setItems(choices.toArray(new String[0]),(d,n)->actions.get(n).run()).setNegativeButton("Close",null).show();
        }
        void folderActions(String id){
            if(closed||!LibraryFolders.validId(id)||!folders.exists(id))return;
            new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle(folders.label(id)).setItems(new String[]{"Open folder","Add books","Rename folder","Remove folder"},(d,n)->{
                if(n==0)enterFolder(id);else if(n==1)pickAddBooks(id);else if(n==2)renameFolder(id);else removeFolder(id);
            }).setNegativeButton("Close",null).show();
        }
        void folderName(String existing,java.util.function.Consumer<String> created){
            if(closed||source!=api)return;
            boolean naming=existing==null;
            EditText input=new EditText(PhonePlayerActivity.this);input.setSingleLine(true);input.setHint("Folder name");input.setText(naming?"":folders.label(existing));input.setSelectAllOnFocus(true);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(LibraryFolders.MAX_NAME)});
            LinearLayout form=new LinearLayout(PhonePlayerActivity.this);form.setOrientation(1);form.setPadding(dp(20),dp(10),dp(20),dp(4));add(form,input,-2,0);
            AlertDialog edit=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(naming?"Create folder":"Rename folder").setView(form).setNegativeButton("Cancel",null).setPositiveButton(naming?"Create":"Save",null).create();
            edit.setOnShowListener(d->edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                String label=LibraryFolders.name(input.getText().toString());
                LibraryFolders next=folders.copy();if(!next.availableName(label,existing)){input.setError("Enter a unique folder name");return;}
                String id=naming?java.util.UUID.randomUUID().toString().replace("-",""):existing;
                if(!(naming?next.create(id,label):next.rename(id,label))){input.setError("Folder could not be saved");return;}
                if(saveFolders(next)){edit.dismiss();if(created!=null)created.accept(id);}
            }));edit.show();
        }
        void createFolder(java.util.function.Consumer<String> created){folderName(null,created);}
        void renameFolder(String id){if(folders.exists(id)&&!LibraryFolders.ROOT.equals(id))folderName(id,null);}
        void removeFolder(String id){
            if(!LibraryFolders.validId(id)||!folders.exists(id))return;
            new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Remove folder?")
                .setMessage(folders.label(id)+" will be removed. Its "+folders.assigned(id)+" assigned books will return to the main Library. Downloaded audio, bookmarks, positions and PC originals are not deleted.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                    LibraryFolders next=folders.copy();if(next.remove(id)&&saveFolders(next))Toast.makeText(PhonePlayerActivity.this,"Folder removed; books kept.",Toast.LENGTH_SHORT).show();
                }).show();
        }
        void chooseDestination(ArrayList<Integer> books){
            if(closed||books.isEmpty())return;
            ArrayList<String> options=new ArrayList<>(),destinations=new ArrayList<>();options.add("Main Library (no folder)");destinations.add(LibraryFolders.ROOT);
            for(LibraryFolders.Folder f:folders.list()){options.add(f.name);destinations.add(f.id);}
            options.add("Create new folder...");
            new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle("Move "+books.size()+" "+(books.size()==1?"book":"books")+" to")
                .setItems(options.toArray(new String[0]),(d,n)->{if(n==destinations.size())createFolder(id->moveBooks(books,id));else moveBooks(books,destinations.get(n));})
                .setNegativeButton("Cancel",null).show();
        }
        void moveBooks(ArrayList<Integer> books,String id){
            if(closed||source!=api||!folders.exists(id))return;
            ArrayList<String> docs=new ArrayList<>();for(int i:books)if(i>=0&&i<ids.length&&LibraryFolders.validDoc(ids[i]))docs.add(ids[i]);
            if(docs.isEmpty())return;
            LibraryFolders next=folders.copy();if(!next.move(docs,id)){Toast.makeText(PhonePlayerActivity.this,"Could not move selected books.",Toast.LENGTH_LONG).show();return;}
            if(saveFolders(next))Toast.makeText(PhonePlayerActivity.this,"Moved "+docs.size()+" "+(docs.size()==1?"book":"books")+" to "+next.label(id)+".",Toast.LENGTH_SHORT).show();
        }
        void pickAddBooks(String id){
            if(closed||!LibraryFolders.validId(id)||!folders.exists(id))return;
            ArrayList<Integer> candidates=new ArrayList<>();for(int i=0;i<ids.length;i++)if(LibraryFolders.validDoc(ids[i])&&!id.equals(folders.folder(ids[i])))candidates.add(i);
            pickBooks("Add books to "+folders.label(id),candidates,books->moveBooks(books,id));
        }
        void pickBooks(String heading,ArrayList<Integer> candidates,java.util.function.Consumer<ArrayList<Integer>> done){
            if(closed||source!=api)return;
            candidates.removeIf(i->i<0||i>=ids.length||!LibraryFolders.validDoc(ids[i]));
            if(candidates.isEmpty()){Toast.makeText(PhonePlayerActivity.this,"No books available to move.",Toast.LENGTH_LONG).show();return;}
            candidates.sort((a,b)->LibraryFolders.natural(labels[a],labels[b]));
            java.util.LinkedHashSet<Integer> chosen=new java.util.LinkedHashSet<>();ArrayList<Integer> displayed=new ArrayList<>();
            LinearLayout form=new LinearLayout(PhonePlayerActivity.this);form.setOrientation(1);form.setPadding(dp(10),dp(4),dp(10),0);form.setFocusableInTouchMode(true);
            EditText find=new EditText(PhonePlayerActivity.this);find.setSingleLine(true);find.setHint("Search books");find.setTextSize(15);find.setTextColor(FG);find.setHintTextColor(MUTED);
            GradientDrawable field=appearance.box(PhonePlayerActivity.this,BG,10);field.setStroke(dp(1),appearance.palette.border);find.setBackground(field);find.setPadding(dp(12),0,dp(12),0);add(form,find,48,6);
            TextView counter=text("",12,MUTED,false);counter.setPadding(dp(6),0,0,0);add(form,counter,-2,4);
            LinearLayout tools=new LinearLayout(PhonePlayerActivity.this);tools.setOrientation(0);
            Button all=button("Select shown",false),none=button("Clear selection",false);all.setTextSize(13);none.setTextSize(13);
            tools.addView(all,new LinearLayout.LayoutParams(0,dp(42),1));tools.addView(none,new LinearLayout.LayoutParams(0,dp(42),1));add(form,tools,-2,6);
            ListView choices=PopupLists.multiChoice(PhonePlayerActivity.this,appearance,new String[0],new boolean[0]);
            int height=Math.max(100,Math.min(340,getResources().getConfiguration().screenHeightDp-270));add(form,choices,height,0);
            Runnable refreshCount=()->counter.setText(chosen.size()+" selected  |  "+displayed.size()+" shown");
            Runnable refreshChoices=()->{
                displayed.clear();ArrayList<String> names=new ArrayList<>();String query=find.getText().toString();
                for(int i:candidates)if(PlayerScreenModel.matchesBook(labels[i],query)){
                    displayed.add(i);String member=folders.folder(ids[i]);names.add(labels[i]+(LibraryFolders.ROOT.equals(member)?"":"  |  "+folders.label(member)));
                }
                boolean[] checked=new boolean[displayed.size()];for(int i=0;i<checked.length;i++)checked[i]=chosen.contains(displayed.get(i));
                PopupLists.resetMultiChoice(choices,appearance,names.toArray(new String[0]),checked);refreshCount.run();
            };
            choices.setOnItemClickListener((parent,view,i,id)->{if(i<0||i>=displayed.size())return;int index=displayed.get(i);if(choices.isItemChecked(i))chosen.add(index);else chosen.remove(index);refreshCount.run();});
            all.setOnClickListener(v->{chosen.addAll(displayed);refreshChoices.run();});
            none.setOnClickListener(v->{chosen.clear();refreshChoices.run();});
            find.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){refreshChoices.run();}public void afterTextChanged(android.text.Editable e){}});
            refreshChoices.run();
            AlertDialog picker=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(heading).setView(form).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create();
            picker.setOnShowListener(d->{if(picker.getWindow()!=null)picker.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);form.requestFocus();
                picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(chosen.isEmpty()){Toast.makeText(PhonePlayerActivity.this,"Select at least one book.",Toast.LENGTH_SHORT).show();return;}ArrayList<Integer> result=new ArrayList<>(chosen);picker.dismiss();done.accept(result);});
            });picker.show();
        }
        boolean storageBlocked(String id){
            PhoneDownloadService.Snapshot d=PhoneDownloadService.snapshot;
            if(id.equals(PhonePlaybackService.snapshot.doc)||activeHere(d)&&id.equals(d.doc))return true;
            for(DownloadQueue.Item item:queue.items())if(item.doc.equals(id))return true;return false;
        }
        boolean canRefresh(int i){
            return !closed&&!savedOnly&&api==source&&location.equals(source.cache.selectedLocation())
                &&!source.cache.offline()&&!storageBlocked(ids[i]);
        }
        void pickRefreshBooks(){
            ArrayList<Integer> available=new ArrayList<>();
            ArrayList<Integer> candidates=new ArrayList<>(visibleBooks);
            if(rootFolder()&&search!=null&&search.getText().toString().trim().isEmpty()){candidates.clear();for(int i=0;i<ids.length;i++)candidates.add(i);}
            for(int i:candidates)if(canRefresh(i))available.add(i);
            if(available.isEmpty()){Toast.makeText(PhonePlayerActivity.this,"No available books to refresh. Pause queued downloads and connect online.",Toast.LENGTH_LONG).show();return;}
            pickBooks("Select books to refresh",available,chosen->{
                if(chosen.isEmpty())return;
                new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Refresh "+chosen.size()+" books?")
                    .setMessage("Each selected book will be scanned and only changed pronunciations will be regenerated. Existing PC audio is kept separately; matching saved phone sentences are replaced only after verification. Unsaved sentences will use corrected PC audio on the next download.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Scan and refresh",(d,w)->runBatchRefresh(chosen)).show();
            });
        }
        void runBatchRefresh(ArrayList<Integer> chosen){
            final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(false);
            AlertDialog progress=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Refreshing books").setMessage("Preparing...")
                .setNegativeButton("Stop",null).setCancelable(false).create();
            progress.setOnShowListener(d->progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{cancelled.set(true);progress.setMessage("Stopping after the current sentence...");v.setEnabled(false);}));
            progress.show();
            libraryLoader.submit(()->{int booksDone=0,corrections=0,local=0;Exception failure=null;
                for(int i:chosen){
                    if(cancelled.get()||!canRefresh(i))break;
                    final int bookNumber=booksDone+1;final PronunciationRefreshPlan plan=new PronunciationRefreshPlan();
                    try{
                        while(!plan.complete&&!cancelled.get()&&canRefresh(i)){
                            source.refreshPreviewPage(ids[i],plan);final int checked=plan.offset,total=plan.count;
                            runOnUiThread(()->{if(progress.isShowing()&&!cancelled.get())progress.setMessage("Book "+bookNumber+" / "+chosen.size()+"\n"+labels[i]+"\nChecked "+checked+" / "+total+" sentences");});
                        }
                        if(cancelled.get()||!canRefresh(i)||!plan.complete)break;
                        int done=0;java.util.List<Integer> affected=plan.ordinals();
                        for(int n:affected){
                            if(cancelled.get()||!canRefresh(i))break;
                            if(source.refreshSaved(ids[i],location,plan,n))local++;corrections++;done++;
                            final int current=done;
                            runOnUiThread(()->{if(progress.isShowing()&&!cancelled.get())progress.setMessage("Book "+bookNumber+" / "+chosen.size()+"\n"+labels[i]+"\n"+current+" / "+affected.size()+" corrections");});
                        }
                        if(done!=affected.size())break;
                        booksDone++;
                    }catch(Exception e){failure=e;break;}
                }
                final int result=booksDone,changed=corrections,saved=local;final Exception errorResult=failure;
                runOnUiThread(()->{if(progress.isShowing())progress.dismiss();if(closed||isDestroyed())return;initial=true;refreshStorage();
                    if(errorResult!=null)error(errorResult);
                    new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(result==chosen.size()?"Refresh complete":"Refresh paused")
                        .setMessage(result+" / "+chosen.size()+" books checked. "+changed+" PC corrections ready; "+saved+" phone sentences refreshed. Unchanged audio and unfinished records were kept. Select the books again to resume.")
                        .setPositiveButton("Done",null).show();
                });
            });
        }
        void scanRefresh(int i){
            if(!canRefresh(i)){Toast.makeText(PhonePlayerActivity.this,"Connect online, switch away from this book and pause its queued download first.",Toast.LENGTH_LONG).show();return;}
            final PronunciationRefreshPlan plan=new PronunciationRefreshPlan();
            final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(false);
            AlertDialog scanning=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Check affected audio").setMessage("Checking pronunciation, without changing audio...")
                .setNegativeButton("Cancel",null).setCancelable(false).create();
            scanning.setOnShowListener(d->scanning.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{cancelled.set(true);scanning.setMessage("Stopping after the current check...");v.setEnabled(false);}));
            scanning.show();
            libraryLoader.submit(()->{try{
                while(!plan.complete&&!cancelled.get()&&canRefresh(i)){
                    source.refreshPreviewPage(ids[i],plan);final int checked=plan.offset,total=plan.count;
                    runOnUiThread(()->{if(scanning.isShowing()&&!cancelled.get())scanning.setMessage("Checked "+checked+" / "+total+" sentences");});
                }
                runOnUiThread(()->{
                    if(scanning.isShowing())scanning.dismiss();
                    if(cancelled.get()||!canRefresh(i)||!plan.complete)return;
                    if(plan.ordinals().isEmpty()){new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("No affected sentences").setMessage("No pronunciation change is needed for this book.").setPositiveButton("Done",null).show();return;}
                    new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Refresh affected audio?")
                        .setMessage(labels[i]+"\n"+plan.ordinals().size()+" of "+plan.count+" sentences change. The PC stores corrected copies and replaces only matching saved phone audio. Deleted or missing phone copies will use the corrections on the next download. Reading progress and other audio are unchanged.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Refresh",(d,w)->runRefresh(i,plan)).show();
                });
            }catch(Exception e){runOnUiThread(()->{if(scanning.isShowing())scanning.dismiss();if(!cancelled.get()&&!closed)error(e);});}});
        }
        void runRefresh(int i,PronunciationRefreshPlan plan){
            if(!canRefresh(i))return;
            final java.util.List<Integer> ordinals=plan.ordinals();
            final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(false);
            AlertDialog progress=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Refreshing affected audio").setMessage("0 / "+ordinals.size()+" sentences")
                .setNegativeButton("Stop",null).setCancelable(false).create();
            progress.setOnShowListener(d->progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{cancelled.set(true);progress.setMessage("Stopping after the current sentence...");v.setEnabled(false);}));
            progress.show();
            libraryLoader.submit(()->{int done=0,local=0;Exception failure=null;
                for(int n:ordinals){
                    if(cancelled.get()||!canRefresh(i))break;
                    try{if(source.refreshSaved(ids[i],location,plan,n))local++;done++;}
                    catch(Exception e){failure=e;break;}
                    final int completed=done,saved=local;
                    runOnUiThread(()->{if(progress.isShowing()&&!cancelled.get())progress.setMessage(completed+" / "+ordinals.size()+" PC corrections\n"+saved+" saved phone sentences refreshed");});
                }
                final int result=done,saved=local;final Exception errorResult=failure;
                runOnUiThread(()->{if(progress.isShowing())progress.dismiss();if(closed||isDestroyed())return;
                    known[i]=false;initial=true;refreshStorage();
                    if(errorResult!=null)error(errorResult);
                    new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(result==ordinals.size()?"Refresh complete":"Refresh paused")
                        .setMessage(result+" / "+ordinals.size()+" PC corrections ready. "+saved+" phone sentences refreshed. Unchanged and unreplaced audio was kept. You can scan again to resume.")
                        .setPositiveButton("Done",null).show();
                });
            });
        }
        void showStorage(int i){
            if(closed||busy||api!=source||i<0||i>=ids.length)return;
            String id=ids[i],title=labels[i];
            libraryLoader.submit(()->{try{
                ArrayList<PhoneCache.RenderStorage> renders=source.cache.renderStorage(source.cacheHost,id);
                runOnUiThread(()->{
                    if(closed||api!=source||!location.equals(source.cache.selectedLocation()))return;
                    if(renders.isEmpty()){new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Saved audio").setMessage(title+"\nNo saved versions in "+source.cache.locationLabel()+".").setPositiveButton("Done",null).show();return;}
                    String[] entries=new String[renders.size()+(renders.size()>1?1:0)];long totalBytes=0;
                    for(int k=0;k<renders.size();k++){PhoneCache.RenderStorage r=renders.get(k);totalBytes+=r.bytes;entries[k]=(r.voice.isEmpty()?"Older render (voice unknown)":r.voice)+(r.current?"  |  Current":"")+"  |  "+String.format(Locale.US,"%.1f MB",r.bytes/(double)PhoneCache.MB);}
                    if(entries.length>renders.size())entries[renders.size()]="Remove all saved versions  |  "+String.format(Locale.US,"%.1f MB",totalBytes/(double)PhoneCache.MB);
                    new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle("Saved audio: "+title).setItems(entries,(d,k)->{
                        if(storageBlocked(id)){Toast.makeText(PhonePlayerActivity.this,"Stop this book's playback and remove it from any active queue before deleting saved audio.",Toast.LENGTH_LONG).show();return;}
                        final boolean all=k>=renders.size();final ArrayList<PhoneCache.RenderStorage> remove=new ArrayList<>();
                        if(all)remove.addAll(renders);else remove.add(renders.get(k));
                        new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(all?"Remove all saved versions of this book?":"Remove saved version?")
                            .setMessage(title+"\n"+entries[k]+"\n"+(all?"All listed renders of this book":"Only this render")+" on "+source.cache.locationLabel()+" will be removed. Reading progress, bookmarks, other books and the PC original stay.")
                            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(q,w)->{
                                if(closed||api!=source||storageBlocked(id)||!location.equals(source.cache.selectedLocation()))return;
                                AlertDialog removing=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Removing saved audio").setMessage("Please wait...").setCancelable(false).create();removing.show();
                                libraryLoader.submit(()->{boolean ok=true;for(PhoneCache.RenderStorage r:remove)ok=source.cache.deleteRender(source.cacheHost,id,r.render,location)&&ok;
                                    final boolean completed=ok;runOnUiThread(()->{
                                        if(removing.isShowing())removing.dismiss();if(isDestroyed()||closed)return;
                                        known[i]=false;stored[i]=LibraryDownloadStatus.EMPTY;if(adapter!=null)adapter.notifyDataSetChanged();
                                        initial=true;refreshStorage();Toast.makeText(PhonePlayerActivity.this,completed?"Saved audio removed":"Some saved files could not be removed",Toast.LENGTH_LONG).show();
                                    });});
                            }).show();
                    }).setNegativeButton("Done",null).show();
                });
            }catch(Exception e){runOnUiThread(()->{if(!closed)error(e);});}});
        }
        void select(int i){
            if(closed||busy||changingVoice||api!=source||i<0||i>=ids.length||!StoredAudio.validScope(ids[i]))return;
            close();if(ids[i].equals(doc)&&selectedReady)return;
            if(!PhonePlaybackService.snapshot.doc.isEmpty())send(PhonePlaybackService.STOP);
            prepare(ids[i],labels[i]);
        }
        void download(int i){
            if(closed||api!=source||busy||changingVoice||i<0||i>=ids.length||!StoredAudio.validScope(ids[i]))return;
            PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;LibraryDownloadStatus local=stored[i];
            if(job.running&&job.matches(source.cacheHost,ids[i],location)){
                new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(labels[i]).setMessage(job.status+(local.total>0?"\n"+local.saved+" / "+local.total+" book sentences stored ("+local.label()+").":""))
                    .setPositiveButton("Close",null).setNegativeButton("Pause download",(d,w)->startService(new Intent(PhonePlayerActivity.this,PhoneDownloadService.class).setAction(PhoneDownloadService.CANCEL))).show();return;
            }
            if(!known[i]&&queueIndex(ids[i])<0){Toast.makeText(PhonePlayerActivity.this,"Checking saved audio. Please wait a moment.",Toast.LENGTH_SHORT).show();return;}
            if(local.stored()){
                new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Stored offline").setMessage(labels[i]+"\n"+local.total+" / "+local.total+" sentences saved in "+source.cache.locationLabel()+(local.voice.isEmpty()?"":"\nSaved voice: "+local.voice)+". Available without the PC.")
                    .setPositiveButton("Done",null).setNeutralButton("Manage storage",(d,w)->showStorage(i))
                    .setNegativeButton(savedOnly?"Close":"Verify / repair",(d,w)->{if(!savedOnly)planDownload(ids[i],labels[i],labels[i],null,null);}).show();return;
            }
            if(queueIndex(ids[i])>=0){showQueuedBook(ids[i],labels[i]);return;}
            if(savedOnly){Toast.makeText(PhonePlayerActivity.this,"Connect to the PC to download more audio.",Toast.LENGTH_LONG).show();return;}
            if(job.running||!queue.items().isEmpty()){
                new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Add to download queue?").setMessage(labels[i]+" will download after the books ahead of it. Existing audio is reused.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Add",(d,w)->{
                        ArrayList<DownloadQueue.Item> selected=new ArrayList<>();selected.add(new DownloadQueue.Item(ids[i],labels[i]));enqueue(selected);
                    }).show();return;
            }
            planDownload(ids[i],labels[i],labels[i],null,null);
        }
        int queueIndex(String id){for(int i=0;i<queued.size();i++)if(queued.get(i).doc.equals(id))return i;return -1;}
        boolean activeHere(PhoneDownloadService.Snapshot s){return s.running&&s.host.equals(source.cacheHost)&&s.location.equals(location);}
        void updateQueueButton(){if(dialog!=null&&dialog.isShowing()){Button b=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);if(b!=null)b.setText(queued.isEmpty()?"Queue books":"Queue ("+queued.size()+")");}}
        void refreshQueue(){
            queued=queue.items();updateQueueButton();if(adapter!=null)adapter.notifyDataSetChanged();
        }
        void enqueue(ArrayList<DownloadQueue.Item> chosen){
            if(closed||savedOnly||api!=source||!location.equals(source.cache.selectedLocation()))return;
            PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;DownloadQueue.Item active=null;
            if(activeHere(job)&&job.whole&&!job.book.isEmpty())try{active=new DownloadQueue.Item(job.doc,job.book);}catch(Exception ignored){}
            if(!queue.enqueue(chosen,active)){Toast.makeText(PhonePlayerActivity.this,"Could not save queue (maximum 200 books).",Toast.LENGTH_LONG).show();return;}
            refreshQueue();if(!job.running)startQueue();else Toast.makeText(PhonePlayerActivity.this,activeHere(job)?"Added to download queue":"Queue saved. Resume after the other download finishes.",Toast.LENGTH_LONG).show();
        }
        void startQueue(){
            if(closed||api!=source||savedOnly||!location.equals(source.cache.selectedLocation())){Toast.makeText(PhonePlayerActivity.this,"Switch online at the queue's storage location first.",Toast.LENGTH_LONG).show();return;}
            if(PhoneDownloadService.snapshot.running){Toast.makeText(PhonePlayerActivity.this,"A download is already running.",Toast.LENGTH_SHORT).show();return;}
            if(queue.items().isEmpty())return;
            if(!queue.resume()){Toast.makeText(PhonePlayerActivity.this,"Could not resume queue.",Toast.LENGTH_LONG).show();return;}
            Intent i=new Intent(PhonePlayerActivity.this,PhoneDownloadService.class).setAction(PhoneDownloadService.QUEUE).putExtra("base",source.base).putExtra("key",source.key).putExtra("location",location);
            startForegroundService(i);Toast.makeText(PhonePlayerActivity.this,"Download queue started",Toast.LENGTH_SHORT).show();refreshQueue();
        }
        void pickQueueBooks(){
            if(savedOnly){Toast.makeText(PhonePlayerActivity.this,"Connect to the PC to add downloads.",Toast.LENGTH_LONG).show();return;}
            refreshQueue();PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;
            ArrayList<Integer> available=new ArrayList<>();ArrayList<String> names=new ArrayList<>();
            ArrayList<Integer> queueCandidates=new ArrayList<>(visibleBooks);
            if(rootFolder()&&search!=null&&search.getText().toString().trim().isEmpty()){queueCandidates.clear();for(int i=0;i<ids.length;i++)queueCandidates.add(i);}
            for(int i:queueCandidates)if(StoredAudio.validScope(ids[i])&&!stored[i].stored()&&queueIndex(ids[i])<0&&!(job.whole&&activeHere(job)&&job.doc.equals(ids[i]))){
                available.add(i);names.add(labels[i]+(stored[i].partial()?" ("+stored[i].label()+" saved)":""));
            }
            if(available.isEmpty()){Toast.makeText(PhonePlayerActivity.this,"No additional books to queue.",Toast.LENGTH_LONG).show();return;}
            ArrayList<Integer> choices=new ArrayList<>();
            ListView selectList=PopupLists.multiChoice(PhonePlayerActivity.this,appearance,names.toArray(new String[0]),new boolean[names.size()]);
            LinearLayout selectPanel=new LinearLayout(PhonePlayerActivity.this);selectPanel.setOrientation(1);
            int height=Math.max(100,Math.min(420,getResources().getConfiguration().screenHeightDp-180));
            selectPanel.addView(selectList,new LinearLayout.LayoutParams(-1,dp(height)));
            selectList.setOnItemClickListener((parent,view,i,id)->{if(selectList.isItemChecked(i)){if(!choices.contains(i))choices.add(i);}else choices.remove(Integer.valueOf(i));});
            new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Select books to download").setView(selectPanel)
                .setNegativeButton("Cancel",null).setPositiveButton("Add to queue",(d,w)->{
                    if(choices.isEmpty())return;ArrayList<DownloadQueue.Item> chosen=new ArrayList<>();
                    for(int i:choices){int index=available.get(i);chosen.add(new DownloadQueue.Item(ids[index],labels[index]));}
                    new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Queue "+chosen.size()+" books?").setMessage("Books will render and download in the order selected, one at a time, to "+source.cache.locationLabel()+". Existing saved audio is reused. Use Wi-Fi for large downloads. The queue pauses if storage is full or a download fails, and keeps your progress.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Start queue",(q,k)->enqueue(chosen)).show();
                }).show();
        }
        void showQueuedBook(String id,String label){
            PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;
            if(activeHere(job)&&job.doc.equals(id)){Toast.makeText(PhonePlayerActivity.this,"Pause the active download before removing it.",Toast.LENGTH_LONG).show();return;}
            new AlertDialog.Builder(PhonePlayerActivity.this).setTitle(label).setMessage("Queued for offline download. Removing it does not delete any saved audio.")
                .setPositiveButton("Done",null).setNegativeButton("Remove",(d,w)->{PhoneDownloadService.Snapshot now=PhoneDownloadService.snapshot;if(activeHere(now)&&now.doc.equals(id)){Toast.makeText(PhonePlayerActivity.this,"Pause the active download first.",Toast.LENGTH_LONG).show();return;}if(queue.remove(id))refreshQueue();}).show();
        }
        void showQueue(){
            refreshQueue();PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;
            if(queued.isEmpty()){pickQueueBooks();return;}
            final ArrayList<DownloadQueue.Item> items=new ArrayList<>(queued);ArrayList<String> labels=new ArrayList<>();
            for(int i=0;i<items.size();i++){DownloadQueue.Item item=items.get(i);boolean active=activeHere(job)&&item.doc.equals(job.doc);
                labels.add((i+1)+". "+item.title+(active?" (downloading)":""));
            }
            labels.add("Clear queued books");
            boolean autoResume=savedOnly&&source.offline&&DownloadRecovery.offlinePending(PhonePlayerActivity.this,source.cacheHost,location)&&DownloadRecovery.offlineQueued(PhonePlayerActivity.this);
            AlertDialog d=new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle(activeHere(job)?"Download queue":autoResume?"Download queue (resumes online)":"Download queue (paused)")
                .setItems(labels.toArray(new String[0]),(dialog,i)->{
                    if(i<items.size()){DownloadQueue.Item item=items.get(i);showQueuedBook(item.doc,item.title);}
                    else new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Clear queued books?").setMessage("Keep the active download and all saved audio. Remove the other books from this queue.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Clear",(q,w)->{PhoneDownloadService.Snapshot now=PhoneDownloadService.snapshot;if(queue.clearPending(activeHere(now)?now.doc:""))refreshQueue();}).show();
                 }).setNeutralButton("Add books",(q,w)->pickQueueBooks())
                .setPositiveButton(activeHere(job)?"Pause queue":autoResume?"Keep paused":"Resume queue",(q,w)->{
                    if(activeHere(PhoneDownloadService.snapshot))startService(new Intent(PhonePlayerActivity.this,PhoneDownloadService.class).setAction(PhoneDownloadService.CANCEL));
                    else if(autoResume){DownloadRecovery.clearOffline(PhonePlayerActivity.this);queue.pause();refreshQueue();}
                    else startQueue();
                }).setNegativeButton("Close",null).create();d.show();
        }
        void refreshStorage(){
            if(closed||loading||isDestroyed()||api!=source||libraryLoader.isShutdown())return;
            loading=true;final PhoneDownloadService.Snapshot job=PhoneDownloadService.snapshot;
            final String active=job.running&&job.host.equals(source.cacheHost)&&job.location.equals(location)?job.doc:"";
            final String before=lastJob,playing=doc;final boolean all=initial;initial=false;lastJob=active;
            // Check the visible books first and publish small batches instead
            // of leaving every row blank until an entire library scan finishes.
            java.util.LinkedHashSet<Integer> scan=new java.util.LinkedHashSet<>();
            if(list!=null){int first=list.getFirstVisiblePosition(),last=list.getLastVisiblePosition();
                for(int at=Math.max(first,visibleFolders.size());at<=last&&at<rowCount();at++)scan.add(visibleBooks.get(at-visibleFolders.size()));}
            scan.addAll(visibleBooks);
            for(int i=0;i<ids.length;i++)scan.add(i);
            final ArrayList<Integer> wanted=new ArrayList<>();
            final long nowMs=System.currentTimeMillis();
            for(int i:scan)if(all||!known[i]||ids[i].equals(active)||ids[i].equals(before)||ids[i].equals(playing)||source.cache.libraryStatusDue(source.cacheHost,ids[i],location,nowMs))wanted.add(i);
            libraryLoader.submit(()->{
                java.util.HashMap<Integer,LibraryDownloadStatus> updates=new java.util.HashMap<>();final ArrayList<DownloadQueue.Item> nextQueue=queue.items();
                long posted=SystemClock.elapsedRealtime();
                if(location.equals(source.cache.selectedLocation()))for(int i:wanted){
                    if(closed)break;
                    LibraryDownloadStatus checked=source.cache.libraryStatus(source.cacheHost,ids[i],()->closed||Thread.currentThread().isInterrupted());
                    if(closed)break;updates.put(i,checked);
                    long now=SystemClock.elapsedRealtime();
                    if(updates.size()>=4||now-posted>=180){
                        final java.util.HashMap<Integer,LibraryDownloadStatus> batch=new java.util.HashMap<>(updates);updates.clear();posted=now;
                        runOnUiThread(()->applyStorageUpdates(batch,job,nextQueue,false));
                    }
                }
                runOnUiThread(()->applyStorageUpdates(updates,job,nextQueue,true));
            });
        }
        void applyStorageUpdates(java.util.Map<Integer,LibraryDownloadStatus> updates,PhoneDownloadService.Snapshot job,ArrayList<DownloadQueue.Item> nextQueue,boolean finished){
            if(closed||api!=source||isDestroyed())return;
            boolean changed=previous!=job||!queued.equals(nextQueue);previous=job;queued=nextQueue;updateQueueButton();
            for(java.util.Map.Entry<Integer,LibraryDownloadStatus> e:updates.entrySet()){
                int i=e.getKey();LibraryDownloadStatus value=e.getValue();boolean verified=value!=null;
                if(known[i]!=verified||verified&&!stored[i].same(value)){known[i]=verified;stored[i]=verified?value:LibraryDownloadStatus.EMPTY;changed=true;}
            }
            if(changed&&list!=null){
                int first=list.getFirstVisiblePosition();View child=list.getChildAt(0);int top=child==null?0:child.getTop();
                adapter.notifyDataSetChanged();
                if(scrollState==AbsListView.OnScrollListener.SCROLL_STATE_IDLE&&child!=null&&first>=0&&first<rowCount())list.setSelectionFromTop(first,top);
            }
            if(finished){loading=false;h.postDelayed(refresh,1800);}
        }
        void close(){if(closed)return;closed=true;h.removeCallbacks(refresh);if(libraryPanel==this)libraryPanel=null;if(dialog!=null&&dialog.isShowing())dialog.dismiss();}
    }
    private int currentOrdinal(){return same()?PhonePlaybackService.snapshot.ordinal:ordinal;}
    private static final String BOOKMARK_PREFS="phone_bookmarks";
    private JSONArray readLocalBookmarks(String id)throws JSONException{
        return new JSONArray(getSharedPreferences(BOOKMARK_PREFS,MODE_PRIVATE).getString(id,"[]"));
    }
    private JSONArray localBookmarks(String id){
        try{return readLocalBookmarks(id);}catch(Exception e){return new JSONArray();}
    }
    private void saveLocalBookmarks(String id,JSONArray rows)throws Exception{
        if(!getSharedPreferences(BOOKMARK_PREFS,MODE_PRIVATE).edit().putString(id,rows.toString()).commit())
            throw new Exception("Could not save phone bookmarks");
    }
    private void bookmarkCurrent(Runnable saved){
        if(!selectedReady||doc.isEmpty()||changingVoice)return;
        final String id=doc;final int n=currentOrdinal();if(n<0)return;
        String suggested=LocalBookmarkRules.fallback(n,0);
        JSONArray existing=localBookmarks(id);
        for(int i=0;i<existing.length();i++){
            JSONObject row=existing.optJSONObject(i);
            if(row!=null&&row.optInt("segmentOrdinal",-1)==n){
                suggested=LocalBookmarkRules.display(row.optString("label",""),true,n,i);break;
            }
        }
        EditText label=new EditText(this);label.setSingleLine(true);label.setText(suggested);label.setSelectAllOnFocus(true);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Add phone bookmark").setMessage("Save sentence "+(n+1)+" on this phone.").setView(label).setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,which)->{
            try{
                JSONArray rows=readLocalBookmarks(id);String value=LocalBookmarkRules.stored(label.getText().toString(),n,0);
                JSONObject found=null;
                for(int i=0;i<rows.length();i++){
                    JSONObject row=rows.optJSONObject(i);
                    if(row!=null&&row.optInt("segmentOrdinal",-1)==n){found=row;break;}
                }
                if(found==null)rows.put(PhoneApi.data("segmentOrdinal",n,"label",value));
                else found.put("label",value);
                saveLocalBookmarks(id,rows);
                Toast.makeText(this,"Phone bookmark saved",Toast.LENGTH_SHORT).show();if(saved!=null)saved.run();
            }catch(Exception e){error(e);}
        }).create();d.show();
    }
    private static final class BookmarkEntry {
        final JSONObject row;final boolean local;final int index;final String message;
        BookmarkEntry(JSONObject row,boolean local,int index){this.row=row;this.local=local;this.index=index;message="";}
        BookmarkEntry(String message){row=null;local=false;index=-1;this.message=message;}
        int ordinal(){return row==null?-1:row.optInt("segmentOrdinal",-1);}
        String label(){return row==null?message:LocalBookmarkRules.display(row.optString("label",""),local,ordinal(),index);}
        String origin(){
            if(row==null)return "";
            return (local?"On this phone":"On PC")+(ordinal()>=0?"  \u00b7  Sentence "+(ordinal()+1):"");
        }
    }
    private ArrayList<BookmarkEntry> phoneBookmarkEntries(String id){
        ArrayList<BookmarkEntry> entries=new ArrayList<>();JSONArray rows=localBookmarks(id);
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row!=null)entries.add(new BookmarkEntry(row,true,i));
        }
        return entries;
    }
    private int locatePhoneBookmark(JSONArray rows,BookmarkEntry entry)throws Exception{
        if(entry==null||!entry.local||entry.row==null)throw new Exception("Only phone bookmarks can be edited here");
        String[] snapshots=new String[rows.length()];
        for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);snapshots[i]=row==null?null:row.toString();}
        int index=LocalBookmarkRules.resolve(snapshots,entry.index,entry.row.toString());
        if(index<0)throw new Exception("The bookmark has changed. Open Manage again.");
        return index;
    }
    private void renamePhoneBookmark(String id,BookmarkEntry entry,Runnable changed){
        if(entry==null||!entry.local||entry.row==null)return;
        final EditText label=new EditText(this);label.setSingleLine(true);label.setText(entry.label());label.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Rename phone bookmark").setMessage("Changes only the label saved on this phone.").setView(label)
            .setNegativeButton("Cancel",null).setPositiveButton("Rename",(dialog,which)->{
                try{
                    JSONArray rows=readLocalBookmarks(id);int index=locatePhoneBookmark(rows,entry);
                    rows.getJSONObject(index).put("label",LocalBookmarkRules.stored(label.getText().toString(),entry.ordinal(),entry.index));
                    saveLocalBookmarks(id,rows);Toast.makeText(this,"Phone bookmark renamed",Toast.LENGTH_SHORT).show();
                    if(changed!=null)changed.run();
                }catch(Exception e){error(e);}
            }).show();
    }
    private void deletePhoneBookmark(String id,BookmarkEntry entry,Runnable changed){
        if(entry==null||!entry.local||entry.row==null)return;
        new AlertDialog.Builder(this).setTitle("Delete phone bookmark?")
            .setMessage("Delete \""+entry.label()+"\" from this phone? PC bookmarks and your reading position will not change.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(dialog,which)->{
                try{
                    JSONArray rows=readLocalBookmarks(id);int index=locatePhoneBookmark(rows,entry);
                    rows.remove(index);saveLocalBookmarks(id,rows);
                    Toast.makeText(this,"Phone bookmark deleted",Toast.LENGTH_SHORT).show();if(changed!=null)changed.run();
                }catch(Exception e){error(e);}
            }).show();
    }
    private void phoneBookmarkActions(String id,BookmarkEntry entry,Runnable changed){
        if(entry==null||!entry.local||entry.row==null)return;
        new PopupLists.Builder(this,appearance).setTitle(entry.label()).setItems(new String[]{"Rename phone bookmark","Delete phone bookmark"},(d,i)->{
            if(i==0)renamePhoneBookmark(id,entry,changed);else if(i==1)deletePhoneBookmark(id,entry,changed);
        }).setNegativeButton("Cancel",null).show();
    }
    private void managePhoneBookmarks(String id,Runnable changed){
        ArrayList<BookmarkEntry> entries=phoneBookmarkEntries(id);
        if(entries.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Manage phone bookmarks").setMessage("No bookmarks are saved on this phone yet.").setPositiveButton("Done",null).show();return;
        }
        String[] labels=new String[entries.size()];
        for(int i=0;i<labels.length;i++){
            BookmarkEntry entry=entries.get(i);labels[i]=entry.label()+(entry.ordinal()>=0?"  \u00b7  Sentence "+(entry.ordinal()+1):"");
        }
        new PopupLists.Builder(this,appearance).setTitle("Manage phone bookmarks").setItems(labels,(d,i)->phoneBookmarkActions(id,entries.get(i),changed)).setNegativeButton("Close",null).show();
    }
    private void showBookmarks(){
        if(!selectedReady||doc.isEmpty()||changingVoice)return;
        final String id=doc;final PhoneApi source=api;
        final boolean online=LocalBookmarkRules.mayFetchPc(source!=null,source!=null&&source.offline,PhoneCache.get(this).offline());
        final ArrayList<BookmarkEntry> pcRows=new ArrayList<>();
        final boolean[] loading={online},failed={false};
        final ArrayAdapter<BookmarkEntry> adapter=new ArrayAdapter<BookmarkEntry>(this,android.R.layout.simple_list_item_1,new ArrayList<BookmarkEntry>()){
            @Override public boolean areAllItemsEnabled(){return false;}
            @Override public boolean isEnabled(int position){BookmarkEntry entry=position>=0&&position<getCount()?getItem(position):null;return entry!=null&&entry.row!=null;}
            @Override public View getView(int position,View convertView,ViewGroup parent){
                BookmarkEntry entry=getItem(position);LinearLayout item=new LinearLayout(PhonePlayerActivity.this);item.setOrientation(1);item.setGravity(Gravity.CENTER_VERTICAL);
                if(entry!=null&&entry.row!=null)PopupLists.row(item,appearance,false);
                else{item.setMinimumHeight(dp(52));item.setPadding(dp(28),dp(12),dp(28),dp(12));}
                if(entry==null)return item;
                item.addView(text(entry.label(),16,entry.row==null?MUTED:FG,entry.row!=null));
                if(entry.row!=null){TextView origin=text(entry.origin(),12,entry.local?ACCENT:MUTED,false);origin.setPadding(0,dp(3),0,0);item.addView(origin);}
                return item;
            }
        };
        final AlertDialog picker=new PopupLists.Builder(this,appearance).setTitle("Bookmarks").setAdapter(adapter,null)
            .setPositiveButton("Add bookmark",null).setNeutralButton("Manage",null).setNegativeButton("Close",null).create();
        final Runnable refresh=()->{
            if(isFinishing()||isDestroyed()||!picker.isShowing()||!id.equals(doc)||api!=source)return;
            ArrayList<BookmarkEntry> entries=phoneBookmarkEntries(id);
            int localCount=entries.size();boolean canUsePc=online&&LocalBookmarkRules.mayFetchPc(source!=null,source!=null&&source.offline,PhoneCache.get(this).offline());
            if(canUsePc)entries.addAll(pcRows);
            if(canUsePc&&loading[0])entries.add(new BookmarkEntry("Loading PC bookmarks..."));
            else if(canUsePc&&failed[0])entries.add(new BookmarkEntry("PC bookmarks unavailable"));
            else if(entries.isEmpty())entries.add(new BookmarkEntry(canUsePc?"No bookmarks yet":"No phone bookmarks yet"));
            if(!canUsePc)entries.add(new BookmarkEntry("PC bookmarks are available when connected online."));
            adapter.setNotifyOnChange(false);adapter.clear();adapter.addAll(entries);adapter.notifyDataSetChanged();
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(localCount>0);
        };
        picker.setOnShowListener(v->{
            refresh.run();
            picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{if(id.equals(doc)&&api==source)bookmarkCurrent(refresh);});
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(button->{if(id.equals(doc)&&api==source)managePhoneBookmarks(id,refresh);});
            picker.getListView().setOnItemClickListener((parent,view,i,ignored)->{
                BookmarkEntry entry=i>=0&&i<adapter.getCount()?adapter.getItem(i):null;
                if(entry==null||entry.row==null||!id.equals(doc)||api!=source)return;
                picker.dismiss();seekLocation(entry.row,"segmentOrdinal");
            });
            picker.getListView().setOnItemLongClickListener((parent,view,i,ignored)->{
                BookmarkEntry entry=i>=0&&i<adapter.getCount()?adapter.getItem(i):null;
                if(entry==null||entry.row==null||!id.equals(doc)||api!=source)return false;
                if(entry.local)phoneBookmarkActions(id,entry,refresh);
                else Toast.makeText(this,"PC bookmarks are managed in OpenReader Desktop.",Toast.LENGTH_SHORT).show();
                return true;
            });
        });
        picker.show();
        // Offline mode does not enqueue a PC request. In online mode the
        // optional PC list loads independently of local add/rename/delete.
        if(online)worker.submit(()->{
            JSONArray desktop=null;boolean unavailable=false;
            try{
                if(LocalBookmarkRules.mayFetchPc(true,source.offline,PhoneCache.get(this).offline()))desktop=source.bookmarks(id).optJSONArray("data");
                else unavailable=true;
            }catch(Exception e){unavailable=true;}
            final JSONArray fetched=desktop;final boolean failedRequest=unavailable;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!picker.isShowing()||api!=source||!id.equals(doc))return;
                loading[0]=false;failed[0]=failedRequest;
                if(fetched!=null)for(int i=0;i<fetched.length();i++){JSONObject row=fetched.optJSONObject(i);if(row!=null)pcRows.add(new BookmarkEntry(row,false,i));}
                refresh.run();
            });
        });
    }
    private void locations(boolean bm){
        if(bm){showBookmarks();return;}String id=doc;
        task("Loading chapters...",()->api.phoneChapters(id),this::showChapterList);
    }
    private void seekLocation(JSONObject row,String field){
        int n=row==null?-1:row.optInt(field,-1);
        if(n>=0){
            // Choosing a chapter/bookmark while browsing should return read-along
            // to the chosen playback position instead of leaving the old text window.
            if(reader!=null){reader.setFollowing(true);reader.current=-1;reader.jumpOnUpdate=true;reader.retryAfter=0;}
            selectPosition(n);
        }else Toast.makeText(this,"Location has no sentence index",Toast.LENGTH_SHORT).show();
    }
    private void showChapterList(JSONObject j)throws Exception{
        JSONArray rows=j.optJSONArray("data");
        if(rows==null||rows.length()==0){new AlertDialog.Builder(this).setTitle("Chapters").setMessage("No chapters are available for this book.").setPositiveButton("Close",null).show();return;}
        String[] labels=new String[rows.length()];int[] starts=new int[rows.length()];
        for(int i=0;i<labels.length;i++){JSONObject x=rows.optJSONObject(i);labels[i]=x==null?"Chapter "+(i+1):x.optString("title","Chapter "+(i+1));starts[i]=x==null?-1:x.optInt("startOrdinal",-1);}
        final int selected=ChapterIndex.current(starts,currentOrdinal());
        showCurrentList("Chapters","chapter",labels,selected,(d,i)->seekLocation(rows.optJSONObject(i),"startOrdinal"));
    }
    private void showCurrentList(String heading,String singular,String[] labels,int selected,DialogInterface.OnClickListener onClick){
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,labels){
            @Override public View getView(int position,View convertView,ViewGroup parent){
                TextView item=convertView instanceof TextView?(TextView)convertView:text("",16,FG,false);
                boolean current=position==selected;
                item.setText(labels[position]+(current?"  \u2022  Current":""));
                item.setTextColor(current?ON_ACCENT:FG);item.setTypeface(Typeface.DEFAULT,current?Typeface.BOLD:Typeface.NORMAL);
                PopupLists.row(item,appearance,current);item.setGravity(Gravity.CENTER_VERTICAL);
                item.setContentDescription(current?"Current "+singular+": "+labels[position]:labels[position]);
                return item;
            }
        };
        AlertDialog picker=new PopupLists.Builder(this,appearance).setTitle(heading).setAdapter(adapter,onClick).setNegativeButton("Close",null).create();
        picker.setOnShowListener(v->{
            ListView list=picker.getListView();if(list!=null&&selected>=0)list.post(()->list.setSelectionFromTop(selected,dp(8)));
        });
        picker.show();
    }
    private void openReader(){if(api==null||busy||!selectedReady||reader!=null)return;reader=new ReaderPanel();refreshPreviewWordUpdates();reader.show();}
    private final class ReaderPanel {
        final Dialog dialog=new Dialog(PhonePlayerActivity.this,appearance.themeId(PhonePlayerActivity.this));
        final ExecutorService loader=Executors.newSingleThreadExecutor();
        final String id=doc;final ArrayList<Integer> indices=new ArrayList<>();final ArrayList<String> contents=new ArrayList<>();ArrayList<String> rules=skipStore.active();
        ListView list;FrameLayout textViewport;LinearLayout rsvpPanel;RsvpWordView rsvpWord;TextView rsvpStatus,rsvpSpeedLabel;Button playerBack;
        boolean rsvpMode,rsvpRunning,rsvpFinished;int wpm=RsvpCursor.speed(playerPreferences().getInt("rsvp_wpm",RsvpCursor.DEFAULT_WPM));RsvpCursor cursor;
        String tokenText;java.util.List<RsvpCursor.Word> tokenWords;int tokenOrdinal=-1,shownOrdinal=-1,shownOffset=-1;long shownAt,lastRsvpSave;
        final Runnable rsvpStep=new Runnable(){public void run(){if(!rsvpMode||!rsvpRunning||closed||!resumed)return;advanceRsvp();}};
        View followSpacer,textFade;TextView caption;TransportButton playPause,prev,next;Button follow,done,chapterNav,marks,floatReader,sleepButton;SentenceAdapter adapter;
        WordTiming lastTiming;String lastTimedText;boolean timingMatches;int wordOrdinal=-1;WordTiming.Span wordSpan;
        final Runnable wordTick=new Runnable(){public void run(){if(closed||!resumed||!appearance.wordHighlight)return;updateWordHighlight();h.postDelayed(this,32);}};
        boolean following=true,loading=false,closed=false,jumpOnUpdate=false,applyingPage=false;int current=-1,highlight=-1,loadGeneration,browseFirst=-1,browseDirection=0;long retryAfter=0;
        void show(){
            caption=text("Loading text...",14,MUTED,false);sleepButton=PhonePlayerActivity.this.sleepButton();floatReader=button("Float",false);floatReader.setTextSize(12);floatReader.setContentDescription("Floating read along");floatReader.setOnClickListener(v->floatingSettings());
            done=button("RSVP",false);done.setTextSize(13);done.setPadding(dp(4),0,dp(4),0);playerBack=button("Player",false);playerBack.setTextSize(13);playerBack.setPadding(dp(4),0,dp(4),0);playerBack.setOnClickListener(v->close());playerBack.setVisibility(View.GONE);follow=button("Following audio",true);follow.setTextSize(13);follow.setPadding(dp(4),0,dp(4),0);done.setOnClickListener(v->toggleRsvp());follow.setOnClickListener(v->{if(rsvpMode)return;setFollowing(!following);if(following){current=-1;retryAfter=0;update();}});follow.setOnLongClickListener(v->{if(!rsvpMode)chooseFollowMode();return true;});
            list=new ListView(PhonePlayerActivity.this);list.setDivider(null);list.setDividerHeight(dp(4));list.setCacheColorHint(Color.TRANSPARENT);list.setFooterDividersEnabled(false);followSpacer=new View(PhonePlayerActivity.this);followSpacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);followSpacer.setLayoutParams(new AbsListView.LayoutParams(-1,0));list.addFooterView(followSpacer,null,false);adapter=new SentenceAdapter();list.setAdapter(adapter);setFollowing(true);
            textViewport=new FrameLayout(PhonePlayerActivity.this);textViewport.setBackgroundColor(BG);textViewport.setClipChildren(true);textViewport.addView(list,new FrameLayout.LayoutParams(-1,-1));
            // Fade only overflowing text into the current theme background. The overlay never accepts input.
            textFade=new View(PhonePlayerActivity.this);textFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{BG&0x00ffffff,BG}));textFade.setClickable(false);textFade.setFocusable(false);textFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);textFade.setVisibility(View.INVISIBLE);textViewport.addView(textFade,new FrameLayout.LayoutParams(-1,dp(16),Gravity.BOTTOM));
            list.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot){syncFollowSpacer();if(pinned())list.post(()->{if(!closed&&pinned())alignCurrentAtTop();});}});
            list.setOnItemClickListener((parent,v,i,rowId)->{int at=indices.indexOf((int)rowId);if(at<0)return;int n=indices.get(at);setFollowing(true);current=-1;jumpOnUpdate=true;selectPosition(n);});
            list.setOnItemLongClickListener((parent,v,i,rowId)->{int at=indices.indexOf((int)rowId);if(at<0)return false;addSkipRule(contents.get(at),indices.get(at),false);return true;});
            list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScroll(AbsListView v,int first,int visible,int total){updateTextFade();if(!following&&!applyingPage)browseScroll(first,visible);}public void onScrollStateChanged(AbsListView v,int state){if(!rsvpMode&&state==SCROLL_STATE_TOUCH_SCROLL)setFollowing(false);}});
            playPause=transportButton(TransportButton.Icon.PLAY,"Play on phone",true,29);prev=transportButton(TransportButton.Icon.PREVIOUS,"Previous sentence",false,26);next=transportButton(TransportButton.Icon.NEXT,"Next sentence",false,26);
            prev.setOnClickListener(v->{if(rsvpMode)setRsvpSpeed(RsvpCursor.adjustSpeed(wpm,-1));else skip(-1);});next.setOnClickListener(v->{if(rsvpMode)setRsvpSpeed(RsvpCursor.adjustSpeed(wpm,1));else skip(1);});playPause.setOnClickListener(v->{if(rsvpMode){if(rsvpRunning)pauseRsvp();else startRsvp();}else if(same()&&PhonePlaybackService.snapshot.active)send(PhonePlaybackService.PAUSE);else play();});
            chapterNav=button("Chapters",false);marks=button("Bookmarks",false);chapterNav.setOnClickListener(v->{pauseRsvp();locations(false);});marks.setOnClickListener(v->{pauseRsvp();showBookmarks();});
            layoutReader();dialog.setOnDismissListener(d->close());dialog.show();dialog.getWindow().setLayout(-1,-1);appearance.bars(dialog.getWindow());refreshScreenMode();update();startWordUpdates();
        }
        void buildRsvpPanel(){
            rsvpPanel=new LinearLayout(PhonePlayerActivity.this);rsvpPanel.setOrientation(1);rsvpPanel.setBackground(box(PANEL));rsvpPanel.setPadding(dp(12),dp(10),dp(12),dp(10));
            TextView heading=text("SILENT  /  RSVP",12,ACCENT,true);heading.setGravity(Gravity.CENTER);add(rsvpPanel,heading,-2,4);
            rsvpWord=new RsvpWordView(PhonePlayerActivity.this,appearance,RsvpAppearance.load(PhonePlayerActivity.this,appearance));rsvpPanel.addView(rsvpWord,new LinearLayout.LayoutParams(-1,0,1));
            rsvpStatus=text("Ready to read",13,MUTED,false);rsvpStatus.setGravity(Gravity.CENTER);add(rsvpPanel,rsvpStatus,-2,6);
            rsvpSpeedLabel=button(wpm+" WPM",false);rsvpSpeedLabel.setTextSize(16);rsvpSpeedLabel.setGravity(Gravity.CENTER);rsvpSpeedLabel.setContentDescription("Reading speed, tap to choose WPM");tintButton(rsvpSpeedLabel,INSET_CONTROL);add(rsvpPanel,rsvpSpeedLabel,44,2);
            rsvpSpeedLabel.setOnClickListener(v->chooseRsvpSpeed());
            rsvpWord.setOnClickListener(v->{if(rsvpRunning)pauseRsvp();else startRsvp();});
        }
        void setRsvpSpeed(int value){
            int selected=RsvpCursor.speed(value);if(selected==wpm)return;wpm=selected;
            playerPreferences().edit().putInt("rsvp_wpm",wpm).apply();updateRsvpSpeedControls();
            if(rsvpRunning){shownAt=SystemClock.elapsedRealtime();scheduleRsvp();}
        }
        void updateRsvpSpeedControls(){
            if(!rsvpMode)return;
            prev.setIcon(TransportButton.Icon.MINUS,"Decrease reading speed by "+RsvpCursor.STEP+" WPM");
            next.setIcon(TransportButton.Icon.PLUS,"Increase reading speed by "+RsvpCursor.STEP+" WPM");
            prev.setEnabled(wpm>RsvpCursor.MIN_WPM);next.setEnabled(wpm<RsvpCursor.MAX_WPM);prev.setAlpha(prev.isEnabled()?1f:0.45f);next.setAlpha(next.isEnabled()?1f:0.45f);
            if(rsvpSpeedLabel!=null){rsvpSpeedLabel.setText(wpm+" WPM");rsvpSpeedLabel.setContentDescription(wpm+" words per minute. Tap to choose speed.");}
        }
        void restoreReaderControls(){
            prev.setIcon(TransportButton.Icon.PREVIOUS,"Previous sentence");next.setIcon(TransportButton.Icon.NEXT,"Next sentence");
            prev.setEnabled(true);next.setEnabled(true);prev.setAlpha(1f);next.setAlpha(1f);
        }
        void chooseRsvpSpeed(){
            if(!rsvpMode)return;boolean wasRunning=rsvpRunning;pauseRsvp();
            LinearLayout content=new LinearLayout(PhonePlayerActivity.this);content.setOrientation(1);content.setPadding(dp(20),dp(8),dp(20),dp(12));
            TextView label=text(wpm+" words per minute",16,FG,true);add(content,label,-2,8);
            SeekBar slider=new SeekBar(PhonePlayerActivity.this);slider.setMax((RsvpCursor.MAX_WPM-RsvpCursor.MIN_WPM)/RsvpCursor.STEP);slider.setProgress((wpm-RsvpCursor.MIN_WPM)/RsvpCursor.STEP);slider.setContentDescription("Silent reading speed in words per minute");slider.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));slider.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));add(content,slider,48,0);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){label.setText((RsvpCursor.MIN_WPM+progress*RsvpCursor.STEP)+" words per minute");}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
            AlertDialog d=new AlertDialog.Builder(PhonePlayerActivity.this).setTitle("Reading speed").setView(content).setPositiveButton("Apply",(v,i)->setRsvpSpeed(RsvpCursor.MIN_WPM+slider.getProgress()*RsvpCursor.STEP)).setNegativeButton("Cancel",null).create();
            d.setOnDismissListener(v->{if(wasRunning&&rsvpMode&&!closed&&resumed)startRsvp();});d.show();
        }
        void toggleRsvp(){
            if(!rsvpMode){
                // Construct this optional view only when requested. A broken RSVP
                // view must not prevent normal Read along from opening.
                if(rsvpPanel==null){
                    try{buildRsvpPanel();textViewport.addView(rsvpPanel,new FrameLayout.LayoutParams(-1,-1));rsvpPanel.setVisibility(View.GONE);}
                    catch(RuntimeException|LinkageError failure){
                        if(rsvpPanel!=null&&rsvpPanel.getParent()==textViewport)textViewport.removeView(rsvpPanel);rsvpPanel=null;
                        DiagnosticEvents.record(PhonePlayerActivity.this,"RSVP view unavailable: "+failure.getClass().getSimpleName());
                        Toast.makeText(PhonePlayerActivity.this,"RSVP view unavailable. Read along is still available.",Toast.LENGTH_LONG).show();return;
                    }
                }
                int n=currentOrdinal();WordTiming.Frame audio=same()?PhonePlaybackService.wordFrame(id,n):null;
                RsvpCursor saved=RsvpProgressStore.load(PhonePlayerActivity.this,base,id,count);
                RsvpCursor entry=audio!=null?RsvpCursor.fromAudio(n,audio):saved!=null&&saved.ordinal==n?saved:RsvpCursor.sentence(n);
                if(!PhonePlaybackService.stopForRsvp(id)){Toast.makeText(PhonePlayerActivity.this,"Stop other playback first.",Toast.LENGTH_SHORT).show();return;}
                rsvpMode=true;rsvpFinished=false;rsvpRunning=false;shownOrdinal=-1;shownOffset=-1;cursor=entry;ordinal=n;phoneResume=n;stopWordUpdates();setFollowing(true);current=-1;retryAfter=0;
                done.setText("Read along");playerBack.setVisibility(View.VISIBLE);follow.setText("Silent reading");follow.setEnabled(false);follow.setVisibility(View.GONE);list.setVisibility(View.GONE);rsvpPanel.setVisibility(View.VISIBLE);floatReader.setVisibility(View.GONE);sleepButton.setVisibility(View.GONE);rsvpWord.style(RsvpAppearance.load(PhonePlayerActivity.this,appearance));updateRsvpSpeedControls();updateTextFade();
                saveRsvp(true);updateRsvp();
            }else{
                pauseRsvp();rsvpMode=false;done.setText("RSVP");playerBack.setVisibility(View.GONE);follow.setEnabled(true);follow.setVisibility(View.VISIBLE);floatReader.setVisibility(View.VISIBLE);sleepButton.setVisibility(View.VISIBLE);rsvpPanel.setVisibility(View.GONE);list.setVisibility(View.VISIBLE);restoreReaderControls();
                setFollowing(true);wordOrdinal=-1;wordSpan=null;current=-1;jumpOnUpdate=true;retryAfter=0;adapter.notifyDataSetChanged();update();updateTextFade();startWordUpdates();
            }
        }
        void saveRsvp(boolean durable){
            if(cursor==null)return;ordinal=cursor.ordinal;phoneResume=ordinal;
            long now=SystemClock.elapsedRealtime();if(durable||now-lastRsvpSave>=1000){RsvpProgressStore.save(PhonePlayerActivity.this,base,id,count,cursor,durable);if(api!=null)api.savePosition(id,renderScope,cursor.ordinal);lastRsvpSave=now;}
        }
        void seekRsvp(int n){
            if(!rsvpMode)return;pauseRsvp();rsvpFinished=false;cursor=RsvpCursor.sentence(Math.max(0,Math.min(count-1,n)));tokenOrdinal=-1;retryAfter=0;saveRsvp(true);updateRsvp();
        }
        void pauseRsvp(){
            if(!rsvpMode)return;rsvpRunning=false;h.removeCallbacks(rsvpStep);ReaderScreenSettings.window(PhonePlayerActivity.this,dialog.getWindow(),false);saveRsvp(true);if(playPause!=null)playPause.setIcon(TransportButton.Icon.PLAY,"Start silent reading");if(rsvpStatus!=null&&!rsvpFinished)rsvpStatus.setText("Paused");
        }
        void startRsvp(){
            if(!rsvpMode||rsvpRunning||rsvpFinished||!resumed)return;rsvpRunning=true;ReaderScreenSettings.window(PhonePlayerActivity.this,dialog.getWindow(),true);shownAt=SystemClock.elapsedRealtime();updateRsvp();scheduleRsvp();
        }
        void scheduleRsvp(){
            if(!rsvpRunning||closed)return;h.removeCallbacks(rsvpStep);
            long delay=shownOrdinal==cursor.ordinal&&shownOffset==cursor.offset?Math.max(1,RsvpCursor.delay(wpm)-(SystemClock.elapsedRealtime()-shownAt)):200;
            h.postDelayed(rsvpStep,delay);
        }
        void advanceRsvp(){
            if(!rsvpMode||cursor==null)return;
            int at=indices.indexOf(cursor.ordinal);
            if(at<0||shownOrdinal!=cursor.ordinal||shownOffset!=cursor.offset){updateRsvp();scheduleRsvp();return;}
            if(SystemClock.elapsedRealtime()-shownAt<RsvpCursor.delay(wpm)){scheduleRsvp();return;}
            if(tokenOrdinal!=cursor.ordinal){updateRsvp();scheduleRsvp();return;}
            int i=cursor.index(tokenText,tokenWords);
            if(i>=0&&i+1<tokenWords.size()){cursor=RsvpCursor.atWord(cursor.ordinal,tokenText,tokenWords.get(i+1));}
            else if(cursor.ordinal+1<count){cursor=RsvpCursor.sentence(cursor.ordinal+1);tokenOrdinal=-1;}
            else{finishRsvp();return;}
            saveRsvp(false);updateRsvp();scheduleRsvp();
        }
        void finishRsvp(){
            rsvpFinished=true;pauseRsvp();bookFinished=true;
            if(api!=null){api.cache.finished(api.cacheHost,id,renderScope,true);api.savePosition(id,renderScope,Math.max(0,count-1));}
            rsvpStatus.setText("Finished");
        }
        void updateRsvp(){
            if(!rsvpMode||cursor==null||closed||rsvpFinished)return;
            playPause.setIcon(rsvpRunning?TransportButton.Icon.PAUSE:TransportButton.Icon.PLAY,rsvpRunning?"Pause silent reading":"Start silent reading");
            int n=cursor.ordinal;caption.setText("Sentence "+(n+1)+" / "+count+"  |  RSVP");
            // Look up each actual sentence before advancing; never jump across a missing page.
            for(int attempts=0;attempts<100;attempts++){
                n=cursor.ordinal;int i=indices.indexOf(n);
                if(i<0){tokenOrdinal=-1;shownOrdinal=-1;rsvpWord.word("");rsvpStatus.setText("Loading text…");if(!loading&&SystemClock.elapsedRealtime()>=retryAfter)loadPage(n,ReaderTextWindow.REPLACE,n);return;}
                String sentence=contents.get(i);
                if(tokenOrdinal!=n||!android.text.TextUtils.equals(tokenText,sentence)){
                    tokenOrdinal=n;tokenText=sentence;tokenWords=RsvpCursor.words(sentence);
                }
                if(AutoSkipRules.matchesAny(sentence,rules)||tokenWords.isEmpty()){
                    if(n+1>=count){finishRsvp();rsvpWord.word("");return;}
                    cursor=RsvpCursor.sentence(n+1);tokenOrdinal=-1;saveRsvp(false);continue;
                }
                int word=cursor.index(tokenText,tokenWords);
                RsvpCursor.Word next=tokenWords.get(word);if(cursor.offset!=next.first||cursor.hash.isEmpty()||!cursor.hash.equals(WordTiming.digest(tokenText))){cursor=RsvpCursor.atWord(n,tokenText,next);saveRsvp(false);}
                if(shownOrdinal!=n||shownOffset!=next.first){shownOrdinal=n;shownOffset=next.first;shownAt=SystemClock.elapsedRealtime();rsvpWord.word(next.text);}
                caption.setText("Sentence "+(n+1)+" / "+count+"  |  RSVP");String label=(rsvpRunning?"Reading":"Paused")+"  |  Word "+(word+1)+" / "+tokenWords.size();if(!rsvpFinished)rsvpStatus.setText(label);
                if(!loading&&SystemClock.elapsedRealtime()>=retryAfter&&i>=indices.size()-ReaderTextWindow.EDGE&&indices.get(indices.size()-1)<count-1)loadAdjacent(ReaderTextWindow.LATER);
                return;
            }
            tokenOrdinal=-1;rsvpWord.word("");rsvpStatus.setText("Skipping excluded text…");
        }
        void layoutReader(){
            if(closed||list==null)return;
            int first=list.getFirstVisiblePosition(),top=list.getChildAt(0)==null?0:list.getChildAt(0).getTop();
            for(View v:new View[]{caption,textViewport,done,playerBack,follow,prev,playPause,next,chapterNav,marks,floatReader,sleepButton}){
                if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
            }
            boolean wide=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
            LinearLayout panel=new LinearLayout(PhonePlayerActivity.this);panel.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);panel.setBackgroundColor(BG);panel.setPadding(dp(12),dp(8),dp(12),dp(8));
            if(wide){
                LinearLayout reading=new LinearLayout(PhonePlayerActivity.this);reading.setOrientation(1);
                LinearLayout.LayoutParams readingParams=new LinearLayout.LayoutParams(0,-1,1);readingParams.rightMargin=dp(12);panel.addView(reading,readingParams);
                addReaderCaption(reading,5);reading.addView(textViewport,new LinearLayout.LayoutParams(-1,0,1));
                ScrollView scroll=new ScrollView(PhonePlayerActivity.this);scroll.setFillViewport(false);panel.addView(scroll,new LinearLayout.LayoutParams(dp(214),-1));
                LinearLayout rail=new LinearLayout(PhonePlayerActivity.this);rail.setOrientation(1);scroll.addView(rail);
                add(rail,playPause,48,6);row(rail,prev,next);add(rail,follow,48,6);row(rail,chapterNav,marks);row(rail,done,playerBack);
            }else{
                addReaderCaption(panel,8);LinearLayout modes=new LinearLayout(PhonePlayerActivity.this);for(Button b:new Button[]{done,follow,playerBack}){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),b==follow?1.5f:1f);if(b!=done)lp.leftMargin=dp(6);modes.addView(b,lp);}add(panel,modes,-2,8);
                LinearLayout.LayoutParams textArea=new LinearLayout.LayoutParams(-1,0,1);textArea.bottomMargin=dp(8);panel.addView(textViewport,textArea);
                LinearLayout controls=new LinearLayout(PhonePlayerActivity.this);for(Button b:new Button[]{prev,playPause,next}){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(52),1);if(b!=prev)lp.leftMargin=dp(6);controls.addView(b,lp);}add(panel,controls,-2,8);row(panel,chapterNav,marks);
            }
            dialog.setContentView(panel);
            if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);appearance.bars(dialog.getWindow());ReaderScreenSettings.window(PhonePlayerActivity.this,dialog.getWindow(),rsvpMode&&rsvpRunning);}
            list.post(()->{if(closed||rsvpMode)return;syncFollowSpacer();updateTextFade();int n=following?indices.indexOf(currentOrdinal()):-1;if(n>=0)list.setSelectionFromTop(n,ReaderFollowMode.offset(following,appearance.followTop,dp(wide?24:72)));else if(!indices.isEmpty())list.setSelectionFromTop(Math.max(0,Math.min(first,indices.size()-1)),top);});
        }
        void addReaderCaption(LinearLayout parent,int margin){
            LinearLayout row=new LinearLayout(PhonePlayerActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
            row.addView(sleepButton,new LinearLayout.LayoutParams(dp(72),dp(36)));row.addView(floatReader,new LinearLayout.LayoutParams(dp(56),dp(36)));add(parent,row,-2,margin);
        }
        void close(){if(closed)return;pauseRsvp();closed=true;stopWordUpdates();loader.shutdownNow();if(reader==this){reader=null;refreshPreviewWordUpdates();}if(dialog.isShowing())dialog.dismiss();}
        void updateTextFade(){if(textFade!=null&&!closed)textFade.setVisibility(!rsvpMode&&!contents.isEmpty()&&(list.canScrollVertically(1)||indices.get(indices.size()-1)<count-1)?View.VISIBLE:View.INVISIBLE);}
        boolean pinned(){return ReaderFollowMode.pinned(following,appearance.followTop);}
        void syncFollowSpacer(){
            if(list==null||followSpacer==null)return;
            int height=ReaderFollowMode.spacerHeight(following,appearance.followTop,Math.max(0,list.getHeight()-list.getPaddingTop()-list.getPaddingBottom()));
            android.view.ViewGroup.LayoutParams lp=followSpacer.getLayoutParams();if(lp.height!=height){lp.height=height;followSpacer.setLayoutParams(lp);}
        }
        void alignCurrentAtTop(){int i=indices.indexOf(currentOrdinal());if(i>=0)list.setSelectionFromTop(i,0);}
        void setFollowing(boolean value){
            if(following&&!value){browseFirst=visibleOrdinal();browseDirection=0;}
            following=value;follow.setText(rsvpMode?"Silent reading":value?(appearance.followTop?"Following audio (top)":"Following audio"):"Browse text");
            follow.setContentDescription(follow.getText()+". Hold to choose follow position.");syncFollowSpacer();
        }
        void chooseFollowMode(){
            new PopupLists.Builder(PhonePlayerActivity.this,appearance).setTitle("Follow audio position").setSingleChoiceItems(new String[]{"Natural scrolling","Current sentence at top"},appearance.followTop?1:0,(d,i)->{
                appearance=appearance.withFollowTop(i==1);appearance.save(PhonePlayerActivity.this);d.dismiss();setFollowing(following);if(following){current=-1;jumpOnUpdate=true;retryAfter=0;update();}
            }).setNegativeButton("Cancel",null).show();
        }
        void startWordUpdates(){h.removeCallbacks(wordTick);if(!closed&&!rsvpMode&&resumed&&appearance.wordHighlight)h.post(wordTick);}
        void stopWordUpdates(){h.removeCallbacks(wordTick);}
        void updateWordHighlight(){
            int n=currentOrdinal();if(n!=highlight)update();
            WordTiming.Frame frame=same()?PhonePlaybackService.wordFrame(id,n):null;
            WordTiming timing=frame==null?null:frame.timing;int index=indices.indexOf(n);String value=index<0?null:contents.get(index);
            if(timing!=lastTiming||!android.text.TextUtils.equals(value,lastTimedText)){lastTiming=timing;lastTimedText=value;timingMatches=timing!=null&&value!=null&&timing.matches(value);}
            WordTiming.Span span=timingMatches&&frame!=null?frame.span:null;int target=span==null?-1:n;
            if(wordOrdinal==target&&wordSpan==span)return;
            int previous=wordOrdinal;wordOrdinal=target;wordSpan=span;
            if(previous>=0&&previous!=target)refreshWordRow(previous);
            if(target>=0)refreshWordRow(target);
        }
        void refreshWordRow(int n){
            int index=indices.indexOf(n)-list.getFirstVisiblePosition();
            if(index<0||index>=list.getChildCount())return;
            View child=list.getChildAt(index);if(child instanceof ReaderSentenceView&&Integer.valueOf(n).equals(child.getTag()))applyWordSpan((ReaderSentenceView)child,n);
        }
        void applyWordSpan(ReaderSentenceView view,int n){
            CharSequence value=view.getText();
            if(appearance.wordHighlight&&n==wordOrdinal&&wordSpan!=null&&timingMatches&&android.text.TextUtils.equals(value,lastTimedText)&&wordSpan.first>=0&&wordSpan.end<=value.length()){
                view.markWord(wordSpan.first,wordSpan.end,appearance);
            }else view.markWord(-1,-1,appearance);
        }
        int visibleOrdinal(){
            if(indices.isEmpty())return currentOrdinal();
            return indices.get(Math.max(0,Math.min(indices.size()-1,list.getFirstVisiblePosition())));
        }
        void showCaption(int n){
            if(n>=0){String label="Sentence "+(n+1)+" / "+count+"  \u2022  Tap to seek / Hold for skip rule";if(!android.text.TextUtils.equals(caption.getText(),label))caption.setText(label);}
        }
        void browseScroll(int first,int visible){
            if(indices.isEmpty())return;
            int at=visibleOrdinal();if(browseFirst>=0&&at!=browseFirst)browseDirection=Integer.compare(at,browseFirst);
            browseFirst=at;if(!loading&&SystemClock.elapsedRealtime()>=retryAfter)showCaption(at);
            maybeBrowseLoad(first,visible);
        }
        void maybeBrowseLoad(int first,int visible){
            if(closed||following||loading||applyingPage||SystemClock.elapsedRealtime()<retryAfter)return;
            if(indices.isEmpty()){loadPage(currentOrdinal(),ReaderTextWindow.REPLACE,currentOrdinal());return;}
            int direction=ReaderTextWindow.edge(first,visible,indices.size(),indices.get(0),indices.get(indices.size()-1),count,browseDirection);
            if(direction!=ReaderTextWindow.REPLACE)loadAdjacent(direction);
        }
        void loadAdjacent(int direction){
            if(indices.isEmpty())return;
            int edge=direction==ReaderTextWindow.EARLIER?indices.get(0):indices.get(indices.size()-1);
            int n=ReaderTextWindow.request(direction,edge,count);if(n>=0)loadPage(n,direction,edge);
        }
        void update(){
            if(closed||list==null)return;
            if(rsvpMode){updateRsvp();return;}
            int n=currentOrdinal();boolean active=same()&&PhonePlaybackService.snapshot.active;playPause.setIcon(active?TransportButton.Icon.PAUSE:TransportButton.Icon.PLAY,active?"Pause phone playback":"Resume phone playback");
            if(n!=highlight){
                int first=list.getFirstVisiblePosition(),visible=list.getChildCount(),old=indices.indexOf(highlight),next=indices.indexOf(n);highlight=n;
                if(following||ReaderTextWindow.visible(old,first,visible)||ReaderTextWindow.visible(next,first,visible))adapter.notifyDataSetChanged();
            }
            if(!following){maybeBrowseLoad(list.getFirstVisiblePosition(),list.getChildCount());return;}
            if(bookFinished&&n==count-1)caption.setText("Finished  |  Sentence "+(n+1)+" / "+count);
            if(n!=current){current=n;int i=indices.indexOf(n);if(i>=0){showCaption(n);if(ReaderFollowMode.shouldAlign(following,appearance.followTop,jumpOnUpdate,i,list.getFirstVisiblePosition(),Math.min(indices.size()-1,list.getLastVisiblePosition())))list.setSelectionFromTop(i,ReaderFollowMode.offset(following,appearance.followTop,dp(72)));jumpOnUpdate=false;}}
            if(loading||SystemClock.elapsedRealtime()<retryAfter)return;
            int i=indices.indexOf(n);
            if(i<0)loadPage(n,ReaderTextWindow.REPLACE,n);
            else if(i>=indices.size()-ReaderTextWindow.EDGE&&indices.get(indices.size()-1)<count-1)loadAdjacent(ReaderTextWindow.LATER);
        }
        TreeMap<Integer,String> requestText(PhoneApi a,int n,int total)throws Exception{
            JSONObject response=a.post("/v1/phone/text",PhoneApi.data("documentId",id,"ordinal",n));
            if(!id.equals(response.optString("documentId"))||response.optInt("count",-1)!=total)throw new Exception("Reading plan changed. Reopen the book.");
            JSONArray data=response.getJSONArray("segments");TreeMap<Integer,String> rows=new TreeMap<>();
            for(int k=0;k<data.length();k++){JSONObject x=data.getJSONObject(k);int ordinal=x.getInt("ordinal");if(ordinal>=0&&ordinal<total)rows.put(ordinal,x.getString("text"));}
            if(rows.isEmpty())throw new Exception("No text returned.");
            return rows;
        }
        boolean connectedPage(TreeMap<Integer,String> rows,int direction,int edge){
            return ReaderTextWindow.extendsEdge(rows,direction,edge)
                &&(direction==ReaderTextWindow.REPLACE||direction==ReaderTextWindow.EARLIER&&rows.lastKey()>=edge-1||direction==ReaderTextWindow.LATER&&rows.firstKey()<=edge+1);
        }
        void loadPage(int n,int direction,int edge){
            if(closed||loading||n<0||n>=count)return;loading=true;final int g=++loadGeneration,total=count;final PhoneApi a=api;
            if(indices.isEmpty())caption.setText("Loading text...");
            loader.submit(()->{try{
                TreeMap<Integer,String> incoming;
                try{incoming=requestText(a,n,total);}
                catch(PhoneApi.HttpError e){if(direction==ReaderTextWindow.REPLACE||n==edge||e.status!=400)throw e;incoming=requestText(a,edge,total);}
                if(direction!=ReaderTextWindow.REPLACE&&!connectedPage(incoming,direction,edge)&&n!=edge)incoming=requestText(a,edge,total);
                if(direction!=ReaderTextWindow.REPLACE&&!connectedPage(incoming,direction,edge))throw new Exception("More text unavailable.");
                if(direction==ReaderTextWindow.REPLACE&&!incoming.containsKey(n))throw new Exception("Current sentence unavailable.");
                final TreeMap<Integer,String> page=incoming;
                runOnUiThread(()->applyPage(g,page,direction));
            }catch(Exception e){runOnUiThread(()->{if(closed||g!=loadGeneration)return;loading=false;retryAfter=SystemClock.elapsedRealtime()+8000;caption.setText("Text unavailable. Retrying...");});}});
        }
        void applyPage(int g,TreeMap<Integer,String> incoming,int direction){
            if(closed||g!=loadGeneration)return;
            loading=false;retryAfter=0;
            int anchor=rsvpMode?currentOrdinal():visibleOrdinal(),firstIndex=Math.max(0,Math.min(indices.size()-1,list.getFirstVisiblePosition()));
            int lastIndex=Math.max(firstIndex,Math.min(indices.size()-1,list.getLastVisiblePosition()));
            int lastVisible=rsvpMode||indices.isEmpty()?anchor:indices.get(lastIndex);
            int top=list.getChildAt(0)==null?0:list.getChildAt(0).getTop();
            int audible=currentOrdinal();
            // The user may have started browsing while a follow-seek was still loading.
            if(direction==ReaderTextWindow.REPLACE&&!following&&!indices.isEmpty()&&!incoming.containsKey(anchor))return;
            TreeMap<Integer,String> old=new TreeMap<>();for(int i=0;i<indices.size();i++)old.put(indices.get(i),contents.get(i));
            int protectedFirst=following?Math.min(anchor,audible):anchor,protectedLast=following?Math.max(lastVisible,audible):lastVisible;
            TreeMap<Integer,String> merged=ReaderTextWindow.merge(old,incoming,direction,protectedFirst,protectedLast);
            applyingPage=true;
            try{
                indices.clear();contents.clear();
                for(java.util.Map.Entry<Integer,String> row:merged.entrySet()){indices.add(row.getKey());contents.add(row.getValue());}
                adapter.notifyDataSetChanged();syncFollowSpacer();
                int target=following?audible:anchor,at=indices.indexOf(target);
                if(following&&(pinned()||direction==ReaderTextWindow.REPLACE||jumpOnUpdate)){
                    if(at>=0)list.setSelectionFromTop(at,ReaderFollowMode.offset(true,appearance.followTop,dp(72)));
                }else{int restore=indices.indexOf(anchor);if(restore>=0)list.setSelectionFromTop(restore,top);else if(at>=0)list.setSelectionFromTop(at,dp(72));}
                if(following){current=-1;showCaption(audible);}else{browseFirst=anchor;showCaption(anchor);}
            }finally{applyingPage=false;}
            if(direction!=ReaderTextWindow.REPLACE&&old.equals(merged))retryAfter=SystemClock.elapsedRealtime()+1500;
            list.post(()->{if(!closed)updateTextFade();});if(rsvpMode){updateRsvp();if(rsvpRunning)scheduleRsvp();}
        }
        final class SentenceAdapter extends BaseAdapter {
            @Override public int getCount(){return indices.size();}
            @Override public Object getItem(int i){return contents.get(i);}
            @Override public long getItemId(int i){return indices.get(i);}
            @Override public boolean hasStableIds(){return true;}
            @Override public View getView(int i,View recycled,android.view.ViewGroup parent){
                ReaderSentenceView t=recycled instanceof ReaderSentenceView?(ReaderSentenceView)recycled:new ReaderSentenceView(PhonePlayerActivity.this);t.setTextSize(appearance.readingSize);
                boolean hot=indices.get(i)==highlight;boolean skipped=AutoSkipRules.matchesAny(contents.get(i),rules);t.setTag(indices.get(i));t.setText(contents.get(i),appearance.wordHighlight?TextView.BufferType.SPANNABLE:TextView.BufferType.NORMAL);t.setTextColor(appearance.readerColor(hot,skipped));applyWordSpan(t,indices.get(i));t.setPaintFlags(skipped?t.getPaintFlags()|android.graphics.Paint.STRIKE_THRU_TEXT_FLAG:t.getPaintFlags()&~android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);t.setBackground(appearance.readerCard(PhonePlayerActivity.this,hot));
                t.setPadding(dp(12),dp(9),dp(12),dp(9));t.setLineSpacing(dp(2),1.16f);return t;
            }
        }
    }
}