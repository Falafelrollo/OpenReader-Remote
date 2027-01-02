package de.rollo.openreaderremote;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
final class PhoneApi {
    final String base,key,cacheHost;final PhoneCache cache;final boolean offline;private final android.content.Context context;private volatile boolean retired;
    void retire(){retired=true;}
    static final class NotSaved extends IOException {NotSaved(){super("This sentence is not saved. Switch to online playback to stream it.");}}
    static final class HttpError extends IOException {
        final int status;final String code;
        HttpError(int status,String code,String message){super(message);this.status=status;this.code=code;}
        boolean isSessionActive(){return status==409&&"PHONE_SESSION_ACTIVE".equals(code);}
    }
    PhoneApi(android.content.Context context,String base,String key,boolean offline)throws Exception {
        URI u=new URI(base);if(!"https".equals(u.getScheme())||u.getHost()==null||!u.getHost().toLowerCase(Locale.ROOT).endsWith(".ts.net")||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||(u.getPath()!=null&&!u.getPath().isEmpty()&&!u.getPath().equals("/"))||(u.getPort()!=-1&&u.getPort()!=443)||key==null||!key.matches("[A-Za-z0-9_-]{32,128}"))throw new IOException("Set your private connection first");
        this.base=base.replaceAll("/+$","");this.key=key;this.offline=offline;this.context=context.getApplicationContext();cache=PhoneCache.get(context);cacheHost=ConnectionStore.cacheHost(context,this.base,key);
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
    private static boolean validLibraryText(Object value,int limit){
        if(!(value instanceof String))return false;
        String s=(String)value;if(s.isEmpty()||s.codePointCount(0,s.length())>limit)return false;
        for(int i=0;i<s.length();){int cp=s.codePointAt(i);i+=Character.charCount(cp);
            if(Character.isISOControl(cp)||Character.getType(cp)==Character.SURROGATE)return false;}
        return true;
    }
    private static LibraryPagination.Page<JSONObject> libraryPage(JSONObject page)throws Exception{
        JSONArray rows=page.optJSONArray("data");
        if(rows==null)throw new IOException("Unexpected PC library response");
        ArrayList<JSONObject> data=new ArrayList<>();
        for(int i=0;i<Math.min(rows.length(),200);i++){
            JSONObject row=rows.optJSONObject(i);
            if(row==null)continue;Object id=row.opt("id"),name=row.opt("name"),kind=row.opt("type");
            if(!(id instanceof String)||!((String)id).matches("[a-f0-9]{64}")||!validLibraryText(name,2048)||!validLibraryText(kind,64))continue;
            // Keep only the three public library fields even on older bridges.
            data.add(data("id",id,"name",name,"type",kind));
        }
        Object cursor=page.opt("nextCursor");
        String next=cursor instanceof String&&!((String)cursor).isEmpty()?(String)cursor:null;
        return new LibraryPagination.Page<>(data,page.optBoolean("more",false)||rows.length()>200||
            (cursor!=null&&cursor!=JSONObject.NULL&&!cursor.equals("")),next);
    }
    private static JSONObject collectedLibrary(LibraryPagination.Result<JSONObject> result)throws Exception{
        JSONArray data=new JSONArray();
        for(JSONObject item:result.data)data.put(item);
        return data("data",data,"more",result.more,"nextCursor",result.nextCursor==null?JSONObject.NULL:result.nextCursor);
    }
    static boolean connectionUnavailable(Exception e){
        return e instanceof HttpError?OfflineModePolicy.serverUnavailable(((HttpError)e).status):OfflineModePolicy.transportUnavailable(e);
    }
    static String playbackFailure(Exception e,boolean offline){
        if(!offline&&connectionUnavailable(e))return "PC connection unavailable. Open Saved Library to play downloaded audio.";
        return OfflineModePolicy.failure(e,offline);
    }
    private volatile long localRetryAt;
    private void noteUnavailable(){localRetryAt=android.os.SystemClock.elapsedRealtime()+15000;}
    private boolean recentlyUnavailable(){return android.os.SystemClock.elapsedRealtime()<localRetryAt;}
    void retryPc(){localRetryAt=0;}
    JSONObject phoneLibrary(String query)throws Exception{
        try{
            if(!libraryOffline()&&recentlyUnavailable())return savedLibrary(query);
            return query==null||query.isEmpty()?library():library(query);
        }catch(Exception e){if(!connectionUnavailable(e))throw e;noteUnavailable();return savedLibrary(query);}
    }
    private JSONObject savedLibrary(String query)throws Exception{
        JSONObject local=cache.library(cacheHost);
        if(query!=null&&!query.isEmpty())local=filterLibrary(local,query,false);
        return local.put("localFallback",true);
    }
    JSONObject preparePhone(String id)throws Exception{
        if(!offline&&recentlyUnavailable())try{return cache.prepare(cacheHost,id).put("localFallback",true).put("pcUnavailable",true);}catch(Exception ignored){}
        try{return post("/v1/phone/prepare",data("documentId",id));}
        catch(Exception e){
            if(!connectionUnavailable(e))throw e;noteUnavailable();
            return cache.prepare(cacheHost,id).put("localFallback",true).put("pcUnavailable",true);
        }
    }
    JSONObject phoneChapters(String id)throws Exception{
        if(!offline&&recentlyUnavailable())try{return cache.chapters(cacheHost,id);}catch(Exception ignored){}
        try{return get("/v1/chapters/"+id);}
        catch(Exception e){if(!connectionUnavailable(e))throw e;noteUnavailable();return cache.chapters(cacheHost,id);}
    }
    private boolean libraryOffline(){return retired||offline||cache.offline();}
    private JSONObject onlineLibraryRequest(String path,JSONObject body)throws Exception{
        if(libraryOffline())throw new IOException("Offline mode: reopen the saved library");
        return req(path,body,30000,5000);
    }
    JSONObject library()throws Exception{
        if(libraryOffline())return cache.library(cacheHost);
        JSONObject first=onlineLibraryRequest("/v1/books",null);
        LibraryPagination.Result<JSONObject> result=LibraryPagination.collect(libraryPage(first),
            cursor->libraryPage(onlineLibraryRequest("/v1/books/page",data("cursor",cursor))),row->row.optString("id",null),()->!libraryOffline());
        // If the user switched offline while a request was in flight, show
        // only locally saved books. Never start the next network page.
        return libraryOffline()?cache.library(cacheHost):collectedLibrary(result);
    }
    JSONObject library(String query)throws Exception{
        if(query==null||query.isEmpty())return library();
        if(query.codePointCount(0,query.length())>512)throw new IOException("Library search is too long");
        for(int i=0;i<query.length();){
            int cp=query.codePointAt(i);i+=Character.charCount(cp);
            if(Character.isISOControl(cp)||Character.getType(cp)==Character.SURROGATE)throw new IOException("Invalid library search");
        }
        if(libraryOffline())return filterLibrary(cache.library(cacheHost),query,false);
        JSONObject first;
        try{first=onlineLibraryRequest("/v1/books/page",data("q",query,"search","library"));}
        catch(HttpError e){
            if(e.status!=404&&e.status!=405)throw e;
            // A legacy bridge cannot search authors. Fall back to the bounded
            // titles already available from library(), and keep more=true to
            // avoid presenting that result as a complete upstream search.
            JSONObject available=library();return filterLibrary(available,query,!libraryOffline());
        }
        LibraryPagination.Result<JSONObject> result=LibraryPagination.collect(libraryPage(first),
            cursor->libraryPage(onlineLibraryRequest("/v1/books/page",data("cursor",cursor,"q",query,"search","library"))),row->row.optString("id",null),()->!libraryOffline());
        return libraryOffline()?filterLibrary(cache.library(cacheHost),query,false):collectedLibrary(result);
    }
    private static String searchText(String value){
        return java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);
    }
    private static JSONObject filterLibrary(JSONObject source,String query,boolean authorUnknown)throws Exception{
        JSONArray rows=source.optJSONArray("data");if(rows==null)throw new IOException("Unexpected library response");
        JSONArray filtered=new JSONArray();String[] words=searchText(query).trim().split("\\s+");
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;String name=searchText(row.optString("name",""));
            boolean match=true;for(String word:words)if(!name.contains(word)){match=false;break;}
            if(match)filtered.put(row);
        }
        return data("data",filtered,"more",source.optBoolean("more",false)||authorUnknown,"nextCursor",JSONObject.NULL);
    }
    void rememberBook(String id,String title,JSONObject result){
        if(!offline&&!retired&&!cache.offline())cache.remember(cacheHost,id,title,result);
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
    JSONObject bridgeHealth()throws Exception{
        JSONObject health=req("/v1/bridge/health",null,4000,4000);
        if(!retired&&health.optBoolean("ok"))ConnectionStore.rememberBridge(context,base,key,health.optString("bridgeId"));
        return health;
    }
    String probeBridgeIdentity()throws Exception{
        JSONObject health=req("/v1/bridge/health",null,4000,4000);String id=health.optString("bridgeId");
        if(!health.optBoolean("ok")||!StoredAudio.validScope(id))throw new IOException("PC bridge identity unavailable; update the PC bridge first.");
        return id;
    }
    JSONObject authorizationStatus()throws Exception{
        JSONObject status=req("/v1/bridge/authorization",null,4000,4000);
        if(!retired)ConnectionStore.rememberBridge(context,base,key,status.optString("bridgeId"));
        return status;
    }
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
        if(recentlyUnavailable())try{return cache.textWindow(cacheHost,documentId,ordinal);}catch(Exception ignored){}
        try{
            JSONObject r=req("/v1/phone/text",data("documentId",documentId,"ordinal",ordinal),5000);
            if(!retired&&!cache.offline())cache.rememberText(cacheHost,documentId,r);return r;
        }catch(Exception e){if(!connectionUnavailable(e))throw e;noteUnavailable();return cache.textWindow(cacheHost,documentId,ordinal);}
    }
    /** Read-along prefers a fully available local window for the exact
     * selected render, even when the app is in Online mode. A small initial
     * page gives first paint quickly; adjacent pages keep normal geometry. */
    JSONObject readAlongText(String id,String scope,int ordinal,int total,boolean initial)throws Exception{
        int before=initial?12:20,size=initial?40:100;
        boolean localOnly=offline||cache.offline();
        if(!localOnly&&StoredAudio.validScope(scope))try{
            JSONObject local=cache.textWindow(cacheHost,id,ordinal,before,size,false);
            if(SavedTextWindow.sameRender(id,scope,total,local.optString("documentId"),local.optString("renderScope"),local.optInt("count",-1))){
                SavedTextWindow.Range range=new SavedTextWindow.Range(ordinal,total,before,size);
                TreeMap<Integer,String> rows=new TreeMap<>();JSONArray data=local.optJSONArray("segments");
                if(data!=null)for(int i=0;i<Math.min(100,data.length());i++){
                    JSONObject row=data.getJSONObject(i);rows.put(row.getInt("ordinal"),row.getString("text"));
                }
                if(range.complete(rows))return local;
            }
        }catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception ignored){}
        // Preserve the existing actual PC response, including harmless voice-
        // only scope changes. All local outage and offline responses require
        // the exact selected render, not merely the same sentence count.
        return SavedTextWindow.fallback(localOnly||cache.offline(),recentlyUnavailable(),()->{
            JSONObject local=cache.textWindow(cacheHost,id,ordinal,before,size);
            SavedTextWindow.requireLocalRender(id,scope,total,local.optString("documentId"),local.optString("renderScope"),local.optInt("count",-1));
            return local;
        },()->{
            JSONObject remote=req("/v1/phone/text",data("documentId",id,"ordinal",ordinal),5000);
            if(!retired&&!cache.offline())cache.rememberText(cacheHost,id,remote);
            return remote;
        },PhoneApi::connectionUnavailable,this::noteUnavailable);
    }
    private volatile boolean desktopDemandUnsupported;
    void requestDesktopRecovery(){
        if(desktopDemandUnsupported||retired||offline||cache.offline())return;
        try{req("/v1/phone/desktop-demand",data("reason","download"),8000,3000);}
        catch(HttpError e){if(e.status==404||e.status==405)desktopDemandUnsupported=true;}
        catch(Exception ignored){} // The normal download retry owns progress.
    }
    JSONObject heartbeat(JSONObject body)throws Exception{return req("/v1/phone/segment-tick",body,12000);}
    void closeDownload(String token,boolean background)throws Exception{req(background?"/v1/phone/background-stop":"/v1/phone/stop",data("token",token),8000,4000);}
    JSONObject req(String path,JSONObject body)throws Exception{return req(path,body,75000);}
    private JSONObject req(String path,JSONObject body,int timeout)throws Exception{return req(path,body,timeout,10000);}
    private JSONObject req(String path,JSONObject body,int timeout,int connectTimeout)throws Exception{
        if(retired||offline||cache.offline())throw new IOException("Offline mode: PC connection disabled");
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
    void refreshPreviewPage(String id,PronunciationRefreshPlan plan)throws Exception{
        JSONObject body=data("documentId",voiceDocument(id),"offset",plan.offset);
        if(!plan.token.isEmpty())body.put("token",plan.token);
        JSONObject r=req("/v1/phone/refresh-preview",body,180000);
        JSONArray rows=r.getJSONArray("ordinals");ArrayList<Integer> values=new ArrayList<>();
        if(rows.length()>256)throw new IOException("Refresh preview too large");
        for(int i=0;i<rows.length();i++)values.add(rows.getInt(i));
        plan.add(r.getString("token"),r.getString("renderScope"),r.getString("revision"),r.getInt("count"),
            r.isNull("nextOffset")?-1:r.getInt("nextOffset"),values);
    }
    private JSONObject refreshResponse(String location,PronunciationRefreshPlan plan,int n,boolean includeAudio)throws Exception{
        if(!location.equals(cache.selectedLocation())||!plan.complete||n<0||n>=plan.count)throw new IOException("Refresh selection changed");
        JSONObject r=req("/v1/phone/refresh-segment",data("token",plan.token,"ordinal",n,"includeAudio",includeAudio),180000);
        if(!plan.scope.equals(r.optString("renderScope"))||!plan.revision.equals(r.optString("revision"))||n!=r.optInt("ordinal",-1))
            throw new IOException("The PC returned a different refresh selection");
        if(!StoredAudio.validScope(r.optString("audioHash"))||!StoredAudio.validScope(r.optString("textHash")))throw new IOException("Invalid correction checksum");
        return r;
    }
    /** Prepare only the PC overlay before a normal download. No phone record is changed. */
    void refreshOnPc(String location,PronunciationRefreshPlan plan,int n)throws Exception{
        refreshResponse(location,plan,n,false);
    }
    /** A removed phone book is still refreshed on the PC. Replace only local
     * audio already present in the selected render; never delete or fill gaps. */
    RefreshQueueJob.Render refreshSaved(String id,String location,PronunciationRefreshPlan plan,int n,java.util.function.BooleanSupplier proceed)throws Exception{
        if(!proceed.getAsBoolean())throw new java.util.concurrent.CancellationException("Refresh paused");
        if(PlaybackRefreshGuard.INSTANCE.blocked(cacheHost,location,id,plan.scope,n))return RefreshQueueJob.Render.DEFERRED;
        StoredAudio old=cache.read(cacheHost,id,plan.scope,n);
        JSONObject r=refreshResponse(location,plan,n,old!=null);
        if(!proceed.getAsBoolean())throw new java.util.concurrent.CancellationException("Refresh paused");
        if(old==null)return cache.finishMissingRefresh(cacheHost,id,location,plan.scope,n,proceed); // Avoid transferring an unsaved sentence.
        String encoded=r.getString("audio");
        if(encoded.length()>4266672)throw new IOException("Corrected audio too large");
        byte[] audio=java.util.Base64.getDecoder().decode(encoded);
        if(audio.length<4||audio.length>StoredAudio.MAX_AUDIO||!java.util.Arrays.equals(StoredAudio.hash(audio),hex(r.getString("audioHash"))))
            throw new IOException("Corrected audio failed its checksum");
        String textHash=r.getString("textHash");
        WordTiming timing=decodeWordTiming(r.getString("wordTiming"),n);
        if(timing==null||!timing.hash.equals(textHash))throw new IOException("Corrected word timings unavailable");
        if(!location.equals(cache.selectedLocation()))throw new IOException("Storage location changed");
        if(!WordTiming.digest(old.text).equals(textHash)||!timing.matches(old.text))throw new IOException("Saved sentence text changed");
        if(!proceed.getAsBoolean())throw new java.util.concurrent.CancellationException("Refresh paused");
        return cache.replaceRefresh(cacheHost,id,location,old,new StoredAudio(plan.scope,n,old.text,audio,timing),proceed);
    }
    private static byte[] hex(String value)throws IOException{
        if(!StoredAudio.validScope(value))throw new IOException("Invalid correction checksum");
        byte[] bytes=new byte[32];for(int i=0;i<bytes.length;i++)bytes[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);return bytes;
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
    AudioSegment segment(String token,int ordinal,String id,String scope)throws Exception{
        try(PlaybackRefreshGuard.Lease lease=PlaybackRefreshGuard.INSTANCE.load(cacheHost,cache.selectedLocation(),id,scope,ordinal)){
            return segment(token,ordinal,id,scope,false,false);
        }
    }
    AudioSegment downloadSegment(String token,int ordinal,String id,String scope)throws Exception{return segment(token,ordinal,id,scope,true,false);}
    AudioSegment backgroundSegment(String token,int ordinal,String id,String scope)throws Exception{return segment(token,ordinal,id,scope,true,true);}
    private AudioSegment segment(String token,int ordinal,String id,String scope,boolean explicit,boolean background)throws Exception{
        StoredAudio saved=cache.read(cacheHost,id,scope,ordinal);
        if(saved!=null)return new AudioSegment(saved.audio,saved.timing,true);
        if(retired||offline||cache.offline())throw new NotSaved();if(explicit&&!cache.canFetch(cacheHost,id,scope,ordinal))throw new IOException("Saved audio storage is full or unavailable.");
        if(!token.matches("[A-Za-z0-9_-]{32}")||ordinal<0)throw new IOException("Invalid segment");
        HttpURLConnection c=(HttpURLConnection)new URL(base+"/v1/phone/"+(background?"background-segment/":"segment/")+token+"/"+ordinal).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(background?120000:40000);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","audio/mpeg");c.setRequestProperty("X-OpenReader-Want-Word-Timing","1");if((explicit||cache.enabled())&&StoredAudio.validScope(scope))c.setRequestProperty("X-OpenReader-Want-Cache","1");
        try{
            int status=c.getResponseCode();if(status!=200)throw segmentError(c,status);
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
    private static HttpError segmentError(HttpURLConnection c,int status){
        String fallback="Audio segment unavailable (HTTP "+status+")";
        try(InputStream in=c.getErrorStream()){
            if(in==null)return new HttpError(status,"",fallback);
            ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] b=new byte[2048];int n;
            while((n=in.read(b))!=-1){if(data.size()+n>16384)return new HttpError(status,"",fallback);data.write(b,0,n);}
            JSONObject j=new JSONObject(data.toString("UTF-8"));Object e=j.opt("error");
            String code=e instanceof JSONObject?((JSONObject)e).optString("code",""):j.optString("code","");
            String message=e instanceof JSONObject?((JSONObject)e).optString("message",fallback):j.optString("error",fallback);
            return new HttpError(status,code,message);
        }catch(Exception e){return new HttpError(status,"",fallback);}
    }
    static JSONObject data(Object... pairs)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<pairs.length;i+=2)j.put((String)pairs[i],pairs[i+1]);return j;}
    Map<String,String> headers(){return Collections.singletonMap("Authorization","Bearer "+key);}
}
