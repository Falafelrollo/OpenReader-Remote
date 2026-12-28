package de.rollo.openreaderremote;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.*;
import javax.net.ssl.SSLException;

/** Mode is explicit, never inferred from whether the HTTPS connection works. */
final class OfflineModePolicy {
    static String label(boolean offline){return offline?"Offline mode: ON":"Offline mode: OFF";}
    static String message(boolean offline){return offline?"Offline mode ON - saved audio only":"Offline mode OFF - PC connection required";}
    static boolean current(long request,long latest,boolean sameApi,boolean requestedOffline,boolean actualOffline){
        return request==latest&&sameApi&&requestedOffline==actualOffline;
    }
    static boolean serverUnavailable(int status){return status==408||status==502||status==503||status==504;}
    static boolean transportUnavailable(Exception e){
        return e instanceof IOException&&(DownloadRetryPolicy.network((IOException)e)||e instanceof SSLException||
            e instanceof ProtocolException);
    }
    static boolean useSaved(boolean explicitOffline,boolean failure,boolean hasSaved){return explicitOffline||failure&&hasSaved;}
    static boolean tryPcAtGap(boolean temporaryFallback,boolean explicitOffline){return temporaryFallback&&!explicitOffline;}
    static String failure(Exception e,boolean offline){
        if(offline&&e instanceof FileNotFoundException)return "This information is not saved on your phone. Choose a saved book or switch online.";
        if(transportUnavailable(e)){
            return offline?"Saved audio is unavailable. Check your saved Library and storage location.":
                "PC connection unavailable. Check Tailscale, or switch Offline mode ON to use saved books.";
        }
        String m=e.getMessage();
        return m==null||m.isEmpty()?(offline?"Saved information unavailable":"PC connection unavailable"):m;
    }
}
