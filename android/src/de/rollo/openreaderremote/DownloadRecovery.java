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
    /** Move only an actually running request into the offline-specific slot. */
    static boolean suspendForOffline(Context c,String host,String location){
        SharedPreferences saved=prefs(c);
        try{
            String active=saved.getString("active","");JSONObject job=new JSONObject(active);
            if(!host.equals(job.optString("host"))||!location.equals(job.optString("location")))return false;
            return saved.edit().putString("offline_resume",active).remove("active").commit();
        }catch(Exception e){return false;}
    }
    static void clearOffline(Context c){prefs(c).edit().remove("offline_resume").commit();}
    static boolean offlinePending(Context c,String host,String location){
        try{JSONObject j=new JSONObject(prefs(c).getString("offline_resume",""));return host.equals(j.optString("host"))&&location.equals(j.optString("location"));}
        catch(Exception e){return false;}
    }
    static boolean offlineQueued(Context c){
        try{return new JSONObject(prefs(c).getString("offline_resume","")).optBoolean("queued");}catch(Exception e){return false;}
    }
    static void handled(Context c){
        try{prefs(c).edit().putLong("recovery_handled",code(installed(c))).commit();}catch(Exception ignored){}
    }
    static final class Request {
        final PhoneApi api;final String location;final DownloadQueue.Item queued;final JSONObject job;
        Request(PhoneApi api,String location,DownloadQueue.Item queued,JSONObject job){this.api=api;this.location=location;this.queued=queued;this.job=job;}
    }
    static Request request(Context c)throws Exception{return request(c,false);}
    static Request request(Context c,boolean offlineResume)throws Exception{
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
        if(offlineResume){java.util.ArrayList<DownloadQueue.Item> pending=queue.items();next=pending.isEmpty()?null:pending.get(0);}
        JSONObject active=null;
        try{active=new JSONObject(prefs(c).getString(offlineResume?"offline_resume":"active",""));}catch(Exception ignored){}
        boolean matches=active!=null&&api.cacheHost.equals(active.optString("host"))&&location.equals(active.optString("location"));
        boolean queued=matches&&active.optBoolean("queued",false);
        DownloadRecoveryPolicy.Choice choice=offlineResume?DownloadRecoveryPolicy.offlineChoice(cache.offline(),available,matches,queued,next!=null):
            DownloadRecoveryPolicy.choose(cache.offline(),available,matches,queued,next!=null);
        if(choice==DownloadRecoveryPolicy.Choice.JOB)return new Request(api,location,null,active);
        if(choice==DownloadRecoveryPolicy.Choice.QUEUE){
            // Preserve a canonical paused plan for the original queue head.
            // If that book was removed while offline, select the new head.
            JSONObject plan=active==null?null:active.optJSONObject("plan");JSONObject job=offlineResume&&matches&&queued&&plan!=null&&next.doc.equals(plan.optString("documentId"))?active:null;
            return new Request(api,location,next,job);
        }
        if(offlineResume&&matches&&queued&&next==null)clearOffline(c);
        return null;
    }
    static void tryOfflineResume(Context c){
        try{
            if(PhoneCache.get(c).offline()||PhoneDownloadService.snapshot.running||request(c,true)==null)return;
            c.startForegroundService(new Intent(c,PhoneDownloadService.class).setAction(PhoneDownloadService.RESUME_ONLINE));
        }catch(Exception ignored){/* Retain the request for the next foreground open. */}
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
