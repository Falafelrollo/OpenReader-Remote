package de.rollo.openreaderremote;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;

final class AppearanceSettings {
    private static final String PREFS="appearance";
    final AppearancePalette palette;
    final boolean compact;
    final int readingSize;
    AppearanceSettings(AppearancePalette palette,boolean compact,int readingSize){this.palette=palette;this.compact=compact;this.readingSize=AppearancePalette.readingSize(readingSize);}
    static AppearanceSettings load(Context c){
        SharedPreferences p=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        return new AppearanceSettings(AppearancePalette.find(p.getString("palette","mint")),p.getBoolean("compact",false),p.getInt("reading_size",19));
    }
    void save(Context c){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("palette",palette.key).putBoolean("compact",compact).putInt("reading_size",readingSize).apply();}
    boolean same(AppearanceSettings other){return palette==other.palette&&compact==other.compact&&readingSize==other.readingSize;}
    int themeId(Context c){int id=c.getResources().getIdentifier(palette.theme+(compact?"Compact":""),"style",c.getPackageName());return id!=0?id:c.getApplicationInfo().theme;}
    void apply(Activity a){a.setTheme(themeId(a));}
    void bars(Window w){
        if(w==null)return;
        w.setStatusBarColor(palette.bg);w.setNavigationBarColor(palette.bg);
        View decor=w.getDecorView();int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(palette.light?decor.getSystemUiVisibility()|mask:decor.getSystemUiVisibility()&~mask);
    }
    GradientDrawable box(Context c,int color,int normalRadius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(c.getResources().getDisplayMetrics().density*AppearancePalette.radius(compact,normalRadius));return d;
    }
    int ripple(boolean primary){return primary?0x33000000:(palette.accent&0x00ffffff)|0x26000000;}
}
