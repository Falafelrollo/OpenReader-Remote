package de.rollo.openreaderremote;

import java.util.List;
import java.util.function.IntPredicate;

/** A real reading checkpoint must not be replaced by an arbitrary cached sentence. */
final class OfflineResume {
    static int choose(int saved,int firstChapter,int count,List<Integer> cached,IntPredicate valid){
        if(ChapterStart.valid(saved,count))return saved; // including an unsaved gap
        if(ChapterStart.valid(firstChapter,count)&&valid.test(firstChapter))return firstChapter;
        int first=-1,after=-1;
        if(cached!=null)for(Integer n:cached){
            if(n==null||!ChapterStart.valid(n,count))continue;
            boolean betterFirst=first<0||n<first,betterAfter=n>=firstChapter&&(after<0||n<after);
            if((betterFirst||betterAfter)&&valid.test(n)){
                if(betterFirst)first=n;
                if(betterAfter)after=n;
            }
        }
        if(after>=0)return after;
        if(first>=0)return first;
        return ChapterStart.valid(firstChapter,count)?firstChapter:0;
    }
}
