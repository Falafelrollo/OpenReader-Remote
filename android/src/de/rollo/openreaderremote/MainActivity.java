package de.rollo.openreaderremote;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

public class MainActivity extends Activity {
    private static final int BG=Color.rgb(12,19,24), PANEL=Color.rgb(26,39,47), FG=Color.rgb(236,245,243), MUTED=Color.rgb(152,176,178), ACCENT=Color.rgb(70,219,179);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler timer=new Handler(Looper.getMainLooper());
    private TextView status,title,detail,footer;
    private Button play,pause,previous,next,books,chapters,bookmarks,refresh,settings;
    private LinearLayout controls;private AppUpdater updater;
    private String base="",pairKey="",documentId="";
    private boolean busy,resumed,pickerOpen,polling;
    private final Runnable tick=new Runnable(){ public void run(){if(resumed && !busy && !polling && !pickerOpen && !base.isEmpty()) update(false); if(resumed) timer.postDelayed(this,8000);}};
    private int dp(float x){return (int)(getResources().getDisplayMetrics().density*x+0.5f);}
    private GradientDrawable box(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private void pad(LinearLayout v,int n){v.setPadding(dp(n),dp(n),dp(n),dp(n));}
    private void add(LinearLayout root,View view,int height,int space){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(space);root.addView(view,lp);}
    private Button button(String label, boolean primary){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(17);b.setTextColor(primary?BG:FG);b.setBackground(box(primary?ACCENT:PANEL,14));b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return b;}
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);LinearLayout root=new LinearLayout(this);root.setOrientation(1);pad(root,20);scroll.addView(root);setContentView(scroll);
        add(root,text("OPENREADER  /  REMOTE",13,ACCENT,true),-2,10);
        add(root,text("Your reading desk",29,FG,true),-2,8);
        add(root,text("Control the reader on your PC. Audio plays on the PC in this version.",14,MUTED,false),-2,22);
        LinearLayout card=new LinearLayout(this);card.setOrientation(1);pad(card,16);card.setBackground(box(PANEL,18));
        status=text("Not connected",14,ACCENT,true);title=text("No reader selected",22,FG,true);detail=text("Connect to your private bridge to begin.",15,MUTED,false);
        add(card,status,-2,10);add(card,title,-2,8);add(card,detail,-2,0);add(root,card,-2,20);
        controls=new LinearLayout(this);controls.setOrientation(1);
        LinearLayout row=new LinearLayout(this);row.setOrientation(0);play=button("▶  Play",true);pause=button("Ⅱ  Pause",false);
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,dp(64),1);half.rightMargin=dp(8);row.addView(play,half);half=new LinearLayout.LayoutParams(0,dp(64),1);row.addView(pause,half);
        add(controls,row,-2,12);
        LinearLayout skip=new LinearLayout(this);skip.setOrientation(0);previous=button("Previous sentence",false);next=button("Next sentence",false);
        half=new LinearLayout.LayoutParams(0,dp(54),1);half.rightMargin=dp(8);skip.addView(previous,half);half=new LinearLayout.LayoutParams(0,dp(54),1);skip.addView(next,half);add(controls,skip,-2,12);
        previous.setOnClickListener(v->command("previous",documentId,null,null));next.setOnClickListener(v->command("next",documentId,null,null));books=button("Choose a book",false);chapters=button("Chapters",false);bookmarks=button("Bookmarks",false);refresh=button("Refresh reader",false);
        for(Button b:new Button[]{books,chapters,bookmarks,refresh}) add(controls,b,54,10);
        add(root,controls,-2,8);Button phone=button("Listen on phone",true);add(root,phone,60,10);phone.setOnClickListener(v->openPhone());settings=button("Connection settings",false);add(root,settings,52,14);
        Button updates=button("Check for app updates",false);add(root,updates,52,10);updater=new AppUpdater(this,updates);
        footer=text("Private connection • Tailscale HTTPS • no cloud voice service",12,MUTED,false);add(root,footer,-2,0);
        play.setOnClickListener(v->command("play",documentId,null,null));pause.setOnClickListener(v->command("pause",documentId,null,null));
        refresh.setOnClickListener(v->update(true));books.setOnClickListener(v->selectBooks());chapters.setOnClickListener(v->selectLocations(false));bookmarks.setOnClickListener(v->selectLocations(true));settings.setOnClickListener(v->configure());
        load();enable();updater.connect(base,pairKey);if(base.isEmpty())configure();else if(getIntent().getBooleanExtra("showPhone",false))openPhone();
    }
    private void openPhone(){if(base.isEmpty()||pairKey.isEmpty()){configure();return;}startActivity(new Intent(this,PhonePlayerActivity.class).putExtra("base",base).putExtra("key",pairKey).putExtra("documentId",documentId).putExtra("title",title.getText().toString()));}
    private void enable(){boolean connected=!base.isEmpty()&&!pairKey.isEmpty();boolean has=connected&&!documentId.isEmpty()&&!busy;
        play.setEnabled(has);pause.setEnabled(has);previous.setEnabled(has);next.setEnabled(has);chapters.setEnabled(has);bookmarks.setEnabled(has);books.setEnabled(connected&&!busy);refresh.setEnabled(connected&&!busy);settings.setEnabled(!busy);
        for(Button b:new Button[]{play,pause,previous,next,chapters,bookmarks,books,refresh,settings}) b.setAlpha(b.isEnabled()?1f:0.45f);
    }
    @Override protected void onResume(){super.onResume();resumed=true;timer.removeCallbacks(tick);timer.post(tick);}
    @Override protected void onPause(){super.onPause();resumed=false;timer.removeCallbacks(tick);}
    @Override protected void onDestroy(){super.onDestroy();worker.shutdownNow();}
    private boolean validBase(String value){try{URI u=new URI(value);return "https".equals(u.getScheme())&&u.getHost()!=null&&u.getHost().toLowerCase(java.util.Locale.ROOT).endsWith(".ts.net")&&u.getUserInfo()==null&&u.getQuery()==null&&u.getFragment()==null&&(u.getPath()==null||u.getPath().isEmpty()||u.getPath().equals("/"))&&(u.getPort()==-1||u.getPort()==443);}catch(Exception e){return false;}}
    private SecretKey secret() throws Exception {KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);java.security.Key k=ks.getKey("openreader.pair",null);if(k!=null)return (SecretKey)k;KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder("openreader.pair",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return gen.generateKey();}
    private void load(){try{android.content.SharedPreferences prefs=getSharedPreferences("connection",MODE_PRIVATE);String b=prefs.getString("base",""),s=prefs.getString("cipher",""),i=prefs.getString("iv","");if(!validBase(b)||s.isEmpty()||i.isEmpty())return;Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,android.util.Base64.decode(i,android.util.Base64.NO_WRAP)));pairKey=new String(c.doFinal(android.util.Base64.decode(s,android.util.Base64.NO_WRAP)),StandardCharsets.UTF_8);base=b;}catch(Exception e){base="";pairKey="";}}
    private void save(String b,String key) throws Exception {Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,secret());byte[] enc=c.doFinal(key.getBytes(StandardCharsets.UTF_8));getSharedPreferences("connection",MODE_PRIVATE).edit().putString("base",b).putString("cipher",android.util.Base64.encodeToString(enc,android.util.Base64.NO_WRAP)).putString("iv",android.util.Base64.encodeToString(c.getIV(),android.util.Base64.NO_WRAP)).apply();base=b;pairKey=key;documentId="";if(updater!=null)updater.connect(base,pairKey);}
    private void configure(){pickerOpen=true;LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);pad(layout,20);EditText address=new EditText(this);address.setSingleLine(true);address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setHint("https://pc-name.tailnet.ts.net");address.setText(base);EditText key=new EditText(this);key.setSingleLine(true);key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);key.setHint("Pairing key shown on PC");key.setText(pairKey);layout.addView(address);layout.addView(key);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Private bridge").setMessage("Use the Tailscale Serve HTTPS address printed by the PC. Enter its pairing key.").setView(layout).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(w->{String b=address.getText().toString().trim().replaceAll("/+$",""),k=key.getText().toString().trim();if(!validBase(b)){address.setError("Use a private https://…ts.net address");return;}if(!k.matches("[A-Za-z0-9_-]{32,128}")){key.setError("Enter the full PC pairing key");return;}try{save(b,k);pickerOpen=false;dialog.dismiss();enable();update(true);}catch(Exception e){key.setError("Could not save credentials securely");}}));dialog.setOnDismissListener(d->pickerOpen=false);dialog.show();}
    private JSONObject request(String path,JSONObject body)throws Exception{if(!validBase(base))throw new IOException("Set a valid private server address");HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(75000);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Authorization","Bearer "+pairKey);if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] data=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);try(OutputStream s=c.getOutputStream()){s.write(data);}}
        try{int code=c.getResponseCode();InputStream stream=code>=400?c.getErrorStream():c.getInputStream();if(stream==null)throw new IOException("Server HTTP "+code);ByteArrayOutputStream o=new ByteArrayOutputStream();try(InputStream in=stream){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){o.write(buf,0,n);if(o.size()>8_000_000)throw new IOException("Response too large");}}JSONObject result=new JSONObject(new String(o.toByteArray(),StandardCharsets.UTF_8));if(code!=200){Object err=result.opt("error");String msg=err instanceof JSONObject?((JSONObject)err).optString("message",((JSONObject)err).optString("code","HTTP "+code)):result.optString("error","HTTP "+code);throw new IOException(msg);}return result;}finally{c.disconnect();}}
    interface Job{JSONObject run()throws Exception;}interface Done{void receive(JSONObject j)throws Exception;}
    private void task(String label,Job job,Done done,boolean quiet){if(quiet){if(busy||polling||pickerOpen)return;polling=true;worker.submit(()->{try{JSONObject j=job.run();runOnUiThread(()->{polling=false;if(busy||pickerOpen)return;try{done.receive(j);}catch(Exception e){error(e,true);}enable();});}catch(Exception e){runOnUiThread(()->{polling=false;if(!busy&&!pickerOpen)error(e,true);});}});return;}if(busy)return;busy=true;enable();status.setText(label);worker.submit(()->{try{JSONObject j=job.run();runOnUiThread(()->{busy=false;try{done.receive(j);}catch(Exception e){error(e,false);}enable();});}catch(Exception e){runOnUiThread(()->{busy=false;error(e,false);enable();});}});}
    private void error(Exception e,boolean quiet){status.setText("Connection unavailable");String msg=e.getMessage();if(msg==null)msg="Check your PC and Tailscale connection.";detail.setText(msg);if(!quiet)Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void update(boolean visible){if(base.isEmpty()||pickerOpen)return;task("Connecting…",()->request("/v1/reader",null),j->{JSONObject doc=j.optJSONObject("document");documentId=doc==null?"":doc.optString("id","");title.setText(doc==null?"No reader selected":doc.optString("name","Current book"));String playback=j.optString("playback","");String source=j.optString("source","");status.setText("live".equals(source)?("playing".equals(playback)?"●  Playing":"preparing".equals(playback)?"●  Preparing":"●  Paused"):"●  Saved position");String open=j.optString("open","");if("library".equals(open))status.setText("●  Library open");int ord=j.optInt("segmentOrdinal",-1);double progress=j.optDouble("progress",-1);detail.setText(ord>=0?"Sentence "+(ord+1):progress>=0?String.format(java.util.Locale.US,"%.1f%% read",100*progress):"Remote reader ready.");},!visible);}
    private void command(String kind,String id,String at,Integer page){if(id.isEmpty())return;task(kind.equals("goto")?"Opening…":"Sending…",()->{JSONObject b=new JSONObject();b.put("type",kind);b.put("documentId",id);if(at!=null)b.put("at",at);if(page!=null)b.put("page",page);return request("/v1/command",b);},j->{String outcome=j.optString("outcome","failed");String msg=outcome.equals("done")?"Done":outcome.equals("sent")?"Sent; awaiting reader":outcome.equals("needs_user_gesture")?"Click Play once on the PC":outcome.equals("not_open")?"Open and share the reader on your PC":outcome.equals("not_found")?"Location or book changed":outcome.equals("boundary")?"At the start or end of the book":outcome.equals("preparing")?"Reading plan is preparing; try again":"Reader could not perform command";Toast.makeText(this,msg,Toast.LENGTH_LONG).show();status.setText(msg);timer.postDelayed(()->update(false),700);},false);}
    private void selectBooks(){task("Loading library…",()->request("/v1/books",null),j->{JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0){status.setText("Library empty");return;}String[] labels=new String[a.length()];for(int i=0;i<a.length();i++)labels[i]=a.getJSONObject(i).optString("name","Untitled");pickerOpen=true; AlertDialog picker=new AlertDialog.Builder(this).setTitle(j.optBoolean("more")?"Recent books (first 200)":"Choose a book").setItems(labels,(d,i)->{String id=a.optJSONObject(i).optString("id");command("goto",id,null,null);}).setNegativeButton("Cancel",null).create();picker.setOnDismissListener(d->pickerOpen=false);picker.show();status.setText("Library loaded");},false);}
    private void selectLocations(boolean bm){String id=documentId;if(id.isEmpty())return;String name=bm?"Bookmarks":"Chapters";task("Loading "+name.toLowerCase(java.util.Locale.ROOT)+"…",()->request("/v1/"+(bm?"bookmarks":"chapters")+"/"+id,null),j->{JSONArray a=j.optJSONArray("data");if(a==null||a.length()==0){status.setText("No "+name.toLowerCase(java.util.Locale.ROOT));return;}String[] labels=new String[a.length()];for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);labels[i]=bm?x.optString("label","Bookmark at sentence "+(x.optInt("segmentOrdinal",-1)+1)):x.optString("title","Chapter "+(i+1));if(labels[i].equals("null")||labels[i].isEmpty())labels[i]="Bookmark "+(i+1);}
        pickerOpen=true; AlertDialog picker=new AlertDialog.Builder(this).setTitle(name).setItems(labels,(d,i)->{JSONObject x=a.optJSONObject(i);String at=x.isNull("segmentKey")?null:x.optString("segmentKey",null);Integer page=x.isNull("page")?null:x.optInt("page");if(at==null&&(page==null||page<1)){Toast.makeText(this,"This location is not available",Toast.LENGTH_SHORT).show();return;}command("goto",id,at,page);}).setNegativeButton("Cancel",null).create();picker.setOnDismissListener(d->pickerOpen=false);picker.show();status.setText(name+" loaded");},false);}
}

