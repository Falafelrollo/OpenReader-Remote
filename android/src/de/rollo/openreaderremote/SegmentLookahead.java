package de.rollo.openreaderremote;
import java.util.TreeMap;

// Main-thread-only, bounded cache of whole numbered MP3 segments.
final class SegmentLookahead {
    static final int AHEAD=4;
    private final TreeMap<Integer,byte[]> data=new TreeMap<>();
    void offer(int cursor,int ordinal,byte[] bytes){if(ordinal>=cursor&&ordinal<=cursor+AHEAD)data.put(ordinal,bytes);}
    byte[] get(int ordinal){return data.get(ordinal);}
    void remove(int ordinal){data.remove(ordinal);}
    void prune(int cursor){data.headMap(cursor,false).clear();data.tailMap(cursor+AHEAD,false).clear();}
    void clear(){data.clear();}
    int size(){return data.size();}
    boolean canSeekForward(int cursor,int target,int readyOrdinal,int downloading,int preparing,int count){
        return target>cursor&&target<=cursor+AHEAD&&target<count
            &&(target==readyOrdinal||target==downloading||target==preparing||data.containsKey(target));
    }
    int nextMissing(int cursor,boolean hasCurrent,int readyOrdinal,int count){
        for(int n=cursor+(hasCurrent?1:0);n<count&&n<=cursor+AHEAD;n++){
            if(n!=readyOrdinal&&!data.containsKey(n))return n;
        }
        return -1;
    }
}
