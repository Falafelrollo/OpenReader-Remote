package de.rollo.openreaderremote;

import android.content.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** App-private persistent storage, not Android's evictable cache directory. */
final class PhoneCache {
    static final long MB=1024L*1024L;
    static final String PREFS="saved_audio", LIMIT="limit_mb", OFFLINE="offline", ENABLED="enabled";
    private static PhoneCache instance;
    private File root;private String rootId="";private final Context context;private final File internal;private final SharedPreferences prefs;
    static final class Location {
        final String id,label;final File root;
        Location(String id,String label,File root){this.id=id;this.label=label;this.root=root;}
    }
    private long used=-1;private final StoredCoverage coverage=new StoredCoverage();private final SavedReadFiles.TextMemo textMemo=new SavedReadFiles.TextMemo();
    private final LibraryStatusMemo libraryMemo=new LibraryStatusMemo();
    private final LibraryStatusIndex libraryIndex;
    // All durable-index writes and invalidations are serialized by PhoneCache.
    private void invalidateLibrary(String host,String location,String id){
        libraryMemo.invalidate(host,location,id);libraryIndex.invalidate(host,location,id);
    }
    private void modifiedLibrary(String host,String location,String id){
        libraryMemo.modified(host,location,id);libraryIndex.invalidate(host,location,id);
    }
    private PhoneCache(Context context){this.context=context;internal=new File(context.getFilesDir(),"saved_audio_v1");prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);libraryIndex=new LibraryStatusIndex(new File(context.getFilesDir(),"library_index_v1"));}
    synchronized ArrayList<Location> locations(){
        ArrayList<Location> out=new ArrayList<>();out.add(new Location("internal","Internal storage",internal));
        try{
            File[] dirs=context.getExternalFilesDirs(null);int index=0;
            if(dirs!=null)for(File dir:dirs){
                if(dir==null||!android.os.Environment.isExternalStorageRemovable(dir)||!android.os.Environment.MEDIA_MOUNTED.equals(android.os.Environment.getExternalStorageState(dir)))continue;
                File folder=new File(dir,"saved_audio_v1");
                out.add(new Location(WordTiming.digest(dir.getAbsolutePath()),"SD card"+(++index>1?" "+index:""),folder));
            }
        }catch(Exception ignored){}
        return out;
    }
    synchronized String selectedLocation(){return prefs.getString("location","internal");}
    synchronized boolean selectLocation(String id){
        for(Location l:locations())if(l.id.equals(id)){if(!id.equals(selectedLocation()))libraryMemo.clear();prefs.edit().putString("location",id).apply();root=l.root;rootId=id;used=-1;return true;}return false;
    }
    synchronized String locationLabel(){
        String id=selectedLocation();for(Location l:locations())if(l.id.equals(id))return l.label;return "SD card unavailable";
    }
    private synchronized File activeRoot(){
        String id=selectedLocation();
        if(id.equals("internal")){if(!internal.equals(root)){root=internal;used=-1;}rootId=id;return root;}
        if(root!=null&&rootId.equals(id))try{
            if(android.os.Environment.MEDIA_MOUNTED.equals(android.os.Environment.getExternalStorageState(root.getParentFile())))return root;
        }catch(Exception ignored){}
        for(Location l:locations())if(l.id.equals(id)){root=l.root;rootId=id;used=-1;return root;}
        if(root!=null)libraryMemo.clear();root=null;rootId=id;used=-1;return null;
    }
    synchronized long freeBytes(){File folder=activeRoot();return folder==null?0:Math.max(0,folder.getParentFile().getUsableSpace()-32*MB);}
    synchronized boolean canFetch(String host,String id,String render,int ordinal){
        if(remaining()>=4096)return true;
        // A damaged record can be atomically replaced even at the storage
        // limit, if the replacement fits its existing allocation and disk.
        try{return freeBytes()>=4096&&audio(host,id,render,ordinal).isFile()&&audio(host,id,render,ordinal).length()>0;}
        catch(Exception ignored){return false;}
    }
    synchronized long remaining(){return Math.max(0,Math.min(freeBytes(),limit()*MB-usage()));}
    static synchronized PhoneCache get(Context c){if(instance==null)instance=new PhoneCache(c.getApplicationContext());return instance;}
    boolean enabled(){return prefs.getBoolean(ENABLED,true);}
    boolean autoWhole(){return prefs.getBoolean("auto_whole",false);}
    void autoWhole(boolean value){prefs.edit().putBoolean("auto_whole",value).apply();}
    boolean complete(String host,String id,String render,int start,int end){
        try{
            final File folder;final String location;
            synchronized(this){location=selectedLocation();folder=scope(host,id,render);}
            boolean marked=new File(folder,"complete-"+start+"-"+end).isFile();
            boolean complete=coverage.complete(folder,render,start,end);
            if(marked&&!complete)synchronized(this){invalidateLibrary(host,location,id);}
            return complete;
        }catch(Exception e){return false;}
    }
    synchronized void markComplete(String host,String id,String render,int start,int end){
        try{write(new File(scope(host,id,render),"complete-"+start+"-"+end),new byte[]{1},true);}catch(Exception ignored){}
    }
    boolean offline(){return prefs.getBoolean(OFFLINE,false);}
    boolean offline(boolean value){return prefs.edit().putBoolean(OFFLINE,value).commit()&&offline()==value;}
    int limit(){return Math.max(256,Math.min(131072,prefs.getInt(LIMIT,1024)));}
    void limit(int mb){prefs.edit().putInt(LIMIT,mb).apply();}
    void enabled(boolean value){prefs.edit().putBoolean(ENABLED,value).apply();}
    private File book(String host,String id){if(!StoredAudio.validScope(host)||!StoredAudio.validScope(id))throw new IllegalArgumentException("Invalid book");File folder=activeRoot();if(folder==null)throw new IllegalStateException("Selected storage unavailable");return new File(new File(folder,host),id);}
    private File scope(String host,String id,String render){if(!StoredAudio.validScope(render))throw new IllegalArgumentException("Invalid render");return new File(book(host,id),render);}
    private File audio(String host,String id,String render,int n){return new File(scope(host,id,render),n+".ora");}
    private File window(String host,String id,String render,int n){return new File(scope(host,id,render),"text-"+n+".json");}
    private File metadata(String host,String id){return new File(book(host,id),"book.json");}
    private static long size(File dir){if(java.nio.file.Files.isSymbolicLink(dir.toPath()))return 0;if(dir.isFile())return dir.length();long sum=0;File[] children=dir.listFiles();if(children!=null)for(File f:children)sum+=size(f);return sum;}
    synchronized long usage(){File folder=activeRoot();if(folder==null)return 0;if(used<0)used=size(folder);return used;}
    private boolean writeRenderMetadata(String host,String id,String render,File f,byte[] bytes,boolean budget){
        String location=selectedLocation();LibraryStatusIndex.Entry previous=libraryIndex.read(host,location,id);
        LibraryStatusIndex.Stamp before=previous!=null&&previous.scope.equals(render)?LibraryStatusIndex.Stamp.capture(f.getParentFile()):null;
        boolean verified=previous!=null&&previous.matches(render,previous.total,before);
        boolean ok=write(f,bytes,budget);
        if(ok&&verified){
            LibraryStatusIndex.Stamp after=LibraryStatusIndex.Stamp.capture(f.getParentFile());
            if(after!=null)libraryIndex.write(host,location,id,new LibraryStatusIndex.Entry(render,previous.saved,previous.total,after,previous.checkedAt));
        }
        return ok;
    }
    private boolean write(File f,byte[] bytes,boolean checkBudget){
        try{
            long before=f.isFile()?f.length():0,additional=Math.max(0,bytes.length-before);
            if(activeRoot()==null||checkBudget&&(usage()+additional>limit()*MB||freeBytes()<bytes.length))return false;
            StoredAudio.atomic(f,bytes);if(used>=0)used+=bytes.length-before;return true;
        }catch(Exception e){return false;}
    }
    private JSONObject json(File f)throws Exception{return new JSONObject(new String(StoredAudio.read(f,8000000),StandardCharsets.UTF_8));}
    synchronized JSONObject info(String host,String id)throws Exception{return readInfo(metadata(host,id),id);}
    private JSONObject readInfo(File meta,String id)throws Exception{
        if(!StoredAudio.validScope(id))throw new IOException("Invalid book");JSONObject j;
        try{j=json(meta);}catch(Exception e){throw new IOException("No saved information for this book. Choose a saved book from Library.");}
        if(!id.equals(j.getString("documentId"))||!StoredAudio.validScope(j.getString("renderScope"))||j.getInt("count")<=0)throw new IOException("No saved book");
        return j;
    }
    synchronized void remember(String host,String id,String title,JSONObject result){remember(host,id,title,result,false);}
    synchronized boolean remember(String host,String id,String title,JSONObject result,boolean explicit){
        String render=result.optString("renderScope","");int count=result.optInt("count",0);
        if(!explicit&&!enabled()||!StoredAudio.validScope(render)||count<=0)return false;
        try{
            JSONObject j=new JSONObject();j.put("documentId",id).put("name",title).put("renderScope",render).put("count",count).put("voice",result.optString("voice","")).put("ordinal",Math.max(0,result.optInt("ordinal",0)));
            byte[] bytes=j.toString().getBytes(StandardCharsets.UTF_8);
            String oldRender="";int oldCount=0;
            try{JSONObject before=info(host,id);oldRender=before.optString("renderScope");oldCount=before.optInt("count");}catch(Exception ignored){}
            boolean ok=write(metadata(host,id),bytes,true);
            if(ok){
                if(!render.equals(oldRender)||count!=oldCount)invalidateLibrary(host,selectedLocation(),id);
                writeRenderMetadata(host,id,render,new File(scope(host,id,render),"render.json"),bytes,true);
            }
            return ok;
        }catch(Exception ignored){return false;}
    }
    private String positionKey(String host,String id,String render){return "pos_"+WordTiming.digest(host+"\n"+id+"\n"+render);}
    private String finishedKey(String host,String id,String render){return "finished_"+WordTiming.digest(host+"\n"+id+"\n"+render);}
    boolean finished(String host,String id,String render){return StoredAudio.validScope(render)&&prefs.getBoolean(finishedKey(host,id,render),false);}
    void finished(String host,String id,String render,boolean value){if(StoredAudio.validScope(render)&&finished(host,id,render)!=value){SharedPreferences.Editor e=prefs.edit();if(value)e.putBoolean(finishedKey(host,id,render),true);else e.remove(finishedKey(host,id,render));e.commit();}}
    void savePosition(String host,String id,String render,int n){if(StoredAudio.validScope(render)&&n>=0)prefs.edit().putInt(positionKey(host,id,render),n).apply();}
    int position(String host,String id,String render,int count){int n=StoredAudio.validScope(render)?prefs.getInt(positionKey(host,id,render),-1):-1;return n>=0&&n<count?n:-1;}
    JSONObject prepare(String host,String id)throws Exception{return prepare(host,id,true);}
    /** Metadata and intended position only. Never scan a render to open a book in Online mode. */
    JSONObject prepareLocalStart(String host,String id)throws Exception{return prepare(host,id,false);}
    private JSONObject prepare(String host,String id,boolean allowSavedFallback)throws Exception{
        final JSONObject j;final File folder;
        synchronized(this){j=info(host,id);folder=scope(host,id,j.getString("renderScope"));}
        final String render=j.getString("renderScope");int count=j.getInt("count"),saved=position(host,id,render,count);
        ArrayList<ChapterStart.Entry> entries=new ArrayList<>();
        if(!ChapterStart.valid(saved,count))try{
            JSONArray rows=json(new File(folder,"chapters.json")).optJSONArray("data");
            if(rows!=null)for(int k=0;k<rows.length();k++){JSONObject x=rows.optJSONObject(k);if(x!=null)entries.add(new ChapterStart.Entry(x.optString("title",""),x.optInt("startOrdinal",-1)));}
        }catch(Exception ignored){}
        int chapter=ChapterStart.choose(0,-1,count,entries);
        int start=allowSavedFallback?OfflineResume.chooseLazy(saved,chapter,count,()->StoredCoverage.ordinals(folder,count),
            n->coverage.valid(new File(folder,n+".ora"),render,n,false)):OfflineResume.normalStart(saved,chapter,count);
        // Distinguish a default for a fresh book from an actual saved checkpoint.
        j.put("phoneResume",saved<0?JSONObject.NULL:saved).put("offlineStart",start).put("finished",finished(host,id,render));
        // Hint only for avoiding an automatic redundant whole-book download.
        // Never authorizes playback or an explicit repair.
        j.put("wholeSavedHint",new File(folder,"complete-0-"+count).isFile());
        return j;
    }
    boolean exactSavedSentence(String host,String id,String render,int count,int ordinal){
        final File record;final String location;
        try{
            synchronized(this){location=selectedLocation();record=audio(host,id,render,ordinal);}
            return OfflineResume.canStartExact(ordinal,count,n->coverage.valid(record,render,n,true))&&location.equals(selectedLocation());
        }catch(Exception e){return false;}
    }
    synchronized StoredAudio read(String host,String id,String render,int n){
        if(!StoredAudio.validScope(render)||n<0)return null;
        try{File f=audio(host,id,render,n);
            try{StoredAudio value=StoredAudio.decode(StoredAudio.read(f,StoredAudio.MAX_AUDIO+StoredAudio.MAX_TEXT+20000),render,n);textMemo.remember(f,render,n,value.text);return value;}
            catch(Exception corrupt){
                coverage.forget(f);textMemo.forget(f);LibraryDownloadStatus last=libraryMemo.get(host,selectedLocation(),id);
                // Ordinary missing future segments do not invalidate verified
                // partial coverage; damaged records and a missing record in a
                // previously complete render do.
                boolean expected=last!=null&&last.stored()&&render.equals(last.scope);
                if(!expected&&last==null){
                    LibraryStatusIndex.Entry disk=libraryIndex.read(host,selectedLocation(),id);
                    expected=disk!=null&&disk.saved==disk.total&&render.equals(disk.scope)&&n<disk.total;
                }
                if(f.isFile()||expected)invalidateLibrary(host,selectedLocation(),id);
                return null;
            }
        }catch(Exception unavailable){return null;}
    }
    synchronized boolean save(String host,String id,StoredAudio record){return save(host,id,record,false);}
    synchronized boolean save(String host,String id,StoredAudio record,boolean explicit){
        if(!explicit&&!enabled())return false;
        try{File f=audio(host,id,record.scope,record.ordinal);modifiedLibrary(host,selectedLocation(),id);boolean ok=write(f,record.encode(),true);
            if(ok){coverage.written(f,record.scope,record.ordinal);textMemo.remember(f,record.scope,record.ordinal,record.text);}return ok;
        }catch(Exception e){return false;}
    }
    /** Only replace the same previously validated local record. Cancellation,
     * storage/voice change, failed checksum or a write failure leaves it intact. */
    synchronized RefreshQueueJob.Render finishMissingRefresh(String host,String id,String location,String scope,int ordinal,java.util.function.BooleanSupplier proceed)throws IOException{
        if(!proceed.getAsBoolean())throw new java.util.concurrent.CancellationException("Refresh paused");
        if(!location.equals(selectedLocation()))throw new IOException("Storage location changed");
        // A live loader may add a new saved record while the PC renders.
        // Never count that clip as done before checking the local record again.
        return PlaybackRefreshGuard.INSTANCE.blocked(host,location,id,scope,ordinal)||read(host,id,scope,ordinal)!=null
            ?RefreshQueueJob.Render.DEFERRED:RefreshQueueJob.Render.PC_ONLY;
    }
    synchronized RefreshQueueJob.Render replaceRefresh(String host,String id,String location,StoredAudio old,StoredAudio replacement,java.util.function.BooleanSupplier proceed)throws IOException{
        if(!proceed.getAsBoolean())throw new java.util.concurrent.CancellationException("Refresh paused");
        if(!location.equals(selectedLocation())||old==null||replacement==null||!old.scope.equals(replacement.scope)||
            old.ordinal!=replacement.ordinal||!old.text.equals(replacement.text)||replacement.timing==null)
            throw new IOException("Could not replace the saved sentence. Original kept.");
        if(PlaybackRefreshGuard.INSTANCE.blocked(host,location,id,old.scope,old.ordinal))return RefreshQueueJob.Render.DEFERRED;
        StoredAudio current=read(host,id,old.scope,old.ordinal);
        if(current==null||!java.util.Arrays.equals(current.encode(),old.encode()))
            throw new IOException("Could not replace the saved sentence. Original kept.");
        if(java.util.Arrays.equals(current.encode(),replacement.encode()))return RefreshQueueJob.Render.PHONE;
        if(!proceed.getAsBoolean())throw new java.util.concurrent.CancellationException("Refresh paused");
        // While this monitor is held, any newly requested playback reads
        // wait for the complete atomic record. Buffered/active clips are
        // deferred; their already-decoded audio and timing remain matched.
        if(PlaybackRefreshGuard.INSTANCE.blocked(host,location,id,old.scope,old.ordinal))return RefreshQueueJob.Render.DEFERRED;
        if(!save(host,id,replacement,true))throw new IOException("Could not replace the saved sentence. Original kept.");
        return RefreshQueueJob.Render.PHONE;
    }
    synchronized void invalidate(String host,String id,String render,int n){
        if(!StoredAudio.validScope(render))return;try{File f=audio(host,id,render,n);invalidateLibrary(host,selectedLocation(),id);long len=f.length();if(f.delete()&&used>=0)used=Math.max(0,used-len);coverage.forget(f);textMemo.forget(f);}catch(Exception ignored){}
    }
    synchronized void rememberText(String host,String id,JSONObject response){
        if(!enabled()||!id.equals(response.optString("documentId")))return;
        String render=response.optString("renderScope");JSONArray rows=response.optJSONArray("segments");int total=response.optInt("count");
        if(!StoredAudio.validScope(render)||rows==null||rows.length()>100)return;
        try{
            int lo=total,hi=-1;JSONArray clean=new JSONArray();
            for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;int n=row.optInt("ordinal",-1);String text=row.optString("text","");
                if(n<0||n>=total||text.isEmpty()||text.getBytes(StandardCharsets.UTF_8).length>StoredAudio.MAX_TEXT)continue;
                lo=Math.min(lo,n);hi=Math.max(hi,n);clean.put(row);
            }
            if(hi<lo||hi-lo>=100)return;
            File f=window(host,id,render,lo);byte[] bytes=new JSONObject().put("segments",clean).toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length<=8000000&&!f.exists())writeRenderMetadata(host,id,render,f,bytes,true);
        }catch(Exception ignored){}
    }
    JSONObject textWindow(String host,String id,int n)throws Exception{return textWindow(host,id,n,20,100);}
    JSONObject textWindow(String host,String id,int n,int before,int size)throws Exception{return textWindow(host,id,n,before,size,true);}
    JSONObject textWindow(String host,String id,int n,int before,int size,boolean includeTextPages)throws Exception{
        final JSONObject j;final File folder;final String location,render;
        synchronized(this){location=selectedLocation();j=info(host,id);render=j.getString("renderScope");folder=scope(host,id,render);}
        int count=j.getInt("count");
        final SavedTextWindow.Range range;
        try{range=new SavedTextWindow.Range(n,count,before,size);}catch(IllegalArgumentException unavailable){throw new IOException("Sentence unavailable offline");}
        TreeMap<Integer,String> found=SavedTextWindow.read(range,k->includeTextPages?textMemo.header(new File(folder,k+".ora"),render,k):textMemo.text(new File(folder,k+".ora"),render,k),includeTextPages?k->{
            File f=new File(folder,"text-"+k+".json");if(!f.isFile())return null;
            TreeMap<Integer,String> page=new TreeMap<>();
            try{
                JSONArray rows=json(f).getJSONArray("segments");
                for(int i=0;i<Math.min(100,rows.length());i++){JSONObject row=rows.getJSONObject(i);int index=row.getInt("ordinal");
                    if(range.contains(index))page.put(index,row.getString("text"));}
            }catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception ignored){}
            return page;
        }:null,includeTextPages?k->textMemo.text(new File(folder,k+".ora"),render,k):null);
        JSONArray rows=new JSONArray();
        for(Map.Entry<Integer,String> row:found.entrySet())rows.put(new JSONObject().put("ordinal",row.getKey()).put("text",row.getValue()));
        if(!location.equals(selectedLocation()))throw new IOException("Storage location changed");
        return new JSONObject().put("documentId",id).put("count",count).put("renderScope",render).put("segments",rows);
    }
    synchronized void rememberChapters(String host,String id,JSONObject result){rememberChapters(host,id,result,false);}
    synchronized boolean rememberChapters(String host,String id,JSONObject result,boolean explicit){
        if(!explicit&&!enabled())return false;
        try{String render=info(host,id).getString("renderScope");return writeRenderMetadata(host,id,render,new File(scope(host,id,render),"chapters.json"),result.toString().getBytes(StandardCharsets.UTF_8),true);}catch(Exception ignored){return false;}
    }
    synchronized JSONObject chapters(String host,String id)throws Exception{return json(new File(scope(host,id,info(host,id).getString("renderScope")),"chapters.json"));}
    LibraryDownloadStatus cachedLibraryStatus(String host,String id,String location){
        // No file scan on opening the dialog. A null result is "checking",
        // whereas EMPTY is a verified book with no saved render.
        if(!location.equals(selectedLocation()))return null;
        return libraryMemo.due(host,location,id,System.currentTimeMillis())?null:libraryMemo.get(host,location,id);
    }
    boolean libraryStatusDue(String host,String id,String location,long now){return libraryMemo.due(host,location,id,now);}
    /** Warm inexpensive persisted summaries off the UI thread, but cap the
        pre-open budget so even a library of thousands opens promptly. */
    void warmLibraryStatus(String host,JSONArray books){
        if(books==null)return;long until=System.nanoTime()+180_000_000L;
        for(int i=0;i<books.length()&&System.nanoTime()<until;i++){
            if(Thread.currentThread().isInterrupted())return;
            JSONObject row=books.optJSONObject(i);if(row==null)continue;String id=row.optString("id");
            if(StoredAudio.validScope(id))libraryStatus(host,id,false);
        }
    }
    LibraryDownloadStatus libraryStatus(String host,String id){return libraryStatus(host,id,true,()->false);}
    LibraryDownloadStatus libraryStatus(String host,String id,java.util.function.BooleanSupplier cancelled){return libraryStatus(host,id,true,cancelled);}
    private LibraryDownloadStatus summary(String host,String id,String render,int count,int saved,String voice){
        return new LibraryDownloadStatus(saved,count,voice,render,position(host,id,render,count),finished(host,id,render));
    }
    private LibraryDownloadStatus libraryStatus(String host,String id,boolean allowScan){return libraryStatus(host,id,allowScan,()->false);}
    private LibraryDownloadStatus libraryStatus(String host,String id,boolean allowScan,java.util.function.BooleanSupplier cancelled){
        if(cancelled.getAsBoolean())return null;
        final String location=selectedLocation(),render,voice;final int total;final File folder;
        final LibraryStatusIndex.Stamp before;final long revision,mutation;
        synchronized(this){
            if(!location.equals(selectedLocation())||activeRoot()==null)return null;
            revision=libraryMemo.revision(host,location,id);mutation=libraryMemo.mutation(host,location,id);
            try{
                JSONObject j=info(host,id);render=j.getString("renderScope");total=j.getInt("count");voice=j.optString("voice","");folder=scope(host,id,render);
            }catch(Exception e){
                libraryIndex.invalidate(host,location,id);libraryMemo.put(host,location,id,revision,LibraryDownloadStatus.EMPTY);return LibraryDownloadStatus.EMPTY;
            }
            before=LibraryStatusIndex.Stamp.capture(folder);
            LibraryStatusIndex.Entry cached=libraryIndex.read(host,location,id);
            if(cached!=null&&cached.matches(render,total,before)){
                LibraryDownloadStatus value=summary(host,id,render,total,cached.saved,voice);
                libraryMemo.put(host,location,id,revision,value,cached.checkedAt);return value;
            }
            if(before==null){
                libraryIndex.invalidate(host,location,id);
                if(!folder.exists()){
                    LibraryDownloadStatus value=summary(host,id,render,total,0,voice);
                    libraryMemo.put(host,location,id,revision,value);return value;
                }
                return null;
            }
            if(!allowScan)return null;
        }
        // Only a missing or changed index needs a record scan. Hash validation
        // runs outside the playback/cache write lock, as before.
        int saved=coverage.count(folder,render,total,cancelled);
        if(saved<0||cancelled.getAsBoolean())return null;
        synchronized(this){
            if(cancelled.getAsBoolean())return null;
            if(!location.equals(selectedLocation())||activeRoot()==null)return null;
            if(libraryMemo.revision(host,location,id)!=revision)return libraryMemo.get(host,location,id);
            LibraryStatusIndex.Stamp after=LibraryStatusIndex.Stamp.capture(folder);
            boolean changed=libraryMemo.mutation(host,location,id)!=mutation;
            if(after==null||(!changed&&!before.same(after)))return null; // external change during scan
            LibraryDownloadStatus value=summary(host,id,render,total,saved,voice);
            if(!changed&&before.same(after))libraryIndex.write(host,location,id,new LibraryStatusIndex.Entry(render,saved,total,after));
            // An ongoing download may add verified records while counting;
            // this provisional result is usable for live UI only, never persisted.
            return libraryMemo.put(host,location,id,revision,value)?value:libraryMemo.get(host,location,id);
        }
    }
    JSONObject library(String host)throws Exception{
        final File folderRoot;final String location;
        synchronized(this){folderRoot=activeRoot();location=selectedLocation();}
        if(folderRoot==null||!StoredAudio.validScope(host))throw new IOException("Selected storage unavailable");
        JSONArray rows=new JSONArray();File[] books=new File(folderRoot,host).listFiles();
        if(books!=null)for(File book:books){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            try{
                JSONObject j=readInfo(new File(book,"book.json"),book.getName());File folder=new File(book,j.getString("renderScope"));
                if(SavedReadFiles.hasAudio(folder,j.getInt("count")))rows.put(new JSONObject().put("id",book.getName()).put("name",j.getString("name")));
            }catch(Exception ignored){}
        }
        if(!location.equals(selectedLocation()))throw new IOException("Storage location changed");
        return new JSONObject().put("data",rows);
    }
    static final class RenderStorage {
        final String render,voice;final long bytes;final boolean current;
        RenderStorage(String render,String voice,long bytes,boolean current){this.render=render;this.voice=voice;this.bytes=bytes;this.current=current;}
    }
    ArrayList<RenderStorage> renderStorage(String host,String id)throws Exception{
        final File bookFolder;final JSONObject latest;
        synchronized(this){bookFolder=book(host,id);JSONObject j;try{j=info(host,id);}catch(Exception e){j=new JSONObject();}latest=j;}
        ArrayList<RenderStorage> result=new ArrayList<>();File[] folders=bookFolder.listFiles();
        if(folders!=null)for(File f:folders){
            String render=f.getName();if(!StoredAudio.validScope(render)||!f.isDirectory()||java.nio.file.Files.isSymbolicLink(f.toPath()))continue;
            boolean current=render.equals(latest.optString("renderScope"));String voice=current?latest.optString("voice",""):"";
            if(voice.isEmpty())try{JSONObject j=json(new File(f,"render.json"));if(render.equals(j.optString("renderScope"))&&id.equals(j.optString("documentId")))voice=j.optString("voice","");}catch(Exception ignored){}
            result.add(new RenderStorage(render,voice,size(f),current));
        }
        result.sort((a,b)->a.current!=b.current?(a.current?-1:1):Long.compare(b.bytes,a.bytes));return result;
    }
    boolean deleteRender(String host,String id,String render,String expectedLocation){
        final File selected;
        synchronized(this){if(!expectedLocation.equals(selectedLocation()))return false;selected=activeRoot();invalidateLibrary(host,expectedLocation,id);}
        // Use the exact confirmed volume and render; do not hold the shared
        // playback lock during a potentially large directory removal.
        boolean ok=RenderStorageFiles.removeRender(selected,host,id,render);
        synchronized(this){used=-1;coverage.clear();textMemo.clear();invalidateLibrary(host,expectedLocation,id);}
        return ok;
    }
    // Clear only the private store, never books on the PC or other app files.
    synchronized boolean clear(){File folder=activeRoot();if(folder==null)return false;libraryMemo.clear();libraryIndex.clearLocation(selectedLocation());boolean ok=RenderStorageFiles.removeTree(folder);coverage.clear();textMemo.clear();libraryMemo.clear();used=size(folder);return ok;}
}
