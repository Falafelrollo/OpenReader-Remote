package de.rollo.openreaderremote;

/** OpenReader chapter endOrdinal is inclusive; downloads use exclusive end. */
final class DownloadRange {
    final int start,end;
    DownloadRange(int start,int end,int count){
        if(start<0||end<=start||end>count||end-start>1000000)throw new IllegalArgumentException("Invalid download range");
        this.start=start;this.end=end;
    }
    static DownloadRange chapter(int start,int inclusiveEnd,int count){
        if(inclusiveEnd<start||inclusiveEnd>=count)throw new IllegalArgumentException("Invalid chapter boundaries");
        return new DownloadRange(start,inclusiveEnd+1,count);
    }
    int total(){return end-start;}
    int percent(int completed){return (int)(100L*Math.max(0,Math.min(total(),completed))/total());}
}
