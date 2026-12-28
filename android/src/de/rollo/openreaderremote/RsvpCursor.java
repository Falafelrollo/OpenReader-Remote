package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Word offsets refer to the unmodified reading-plan sentence. No text is stored in checkpoints. */
final class RsvpCursor {
    private static final Pattern WORD=Pattern.compile("\\S+",Pattern.UNICODE_CHARACTER_CLASS);
    static final int MIN_WPM=150,MAX_WPM=1200,STEP=25,DEFAULT_WPM=450;
    static final class Word {
        final String text;final int first,end;
        Word(String text,int first,int end){this.text=text;this.first=first;this.end=end;}
    }
    final int ordinal,offset;final String hash;
    RsvpCursor(int ordinal,int offset,String hash){this.ordinal=ordinal;this.offset=Math.max(0,offset);this.hash=hash==null?"":hash;}
    static RsvpCursor sentence(int ordinal){return new RsvpCursor(ordinal,0,"");}
    static int speed(int wpm){return Math.max(MIN_WPM,Math.min(MAX_WPM,Math.round(wpm/(float)STEP)*STEP));}
    static long delay(int wpm){return Math.round(60000.0/speed(wpm));}
    static List<Word> words(String sentence){
        List<Word> words=new ArrayList<>();if(sentence==null)return words;
        Matcher m=WORD.matcher(sentence);
        while(m.find())words.add(new Word(m.group(),m.start(),m.end()));
        return words;
    }
    int index(String text,List<Word> words){
        if(words.isEmpty())return -1;
        if(hash.isEmpty()||!hash.equals(WordTiming.digest(text)))return 0;
        for(int i=0;i<words.size();i++)if(words.get(i).end>offset)return i;
        // An invalid or changed checkpoint must replay, never silently skip the sentence.
        return 0;
    }
    static int focus(String word){
        int count=word.codePointCount(0,word.length());
        return word.offsetByCodePoints(0,Math.max(0,Math.min(count-1,(count-1)/3)));
    }
    static RsvpCursor atWord(int ordinal,String text,Word word){return new RsvpCursor(ordinal,word.first,WordTiming.digest(text));}
    static RsvpCursor fromAudio(int ordinal,WordTiming.Frame frame){
        if(frame==null||frame.timing==null||frame.timing.ordinal!=ordinal||frame.span==null)return sentence(ordinal);
        return new RsvpCursor(ordinal,frame.span.first,frame.timing.hash);
    }
}
