package de.rollo.openreaderremote;

import android.content.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** App-private persistent storage, not Android's evictable cache directory. */
final class PhoneCache {
    static final long MB=1024L*1024L;
    static final String PREFS="saved_audio", LIMIT="limit_mb", OFFLINE="offline", ENABLED="enabled";
    private static PhoneCache instance;
    private final File root;private final SharedPreferences prefs;
    private long used=-1;
    private PhoneCache(Context context){root=new File(context.getFilesDir(),"saved_audio_v1");prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    static synchronized PhoneCache get(Context c){if(instance==null)instance=new PhoneCache(c.getApplicationContext());return instance;}
    boolean enabled(){return prefs.getBoolean(ENABLED,true);}
    boolean offline(){return prefs.getBoolean(OFFLINE,false);}
    void offline(boolean value){prefs.edit().putBoolean(OFFLINE,value).apply();}
    int limit(){return Math.max(256,Math.min(4096,prefs.getInt(LIMIT,1024)));}
    void limit(int mb){prefs.edit().putInt(LIMIT,mb).apply();}
    void enabled(boolean value){prefs.edit().putBoolean(ENABLED,value).apply();}
    static String host(String base,String key){return WordTiming.digest(base+"\n"+key);}
    private File book(String host,String id){if(!StoredAudio.validScope(host)||!StoredAudio.validScope(id))throw new IllegalArgumentException("Invalid book");return new File(new File(root,host),id);}
    private File scope(String host,String id,String render){if(!StoredAudio.validScope(render))throw new IllegalArgumentException("Invalid render");return new File(book(host,id),render);}
    private File audio(String host,String id,String render,int n){return new File(scope(host,id,render),n+".ora");}
    private File window(String host,String id,String render,int n){return new File(scope(host,id,render),"text-"+n+".json");}
    private File metadata(String host,String id){return new File(book(host,id),"book.json");}
    private static long size(File dir){if(dir.isFile())return dir.length();long sum=0;File[] children=dir.listFiles();if(children!=null)for(File f:children)sum+=size(f);return sum;}
    synchronized long usage(){if(used<0)used=size(root);return used;}
    private boolean write(File f,byte[] bytes,boolean checkBudget){
        try{
            long before=f.isFile()?f.length():0,additional=Math.max(0,bytes.length-before);
            if(checkBudget&&(usage()+additional>limit()*MB||root.getParentFile().getUsableSpace()<bytes.length+32*MB))return false;
            StoredAudio.atomic(f,bytes);if(used>=0)used+=bytes.length-before;return true;
        }catch(Exception e){return false;}
    }
    private JSONObject json(File f)throws Exception{return new JSONObject(new String(StoredAudio.read(f,8000000),StandardCharsets.UTF_8));}
    synchronized JSONObject info(String host,String id)throws Exception{
        JSONObject j=json(metadata(host,id));if(!id.equals(j.getString("documentId"))||!StoredAudio.validScope(j.getString("renderScope"))||j.getInt("count")<=0)throw new IOException("No saved book");
        return j;
    }
    synchronized void remember(String host,String id,String title,JSONObject result){
        String render=result.optString("renderScope","");int count=result.optInt("count",0);
        if(!enabled()||!StoredAudio.validScope(render)||count<=0)return;
        try{
            JSONObject j=new JSONObject();j.put("documentId",id).put("name",title).put("renderScope",render).put("count",count).put("voice",result.optString("voice","")).put("ordinal",Math.max(0,result.optInt("ordinal",0)));
            write(metadata(host,id),j.toString().getBytes(StandardCharsets.UTF_8),true);
        }catch(Exception ignored){}
    }
    private String positionKey(String host,String id,String render){return "pos_"+WordTiming.digest(host+"\n"+id+"\n"+render);}
    void savePosition(String host,String id,String render,int n){if(StoredAudio.validScope(render)&&n>=0)prefs.edit().putInt(positionKey(host,id,render),n).apply();}
    int position(String host,String id,String render,int count){int n=StoredAudio.validScope(render)?prefs.getInt(positionKey(host,id,render),-1):-1;return n>=0&&n<count?n:-1;}
    synchronized JSONObject prepare(String host,String id)throws Exception{
        JSONObject j=info(host,id);int n=position(host,id,j.getString("renderScope"),j.getInt("count"));
        j.put("phoneResume",n<0?JSONObject.NULL:n);return j;
    }
    synchronized StoredAudio read(String host,String id,String render,int n){
        if(!StoredAudio.validScope(render)||n<0)return null;
        File f=audio(host,id,render,n);try{return StoredAudio.decode(StoredAudio.read(f,StoredAudio.MAX_AUDIO+StoredAudio.MAX_TEXT+20000),render,n);}catch(Exception corrupt){return null;}
    }
    synchronized boolean save(String host,String id,StoredAudio record){
        if(!enabled())return false;
        try{return write(audio(host,id,record.scope,record.ordinal),record.encode(),true);}catch(Exception e){return false;}
    }
    synchronized void invalidate(String host,String id,String render,int n){
        if(!StoredAudio.validScope(render))return;File f=audio(host,id,render,n);long len=f.length();if(f.delete()&&used>=0)used=Math.max(0,used-len);
    }
    synchronized void rememberText(String host,String id,JSONObject response){
        if(!enabled()||!id.equals(response.optString("documentId")))return;
        String render=response.optString("renderScope");JSONArray rows=response.optJSONArray("segments");int total=response.optInt("count");
        if(!StoredAudio.validScope(render)||rows==null||rows.length()>100)return;
        try{
            int lo=total,hi=-1;JSONArray clean=new JSONArray();
            for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;int n=row.optInt("ordinal",-1);String text=row.optString("text","");
                if(n<0||n>=total||text.isEmpty()||text.getBytes(StandardCharsets.UTF_8).length>StoredAudio.MAX_TEXT)continue;
                lo=Math.min(lo,n);hi=Math.max(hi,n);clean.put(row);
            }
            if(hi<lo||hi-lo>=100)return;
            File f=window(host,id,render,lo);byte[] bytes=new JSONObject().put("segments",clean).toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length<=8000000&&!f.exists())write(f,bytes,true);
        }catch(Exception ignored){}
    }
    synchronized JSONObject textWindow(String host,String id,int n)throws Exception{
        JSONObject j=info(host,id);String render=j.getString("renderScope");int count=j.getInt("count");
        if(n<0||n>=count)throw new IOException("Sentence unavailable offline");
        TreeMap<Integer,String> found=new TreeMap<>();int start=Math.max(0,n-20),end=Math.min(count,start+100);
        for(int k=Math.max(0,start-99);k<end;k++)try{
            File f=window(host,id,render,k);if(!f.isFile())continue;JSONArray rows=json(f).getJSONArray("segments");
            for(int i=0;i<Math.min(100,rows.length());i++){JSONObject row=rows.getJSONObject(i);int index=row.getInt("ordinal");
                if(index>=start&&index<end)found.put(index,row.getString("text"));}
        }catch(Exception ignored){}
        JSONArray rows=new JSONArray();
        for(int k=start;k<end;k++){String t=found.get(k);if(t==null){StoredAudio a=read(host,id,render,k);if(a!=null)t=a.text;}if(t!=null)rows.put(new JSONObject().put("ordinal",k).put("text",t));}
        return new JSONObject().put("documentId",id).put("count",count).put("renderScope",render).put("segments",rows);
    }
    synchronized void rememberChapters(String host,String id,JSONObject result){
        if(!enabled())return;
        try{String render=info(host,id).getString("renderScope");write(new File(scope(host,id,render),"chapters.json"),result.toString().getBytes(StandardCharsets.UTF_8),true);}catch(Exception ignored){}
    }
    synchronized JSONObject chapters(String host,String id)throws Exception{return json(new File(scope(host,id,info(host,id).getString("renderScope")),"chapters.json"));}
    synchronized JSONObject library(String host)throws Exception{
        JSONArray rows=new JSONArray();File[] books=new File(root,host).listFiles();
        if(books!=null)for(File book:books)try{
            JSONObject j=info(host,book.getName());File folder=scope(host,book.getName(),j.getString("renderScope"));
            String[] files=folder.list((d,name)->name.endsWith(".ora"));
            if(files!=null&&files.length>0)rows.put(new JSONObject().put("id",book.getName()).put("name",j.getString("name")));
        }catch(Exception ignored){}
        return new JSONObject().put("data",rows);
    }
    // Clear only the private store, never books on the PC or other app files.
    synchronized boolean clear(){boolean ok=remove(root);used=size(root);return ok;}
    private static boolean remove(File f){if(!f.exists())return true;boolean ok=true;File[] children=f.listFiles();if(children!=null)for(File child:children)ok=remove(child)&&ok;return f.delete()&&ok;}
}
