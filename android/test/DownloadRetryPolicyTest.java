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
        System.out.println(n+" bounded network, preparing-book, queue-handoff and pause safety checks passed");
    }
}
