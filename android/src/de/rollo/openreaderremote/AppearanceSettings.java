package de.rollo.openreaderremote;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

final class AppearanceSettings {
    private static final String PREFS="appearance";
    final AppearancePalette palette;
    final boolean compact,followTop,wordHighlight;
    final int readingSize,brightnessPercent,textColor,textStrength,readingColor;
    AppearanceSettings(AppearancePalette palette,boolean compact,int readingSize,int brightnessPercent,boolean followTop,boolean wordHighlight,int textColor,int textStrength){this.palette=palette;this.compact=compact;this.readingSize=AppearancePalette.readingSize(readingSize);this.brightnessPercent=BrightnessLevel.normalize(brightnessPercent);this.followTop=followTop;this.wordHighlight=wordHighlight;this.textColor=AppearancePalette.textColorIndex(textColor);this.textStrength=AppearancePalette.textStrength(textStrength);this.readingColor=palette.readingColor(this.textColor,this.textStrength);}
    static AppearanceSettings load(Context c){
        SharedPreferences p=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        return new AppearanceSettings(AppearancePalette.find(p.getString("palette","mint")),p.getBoolean("compact",false),p.getInt("reading_size",19),p.getInt("brightness_percent",BrightnessLevel.SYSTEM),p.getBoolean("follow_top",false),p.getBoolean("word_highlight",false),p.getInt("text_color",0),p.getInt("text_strength",100));
    }
    void save(Context c){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("palette",palette.key).putBoolean("compact",compact).putInt("reading_size",readingSize).putInt("brightness_percent",brightnessPercent).putBoolean("follow_top",followTop).putBoolean("word_highlight",wordHighlight).putInt("text_color",textColor).putInt("text_strength",textStrength).apply();}
    boolean sameVisual(AppearanceSettings other){return palette==other.palette&&compact==other.compact&&readingSize==other.readingSize&&textColor==other.textColor&&textStrength==other.textStrength;}
    boolean same(AppearanceSettings other){return sameVisual(other)&&brightnessPercent==other.brightnessPercent&&followTop==other.followTop&&wordHighlight==other.wordHighlight;}
    AppearanceSettings withFollowTop(boolean top){return new AppearanceSettings(palette,compact,readingSize,brightnessPercent,top,wordHighlight,textColor,textStrength);}
    int themeId(Context c){int id=c.getResources().getIdentifier(palette.theme+(compact?"Compact":""),"style",c.getPackageName());return id!=0?id:c.getApplicationInfo().theme;}
    void apply(Activity a){a.setTheme(themeId(a));}
    void bars(Window w){
        if(w==null)return;
        w.setStatusBarColor(palette.bg);w.setNavigationBarColor(palette.bg);brightness(w);
        View decor=w.getDecorView();int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(palette.light?decor.getSystemUiVisibility()|mask:decor.getSystemUiVisibility()&~mask);
    }
    // Window-local only: no system settings permission, no display change when the app is backgrounded.
    void brightness(Window w){
        if(w==null)return;
        WindowManager.LayoutParams a=w.getAttributes();float value=BrightnessLevel.windowValue(brightnessPercent,PhonePlaybackService.sleepEnabled());
        if(Float.compare(a.screenBrightness,value)!=0){a.screenBrightness=value;w.setAttributes(a);}
    }
    GradientDrawable box(Context c,int color,int normalRadius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(c.getResources().getDisplayMetrics().density*AppearancePalette.radius(compact,normalRadius));return d;
    }
    GradientDrawable readerCard(Context c,boolean active){
        if(!active)return box(c,palette.panel,14);
        if(!tintedSentence())return box(c,palette.accent,14);
        GradientDrawable d=box(c,palette.wordCard(),14);
        d.setStroke(Math.max(1,Math.round(c.getResources().getDisplayMetrics().density)),palette.wordBorder());return d;
    }
    private boolean tintedSentence(){return wordHighlight||textColor!=0||textStrength!=100;}
    int readerColor(boolean active,boolean skipped){return active?(tintedSentence()?readingColor:palette.onAccent):skipped?palette.muted:readingColor;}
    int ripple(boolean primary){return primary?0x33000000:(palette.accent&0x00ffffff)|0x26000000;}
}
