package de.rollo.openreaderremote;

import android.app.*;
import android.os.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;

final class RemotePanel {
    private final Activity host;
    final ScrollView view;
    private boolean closed;
    private final AppearanceSettings appearance;private final int BG,PANEL,FG,MUTED,ACCENT,ON_ACCENT;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler timer=new Handler(Looper.getMainLooper());
    private TextView status,title,detail,footer;
    private Button play,pause,previous,next,books,chapters,bookmarks,refresh;
    private LinearLayout controls;
    private String base="",pairKey="",documentId="";
    private boolean busy,resumed,pickerOpen,polling;
    private final Runnable tick=new Runnable(){ public void run(){if(resumed && !busy && !polling && !pickerOpen && !base.isEmpty()) update(false); if(resumed) timer.postDelayed(this,8000);}};
    private int dp(float x){return (int)(host.getResources().getDisplayMetrics().density*x+0.5f);}
    private GradientDrawable box(int color,int radius){return appearance.box(host,color,radius);}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(host);t.setText(s);t.setTextColor(color);t.setTextSize(size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private void pad(LinearLayout v,int n){v.setPadding(dp(n),dp(n),dp(n),dp(n));}
    private void add(LinearLayout root,View view,int height,int space){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(space);root.addView(view,lp);}
    private Button button(String label, boolean primary){Button b=new Button(host);b.setText(label);b.setAllCaps(false);b.setTextSize(17);b.setTextColor(primary?ON_ACCENT:FG);b.setStateListAnimator(null);b.setElevation(0f);b.setTranslationZ(0f);b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(appearance.ripple(primary)),box(primary?ACCENT:PANEL,14),null));b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return b;}
    private TransportButton transportButton(TransportButton.Icon icon,String label,boolean primary){TransportButton b=new TransportButton(host,icon,label,28);b.setTextColor(primary?ON_ACCENT:FG);b.setStateListAnimator(null);b.setElevation(0f);b.setTranslationZ(0f);b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(appearance.ripple(primary)),box(primary?ACCENT:PANEL,14),null));return b;}
    RemotePanel(Activity host,ConnectionStore connection){
        this.host=host;appearance=AppearanceSettings.load(host);AppearancePalette p=appearance.palette;BG=p.bg;PANEL=p.panel;FG=p.fg;MUTED=p.muted;ACCENT=p.accent;ON_ACCENT=p.onAccent;this.base=connection.base;this.pairKey=connection.pairKey;
        ScrollView scroll=new ScrollView(host);view=scroll;scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(host);root.setOrientation(1);pad(root,18);scroll.addView(root);

        add(root,text("Desktop remote",29,FG,true),-2,8);
        add(root,text("Control playback on the PC. Audio plays on the PC, not on this phone.",14,MUTED,false),-2,22);
        LinearLayout card=new LinearLayout(host);card.setOrientation(1);pad(card,16);card.setBackground(box(PANEL,18));
        status=text("Not connected",14,ACCENT,true);title=text("No reader selected",22,FG,true);detail=text("Configure the private bridge in Options.",15,MUTED,false);
        add(card,status,-2,10);add(card,title,-2,8);add(card,detail,-2,0);add(root,card,-2,20);
        controls=new LinearLayout(host);controls.setOrientation(1);
        LinearLayout row=new LinearLayout(host);row.setOrientation(0);play=transportButton(TransportButton.Icon.PLAY,"Play on desktop",true);pause=transportButton(TransportButton.Icon.PAUSE,"Pause desktop playback",false);
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,dp(64),1);half.rightMargin=dp(8);row.addView(play,half);half=new LinearLayout.LayoutParams(0,dp(64),1);row.addView(pause,half);
        add(controls,row,-2,12);
        LinearLayout skip=new LinearLayout(host);skip.setOrientation(0);previous=transportButton(TransportButton.Icon.PREVIOUS,"Previous desktop sentence",false);next=transportButton(TransportButton.Icon.NEXT,"Next desktop sentence",false);
        half=new LinearLayout.LayoutParams(0,dp(54),1);half.rightMargin=dp(8);skip.addView(previous,half);half=new LinearLayout.LayoutParams(0,dp(54),1);skip.addView(next,half);add(controls,skip,-2,12);
        previous.setOnClickListener(v->command("previous",documentId,null,null));next.setOnClickListener(v->command("next",documentId,null,null));books=button("Choose a book",false);chapters=button("Chapters",false);bookmarks=button("Bookmarks",false);refresh=button("Refresh reader",false);
        for(Button b:new Button[]{books,chapters,bookmarks,refresh}) add(controls,b,54,10);
        add(root,controls,-2,8);
        footer=text("Private connection via Tailscale HTTPS",12,MUTED,false);add(root,footer,-2,0);
        play.setOnClickListener(v->command("play",documentId,null,null));pause.setOnClickListener(v->command("pause",documentId,null,null));
        refresh.setOnClickListener(v->update(true));books.setOnClickListener(v->selectBooks());chapters.setOnClickListener(v->selectLocations(false));bookmarks.setOnClickListener(v->selectLocations(true));enable();
    }
    private void enable(){boolean connected=!base.isEmpty()&&!pairKey.isEmpty();boolean has=connected&&!documentId.isEmpty()&&!busy;
        play.setEnabled(has);pause.setEnabled(has);previous.setEnabled(has);next.setEnabled(has);chapters.setEnabled(has);bookmarks.setEnabled(has);books.setEnabled(connected&&!busy);refresh.setEnabled(connected&&!busy);
        for(Button b:new Button[]{play,pause,previous,next,chapters,bookmarks,books,refresh}) b.setAlpha(b.isEnabled()?1f:0.45f);
    }
    void setVisible(boolean visible){
        resumed=visible&&!closed;timer.removeCallbacks(tick);if(resumed)timer.post(tick);
    }
    void close(){closed=true;setVisible(false);worker.shutdownNow();}
    private JSONObject request(String path,JSONObject body)throws Exception{if(!ConnectionStore.validBase(base))throw new IOException("Set a valid private server address");HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(75000);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Authorization","Bearer "+pairKey);if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] data=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);try(OutputStream s=c.getOutputStream()){s.write(data);}}
        try{int code=c.getResponseCode();InputStream stream=code>=400?c.getErrorStream():c.getInputStream();if(stream==null)throw new IOException("Server HTTP "+code);ByteArrayOutputStream o=new ByteArrayOutputStream();try(InputStream in=stream){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){o.write(buf,0,n);if(o.size()>8_000_000)throw new IOException("Response too large");}}JSONObject result=new JSONObject(new String(o.toByteArray(),StandardCharsets.UTF_8));if(code!=200){Object err=result.opt("error");String msg=err instanceof JSONObject?((JSONObject)err).optString("message",((JSONObject)err).optString("code","HTTP "+code)):result.optString("error","HTTP "+code);throw new IOException(msg);}return result;}finally{c.disconnect();}}
    interface Job{JSONObject run()throws Exception;}interface Done{void receive(JSONObject j)throws Exception;}
    private void task(String label,Job job,Done done,boolean quiet){if(closed)return;if(quiet){if(busy||polling||pickerOpen)return;polling=true;worker.submit(()->{try{JSONObject j=job.run();host.runOnUiThread(()->{polling=false;if(closed||!resumed||busy||pickerOpen)return;try{done.receive(j);}catch(Exception e){error(e,true);}enable();});}catch(Exception e){host.runOnUiThread(()->{polling=false;if(!closed&&resumed&&!busy&&!pickerOpen)error(e,true);});}});return;}if(closed||busy)return;busy=true;enable();status.setText(label);worker.submit(()->{try{JSONObject j=job.run();host.runOnUiThread(()->{busy=false;if(closed||!resumed){enable();return;}try{done.receive(j);}catch(Exception e){error(e,false);}enable();});}catch(Exception e){host.runOnUiThread(()->{busy=false;if(!closed&&resumed)error(e,false);enable();});}});}
    private void error(Exception e,boolean quiet){status.setText("Connection unavailable");String msg=e.getMessage();if(msg==null)msg="Check your PC and Tailscale connection.";detail.setText(msg);if(!quiet)Toast.makeText(host,msg,Toast.LENGTH_LONG).show();}
    private void update(boolean visible){if(closed||!resumed||base.isEmpty()||pickerOpen)return;task("Connecting…",()->request("/v1/reader",null),j->{JSONObject doc=j.optJSONObject("document");documentId=doc==null?"":doc.optString("id","");title.setText(doc==null?"No reader selected":doc.optString("name","Current book"));String playback=j.optString("playback","");String source=j.optString("source","");status.setText("live".equals(source)?("playing".equals(playback)?"●  Playing":"preparing".equals(playback)?"●  Preparing":"●  Paused"):"●  Saved position");String open=j.optString("open","");if("library".equals(open))status.setText("●  Library open");int ord=j.optInt("segmentOrdinal",-1);double progress=j.optDouble("progress",-1);detail.setText(ord>=0?"Sentence "+(ord+1):progress>=0?String.format(java.util.Locale.US,"%.1f%% read",100*progress):"Remote reader ready.");},!visible);}
    private void command(String kind,String id,String at,Integer page){if(closed||!resumed||id.isEmpty())return;task(kind.equals("goto")?"Opening…":"Sending…",()->{JSONObject b=new JSONObject();b.put("type",kind);b.put("documentId",id);if(at!=null)b.put("at",at);if(page!=null)b.put("page",page);return request("/v1/command",b);},j->{String outcome=j.optString("outcome","failed");String msg=outcome.equals("done")?"Done":outcome.equals("sent")?"Sent; awaiting reader":outcome.equals("needs_user_gesture")?"Click Play once on the PC":outcome.equals("not_open")?"Open and share the reader on your PC":outcome.equals("not_found")?"Location or book changed":outcome.equals("boundary")?"At the start or end of the book":outcome.equals("preparing")?"Reading plan is preparing; try again":"Reader could not perform command";Toast.makeText(host,msg,Toast.LENGTH_LONG).show();status.setText(msg);timer.postDelayed(()->update(false),700);},false);}
    private void selectBooks(){task("Loading library…",()->request("/v1/books",null),j->{JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0){status.setText("Library empty");return;}String[] labels=new String[a.length()];for(int i=0;i<a.length();i++)labels[i]=a.getJSONObject(i).optString("name","Untitled");pickerOpen=true; AlertDialog picker=new AlertDialog.Builder(host).setTitle(j.optBoolean("more")?"Recent books (first 200)":"Choose a book").setItems(labels,(d,i)->{String id=a.optJSONObject(i).optString("id");command("goto",id,null,null);}).setNegativeButton("Cancel",null).create();picker.setOnDismissListener(d->pickerOpen=false);picker.show();status.setText("Library loaded");},false);}
    private void selectLocations(boolean bm){String id=documentId;if(id.isEmpty())return;String name=bm?"Bookmarks":"Chapters";task("Loading "+name.toLowerCase(java.util.Locale.ROOT)+"…",()->request("/v1/"+(bm?"bookmarks":"chapters")+"/"+id,null),j->{JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0){status.setText("No "+name.toLowerCase(java.util.Locale.ROOT));return;}String[] labels=new String[a.length()];for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);labels[i]=bm?x.optString("label","Bookmark at sentence "+(x.optInt("segmentOrdinal",-1)+1)):x.optString("title","Chapter "+(i+1));if(labels[i].equals("null")||labels[i].isEmpty())labels[i]="Bookmark "+(i+1);}
        pickerOpen=true; AlertDialog picker=new AlertDialog.Builder(host).setTitle(name).setItems(labels,(d,i)->{JSONObject x=a.optJSONObject(i);String at=x.isNull("segmentKey")?null:x.optString("segmentKey",null);Integer page=x.isNull("page")?null:x.optInt("page");if(at==null&&(page==null||page<1)){Toast.makeText(host,"This location is not available",Toast.LENGTH_SHORT).show();return;}command("goto",id,at,page);}).setNegativeButton("Cancel",null).create();picker.setOnDismissListener(d->pickerOpen=false);picker.show();status.setText(name+" loaded");},false);}
}
