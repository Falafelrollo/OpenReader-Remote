package de.rollo.openreaderremote;

import java.util.ArrayList;

/** Protect the active decoder, lookahead and still-running segment reads.
 * Publishing the window is memory-only: never wait for disk on playback's
 * main thread. The final replace check runs under PhoneCache's existing
 * monitor; a newly requested cache read cannot overtake that replacement.
 * Old buffered decoders own immutable bytes and their matching timing. */
final class PlaybackRefreshGuard {
    static final PlaybackRefreshGuard INSTANCE=new PlaybackRefreshGuard();
    private static final class Selection {
        final String host,location,doc,scope; final int first,last;
        Selection(String h,String l,String d,String s,int f,int e){host=h;location=l;doc=d;scope=s;first=f;last=e;}
        boolean includes(String h,String l,String d,String s,int n){
            return host.equals(h)&&location.equals(l)&&doc.equals(d)
                &&(scope.isEmpty()||scope.equals(s))&&n>=first&&n<=last;
        }
    }
    /** The paused decoder survives parked connection cleanup but owns its
     * own immutable bytes. After the short resume window, refresh may
     * update disk without waiting indefinitely for a silent reader. */
    static boolean held(boolean active,boolean pausedDecoder,boolean parked){return active||pausedDecoder&&!parked;}
    private volatile Selection window;
    private final ArrayList<Selection> loading=new ArrayList<>();
    void window(String host,String location,String doc,String scope,int cursor,boolean held){
        window=held?new Selection(host,location,doc,scope,cursor,(int)Math.min(Integer.MAX_VALUE,(long)cursor+SegmentLookahead.AHEAD)):null;
    }
    /** A canceled loader may still finish a cache write: keep its lease
     * until the actual worker has exited, not just until Future.cancel. */
    final class Lease implements AutoCloseable {
        private final Selection selection;
        Lease(Selection s){selection=s;}
        @Override public void close(){synchronized(PlaybackRefreshGuard.this){loading.remove(selection);}}
    }
    synchronized Lease load(String host,String location,String doc,String scope,int ordinal){
        Selection s=new Selection(host,location,doc,scope,ordinal,ordinal);
        loading.add(s);return new Lease(s);
    }
    synchronized boolean blocked(String h,String l,String d,String s,int n){
        Selection current=window;
        if(current!=null&&current.includes(h,l,d,s,n))return true;
        for(Selection load:loading)if(load.includes(h,l,d,s,n))return true;
        return false;
    }
}
