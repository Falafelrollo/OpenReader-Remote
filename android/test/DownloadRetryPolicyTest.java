package de.rollo.openreaderremote;
import java.io.*;
import java.net.*;
import javax.net.ssl.SSLHandshakeException;

public class DownloadRetryPolicyTest {
    private static int n;
    private static void yes(boolean v){if(!v)throw new AssertionError("Retry check "+n);++n;}
    public static void main(String[] args)throws Exception{
        for(int code:new int[]{408,429,502,503,504})yes(DownloadRetryPolicy.http(code,"",false));
        for(int code:new int[]{400,401,403,404,409,410,423,500})yes(!DownloadRetryPolicy.http(code,"",false));
        yes(DownloadRetryPolicy.http(409,DownloadRetryPolicy.PREPARING,true));
        yes(!DownloadRetryPolicy.http(409,DownloadRetryPolicy.PREPARING,false));
        yes(!DownloadRetryPolicy.http(409,"The book or voice changed. Choose the download again.",true));
        yes(!DownloadRetryPolicy.http(409,"Canonical export timeline is incomplete.",true));
        yes(DownloadRetryPolicy.http(423,"",true));
        yes(DownloadRetryPolicy.renewBackground(404,true));yes(DownloadRetryPolicy.renewBackground(410,true));
        yes(!DownloadRetryPolicy.renewBackground(404,false));yes(!DownloadRetryPolicy.renewBackground(409,true));
        for(IOException error:new IOException[]{new SocketException("reset"),new SocketTimeoutException(),new UnknownHostException(),new EOFException(),new IOException("unexpected end of stream")})yes(DownloadRetryPolicy.network(error));
        for(IOException error:new IOException[]{new IOException("Storage full"),new IOException("The PC returned a different render identity."),new SSLHandshakeException("invalid cert")})yes(!DownloadRetryPolicy.network(error));
        for(int i=0;i<DownloadRetryPolicy.ATTEMPTS;i++)yes(DownloadRetryPolicy.retry(i,DownloadRetryPolicy.ATTEMPTS,false,false,true)==(i<7));
        yes(!DownloadRetryPolicy.retry(0,8,true,false,true));yes(!DownloadRetryPolicy.retry(0,8,false,true,true));yes(!DownloadRetryPolicy.retry(0,8,false,false,false));
        yes(DownloadRetryPolicy.waitForPc(502,"Server HTTP 502"));
        yes(DownloadRetryPolicy.waitForPc(502,"Audio segment unavailable (HTTP 502)"));
        yes(!DownloadRetryPolicy.waitForPc(502,"Invalid audio timing"));
        yes(!DownloadRetryPolicy.waitForPc(409,"Book or voice changed"));
        yes(!DownloadRetryPolicy.waitForPc(401,"Unauthorized"));
        for(int code:new int[]{408,429,503,504})yes(DownloadRetryPolicy.waitForPc(code,""));
        for(int i=1;i<=200;i++){yes(DownloadRetryPolicy.backoffSeconds(i)>=3&&DownloadRetryPolicy.backoffSeconds(i)<=60);yes(DownloadRetryPolicy.keepWaiting(false,false,true,true));}
        yes(!DownloadRetryPolicy.keepWaiting(true,false,true,true));
        yes(!DownloadRetryPolicy.keepWaiting(false,true,true,true));
        yes(!DownloadRetryPolicy.keepWaiting(false,false,false,true));
        yes(!DownloadRetryPolicy.keepWaiting(false,false,true,false));
        yes(DownloadRetryPolicy.restartInterruptedExport(409,"OpenReader background rendering stopped. Resume the download."));
        yes(!DownloadRetryPolicy.restartInterruptedExport(409,"Export audio does not match the selected book and voice."));
        yes(!DownloadRetryPolicy.restartInterruptedExport(409,"OpenReader background rendering made no progress for 10 minutes. Resume the download."));
        yes(DownloadRetryPolicy.requestDesktopRecovery("HTTP 503",false,false,true));
        yes(DownloadRetryPolicy.requestDesktopRecovery("HTTP 502",false,false,true));
        for(String error:new String[]{"HTTP 409","HTTP 401","HTTP 429","HTTP 504","connection timed out"})
            yes(!DownloadRetryPolicy.requestDesktopRecovery(error,false,false,true));
        yes(!DownloadRetryPolicy.requestDesktopRecovery("HTTP 503",true,false,true));
        yes(!DownloadRetryPolicy.requestDesktopRecovery("HTTP 503",false,true,true));
        yes(!DownloadRetryPolicy.requestDesktopRecovery("HTTP 503",false,false,false));
        System.out.println(n+" bounded integrity, sustained network recovery, queue-handoff and pause safety checks passed");
    }
}
