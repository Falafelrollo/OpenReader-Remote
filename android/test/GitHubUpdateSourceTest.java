package de.rollo.openreaderremote;
import java.net.URL;
import java.io.IOException;
public class GitHubUpdateSourceTest {
    public static void main(String[] args)throws Exception{
        if(!GitHubUpdateSource.apkUrl("2.18").equals("https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.18/OpenReader-Remote.apk"))throw new AssertionError();
        for(String url:new String[]{GitHubUpdateSource.META,"https://release-assets.githubusercontent.com/example?token=x","https://objects.githubusercontent.com/a","https://github-releases.githubusercontent.com/a"})
            if(!GitHubUpdateSource.allowed(new URL(url)))throw new AssertionError(url);
        for(String url:new String[]{"http://github.com/Falafelrollo/OpenReader-Remote/releases/latest/download/update.json","https://github.com/other/project/releases/test","https://github.com.evil.example/a","https://user@release-assets.githubusercontent.com/a","https://objects.githubusercontent.com:444/a","https://release-assets.githubusercontent.com/a#fragment"})
            if(GitHubUpdateSource.allowed(new URL(url)))throw new AssertionError(url);
        for(String v:new String[]{"../2.18","2.18/other","2.18?x","v2.18"}){
            try{GitHubUpdateSource.apkUrl(v);throw new AssertionError(v);}catch(IOException expected){}
        }
        System.out.println("GitHub update URL tests passed");
    }
}
