package de.rollo.openreaderremote;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import org.json.JSONObject;

/** Private restart intent. Only the user's current pairing and storage may resume. */
final class DownloadRecovery {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PhoneDownloadService.PREFS,Context.MODE_PRIVATE);}
    private static long code(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    private static PackageInfo installed(Context c)throws Exception{return c.getPackageManager().getPackageInfo(c.getPackageName(),0);}
    static boolean remember(Context c,PhoneApi api,String location,String book,String label,JSONObject plan,boolean automatic,boolean queued){
        try{
            JSONObject savedPlan=PhoneApi.data("documentId",plan.getString("documentId"),"start",plan.getInt("start"),"end",plan.getInt("end"),"count",plan.getInt("count"),"renderScope",plan.getString("renderScope"));
            JSONObject active=PhoneApi.data("host",api.cacheHost,"location",location,"book",book,"label",label,"plan",savedPlan,"automatic",automatic,"queued",queued);
            return prefs(c).edit().putString("active",active.toString()).commit();
        }catch(Exception e){return false;}
    }
    static void clear(Context c){prefs(c).edit().remove("active").commit();}
    static void handled(Context c){
        try{prefs(c).edit().putLong("recovery_handled",code(installed(c))).commit();}catch(Exception ignored){}
    }
    static final class Request {
        final PhoneApi api;final String location;final DownloadQueue.Item queued;final JSONObject job;
        Request(PhoneApi api,String location,DownloadQueue.Item queued,JSONObject job){this.api=api;this.location=location;this.queued=queued;this.job=job;}
    }
    static Request request(Context c)throws Exception{
        PhoneCache cache=PhoneCache.get(c);if(cache.offline())return null;
        ConnectionStore connection=new ConnectionStore(c);
        if(connection.base.isEmpty()||connection.pairKey.isEmpty()){
            // A temporarily unavailable keystore must not consume a pending upgrade.
            if(!c.getSharedPreferences("connection",Context.MODE_PRIVATE).getString("base","").isEmpty())throw new IllegalStateException("Pairing not available yet");
            return null;
        }
        PhoneApi api=new PhoneApi(c,connection.base,connection.pairKey,false);
        String location=cache.selectedLocation();boolean available=false;
        for(PhoneCache.Location l:cache.locations())if(l.id.equals(location)){available=true;break;}
        if(!available)throw new IllegalStateException("Selected storage not available yet");
        DownloadQueueStore queue=new DownloadQueueStore(c,api.cacheHost,location);DownloadQueue.Item next=queue.next();
        JSONObject active=null;
        try{active=new JSONObject(prefs(c).getString("active",""));}catch(Exception ignored){}
        boolean matches=active!=null&&api.cacheHost.equals(active.optString("host"))&&location.equals(active.optString("location"));
        boolean queued=matches&&active.optBoolean("queued",false);
        DownloadRecoveryPolicy.Choice choice=DownloadRecoveryPolicy.choose(cache.offline(),available,matches,queued,next!=null);
        if(choice==DownloadRecoveryPolicy.Choice.JOB)return new Request(api,location,null,active);
        if(choice==DownloadRecoveryPolicy.Choice.QUEUE)return new Request(api,location,next,null);
        return null;
    }
    static void tryStart(Context c,boolean packageReplaced){
        try{
            PackageInfo p=installed(c);long version=code(p);SharedPreferences saved=prefs(c);
            if(packageReplaced&&!saved.edit().putLong("replaced_version",version).commit())return;
            boolean replaced=packageReplaced||p.lastUpdateTime>p.firstInstallTime||saved.getLong("replaced_version",0)==version;
            if(!DownloadRecoveryPolicy.upgrade(version,saved.getLong("recovery_handled",0),replaced))return;
            if(PhoneDownloadService.snapshot.running){handled(c);return;}
            if(request(c)==null){handled(c);return;}
            c.startForegroundService(new Intent(c,PhoneDownloadService.class).setAction(PhoneDownloadService.RECOVER));
            // Service acknowledges a valid start; if Android rejects the
            // background start, the first foreground activity tries again.
        }catch(Exception ignored){}
    }
}
