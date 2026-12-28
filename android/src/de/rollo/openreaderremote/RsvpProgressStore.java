package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/** Private per-PC/per-book position, independent of any audio session. */
final class RsvpProgressStore {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("rsvp_progress",Context.MODE_PRIVATE);}
    private static String key(String base,String doc){return WordTiming.digest(base+"\n"+doc);}
    static RsvpCursor load(Context c,String base,String doc,int count){
        if(base==null||doc==null||count<1)return null;
        try{
            JSONObject j=new JSONObject(prefs(c).getString(key(base,doc),""));
            int ordinal=j.getInt("ordinal"),offset=j.getInt("offset");String hash=j.getString("hash");
            if(j.getInt("count")!=count||ordinal<0||ordinal>=count||offset<0||offset>200000||(!hash.isEmpty()&&!hash.matches("[a-f0-9]{64}")))return null;
            return new RsvpCursor(ordinal,offset,hash);
        }catch(Exception e){return null;}
    }
    static void save(Context c,String base,String doc,int count,RsvpCursor cursor,boolean durable){
        if(base==null||doc==null||cursor==null||cursor.ordinal<0||cursor.ordinal>=count)return;
        try{
            String value=new JSONObject().put("count",count).put("ordinal",cursor.ordinal).put("offset",cursor.offset).put("hash",cursor.hash).toString();
            SharedPreferences.Editor edit=prefs(c).edit().putString(key(base,doc),value);if(durable)edit.commit();else edit.apply();
        }catch(Exception ignored){}
    }
    // Once a book has been read in RSVP, subsequent audio and deliberate seeks
    // supersede that checkpoint so an old silent cursor can never rewind the book.
    static void audio(Context c,String base,String doc,int count,int ordinal){
        if(load(c,base,doc,count)!=null)save(c,base,doc,count,RsvpCursor.sentence(ordinal),false);
    }
}
