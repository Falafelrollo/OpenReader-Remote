package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** A single reviewed book/render; no duplicate, stale-page or out-of-range replacement. */
final class PronunciationRefreshPlan {
    static final String REVISION="kokoro-medial-apostrophes-v1";
    static final String REVISION_V2="kokoro-dialogue-no-v2";
    String token="",scope="",revision="";
    static boolean supported(String revision){return REVISION.equals(revision)||REVISION_V2.equals(revision);}
    int count=-1,offset=0;
    boolean complete;
    private final HashSet<Integer> seen=new HashSet<>();
    private final ArrayList<Integer> selected=new ArrayList<>();
    void add(String nextToken,String nextScope,String revision,int total,int nextOffset,List<Integer> page) {
        if(complete||!supported(revision)||nextToken==null||!nextToken.matches("[A-Za-z0-9_-]{32}")||
            !StoredAudio.validScope(nextScope)||total<=0||total>10_000_000||page==null||page.size()>256||
            (count>=0&&(count!=total||!token.equals(nextToken)||!scope.equals(nextScope)||!this.revision.equals(revision)))||
            (nextOffset!=-1&&(nextOffset<=offset||nextOffset>total)))throw new IllegalArgumentException("Invalid refresh preview");
        HashSet<Integer> local=new HashSet<>();
        for(Integer n:page)if(n==null||n<0||n>=total||seen.contains(n)||!local.add(n))
            throw new IllegalArgumentException("Invalid refresh sentence");
        token=nextToken;scope=nextScope;this.revision=revision;count=total;seen.addAll(page);selected.addAll(page);
        complete=nextOffset==-1;offset=complete?total:nextOffset;
    }
    List<Integer> ordinals(){if(!complete)throw new IllegalStateException("Refresh preview is incomplete");return new ArrayList<>(selected);}
}
