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
import java.util.concurrent.*;
import org.json.*;

public class PhonePlayerActivity extends Activity {
    private static final int BG=Color.rgb(12,19,24),PANEL=Color.rgb(26,39,47),FG=Color.rgb(236,245,243),MUTED=Color.rgb(152,176,178),ACCENT=Color.rgb(70,219,179);
    private final Handler h=new Handler(Looper.getMainLooper());private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private PhoneApi api;private String doc="",name="",voice="",base="",key="";private int ordinal=0,count=0,pcOrdinal=0,phoneResume=-1;private float speed=1f;private boolean busy,resumed,selectedReady;
    private TextView title,status,detail,speedLabel,boostLabel,batteryStatus;private Button play,pause,previous,next,slower,faster,books,chapters,bookmarks,usePc,usePhone,stop,readAlong,addBookmark;private ReaderPanel reader;
    private final Runnable tick=new Runnable(){@Override public void run(){if(resumed){render();h.postDelayed(this,800);}}};
    @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);base=getIntent().getStringExtra("base");key=getIntent().getStringExtra("key");try{api=new PhoneApi(base,key);}catch(Exception e){Toast.makeText(this,"Set up your connection first",Toast.LENGTH_LONG).show();finish();return;}
        doc=getIntent().getStringExtra("documentId");if(doc==null)doc="";name=getIntent().getStringExtra("title");if(name==null)name="";speed=getPreferences(MODE_PRIVATE).getFloat("speed",1f);
        ScrollView sv=new ScrollView(this);sv.setFillViewport(true);sv.setBackgroundColor(BG);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(20),dp(20),dp(20));sv.addView(root);setContentView(sv);
        add(root,text("OPENREADER  /  PHONE PLAYER",13,ACCENT,true),-2,10);add(root,text("Listen on your phone",29,FG,true),-2,9);add(root,text("Local Kokoro on your PC. Sound plays here, including when the screen is locked.",14,MUTED,false),-2,20);
        LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(16),dp(16),dp(16),dp(16));card.setBackground(box(PANEL));status=text("Choose a book",14,ACCENT,true);title=text("No book selected",22,FG,true);detail=text("Choose a book or resume the PC's current reading position.",15,MUTED,false);add(card,status,-2,8);add(card,title,-2,8);add(card,detail,-2,0);add(root,card,-2,18);
        play=button("Play on phone",true);pause=button("Pause",false);row(root,play,pause);previous=button("Previous sentence",false);next=button("Next sentence",false);row(root,previous,next);
        readAlong=button("Read along",true);addBookmark=button("Add bookmark",false);row(root,readAlong,addBookmark);
        readAlong.setOnClickListener(v->openReader());addBookmark.setOnClickListener(v->bookmarkCurrent());
        speedLabel=text("Speed 1.0x",18,FG,true);speedLabel.setGravity(Gravity.CENTER);add(root,speedLabel,40,4);slower=button("Slower",false);faster=button("Faster",false);row(root,slower,faster);
        int savedBoost=Math.max(0,Math.min(PhonePlaybackService.MAX_BOOST_DB,getSharedPreferences(PhonePlaybackService.AUDIO_PREFS,MODE_PRIVATE).getInt(PhonePlaybackService.BOOST_DB,PhonePlaybackService.DEFAULT_BOOST_DB)));
        boostLabel=text(boostText(savedBoost),18,FG,true);boostLabel.setGravity(Gravity.CENTER);add(root,boostLabel,40,2);
        SeekBar boost=new SeekBar(this);boost.setMax(PhonePlaybackService.MAX_BOOST_DB);boost.setProgress(savedBoost);
        boost.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));boost.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        boost.setContentDescription("Phone narration volume boost in decibels");
        boost.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int db,boolean fromUser){if(!fromUser)return;boostLabel.setText(boostText(db));getSharedPreferences(PhonePlaybackService.AUDIO_PREFS,MODE_PRIVATE).edit().putInt(PhonePlaybackService.BOOST_DB,db).apply();if(!PhonePlaybackService.snapshot.doc.isEmpty())send(PhonePlaybackService.BOOST);}
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });add(root,boost,48,2);add(root,text("Default +12 dB. Adjust from 0 to +18 dB; lower if too loud or distorted.",13,MUTED,false),-2,16);
        books=button("Choose a book",false);chapters=button("Chapters",false);bookmarks=button("Bookmarks",false);usePc=button("Use PC position",false);usePhone=button("Resume saved phone position",false);stop=button("Stop phone playback",false);Button back=button("Back to remote controls",false);
        add(root,books,52,10);row(root,chapters,bookmarks);add(root,usePc,52,10);add(root,usePhone,52,10);add(root,stop,52,10);add(root,back,52,8);
        batteryStatus=text("",13,MUTED,false);add(root,batteryStatus,-2,8);
        Button background=button("Allow background playback",false);add(root,background,48,8);
        background.setOnClickListener(v->backgroundSettings());
        Button updates=button("Check for app updates",false);add(root,updates,48,8);new AppUpdater(this,updates).checkOnOpen();
        Button diagnostics=button("Playback diagnostics",false);add(root,diagnostics,48,8);
        diagnostics.setOnClickListener(v->{
            SharedPreferences prefs=getSharedPreferences(PlaybackLog.PREFS,MODE_PRIVATE);
            String log=PlaybackLog.trim(prefs.getString(PlaybackLog.EVENTS,""));
            new AlertDialog.Builder(this).setTitle("Playback diagnostics").setMessage(log.isEmpty()?"No diagnostic events yet. Oldest entries are removed automatically.":log).setPositiveButton("Copy",(d,w)->{
                android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("OpenReader diagnostics",log));
                Toast.makeText(this,"Diagnostics copied",Toast.LENGTH_SHORT).show();
            }).setNeutralButton("Clear log",(d,w)->{
                prefs.edit().remove(PlaybackLog.EVENTS).apply();
                Toast.makeText(this,"Diagnostics cleared",Toast.LENGTH_SHORT).show();
            }).setNegativeButton("Close",null).show();
        });
        play.setOnClickListener(v->play());pause.setOnClickListener(v->send(PhonePlaybackService.PAUSE));previous.setOnClickListener(v->skip(-1));next.setOnClickListener(v->skip(1));slower.setOnClickListener(v->rate(-0.1f));faster.setOnClickListener(v->rate(0.1f));books.setOnClickListener(v->selectBooks());chapters.setOnClickListener(v->locations(false));bookmarks.setOnClickListener(v->locations(true));usePc.setOnClickListener(v->selectPosition(pcOrdinal));usePhone.setOnClickListener(v->{if(phoneResume>=0)selectPosition(phoneResume);});stop.setOnClickListener(v->send(PhonePlaybackService.STOP));back.setOnClickListener(v->finish());
        PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;if(!s.doc.isEmpty()){doc=s.doc;name=s.title;ordinal=s.ordinal;count=s.count;speed=s.speed;selectedReady=true;pcOrdinal=ordinal;}else if(doc.matches("[a-f0-9]{64}"))prepare(doc,name);render();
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
    private int dp(float v){return (int)(getResources().getDisplayMetrics().density*v+0.5f);}private GradientDrawable box(int c){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(14));return d;}
    private TextView text(String s,int size,int c,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(c);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private Button button(String s,boolean primary){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(15);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setBackground(box(primary?ACCENT:PANEL));b.setTextColor(primary?BG:FG);return b;}
    private void add(LinearLayout root,View v,int height,int gap){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(gap);root.addView(v,lp);}
    private void row(LinearLayout root,Button a,Button b){LinearLayout r=new LinearLayout(this);r.setOrientation(0);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(54),1);p.rightMargin=dp(8);r.addView(a,p);r.addView(b,new LinearLayout.LayoutParams(0,dp(54),1));add(root,r,-2,12);}
    @Override protected void onResume(){super.onResume();resumed=true;if(batteryStatus!=null){PowerManager p=(PowerManager)getSystemService(POWER_SERVICE);batteryStatus.setText(p.isIgnoringBatteryOptimizations(getPackageName())?"Background battery: unrestricted":"Background battery: optimized (may interrupt locked-screen streaming)");}if(reader!=null&&same()&&PhonePlaybackService.snapshot.active){reader.following=true;reader.follow.setText("Following audio");reader.current=-1;reader.jumpOnUpdate=true;}h.removeCallbacks(tick);h.post(tick);} @Override protected void onPause(){super.onPause();resumed=false;h.removeCallbacks(tick);} @Override protected void onDestroy(){if(reader!=null)reader.close();worker.shutdownNow();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);if(reader!=null)reader.layoutReader();}
    private boolean same(){return !doc.isEmpty()&&doc.equals(PhonePlaybackService.snapshot.doc);}
    private void render(){if(title==null)return;PhonePlaybackService.Snapshot s=PhonePlaybackService.snapshot;boolean same=same();if(same&&!busy){ordinal=s.ordinal;count=s.count;speed=s.speed;selectedReady=true;status.setText(s.status);}else if(!busy)status.setText(selectedReady?"Ready to listen":"Choose a book");title.setText(name.isEmpty()?"No book selected":name);detail.setText(selectedReady?"Sentence "+(ordinal+1)+(count>0?" of "+count:"")+(voice.isEmpty()?"":" • "+voice):"Select a book to prepare its reading plan.");speedLabel.setText(String.format(Locale.US,"Speed %.1fx",speed));boolean active=same&&s.active;play.setText(same&&!active?"Resume playback":"Play on phone");play.setEnabled(!busy&&selectedReady&&!active);pause.setText(same&&s.interrupted?"Stay paused":"Pause");pause.setEnabled(active||same&&s.interrupted);previous.setEnabled(!busy&&selectedReady&&ordinal>0);next.setEnabled(!busy&&selectedReady&&(count<=0||ordinal<count-1));books.setEnabled(!busy);chapters.setEnabled(!busy&&selectedReady);bookmarks.setEnabled(!busy&&selectedReady);usePc.setEnabled(!busy&&selectedReady);usePhone.setEnabled(!busy&&selectedReady&&phoneResume>=0);readAlong.setEnabled(!busy&&selectedReady);addBookmark.setEnabled(!busy&&selectedReady);stop.setEnabled(!s.doc.isEmpty());slower.setEnabled(speed>0.51f);faster.setEnabled(speed<2.99f);for(Button b:new Button[]{play,pause,previous,next,books,chapters,bookmarks,usePc,usePhone,stop,slower,faster,readAlong,addBookmark})b.setAlpha(b.isEnabled()?1f:0.45f);if(reader!=null)reader.update();}
    interface Job{JSONObject work()throws Exception;}interface Done{void receive(JSONObject j)throws Exception;}
    private void task(String label,Job job,Done done){if(busy)return;busy=true;status.setText(label);render();worker.submit(()->{try{JSONObject j=job.work();runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;try{done.receive(j);}catch(Exception e){error(e);}render();});}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;error(e);render();});}});}
    private void error(Exception e){String m=e.getMessage()==null?"Connection unavailable":e.getMessage();Toast.makeText(this,m,Toast.LENGTH_LONG).show();}
    private void prepare(String id,String label){if(busy)return;doc=id;name=label;selectedReady=false;phoneResume=-1;task("Preparing book...",()->{
        JSONObject r=api.post("/v1/phone/prepare",PhoneApi.data("documentId",id));
        int size=r.getInt("count"),pc=r.optInt("ordinal",0),saved=r.isNull("phoneResume")?-1:r.optInt("phoneResume",-1);
        ArrayList<ChapterStart.Entry> starts=new ArrayList<>();
        if(!ChapterStart.valid(saved,size)){
            try{
                JSONArray rows=api.get("/v1/chapters/"+id).optJSONArray("data");
                if(rows!=null)for(int k=0;k<rows.length();k++){
                    JSONObject row=rows.optJSONObject(k);if(row!=null)starts.add(new ChapterStart.Entry(row.optString("title",""),row.optInt("startOrdinal",-1)));
                }
            }catch(Exception ignored){/* A book with no usable chapter metadata still opens normally. */}
        }
        r.put("preferredOrdinal",ChapterStart.choose(pc,saved,size,starts));return r;
    },r->{count=r.getInt("count");pcOrdinal=r.optInt("ordinal",0);phoneResume=r.isNull("phoneResume")?-1:r.optInt("phoneResume",-1);ordinal=r.optInt("preferredOrdinal",pcOrdinal);voice=r.optString("voice","");selectedReady=true;});}
    private void send(String action){startService(new Intent(this,PhonePlaybackService.class).setAction(action));}
    private void play(){if(!selectedReady||busy)return;if(same()){send(PhonePlaybackService.PLAY);return;}Intent i=new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.START).putExtra("base",api.base).putExtra("key",api.key).putExtra("doc",doc).putExtra("title",name).putExtra("ordinal",ordinal).putExtra("count",count).putExtra("speed",speed);startForegroundService(i);status.setText("Connecting to PC audio...");}
    private void selectPosition(int n){ordinal=Math.max(0,Math.min(count-1,n));if(same())startService(new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.SEEK).putExtra("ordinal",ordinal));render();}
    private void skip(int n){if(same())send(n<0?PhonePlaybackService.PREVIOUS:PhonePlaybackService.NEXT);else selectPosition(ordinal+n);}
    private static String boostText(int db){return db==0?"Volume boost: off":"Volume boost: +"+db+" dB";}
    private void rate(float d){speed=Math.max(0.5f,Math.min(3f,Math.round((speed+d)*10f)/10f));getPreferences(MODE_PRIVATE).edit().putFloat("speed",speed).apply();if(same())startService(new Intent(this,PhonePlaybackService.class).setAction(PhonePlaybackService.SPEED).putExtra("speed",speed));else render();}
    private void selectBooks(){task("Loading library...",()->api.get("/v1/books"),j->{JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0)throw new Exception("No books");String[] names=new String[a.length()];for(int i=0;i<names.length;i++)names[i]=a.getJSONObject(i).optString("name","Untitled");new AlertDialog.Builder(this).setTitle("Choose a book").setItems(names,(d,i)->{String id=a.optJSONObject(i).optString("id");if(!PhonePlaybackService.snapshot.doc.isEmpty())send(PhonePlaybackService.STOP);prepare(id,names[i]);}).setNegativeButton("Cancel",null).show();});}
    private int currentOrdinal(){return same()?PhonePlaybackService.snapshot.ordinal:ordinal;}
    private JSONArray localBookmarks(String id){try{return new JSONArray(getSharedPreferences("phone_bookmarks",MODE_PRIVATE).getString(id,"[]"));}catch(Exception e){return new JSONArray();}}
    private void bookmarkCurrent(){
        if(!selectedReady||doc.isEmpty())return;
        final String id=doc;final int n=currentOrdinal();
        EditText label=new EditText(this);label.setSingleLine(true);label.setText("Sentence "+(n+1));label.setSelectAllOnFocus(true);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Add phone bookmark").setMessage("Save sentence "+(n+1)+" on this phone.").setView(label).setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,which)->{
            try{JSONArray a=localBookmarks(id);String value=label.getText().toString().trim();if(value.isEmpty())value="Sentence "+(n+1);if(value.length()>100)value=value.substring(0,100);
                for(int i=0;i<a.length();i++)if(a.optJSONObject(i).optInt("segmentOrdinal",-1)==n){a.remove(i);break;}
                a.put(PhoneApi.data("segmentOrdinal",n,"label",value+" (phone)"));
                if(!getSharedPreferences("phone_bookmarks",MODE_PRIVATE).edit().putString(id,a.toString()).commit())throw new Exception("Could not save bookmark");
                Toast.makeText(this,"Bookmark saved",Toast.LENGTH_SHORT).show();
            }catch(Exception e){error(e);}
        }).create();d.show();
    }
    private void showBookmarks(){
        final String id=doc;task("Loading bookmarks...",()->{
            JSONArray merged=localBookmarks(id);try{JSONArray desktop=api.get("/v1/bookmarks/"+id).optJSONArray("data");if(desktop!=null)for(int i=0;i<desktop.length();i++)merged.put(desktop.getJSONObject(i));}catch(Exception e){if(merged.length()==0)throw e;}
            return PhoneApi.data("data",merged);
        },j->showLocationList(true,j));
    }
    private void locations(boolean bm){if(bm){showBookmarks();return;}String id=doc;task("Loading chapters...",()->api.get("/v1/chapters/"+id),j->showLocationList(false,j));}
    private void showLocationList(boolean bm,JSONObject j)throws Exception{JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0)throw new Exception(bm?"No bookmarks":"No chapters");String[] labels=new String[a.length()];for(int i=0;i<labels.length;i++){JSONObject x=a.getJSONObject(i);labels[i]=x.optString(bm?"label":"title","Location "+(i+1));}new AlertDialog.Builder(this).setTitle(bm?"Bookmarks":"Chapters").setItems(labels,(d,i)->{int n=a.optJSONObject(i).optInt(bm?"segmentOrdinal":"startOrdinal",-1);if(n>=0)selectPosition(n);else Toast.makeText(this,"Location has no sentence index",Toast.LENGTH_SHORT).show();}).setNegativeButton("Cancel",null).show();}
    private void openReader(){if(!selectedReady||reader!=null)return;reader=new ReaderPanel();reader.show();}
    private final class ReaderPanel {
        final Dialog dialog=new Dialog(PhonePlayerActivity.this,android.R.style.Theme_Material_NoActionBar);
        final ExecutorService loader=Executors.newSingleThreadExecutor();
        final String id=doc;final ArrayList<Integer> indices=new ArrayList<>();final ArrayList<String> contents=new ArrayList<>();
        ListView list;TextView caption,heading;Button playPause,follow,backText,nextText,done,prev,next,mark,marks;SentenceAdapter adapter;
        boolean following=true,loading=false,closed=false,jumpOnUpdate=false;int current=-1,highlight=-1,loadGeneration;long retryAfter=0;
        void show(){
            heading=text(name,20,FG,true);heading.setMaxLines(2);
            caption=text("Loading text...",14,MUTED,false);
            done=button("Back to player",false);follow=button("Following audio",true);done.setOnClickListener(v->close());follow.setOnClickListener(v->{following=!following;follow.setText(following?"Following audio":"Browse text");if(following){current=-1;retryAfter=0;update();}});
            list=new ListView(PhonePlayerActivity.this);list.setDivider(null);list.setDividerHeight(dp(4));list.setCacheColorHint(Color.TRANSPARENT);adapter=new SentenceAdapter();list.setAdapter(adapter);
            list.setOnItemClickListener((parent,v,i,ignored)->{if(i>=indices.size())return;int n=indices.get(i);following=true;follow.setText("Following audio");selectPosition(n);});
            list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScroll(AbsListView v,int first,int visible,int total){}public void onScrollStateChanged(AbsListView v,int state){if(state==SCROLL_STATE_TOUCH_SCROLL){following=false;follow.setText("Browse text");}}});
            backText=button("Earlier text",false);nextText=button("Later text",false);
            backText.setOnClickListener(v->{browse(Math.max(0,indices.isEmpty()?currentOrdinal()-80:indices.get(0)-60));});
            nextText.setOnClickListener(v->{browse(Math.min(count-1,indices.isEmpty()?currentOrdinal()+80:indices.get(indices.size()-1)+1));});
            playPause=button("Play",true);prev=button("Previous",false);next=button("Next",false);
            prev.setOnClickListener(v->skip(-1));next.setOnClickListener(v->skip(1));playPause.setOnClickListener(v->{if(same()&&PhonePlaybackService.snapshot.active)send(PhonePlaybackService.PAUSE);else play();});
            mark=button("Add bookmark",false);marks=button("Bookmarks",false);mark.setOnClickListener(v->bookmarkCurrent());marks.setOnClickListener(v->showBookmarks());
            layoutReader();dialog.setOnDismissListener(d->close());dialog.show();dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setStatusBarColor(BG);dialog.getWindow().setNavigationBarColor(BG);update();
        }
        void layoutReader(){
            if(closed||list==null)return;
            int first=list.getFirstVisiblePosition(),top=list.getChildAt(0)==null?0:list.getChildAt(0).getTop();
            for(View v:new View[]{heading,caption,list,done,follow,backText,nextText,prev,playPause,next,mark,marks}){
                if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
            }
            boolean wide=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
            LinearLayout panel=new LinearLayout(PhonePlayerActivity.this);panel.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);panel.setBackgroundColor(BG);panel.setPadding(dp(12),dp(8),dp(12),dp(8));
            if(wide){
                LinearLayout reading=new LinearLayout(PhonePlayerActivity.this);reading.setOrientation(1);
                LinearLayout.LayoutParams readingParams=new LinearLayout.LayoutParams(0,-1,1);readingParams.rightMargin=dp(12);panel.addView(reading,readingParams);
                heading.setMaxLines(1);add(reading,heading,-2,3);add(reading,caption,-2,5);reading.addView(list,new LinearLayout.LayoutParams(-1,0,1));
                ScrollView scroll=new ScrollView(PhonePlayerActivity.this);scroll.setFillViewport(false);panel.addView(scroll,new LinearLayout.LayoutParams(dp(214),-1));
                LinearLayout rail=new LinearLayout(PhonePlayerActivity.this);rail.setOrientation(1);scroll.addView(rail);
                add(rail,playPause,48,6);row(rail,prev,next);add(rail,follow,48,6);row(rail,backText,nextText);row(rail,mark,marks);add(rail,done,48,4);
            }else{
                heading.setMaxLines(2);add(panel,heading,-2,4);add(panel,caption,-2,8);row(panel,done,follow);
                panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));row(panel,backText,nextText);
                LinearLayout controls=new LinearLayout(PhonePlayerActivity.this);for(Button b:new Button[]{prev,playPause,next})controls.addView(b,new LinearLayout.LayoutParams(0,dp(52),1));add(panel,controls,-2,8);row(panel,mark,marks);
            }
            dialog.setContentView(panel);
            if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setStatusBarColor(BG);dialog.getWindow().setNavigationBarColor(BG);}
            list.post(()->{if(closed)return;int n=following?indices.indexOf(currentOrdinal()):-1;if(n>=0)list.setSelectionFromTop(n,dp(wide?24:72));else if(!indices.isEmpty())list.setSelectionFromTop(Math.max(0,Math.min(first,indices.size()-1)),top);});
        }
        void close(){if(closed)return;closed=true;loader.shutdownNow();if(reader==this)reader=null;if(dialog.isShowing())dialog.dismiss();}
        void browse(int n){following=false;follow.setText("Browse text");retryAfter=0;load(n);}
        void update(){
            if(closed||list==null)return;
            int n=currentOrdinal();boolean active=same()&&PhonePlaybackService.snapshot.active;playPause.setText(active?"Pause":"Resume");
            if(n!=highlight){highlight=n;adapter.notifyDataSetChanged();}
            if(!following)return;
            if(n!=current){current=n;int i=indices.indexOf(n);if(i>=0){caption.setText("Sentence "+(n+1)+" / "+count+"  •  Tap text to seek");if(jumpOnUpdate||i<list.getFirstVisiblePosition()||i>=list.getLastVisiblePosition()-1)list.setSelectionFromTop(i,dp(72));jumpOnUpdate=false;}}
            int i=indices.indexOf(n);
            if(!loading&&SystemClock.elapsedRealtime()>=retryAfter&&(i<0||(i>=indices.size()-8&&!indices.isEmpty()&&indices.get(indices.size()-1)<count-1)))load(n);
        }
        void load(int n){
            if(closed||loading||n<0)return;loading=true;final int g=++loadGeneration;caption.setText("Loading text...");
            loader.submit(()->{try{
                JSONObject response=api.post("/v1/phone/text",PhoneApi.data("documentId",id,"ordinal",n));JSONArray data=response.getJSONArray("segments");
                ArrayList<Integer> ii=new ArrayList<>();ArrayList<String> tt=new ArrayList<>();for(int k=0;k<data.length();k++){JSONObject x=data.getJSONObject(k);ii.add(x.getInt("ordinal"));tt.add(x.getString("text"));}
                runOnUiThread(()->{if(closed||g!=loadGeneration)return;loading=false;indices.clear();indices.addAll(ii);contents.clear();contents.addAll(tt);adapter.notifyDataSetChanged();int target=following?currentOrdinal():n;int at=indices.indexOf(target);if(at>=0)list.setSelectionFromTop(at,dp(72));caption.setText("Sentence "+(target+1)+" / "+count+"  •  Tap text to seek");backText.setEnabled(!indices.isEmpty()&&indices.get(0)>0);nextText.setEnabled(!indices.isEmpty()&&indices.get(indices.size()-1)<count-1);});
            }catch(Exception e){runOnUiThread(()->{if(closed||g!=loadGeneration)return;loading=false;retryAfter=SystemClock.elapsedRealtime()+8000;caption.setText(e.getMessage()==null?"Text unavailable. Retrying...":e.getMessage());});}});
        }
        final class SentenceAdapter extends BaseAdapter {
            @Override public int getCount(){return indices.size();}
            @Override public Object getItem(int i){return contents.get(i);}
            @Override public long getItemId(int i){return indices.get(i);}
            @Override public View getView(int i,View recycled,android.view.ViewGroup parent){
                TextView t=recycled instanceof TextView?(TextView)recycled:text("",19,FG,false);
                boolean hot=indices.get(i)==highlight;t.setText(contents.get(i));t.setTextColor(hot?BG:FG);t.setBackground(box(hot?ACCENT:PANEL));
                t.setPadding(dp(12),dp(9),dp(12),dp(9));t.setLineSpacing(dp(2),1.16f);return t;
            }
        }
    }
}