package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;

final class RsvpAppearance {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("rsvp_appearance",Context.MODE_PRIVATE);}
    static RsvpStyle load(Context c,AppearanceSettings appearance){
        SharedPreferences p=prefs(c);
        if(!p.contains("size")){
            RsvpStyle initial=RsvpStyle.migrate(appearance.readingSize,appearance.textColor,appearance.textStrength);
            save(c,initial);return initial;
        }
        return new RsvpStyle(p.getInt("size",RsvpStyle.DEFAULT_SIZE),p.getInt("color",0),p.getInt("strength",100),p.getInt("focus",1),p.getInt("background",0));
    }
    static void save(Context c,RsvpStyle style){prefs(c).edit().putInt("size",style.size).putInt("color",style.color).putInt("strength",style.strength).putInt("focus",style.focus).putInt("background",style.background).apply();}
}
