package de.rollo.openreaderremote;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Map;
import java.util.ArrayList;
import java.util.function.Predicate;
import java.util.TreeMap;

/** Bounded text-first reads for already downloaded sentences. */
final class SavedTextWindow {
    static final class Range {
        final int start,end;
        Range(int ordinal,int count,int before,int size){
            if(ordinal<0||ordinal>=count||before<0||size<=before||size>100)throw new IllegalArgumentException("Invalid text window");
            start=Math.max(0,ordinal-before);end=(int)Math.min((long)count,(long)start+size);
        }
        boolean contains(int n){return n>=start&&n<end;}
        boolean complete(Map<Integer,String> text){
            for(int n=start;n<end;n++)if(text.get(n)==null||text.get(n).isEmpty())return false;
            return true;
        }
    }
    static boolean sameRender(String id,String scope,int count,String savedId,String savedScope,int savedCount){
        return StoredAudio.validScope(scope)&&scope.equals(savedScope)&&id.equals(savedId)&&count==savedCount;
    }
    static void requireLocalRender(String id,String scope,int count,String savedId,String savedScope,int savedCount)throws IOException{
        if(!sameRender(id,scope,count,savedId,savedScope,savedCount))throw new IOException("Reading plan changed. Reopen the book.");
    }
    interface Fetch<T> { T get()throws Exception; }
    /** Keep network responses distinct from verified local fallbacks. A
     * known PC outage never licenses a different cached render. */
    static <T> T fallback(boolean offline,boolean recentOutage,Fetch<T> local,Fetch<T> remote,
                          Predicate<Exception> connectionUnavailable,Runnable noteUnavailable)throws Exception{
        if(offline)return local.get();
        if(recentOutage)try{return local.get();}
            catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception ignored){}
        try{return remote.get();}
        catch(Exception e){if(!connectionUnavailable.test(e))throw e;noteUnavailable.run();return local.get();}
    }
    interface Record { String text(int ordinal)throws IOException; }
    interface Page { Map<Integer,String> text(int ordinal)throws IOException; }
    private static void interrupted()throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    static TreeMap<Integer,String> read(Range range,Record record,Page page)throws InterruptedIOException{return read(range,record,page,null);}
    static TreeMap<Integer,String> read(Range range,Record record,Page page,Record legacy)throws InterruptedIOException{
        TreeMap<Integer,String> found=new TreeMap<>();
        ArrayList<Integer> legacyOrdinals=new ArrayList<>();
        // Complete downloaded books already contain validated text headers.
        // Do not probe a separate JSON file at every possible starting ordinal.
        for(int n=range.start;n<range.end;n++){
            interrupted();
            try{String value=record.text(n);if(value!=null&&!value.isEmpty())found.put(n,value);else if(value==null&&legacy!=null)legacyOrdinals.add(n);}
            catch(InterruptedIOException interrupted){throw interrupted;}
            catch(IOException ignored){}
            if(page==null&&!found.containsKey(n))return found; // local-first trial needs a complete recorded page
        }
        if(page==null||range.complete(found))return found;
        // A stored text-only page can fill a missing/damaged audio record.
        // Every page spans <=100 ordinals, so these searches remain bounded.
        for(int n=Math.max(0,range.start-99);n<range.end;n++){
            interrupted();
            try{
                Map<Integer,String> rows=page.text(n);
                if(rows==null)continue;
                for(Map.Entry<Integer,String> row:rows.entrySet())if(range.contains(row.getKey())&&row.getValue()!=null&&!row.getValue().isEmpty())
                    found.putIfAbsent(row.getKey(),row.getValue());
                if(range.complete(found))break;
            }catch(InterruptedIOException interrupted){throw interrupted;}
             catch(IOException ignored){}
        }
        // Legacy records lacked an independently checked text header.
        // If a cached JSON page filled the sentence, avoid hashing its
        // entire MP3. Only fully verify legacy records still needed.
        if(legacy!=null)for(int n:legacyOrdinals)if(!found.containsKey(n)){
            interrupted();
            try{String value=legacy.text(n);if(value!=null&&!value.isEmpty())found.put(n,value);}
            catch(InterruptedIOException interrupted){throw interrupted;}
            catch(IOException ignored){}
        }
        return found;
    }
}
