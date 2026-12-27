package de.rollo.openreaderremote;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

// Choose a default only for a book without a saved phone position.
// Explicit chapter metadata wins over front matter and volume headings.
final class ChapterStart {
    static final class Entry {
        final String title; final int ordinal;
        Entry(String title,int ordinal){this.title=title;this.ordinal=ordinal;}
    }
    private static final Pattern CHAPTER=Pattern.compile("^(?:chapter|chap\\.?|ch\\.|kapitel|cap[ií]tulo|chapitre)(?:\\s|[:.\\-–—]|[0-9]|$)",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    private static final Pattern EAST_ASIAN=Pattern.compile("^第[0-9一二三四五六七八九十百千零〇两兩]+[章話话回節节]");
    private static final Pattern FRONT=Pattern.compile("^(?:intro(?:duction)?(?:\\s+page)?|cover(?:\\s+page)?|title(?:\\s+page)?|copyright(?:\\s+page)?|dedication|table of contents|contents|foreword|preface|prologue|acknowledge?ments?|illustrations?|imprint)(?:\\s*[:.\\-–—]|$)",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    private static final Pattern VOLUME=Pattern.compile("^(?:volume|vol\\.?|part|book|band|teil|tome)(?:\\s+|[:.\\-–—]|$)",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    static boolean valid(int ordinal,int count){return count>0&&ordinal>=0&&ordinal<count;}
    static int choose(int pc,int saved,int count,List<Entry> entries){
        int fallback=valid(pc,count)?pc:0;
        if(valid(saved,count))return saved;
        int firstChapter=-1,firstAfterFront=-1,firstValid=-1;
        boolean leadingFront=false;
        if(entries!=null){
            // Ordinals, not API list order, identify the actual book sequence.
            for(Entry e:entries){
                if(e==null||!valid(e.ordinal,count)||e.title==null||e.title.trim().isEmpty())continue;
                if(firstValid<0||e.ordinal<firstValid)firstValid=e.ordinal;
                String t=e.title.trim();
                if(CHAPTER.matcher(t).find()||EAST_ASIAN.matcher(t).find())
                    if(firstChapter<0||e.ordinal<firstChapter)firstChapter=e.ordinal;
            }
            if(firstValid>=0){
                for(Entry e:entries)if(e!=null&&e.ordinal==firstValid&&e.title!=null&&FRONT.matcher(e.title.trim()).find())leadingFront=true;
                if(leadingFront){
                    for(Entry e:entries){
                        if(e==null||!valid(e.ordinal,count)||e.ordinal<=firstValid||e.title==null)continue;
                        String t=e.title.trim();
                        if(t.isEmpty()||FRONT.matcher(t).find()||VOLUME.matcher(t).find())continue;
                        if(firstAfterFront<0||e.ordinal<firstAfterFront)firstAfterFront=e.ordinal;
                    }
                }
            }
        }
        int chapter=firstChapter>=0?firstChapter:firstAfterFront;
        return chapter>=0&&fallback<chapter?chapter:fallback;
    }
}
