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
