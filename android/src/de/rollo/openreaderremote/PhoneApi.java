package de.rollo.openreaderremote;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
final class PhoneApi {
    final String base,key,cacheHost;final PhoneCache cache;final boolean offline;
    static final class NotSaved extends IOException {NotSaved(){super("This sentence is not saved. Switch to online playback to stream it.");}}
    static final class HttpError extends IOException {
        final int status;final String code;
        HttpError(int status,String code,String message){super(message);this.status=status;this.code=code;}
        boolean isSessionActive(){return status==409&&"PHONE_SESSION_ACTIVE".equals(code);}
    }
    PhoneApi(android.content.Context context,String base,String key,boolean offline)throws Exception {
        URI u=new URI(base);if(!"https".equals(u.getScheme())||u.getHost()==null||!u.getHost().toLowerCase(Locale.ROOT).endsWith(".ts.net")||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||(u.getPath()!=null&&!u.getPath().isEmpty()&&!u.getPath().equals("/"))||(u.getPort()!=-1&&u.getPort()!=443)||key==null||!key.matches("[A-Za-z0-9_-]{32,128}"))throw new IOException("Set your private connection first");
        this.base=base.replaceAll("/+$","");this.key=key;this.offline=offline;cache=PhoneCache.get(context);cacheHost=PhoneCache.host(this.base,key);
    }
    JSONObject get(String path)throws Exception{
        if(offline){
            if(path.equals("/v1/books"))return cache.library(cacheHost);
            if(path.startsWith("/v1/chapters/"))return cache.chapters(cacheHost,voiceDocument(path.substring(13)));
            throw new IOException("Offline mode: connect to the PC to use this action");
        }
        JSONObject r=req(path,null);
        if(path.startsWith("/v1/chapters/"))cache.rememberChapters(cacheHost,voiceDocument(path.substring(13)),r);
        return r;
    }
    void rememberBook(String id,String title,JSONObject result){
        if(!offline)cache.remember(cacheHost,id,title,result);
    }
    int savedPosition(String id,String scope,int count){return cache.position(cacheHost,id,scope,count);}
    void savePosition(String id,String scope,int n){cache.savePosition(cacheHost,id,scope,n);}
    void invalidate(String id,String scope,int n){cache.invalidate(cacheHost,id,scope,n);}
    JSONObject voiceInfo(String documentId)throws Exception{return req("/v1/voice/"+voiceDocument(documentId),null,30000);}
    JSONObject changeVoice(String documentId,JSONObject selection)throws Exception{return req("/v1/voice/"+voiceDocument(documentId),selection,75000);}
    private static String voiceDocument(String documentId)throws IOException{
        if(documentId==null||!documentId.matches("[a-f0-9]{64}"))throw new IOException("Choose a book first");
        return documentId;
    }
    JSONObject bridgeUpdate(JSONObject command)throws Exception{return req("/v1/bridge/update",command,8000);}
    JSONObject bookmarks(String documentId)throws Exception{return req("/v1/bookmarks/"+voiceDocument(documentId),null,5000,4000);}
    JSONObject bridgeHealth()throws Exception{return req("/v1/bridge/health",null,4000,4000);}
    JSONObject authorizationStatus()throws Exception{return req("/v1/bridge/authorization",null,4000,4000);}
    static AuthorizationNotice authorizationNotice(JSONObject response){
        ArrayList<String> scopes=new ArrayList<>();JSONArray missing=response.optJSONArray("missingScopes");
        if(missing!=null)for(int i=0;i<Math.min(missing.length(),100);i++){
            Object scope=missing.opt(i);if(scope instanceof String)scopes.add((String)scope);
        }
        return new AuthorizationNotice(response.optString("status","unknown"),response.optBoolean("playbackAuthorized",false),scopes);
    }
    JSONObject updateInfo()throws Exception{return req("/v1/update",null,12000);}
    JSONObject post(String path,JSONObject body)throws Exception{
        if(path.equals("/v1/phone/text"))return textWindow(body.getString("documentId"),body.getInt("ordinal"));
        if(offline&&path.equals("/v1/phone/prepare"))return cache.prepare(cacheHost,body.getString("documentId"));
        return req(path,body);
    }
    JSONObject textWindow(String documentId,int ordinal)throws Exception{
        if(offline)return cache.textWindow(cacheHost,documentId,ordinal);
        JSONObject r=req("/v1/phone/text",data("documentId",documentId,"ordinal",ordinal),5000);
        cache.rememberText(cacheHost,documentId,r);return r;
    }
    JSONObject heartbeat(JSONObject body)throws Exception{return req("/v1/phone/segment-tick",body,12000);}
    JSONObject req(String path,JSONObject body)throws Exception{return req(path,body,75000);}
    private JSONObject req(String path,JSONObject body,int timeout)throws Exception{return req(path,body,timeout,10000);}
    private JSONObject req(String path,JSONObject body,int timeout,int connectTimeout)throws Exception{
        if(offline)throw new IOException("Offline mode: PC connection disabled");
        HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(connectTimeout);c.setReadTimeout(timeout);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","application/json");
        if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] b=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(b.length);try(OutputStream out=c.getOutputStream()){out.write(b);}}
        try{
            int status=c.getResponseCode();InputStream input=status>=400?c.getErrorStream():c.getInputStream();
            if(input==null)throw new HttpError(status,"","Server HTTP "+status);
            ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=input){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>8_000_000)throw new IOException("Response too large");}}
            JSONObject j;
            try{j=new JSONObject(out.toString("UTF-8"));}catch(JSONException bad){if(status!=200)throw new HttpError(status,"","Server HTTP "+status);throw new IOException("Unexpected PC response");}
            if(status!=200){
                Object e=j.opt("error");String code=e instanceof JSONObject?((JSONObject)e).optString("code",""):j.optString("code","");
                String message=e instanceof JSONObject?((JSONObject)e).optString("message","Server HTTP "+status):j.optString("error","Server HTTP "+status);
                throw new HttpError(status,code,message);
            }
            return j;
        }finally{c.disconnect();}
    }
    static final class AudioSegment {
        final byte[] audio;final WordTiming timing;final boolean stored;
        AudioSegment(byte[] audio,WordTiming timing,boolean stored){this.audio=audio;this.timing=timing;this.stored=stored;}
    }
    private static WordTiming decodeWordTiming(String header,int ordinal){
        if(header==null||header.isEmpty()||header.length()>WordTiming.MAX_HEADER)return null;
        try{
            byte[] compressed=java.util.Base64.getDecoder().decode(header);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(compressed))){byte[] b=new byte[2048];int n;while((n=in.read(b))!=-1){if(out.size()+n>WordTiming.MAX_JSON)return null;out.write(b,0,n);}}
            JSONObject j=new JSONObject(out.toString("UTF-8"));if(j.getInt("v")!=1||j.getInt("ordinal")!=ordinal)return null;
            JSONArray words=j.getJSONArray("words");if(words.length()>WordTiming.MAX_WORDS)return null;
            ArrayList<WordTiming.Span> spans=new ArrayList<>();
            for(int i=0;i<words.length();i++){JSONArray w=words.getJSONArray(i);if(w.length()!=4)return null;spans.add(new WordTiming.Span(w.getInt(0),w.getInt(1),w.getInt(2),w.getInt(3)));}
            return WordTiming.create(ordinal,j.getString("hash"),spans);
        }catch(Exception e){return null;} // missing/malformed timings must never block audio
    }
    private static String decodeSentence(String header){
        if(header==null||header.length()>2500)return null;
        try(InputStream in=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(java.util.Base64.getDecoder().decode(header)))){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[2048];int n;
            while((n=in.read(b))!=-1){if(out.size()+n>StoredAudio.MAX_TEXT)return null;out.write(b,0,n);}
            String text=out.toString("UTF-8");return text.isEmpty()?null:text;
        }catch(Exception e){return null;}
    }
    AudioSegment segment(String token,int ordinal,String id,String scope)throws Exception{return segment(token,ordinal,id,scope,false,false);}
    AudioSegment downloadSegment(String token,int ordinal,String id,String scope)throws Exception{return segment(token,ordinal,id,scope,true,false);}
    AudioSegment backgroundSegment(String token,int ordinal,String id,String scope)throws Exception{return segment(token,ordinal,id,scope,true,true);}
    private AudioSegment segment(String token,int ordinal,String id,String scope,boolean explicit,boolean background)throws Exception{
        StoredAudio saved=cache.read(cacheHost,id,scope,ordinal);
        if(saved!=null)return new AudioSegment(saved.audio,saved.timing,true);
        if(offline)throw new NotSaved();if(explicit&&!cache.canFetch(cacheHost,id,scope,ordinal))throw new IOException("Saved audio storage is full or unavailable.");
        if(!token.matches("[A-Za-z0-9_-]{32}")||ordinal<0)throw new IOException("Invalid segment");
        HttpURLConnection c=(HttpURLConnection)new URL(base+"/v1/phone/"+(background?"background-segment/":"segment/")+token+"/"+ordinal).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(background?120000:40000);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","audio/mpeg");c.setRequestProperty("X-OpenReader-Want-Word-Timing","1");if((explicit||cache.enabled())&&StoredAudio.validScope(scope))c.setRequestProperty("X-OpenReader-Want-Cache","1");
        try{
            int status=c.getResponseCode();if(status!=200)throw new HttpError(status,"","Audio segment unavailable (HTTP "+status+")");
            if(c.getContentType()==null||!c.getContentType().startsWith("audio/mpeg"))throw new IOException("Unexpected audio response");
            ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>3200000)throw new IOException("Audio segment too large");}}
            byte[] data=out.toByteArray();if(data.length<4)throw new IOException("Empty audio segment");WordTiming timing=decodeWordTiming(c.getHeaderField("X-OpenReader-Word-Timing"),ordinal);
            if((explicit||cache.enabled())&&StoredAudio.validScope(scope)&&scope.equals(c.getHeaderField("X-OpenReader-Render-Scope"))){
                String text=decodeSentence(c.getHeaderField("X-OpenReader-Sentence"));
                // Large sentences may exceed header limits; fetch the same verified render's text instead.
                if(text==null)try{
                    JSONObject window=textWindow(id,ordinal);JSONArray rows=window.optJSONArray("segments");
                    if(scope.equals(window.optString("renderScope"))&&rows!=null)for(int k=0;k<rows.length();k++){
                        JSONObject row=rows.optJSONObject(k);if(row!=null&&row.optInt("ordinal",-1)==ordinal){text=row.optString("text",null);break;}
                    }
                }catch(Exception ignored){}
                boolean savedNow=false;
                if(text!=null&&!text.isEmpty())try{
                    savedNow=cache.save(cacheHost,id,new StoredAudio(scope,ordinal,text,data,timing),explicit);
                }catch(Exception ignored){}
                if(explicit&&!savedNow)throw new IOException("Could not save this sentence. Check phone storage and retry.");
            }else if(explicit)throw new IOException("The PC returned a different render identity. Choose the download again.");
            return new AudioSegment(data,timing,false);
        }finally{c.disconnect();}
    }
    static JSONObject data(Object... pairs)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<pairs.length;i+=2)j.put((String)pairs[i],pairs[i+1]);return j;}
    Map<String,String> headers(){return Collections.singletonMap("Authorization","Bearer "+key);}
}