package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;

/** Serialize playback and download diagnostic writes; never pass raw server messages. */
final class DiagnosticEvents {
    private DiagnosticEvents(){}
    static synchronized void record(Context context,String event){
        SharedPreferences p=context.getSharedPreferences(PlaybackLog.PREFS,Context.MODE_PRIVATE);
        String line=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US).format(new java.util.Date())+" "+event+"\n";
        p.edit().putString(PlaybackLog.EVENTS,PlaybackLog.append(p.getString(PlaybackLog.EVENTS,""),line)).apply();
    }
    static synchronized void clear(Context context){
        context.getSharedPreferences(PlaybackLog.PREFS,Context.MODE_PRIVATE).edit().remove(PlaybackLog.EVENTS).apply();
    }
}
