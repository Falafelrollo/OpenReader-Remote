package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;

/** Private, durable, per-upgrade fallback. No pairing secret or book text is stored. */
final class UpdateCheckpointStore {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("update_checkpoint",Context.MODE_PRIVATE);}
    static boolean save(Context c,long target,String base,String doc,int ordinal){
        if(!UpdateCheckpoint.valid(target,base,doc,ordinal))return false;
        // commit, not apply: APK replacement can kill this process immediately.
        return prefs(c).edit().putLong("target",target).putString("base",base).putString("doc",doc).putInt("ordinal",ordinal).commit();
    }
    static int position(Context c,String base,String doc,int count){
        try{
            PackageInfo p=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
            long installed=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
            SharedPreferences s=prefs(c);
            return UpdateCheckpoint.choose(s.getLong("target",0),installed,s.getString("base",""),s.getString("doc",""),s.getInt("ordinal",-1),base,doc,count);
        }catch(Exception e){return -1;}
    }
    static void clearMatching(Context c,String base,String doc){
        SharedPreferences s=prefs(c);
        if(base.equals(s.getString("base",""))&&doc.equals(s.getString("doc","")))s.edit().clear().apply();
    }
}
