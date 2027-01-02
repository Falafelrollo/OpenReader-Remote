package de.rollo.openreaderremote;

import java.io.EOFException;
import java.io.IOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import javax.net.ssl.SSLException;

/** Bounded retry only for recoverable preparation/network failures. */
final class DownloadRetryPolicy {
    static final int ATTEMPTS=8;
    static final String PREPARING="OpenReader is preparing this book. Try again shortly.";
    static boolean http(int status,String error,boolean preparation){
        return status==408||status==429||status==502||status==503||status==504||
            preparation&&(status==423||status==409&&PREPARING.equals(error));
    }
    /** A gateway/network outage is not a manual pause or an integrity failure.
     * Keep waiting for the PC; malformed verified upstream responses retain the bounded budget. */
    static boolean waitForPc(int status,String error){
        if(status==408||status==429||status==503||status==504)return true;
        if(status!=502)return false;
        String m=error==null?"":error.trim().toLowerCase(Locale.ROOT);
        return m.isEmpty()||m.equals("server http 502")||m.equals("bad gateway")||m.equals("audio segment unavailable (http 502)");
    }
    /** Only an active download receiving a gateway/desktop-service outage
     * asks explicitly to reopen Desktop; never library, pause or checkpoint. */
    static boolean requestDesktopRecovery(String reason,boolean cancelled,boolean offline,boolean storageMatches){
        return !cancelled&&!offline&&storageMatches&&("HTTP 503".equals(reason)||"HTTP 502".equals(reason));
    }
    static int backoffSeconds(int failures){
        return new int[]{3,5,10,20,30,60}[Math.max(0,Math.min(5,failures-1))];
    }
    static boolean keepWaiting(boolean cancelled,boolean offline,boolean storageMatches,boolean outage){
        return !cancelled&&!offline&&storageMatches&&outage;
    }
    static boolean restartInterruptedExport(int status,String error){
        return status==409&&("OpenReader background rendering stopped. Resume the download.".equals(error)||
            "Chapter export did not finish. Resume the download.".equals(error));
    }
    static boolean renewBackground(int status,boolean hasToken){return hasToken&&(status==404||status==410);}
    static boolean network(IOException error){
        if(error instanceof SSLException)return false;
        if(error instanceof SocketException||error instanceof SocketTimeoutException||error instanceof UnknownHostException||error instanceof EOFException)return true;
        String m=error.getMessage();if(m==null)return false;m=m.toLowerCase(Locale.ROOT);
        return m.contains("unexpected end of stream")||m.contains("connection reset")||m.contains("broken pipe")||
            m.contains("connection aborted")||m.contains("stream was reset")||m.contains("socket closed")||
            m.contains("failed to connect")||m.contains("connection timed out");
    }
    static boolean retry(int attempt,int attempts,boolean cancelled,boolean offline,boolean transientFailure){
        return transientFailure&&!cancelled&&!offline&&attempt+1<attempts;
    }
}
