package de.rollo.openreaderremote;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
final class PhoneApi {
    final String base,key;
    PhoneApi(String base,String key)throws Exception {
        URI u=new URI(base);if(!"https".equals(u.getScheme())||u.getHost()==null||!u.getHost().toLowerCase(Locale.ROOT).endsWith(".ts.net")||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||(u.getPath()!=null&&!u.getPath().isEmpty()&&!u.getPath().equals("/"))||(u.getPort()!=-1&&u.getPort()!=443)||key==null||!key.matches("[A-Za-z0-9_-]{32,128}"))throw new IOException("Set your private connection first");
        this.base=base.replaceAll("/+$","");this.key=key;
    }
    JSONObject get(String path)throws Exception{return req(path,null);}
    JSONObject updateInfo()throws Exception{return req("/v1/update",null,12000);}
    JSONObject post(String path,JSONObject body)throws Exception{return req(path,body);}
    JSONObject textWindow(String documentId,int ordinal)throws Exception{return req("/v1/phone/text",data("documentId",documentId,"ordinal",ordinal),5000);}
    JSONObject heartbeat(JSONObject body)throws Exception{return req("/v1/phone/segment-tick",body,12000);}
    JSONObject req(String path,JSONObject body)throws Exception{return req(path,body,75000);}
    private JSONObject req(String path,JSONObject body,int timeout)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(timeout);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","application/json");
        if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] b=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(b.length);try(OutputStream out=c.getOutputStream()){out.write(b);}}
        try{int status=c.getResponseCode();InputStream input=status>=400?c.getErrorStream():c.getInputStream();if(input==null)throw new IOException("Server HTTP "+status);ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=input){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>8_000_000)throw new IOException("Response too large");}} JSONObject j=new JSONObject(out.toString("UTF-8"));if(status!=200){Object e=j.opt("error");throw new IOException(e instanceof JSONObject?((JSONObject)e).optString("message","Server HTTP "+status):j.optString("error","Server HTTP "+status));}return j;}finally{c.disconnect();}
    }
    byte[] segment(String token,int ordinal)throws Exception{
        if(!token.matches("[A-Za-z0-9_-]{32}")||ordinal<0)throw new IOException("Invalid segment");
        HttpURLConnection c=(HttpURLConnection)new URL(base+"/v1/phone/segment/"+token+"/"+ordinal).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(40000);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","audio/mpeg");
        try{
            int status=c.getResponseCode();if(status!=200)throw new IOException("Audio segment unavailable (HTTP "+status+")");
            if(c.getContentType()==null||!c.getContentType().startsWith("audio/mpeg"))throw new IOException("Unexpected audio response");
            ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>3200000)throw new IOException("Audio segment too large");}}
            byte[] data=out.toByteArray();if(data.length<4)throw new IOException("Empty audio segment");return data;
        }finally{c.disconnect();}
    }
    static JSONObject data(Object... pairs)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<pairs.length;i+=2)j.put((String)pairs[i],pairs[i+1]);return j;}
    Map<String,String> headers(){return Collections.singletonMap("Authorization","Bearer "+key);}
}