package de.rollo.openreaderremote;

import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/** A real reading checkpoint must not be replaced by an arbitrary cached sentence. */
final class OfflineResume {
    static int choose(int saved,int firstChapter,int count,List<Integer> cached,IntPredicate valid){
        return chooseLazy(saved,firstChapter,count,()->cached,valid);
    }
    static int normalStart(int saved,int firstChapter,int count){
        return ChapterStart.valid(saved,count)?saved:ChapterStart.valid(firstChapter,count)?firstChapter:0;
    }
    static boolean canStartExact(int requested,int count,IntPredicate valid){
        return ChapterStart.valid(requested,count)&&valid.test(requested);
    }
    static int chooseLazy(int saved,int firstChapter,int count,Supplier<List<Integer>> cached,IntPredicate valid){
        if(ChapterStart.valid(saved,count))return saved; // including an unsaved gap
        if(canStartExact(firstChapter,count,valid))return firstChapter;
        int first=-1,after=-1;
        List<Integer> candidates=cached==null?null:cached.get();
        if(candidates!=null)for(Integer n:candidates){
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
