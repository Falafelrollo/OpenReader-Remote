package de.rollo.openreaderremote;

import android.app.*;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.os.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;
import org.json.*;

/** Dedicated remote for the PC reader; never changes the phone playback session. */
final class RemotePanel {
    private final Activity host;
    final ScrollView view;
    private volatile boolean closed;
    private final AppearanceSettings appearance;
    private final PhoneCache cache;
    private final int BG,PANEL,INSET,FG,MUTED,ACCENT,ON_ACCENT,WARNING;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler timer=new Handler(Looper.getMainLooper());
    private TextView status,title,detail,footer;
    private ProgressBar progress;
    private TransportButton play,previous,next;
    private PlayerIconButton books,chapters,bookmarks;
    private Button refresh;
    private LinearLayout root,heading,card,transport,tools;
    private final String base,pairKey;
    private String documentId="",source="",playback="",open="";
    private boolean busy,resumed,pickerOpen,polling,readerReady,wide;
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!resumed||closed)return;
            if(cache.offline()){showOffline();enable();}
            else if(!busy&&!polling&&!pickerOpen&&paired())update(false);
            if(resumed)timer.postDelayed(this,8000);
        }
    };
    private int dp(float x){return (int)(host.getResources().getDisplayMetrics().density*x+0.5f);}
    private GradientDrawable box(int color,int radius){return appearance.box(host,color,radius);}
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(host);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private void add(LinearLayout parent,View child,int height,int space){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(space);parent.addView(child,lp);
    }
    private void flatButton(View v){
        v.setStateListAnimator(null);v.setElevation(0f);v.setTranslationZ(0f);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(appearance.ripple(false)),null,box(Color.WHITE,14)));
    }
    private void circleButton(View v){
        v.setStateListAnimator(null);v.setElevation(0f);v.setTranslationZ(0f);
        GradientDrawable shape=new GradientDrawable();shape.setShape(GradientDrawable.OVAL);shape.setColor(ACCENT);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(appearance.ripple(true)),shape,null));
    }
    private TransportButton transportButton(TransportButton.Icon icon,String label,boolean primary,int size){
        TransportButton b=new TransportButton(host,icon,label,size);b.setTextColor(primary?ON_ACCENT:FG);
        if(primary)circleButton(b);else flatButton(b);return b;
    }
    private PlayerIconButton iconButton(PlayerIconButton.Icon icon,String label){
        PlayerIconButton b=new PlayerIconButton(host,icon,label,FG);flatButton(b);return b;
    }
    RemotePanel(Activity host,ConnectionStore connection){
        this.host=host;appearance=AppearanceSettings.load(host);cache=PhoneCache.get(host);
        AppearancePalette p=appearance.palette;BG=p.bg;PANEL=p.panel;INSET=p.inset;FG=p.fg;MUTED=p.muted;ACCENT=p.accent;ON_ACCENT=p.onAccent;WARNING=p.warning;
        base=connection.base;pairKey=connection.pairKey;
        ScrollView scroll=new ScrollView(host){
            @Override protected void onConfigurationChanged(Configuration config){
                super.onConfigurationChanged(config);layoutRemote(config.orientation==Configuration.ORIENTATION_LANDSCAPE);
            }
        };
        view=scroll;scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setBackgroundColor(BG);
        root=new LinearLayout(host);scroll.addView(root);
        heading=new LinearLayout(host);heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(text("Desktop remote",16,FG,true),new LinearLayout.LayoutParams(0,-2,1));
        refresh=new Button(host);refresh.setAllCaps(false);refresh.setText("Refresh");refresh.setTextColor(ACCENT);refresh.setTextSize(13);refresh.setMinWidth(0);refresh.setMinimumWidth(0);refresh.setPadding(dp(6),0,dp(6),0);refresh.setTooltipText("Refresh desktop reader");flatButton(refresh);
        heading.addView(refresh,new LinearLayout.LayoutParams(dp(85),dp(48)));
        card=new LinearLayout(host);card.setOrientation(1);card.setBackground(box(PANEL,18));
        status=text("Not connected",14,ACCENT,true);
        title=text("No reader selected",24,FG,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        detail=text("Configure the private bridge in Options.",14,MUTED,false);
        progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(10000);progress.setProgressTintList(ColorStateList.valueOf(ACCENT));progress.setProgressBackgroundTintList(ColorStateList.valueOf(INSET));progress.setContentDescription("Desktop reader progress");progress.setVisibility(View.GONE);
        add(card,status,-2,8);add(card,title,-2,8);add(card,detail,-2,0);add(card,progress,7,0);
        LinearLayout.LayoutParams progressParams=(LinearLayout.LayoutParams)progress.getLayoutParams();progressParams.topMargin=dp(10);progress.setLayoutParams(progressParams);
        transport=new LinearLayout(host);transport.setGravity(Gravity.CENTER_VERTICAL|Gravity.CENTER_HORIZONTAL);
        previous=transportButton(TransportButton.Icon.PREVIOUS,"Previous desktop sentence",false,30);
        play=transportButton(TransportButton.Icon.PLAY,"Play on desktop",true,34);
        next=transportButton(TransportButton.Icon.NEXT,"Next desktop sentence",false,30);
        transport.addView(previous);transport.addView(play);transport.addView(next);
        tools=new LinearLayout(host);tools.setGravity(Gravity.CENTER_VERTICAL);
        books=iconButton(PlayerIconButton.Icon.LIBRARY,"Library");
        chapters=iconButton(PlayerIconButton.Icon.CHAPTERS,"Chapters");
        bookmarks=iconButton(PlayerIconButton.Icon.BOOKMARK,"Bookmarks");
        for(Button b:new Button[]{books,chapters,bookmarks})tools.addView(b);
        footer=text("Audio plays on your PC, not on this phone.",13,MUTED,false);footer.setGravity(Gravity.CENTER);
        play.setOnClickListener(v->command(RemoteScreenModel.pauseCommand(source,playback,open)?"pause":"play",documentId,null,null));
        previous.setOnClickListener(v->command("previous",documentId,null,null));
        next.setOnClickListener(v->command("next",documentId,null,null));
        refresh.setOnClickListener(v->update(true));books.setOnClickListener(v->selectBooks());
        chapters.setOnClickListener(v->selectLocations(false));bookmarks.setOnClickListener(v->selectLocations(true));
        layoutRemote(host.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE);
        if(cache.offline())showOffline();enable();
    }
    private void layoutRemote(boolean landscape){
        if(root==null||heading==null)return;
        if(root.getChildCount()>0&&wide==landscape)return;
        wide=landscape;
        for(View section:new View[]{heading,card,transport,tools,footer})
            if(section.getParent() instanceof ViewGroup)((ViewGroup)section.getParent()).removeView(section);
        root.removeAllViews();root.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        root.setPadding(dp(18),dp(wide?4:8),dp(18),dp(wide?6:12));
        card.setPadding(dp(wide?12:16),dp(wide?10:14),dp(wide?12:16),dp(wide?10:14));
        status.setTextSize(wide?13:14);title.setTextSize(wide?21:24);detail.setTextSize(wide?13:14);
        refresh.setLayoutParams(new LinearLayout.LayoutParams(dp(85),dp(wide?40:48)));
        previous.setLayoutParams(new LinearLayout.LayoutParams(0,dp(wide?56:64),1));
        next.setLayoutParams(new LinearLayout.LayoutParams(0,dp(wide?56:64),1));
        int size=wide?64:82;play.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        for(Button b:new Button[]{books,chapters,bookmarks})b.setLayoutParams(new LinearLayout.LayoutParams(0,dp(wide?54:64),1));
        LinearLayout info=root,controls=root;
        if(wide){
            info=new LinearLayout(host);info.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(0,-2,1.15f);l.rightMargin=dp(18);l.gravity=Gravity.CENTER_VERTICAL;root.addView(info,l);
            controls=new LinearLayout(host);controls.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams r=new LinearLayout.LayoutParams(0,-2,1);r.gravity=Gravity.CENTER_VERTICAL;root.addView(controls,r);
        }
        add(info,heading,-2,wide?2:10);add(info,card,-2,wide?0:18);
        add(controls,transport,-2,wide?6:14);
        add(controls,tools,-2,wide?2:10);add(controls,footer,-2,0);
        view.scrollTo(0,0);
    }
    private boolean paired(){return !base.isEmpty()&&!pairKey.isEmpty();}
    private boolean requestsAllowed(){return RemoteScreenModel.requestsAllowed(cache.offline(),paired(),closed);}
    private void showOffline(){
        readerReady=false;source="";playback="";open="";documentId="";
        status.setTextColor(WARNING);status.setText("Offline mode is on");
        title.setText("Desktop remote unavailable");
        detail.setText("Switch off offline mode in Options > Saved audio & offline mode to control your PC.");
        progress.setVisibility(View.GONE);
    }
    private void enable(){
        boolean allowed=requestsAllowed(),has=RemoteScreenModel.readerControls(cache.offline(),paired(),closed,readerReady,busy||pickerOpen,!documentId.isEmpty());
        play.setEnabled(has);previous.setEnabled(has);next.setEnabled(has);chapters.setEnabled(has);bookmarks.setEnabled(has);
        books.setEnabled(allowed&&!busy&&!pickerOpen);refresh.setEnabled(allowed&&!busy&&!polling&&!pickerOpen);
        boolean pause=RemoteScreenModel.pauseCommand(source,playback,open);
        play.setIcon(pause?TransportButton.Icon.PAUSE:TransportButton.Icon.PLAY,pause?"Pause desktop playback":"Play on desktop");
        for(Button b:new Button[]{play,previous,next,chapters,bookmarks,books,refresh})b.setAlpha(b.isEnabled()?1f:0.45f);
    }
    void setVisible(boolean visible){
        resumed=visible&&!closed;timer.removeCallbacks(tick);
        if(resumed){
            layoutRemote(host.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE);
            readerReady=false;
            if(cache.offline())showOffline();
            else if(paired()){status.setTextColor(ACCENT);status.setText("Connecting to desktop...");}
            enable();timer.post(tick);
        }
    }
    void close(){closed=true;setVisible(false);worker.shutdownNow();}
    private JSONObject request(String path,JSONObject body)throws Exception{
        if(!requestsAllowed())throw new IOException(cache.offline()?"Offline mode is on":"Desktop connection unavailable");
        if(!ConnectionStore.validBase(base))throw new IOException("Set a valid private server address");
        HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(75000);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Authorization","Bearer "+pairKey);
        try{
            if(!requestsAllowed())throw new IOException("Desktop connection unavailable");
            if(body!=null){
                c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
                byte[] data=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);
                if(!requestsAllowed())throw new IOException("Desktop connection unavailable");
                try(OutputStream s=c.getOutputStream()){s.write(data);}
            }
            if(!requestsAllowed())throw new IOException("Desktop connection unavailable");
            int code=c.getResponseCode();InputStream stream=code>=400?c.getErrorStream():c.getInputStream();
            if(stream==null)throw new IOException("Server HTTP "+code);
            ByteArrayOutputStream o=new ByteArrayOutputStream();try(InputStream in=stream){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){o.write(buf,0,n);if(o.size()>8_000_000)throw new IOException("Response too large");}}
            JSONObject result=new JSONObject(new String(o.toByteArray(),StandardCharsets.UTF_8));
            if(code!=200){Object err=result.opt("error");String msg=err instanceof JSONObject?((JSONObject)err).optString("message",((JSONObject)err).optString("code","HTTP "+code)):result.optString("error","Server HTTP "+code);throw new IOException(msg);}
            return result;
        }finally{c.disconnect();}
    }
    interface Job{JSONObject run()throws Exception;}
    interface Done{void receive(JSONObject j)throws Exception;}
    private void task(String label,Job job,Done done,boolean quiet){
        if(closed||!resumed)return;
        if(!requestsAllowed()){if(cache.offline())showOffline();enable();return;}
        if(quiet){
            if(busy||polling||pickerOpen)return;polling=true;enable();
            worker.submit(()->{try{
                JSONObject j=job.run();
                host.runOnUiThread(()->{
                    polling=false;if(closed||!resumed||busy||pickerOpen)return;
                    if(!requestsAllowed()){if(cache.offline())showOffline();enable();return;}
                    try{done.receive(j);}catch(Exception e){error(e,true);}enable();
                });
            }catch(Exception e){host.runOnUiThread(()->{polling=false;if(!closed&&resumed&&!busy&&!pickerOpen){error(e,true);enable();}});}});
            return;
        }
        if(busy||pickerOpen)return;busy=true;enable();status.setTextColor(ACCENT);status.setText(label);
        worker.submit(()->{try{
            JSONObject j=job.run();
            host.runOnUiThread(()->{
                busy=false;if(closed||!resumed){enable();return;}
                if(!requestsAllowed()){if(cache.offline())showOffline();enable();return;}
                try{done.receive(j);}catch(Exception e){error(e,false);}enable();
            });
        }catch(Exception e){host.runOnUiThread(()->{busy=false;if(!closed&&resumed)error(e,false);enable();});}});
    }
    private void error(Exception e,boolean quiet){
        readerReady=false;
        if(cache.offline()){showOffline();return;}
        status.setTextColor(WARNING);status.setText("Connection unavailable");
        String msg=e.getMessage();if(msg==null)msg="Check your PC and Tailscale connection.";
        detail.setText(msg);progress.setVisibility(View.GONE);if(!quiet)Toast.makeText(host,msg,Toast.LENGTH_LONG).show();
    }
    private void update(boolean visible){
        if(closed||!resumed||pickerOpen)return;
        if(!requestsAllowed()){if(cache.offline())showOffline();enable();return;}
        task("Connecting to desktop...",()->request("/v1/reader",null),j->{
            JSONObject doc=j.optJSONObject("document");documentId=doc==null?"":doc.optString("id","");
            title.setText(doc==null?"No reader selected":doc.optString("name","Current book"));
            playback=j.optString("playback","");source=j.optString("source","");open=j.optString("open","");
            status.setTextColor(ACCENT);status.setText(RemoteScreenModel.status(source,playback,open,!documentId.isEmpty()));
            int ord=j.optInt("segmentOrdinal",-1);double fraction=j.optDouble("progress",-1);
            boolean valid=RemoteScreenModel.validProgress(fraction);
            String position=ord>=0?"Sentence "+(ord+1):"";
            if(valid)position+=(position.isEmpty()?"":"  |  ")+String.format(Locale.US,"%.1f%% read",100*fraction);
            detail.setText(position.isEmpty()?"Remote reader ready.":position);
            progress.setVisibility(valid?View.VISIBLE:View.GONE);if(valid)progress.setProgress((int)Math.round(10000*fraction));
            readerReady=true;
        },!visible);
    }
    private void command(String kind,String id,String at,Integer page){
        if(closed||!resumed||id.isEmpty()||!requestsAllowed()||busy)return;
        if(!"goto".equals(kind)&&!readerReady)return;
        // A selected dialog entry dismisses the picker after this callback.
        pickerOpen=false;readerReady=false;
        task(kind.equals("goto")?"Opening on desktop...":"Sending to desktop...",()->{
            JSONObject b=new JSONObject();b.put("type",kind);b.put("documentId",id);
            if(at!=null)b.put("at",at);if(page!=null)b.put("page",page);
            return request("/v1/command",b);
        },j->{
            String outcome=j.optString("outcome","failed");
            String msg=outcome.equals("done")?"Done":outcome.equals("sent")?"Sent; awaiting reader":outcome.equals("needs_user_gesture")?"Click Play once on the PC":outcome.equals("not_open")?"Open and share the reader on your PC":outcome.equals("not_found")?"Location or book changed":outcome.equals("boundary")?"At the start or end of the book":outcome.equals("preparing")?"Reading plan is preparing; try again":"Reader could not perform command";
            Toast.makeText(host,msg,Toast.LENGTH_LONG).show();status.setText(msg);
            // The central toggle is re-enabled only after actual reader status
            // has been received; never guess whether a remote command succeeded.
            timer.postDelayed(()->update(false),700);
        },false);
    }
    private void selectBooks(){
        task("Loading desktop library...",()->new PhoneApi(host,base,pairKey,cache.offline()).library(),j->{
            JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0){status.setText("Library empty");return;}
            String[] labels=new String[a.length()];for(int i=0;i<a.length();i++)labels[i]=a.getJSONObject(i).optString("name","Untitled");
            pickerOpen=true;AlertDialog picker=new PopupLists.Builder(host,appearance).setTitle(j.optBoolean("more")?"Desktop books (partial list)":"Choose a book").setItems(labels,(d,i)->{
                JSONObject row=a.optJSONObject(i);if(row!=null)command("goto",row.optString("id"),null,null);
            }).setNegativeButton("Cancel",null).create();
            picker.setOnDismissListener(d->{pickerOpen=false;enable();});picker.show();status.setText("Library loaded");
        },false);
    }
    private void selectLocations(boolean bm){
        String id=documentId;if(id.isEmpty()||!readerReady)return;
        String name=bm?"Bookmarks":"Chapters";
        task("Loading "+name.toLowerCase(Locale.ROOT)+"...",()->request("/v1/"+(bm?"bookmarks":"chapters")+"/"+id,null),j->{
            JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0){status.setText("No "+name.toLowerCase(Locale.ROOT));return;}
            String[] labels=new String[a.length()];
            for(int i=0;i<labels.length;i++){JSONObject x=a.getJSONObject(i);labels[i]=bm?x.optString("label","Bookmark at sentence "+(x.optInt("segmentOrdinal",-1)+1)):x.optString("title","Chapter "+(i+1));if(labels[i].equals("null")||labels[i].isEmpty())labels[i]="Bookmark "+(i+1);}
            pickerOpen=true;AlertDialog picker=new PopupLists.Builder(host,appearance).setTitle(name).setItems(labels,(d,i)->{
                JSONObject x=a.optJSONObject(i);if(x==null)return;
                String at=x.isNull("segmentKey")?null:x.optString("segmentKey",null);Integer page=x.isNull("page")?null:x.optInt("page");
                if(at==null&&(page==null||page<1)){Toast.makeText(host,"This location is not available",Toast.LENGTH_SHORT).show();return;}
                command("goto",id,at,page);
            }).setNegativeButton("Cancel",null).create();
            picker.setOnDismissListener(d->{pickerOpen=false;enable();});picker.show();status.setText(name+" loaded");
        },false);
    }
}
