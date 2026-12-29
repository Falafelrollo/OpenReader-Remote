package de.rollo.openreaderremote;

import android.content.Context;
import android.view.Window;
import android.view.WindowManager;

final class ReaderScreenSettings {
    private static final String PREFS="reader_screen",MODE="mode";
    static int mode(Context c){return ReaderScreenPolicy.normalize(c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getInt(MODE,ReaderScreenPolicy.SYSTEM));}
    static void save(Context c,int mode){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putInt(MODE,ReaderScreenPolicy.normalize(mode)).apply();}
    static boolean sleep(Context c){return mode(c)==ReaderScreenPolicy.SLEEP;}
    static void window(Context c,Window w,boolean rsvp){
        if(w==null)return;
        if(ReaderScreenPolicy.keepOn(mode(c),rsvp))w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
}
