package de.rollo.openreaderremote;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

// Public GitHub Releases only. Never send the PC pairing key to GitHub.
final class GitHubUpdateSource {
    static final String RELEASES="https://github.com/Falafelrollo/OpenReader-Remote/releases/";
    static final String META=RELEASES+"latest/download/update.json";
    static final String VERSION="[0-9]+(?:\\.[0-9]+){1,3}";
    static String apkUrl(String name)throws IOException{
        if(name==null||!name.matches(VERSION))throw new IOException("Invalid release version");
        return RELEASES+"download/v"+name+"/OpenReader-Remote.apk";
    }
    static boolean allowed(URL u){
        String host=u.getHost().toLowerCase(Locale.ROOT);
        if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null||u.getRef()!=null||(u.getPort()!=-1&&u.getPort()!=443))return false;
        if("github.com".equals(host))return u.getPath().startsWith("/Falafelrollo/OpenReader-Remote/releases/");
        return "release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host)||"github-releases.githubusercontent.com".equals(host);
    }
    static HttpURLConnection open(String path,String accept)throws IOException{
        URL url=new URL(path);
        for(int i=0;i<6;i++){
            if(!allowed(url))throw new IOException("Unexpected GitHub release URL");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(30000);
            c.setRequestProperty("Accept",accept);
            try{
                int status=c.getResponseCode();
                if(status==200)return c;
                if(status==301||status==302||status==303||status==307||status==308){
                    String location=c.getHeaderField("Location");
                    if(location==null)throw new IOException("Missing release redirect");
                    url=new URL(url,location);
                }else throw new IOException("GitHub release HTTP "+status);
            }catch(IOException e){c.disconnect();throw e;}
            c.disconnect();
        }
        throw new IOException("Too many release redirects");
    }
    static String metadata()throws IOException{
        HttpURLConnection c=open(META,"application/octet-stream");
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[2048];int n;while((n=in.read(buf))!=-1){if(out.size()+n>16384)throw new IOException("Update metadata too large");out.write(buf,0,n);}
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }finally{c.disconnect();}
    }
    static HttpURLConnection apk(String name)throws IOException{return open(apkUrl(name),"application/octet-stream");}
}
