package de.rollo.openreaderremote;

import android.content.Context;
import android.view.Window;
import android.view.WindowManager;

final class ReaderScreenSettings {
    private static final String PREFS="reader_screen",MODE="mode",MINUTES="sleep_minutes",SLOW="sleep_slowdown";
    static int mode(Context c){return ReaderScreenPolicy.normalize(c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getInt(MODE,ReaderScreenPolicy.SYSTEM));}
    static void save(Context c,int mode){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putInt(MODE,ReaderScreenPolicy.normalize(mode)).apply();}
    static int minutes(Context c){return ReaderScreenPolicy.minutes(c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getInt(MINUTES,5));}
    static void minutes(Context c,int mins){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putInt(MINUTES,ReaderScreenPolicy.minutes(mins)).apply();}
    static boolean slowPlayback(Context c){return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(SLOW,true);}
    static void slowPlayback(Context c,boolean enabled){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(SLOW,enabled).apply();}
    static boolean keepOn(Context c,boolean rsvp){return ReaderScreenPolicy.keepOn(mode(c),rsvp,PhonePlaybackService.sleepEnabled());}
    static void window(Context c,Window w,boolean rsvp){
        if(w==null)return;
        boolean keep=keepOn(c,rsvp),set=(w.getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0;
        if(keep&&!set)w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else if(!keep&&set)w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
}
