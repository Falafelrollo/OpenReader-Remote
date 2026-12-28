package de.rollo.openreaderremote;
import java.io.*;
import java.net.*;
import javax.net.ssl.SSLException;
public final class OfflineModePolicyTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(OfflineModePolicy.label(true).endsWith("ON"));
        check(OfflineModePolicy.label(false).endsWith("OFF"));
        check(OfflineModePolicy.message(true).contains("saved audio only"));
        check(OfflineModePolicy.message(false).contains("PC connection required"));
        check(OfflineModePolicy.current(2,2,true,true,true));
        check(OfflineModePolicy.current(2,2,true,false,false));
        check(!OfflineModePolicy.current(1,2,true,false,true));
        check(!OfflineModePolicy.current(2,2,false,true,true));
        check(!OfflineModePolicy.current(2,2,true,false,true));
        check(!OfflineModePolicy.current(2,2,true,true,false));
        check(OfflineModePolicy.failure(new UnknownHostException("private host"),false).contains("Tailscale"));
        check(!OfflineModePolicy.failure(new SSLException("private URL"),false).contains("private"));
        check(OfflineModePolicy.failure(new FileNotFoundException("private path"),true).contains("not saved"));
        check(!OfflineModePolicy.failure(new FileNotFoundException("private path"),true).contains("private"));
        check(OfflineModePolicy.failure(new IOException("Storage unavailable"),true).equals("Storage unavailable"));
        check(OfflineModePolicy.serverUnavailable(502));
        check(OfflineModePolicy.serverUnavailable(503));
        check(!OfflineModePolicy.serverUnavailable(401));
        check(!OfflineModePolicy.serverUnavailable(409));
        check(OfflineModePolicy.useSaved(false,true,true));
        check(!OfflineModePolicy.useSaved(false,true,false));
        check(!OfflineModePolicy.useSaved(false,false,true));
        check(OfflineModePolicy.useSaved(true,false,false));
        check(OfflineModePolicy.tryPcAtGap(true,false));
        check(!OfflineModePolicy.tryPcAtGap(true,true));
        check(!OfflineModePolicy.tryPcAtGap(false,false));
        System.out.println("OfflineModePolicy: 26 checks passed");
    }
}
