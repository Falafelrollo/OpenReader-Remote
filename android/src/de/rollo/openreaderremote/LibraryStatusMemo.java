package de.rollo.openreaderremote;

import java.util.LinkedHashMap;
import java.util.Map;

/** Last verified UI summary, separate from the disk/checksum source of truth. */
final class LibraryStatusMemo {
    private static final int MAX=15000;
    private long sequence,cleared;
    private final Map<String,Long> revisions=new LinkedHashMap<>();
    private final Map<String,Long> mutations=new LinkedHashMap<>();
    private static final class Timed {
        final LibraryDownloadStatus value;final long checked;
        Timed(LibraryDownloadStatus value,long checked){this.value=value;this.checked=checked;}
    }
    private final Map<String,Timed> entries=new LinkedHashMap<String,Timed>(64,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Timed> e){return size()>MAX;}
    };
    private static String key(String host,String location,String doc){return host+"\n"+location+"\n"+doc;}
    synchronized long revision(String host,String location,String doc){return Math.max(cleared,revisions.getOrDefault(key(host,location,doc),0L));}
    synchronized long mutation(String host,String location,String doc){return Math.max(revision(host,location,doc),mutations.getOrDefault(key(host,location,doc),0L));}
    synchronized LibraryDownloadStatus get(String host,String location,String doc){Timed t=entries.get(key(host,location,doc));return t==null?null:t.value;}
    synchronized boolean due(String host,String location,String doc,long now){
        Timed t=entries.get(key(host,location,doc));return t==null||now<t.checked||now-t.checked>=LibraryStatusIndex.MAX_AGE_MS;
    }
    synchronized boolean put(String host,String location,String doc,long scannedAt,LibraryDownloadStatus value){
        return put(host,location,doc,scannedAt,value,System.currentTimeMillis());
    }
    synchronized boolean put(String host,String location,String doc,long scannedAt,LibraryDownloadStatus value,long verified){
        if(revision(host,location,doc)!=scannedAt||value==null)return false;
        entries.put(key(host,location,doc),new Timed(value,verified));return true;
    }
    synchronized void modified(String host,String location,String doc){
        if(mutations.size()>=2*MAX&&!mutations.containsKey(key(host,location,doc)))clear();
        mutations.put(key(host,location,doc),++sequence);
    }
    synchronized void invalidate(String host,String location,String doc){
        if(revisions.size()>=2*MAX&&!revisions.containsKey(key(host,location,doc)))clear();
        String key=key(host,location,doc);revisions.put(key,++sequence);mutations.remove(key);entries.remove(key);
    }
    synchronized void clear(){cleared=++sequence;entries.clear();revisions.clear();mutations.clear();}
}
