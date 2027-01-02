package de.rollo.openreaderremote;

import java.util.Map;
import java.util.TreeMap;

/** Bounded, ordered cache of canonical sentence ordinals. */
final class ReaderTextWindow {
    static final int REPLACE=0,EARLIER=-1,LATER=1,MAX_ROWS=400,EDGE=10;
    static boolean smallInitialPage(int direction,boolean rsvp){return direction==REPLACE&&!rsvp;}
    static int edge(int firstVisible,int visibleCount,int size,int firstOrdinal,int lastOrdinal,int total,int direction){
        if(size<=0||firstVisible<0||firstVisible>=size||visibleCount<=0)return REPLACE;
        boolean earlier=firstOrdinal>0&&firstVisible<=EDGE;
        boolean later=lastOrdinal<total-1&&Math.min(size-1,firstVisible+visibleCount-1)>=size-1-EDGE;
        if(earlier&&later)return direction<0?EARLIER:LATER;
        return earlier?EARLIER:later?LATER:REPLACE;
    }
    static int request(int direction,int edge,int total){
        if(total<=0||edge<0||edge>=total)return -1;
        if(direction==EARLIER)return edge==0?-1:Math.max(0,edge-60);
        if(direction==LATER)return edge==total-1?-1:Math.min(total-1,edge+16);
        return edge;
    }
    static boolean extendsEdge(Map<Integer,String> incoming,int direction,int edge){
        for(int ordinal:incoming.keySet())if(direction==EARLIER?ordinal<edge:direction==LATER?ordinal>edge:true)return true;
        return false;
    }
    static TreeMap<Integer,String> merge(Map<Integer,String> old,Map<Integer,String> incoming,int direction,int protectedFirst,int protectedLast){
        TreeMap<Integer,String> rows=new TreeMap<>();
        if(direction!=REPLACE)rows.putAll(old);
        rows.putAll(incoming);
        // Prefer evicting the side opposite the new page, but never evict a
        // visible sentence solely to make room for a distant background page.
        while(rows.size()>MAX_ROWS){
            boolean firstSafe=rows.firstKey()<protectedFirst,lastSafe=rows.lastKey()>protectedLast;
            if(direction==EARLIER){
                if(lastSafe)rows.pollLastEntry();else if(firstSafe)rows.pollFirstEntry();else rows.pollLastEntry();
            }else{
                if(firstSafe)rows.pollFirstEntry();else if(lastSafe)rows.pollLastEntry();else rows.pollFirstEntry();
            }
        }
        return rows;
    }
    static boolean visible(int index,int first,int count){return index>=0&&first>=0&&index>=first&&index<first+count;}
}
