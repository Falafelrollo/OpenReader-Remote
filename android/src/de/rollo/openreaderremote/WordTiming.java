package de.rollo.openreaderremote;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable character spans in exact segment media time (not wall-clock time). */
final class WordTiming {
    static final int MAX_WORDS=512,MAX_JSON=32768,MAX_HEADER=6000;
    static final class Span {
        final int first,end,startMs,endMs;
        Span(int first,int end,int startMs,int endMs){this.first=first;this.end=end;this.startMs=startMs;this.endMs=endMs;}
    }
    static final class Frame {
        final WordTiming timing;final Span span;
        Frame(WordTiming timing,Span span){this.timing=timing;this.span=span;}
    }
    /** Cache validation, not playback time. Reject stale or mismatched sentence frames. */
    static final class Marker {
        private WordTiming lastTiming;private String lastText;private boolean matched;
        Span resolve(int ordinal,String text,Frame frame){
            WordTiming timing=frame==null?null:frame.timing;
            if(timing!=lastTiming||!java.util.Objects.equals(text,lastText)){
                lastTiming=timing;lastText=text;matched=timing!=null&&timing.matches(text);
            }
            return matched&&timing!=null&&timing.ordinal==ordinal&&frame!=null?frame.span:null;
        }
    }
    final int ordinal;
    final String hash;
    final List<Span> spans;
    private WordTiming(int ordinal,String hash,List<Span> spans){this.ordinal=ordinal;this.hash=hash;this.spans=Collections.unmodifiableList(new ArrayList<>(spans));}
    static WordTiming create(int ordinal,String hash,List<Span> spans){
        if(ordinal<0||hash==null||!hash.matches("[a-f0-9]{64}")||spans==null||spans.isEmpty()||spans.size()>MAX_WORDS)return null;
        int previous=-1;
        for(Span span:spans){
            if(span==null||span.first<0||span.end<=span.first||span.end>200000||span.startMs<0||span.startMs<previous||span.endMs<=span.startMs||span.endMs>180100)return null;
            previous=span.startMs;
        }
        return new WordTiming(ordinal,hash,spans);
    }
    Span at(int mediaMs){
        if(mediaMs<0)return null;
        int lo=0,hi=spans.size()-1,index=-1;
        while(lo<=hi){int mid=(lo+hi)>>>1;if(spans.get(mid).startMs<=mediaMs){index=mid;lo=mid+1;}else hi=mid-1;}
        if(index<0)return null;Span span=spans.get(index);
        return mediaMs<span.endMs?span:null;
    }
    private static boolean splitsSurrogate(String text,int i){return i>0&&i<text.length()&&Character.isHighSurrogate(text.charAt(i-1))&&Character.isLowSurrogate(text.charAt(i));}
    boolean matches(String text){
        if(text==null||!hash.equals(digest(text)))return false;
        for(Span span:spans)if(span.end>text.length()||splitsSurrogate(text,span.first)||splitsSurrogate(text,span.end))return false;
        return true;
    }
    static String digest(String text){
        try{
            byte[] data=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));char[] hex="0123456789abcdef".toCharArray(),out=new char[data.length*2];
            for(int i=0;i<data.length;i++){out[i*2]=hex[(data[i]>>>4)&15];out[i*2+1]=hex[data[i]&15];}return new String(out);
        }catch(Exception e){return "";}
    }
}
