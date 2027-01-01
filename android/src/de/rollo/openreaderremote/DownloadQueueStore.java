package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.*;

/** Persist only book IDs and display titles. Pairing keys never enter the queue. */
final class DownloadQueueStore {
    private static final Object LOCK=new Object();
    private final SharedPreferences prefs;private final String key,pausedKey;
    DownloadQueueStore(Context c,String host,String location){
        if(!StoredAudio.validScope(host)||location==null||!location.equals("internal")&&!StoredAudio.validScope(location))throw new IllegalArgumentException("Invalid queue location");
        prefs=c.getSharedPreferences("download_queue",Context.MODE_PRIVATE);
        key="books_"+WordTiming.digest(host+"\n"+location);pausedKey="paused_"+key;
    }
    private DownloadQueue load(){
        ArrayList<DownloadQueue.Item> out=new ArrayList<>();
        try{JSONArray a=new JSONArray(prefs.getString(key,"[]"));for(int i=0;i<Math.min(a.length(),DownloadQueue.MAX);i++){
            try{JSONObject j=a.getJSONObject(i);out.add(new DownloadQueue.Item(j.getString("doc"),j.getString("title"),j.optBoolean("refresh",false)));}catch(Exception ignored){}
        }}catch(Exception ignored){}
        return new DownloadQueue(out);
    }
    private boolean save(DownloadQueue q,Boolean paused){
        try{
            JSONArray a=new JSONArray();for(DownloadQueue.Item i:q.list())a.put(new JSONObject().put("doc",i.doc).put("title",i.title).put("refresh",i.refresh));
            SharedPreferences.Editor e=prefs.edit().putString(key,a.toString());if(paused!=null)e.putBoolean(pausedKey,paused);
            return e.commit();
        }catch(Exception e){return false;}
    }
    ArrayList<DownloadQueue.Item> items(){synchronized(LOCK){return load().list();}}
    boolean paused(){synchronized(LOCK){return prefs.getBoolean(pausedKey,true);}}
    DownloadQueue.Item next(){synchronized(LOCK){return prefs.getBoolean(pausedKey,true)?null:load().first();}}
    boolean enqueue(List<DownloadQueue.Item> selected,DownloadQueue.Item active){
        synchronized(LOCK){
            DownloadQueue q=load();
            if(active!=null){if(q.index(active.doc)<0&&q.size()>=DownloadQueue.MAX)return false;q.prepend(active);}
            for(DownloadQueue.Item i:selected)if(q.index(i.doc)<0&&!q.append(i))return false;
            return save(q,false);
        }
    }
    boolean pause(){synchronized(LOCK){return prefs.edit().putBoolean(pausedKey,true).commit();}}
    boolean resume(){synchronized(LOCK){return prefs.edit().putBoolean(pausedKey,false).commit();}}
    boolean remove(String doc){synchronized(LOCK){DownloadQueue q=load();q.remove(doc);return save(q,null);}}
    boolean clearPending(String active){synchronized(LOCK){DownloadQueue q=load();q.clearExcept(active);return save(q,null);}}
}
