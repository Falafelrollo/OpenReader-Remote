package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.List;

/** Word offsets refer to the unmodified reading-plan sentence. No text is stored in checkpoints. */
final class RsvpCursor {
    static final int MIN_WPM=150,MAX_WPM=1200,STEP=25,DEFAULT_WPM=450;
    static final class Word {
        final String text;final int first,end;
        Word(String text,int first,int end){this.text=text;this.first=first;this.end=end;}
    }
    final int ordinal,offset;final String hash;
    RsvpCursor(int ordinal,int offset,String hash){this.ordinal=ordinal;this.offset=Math.max(0,offset);this.hash=hash==null?"":hash;}
    static RsvpCursor sentence(int ordinal){return new RsvpCursor(ordinal,0,"");}
    static int speed(int wpm){return Math.max(MIN_WPM,Math.min(MAX_WPM,Math.round(wpm/(float)STEP)*STEP));}
    static int adjustSpeed(int wpm,int direction){return speed(speed(wpm)+Integer.signum(direction)*STEP);}
    static long delay(int wpm){return Math.round(60000.0/speed(wpm));}
    // Android rejects the desktop-Java Unicode regex flag. Walk code points
    // directly instead, retaining exact UTF-16 offsets and Unicode White_Space.
    private static boolean whitespace(int cp){
        return cp>=0x0009&&cp<=0x000D||cp==0x0020||cp==0x0085||cp==0x00A0||cp==0x1680
            ||cp>=0x2000&&cp<=0x200A||cp==0x2028||cp==0x2029||cp==0x202F||cp==0x205F||cp==0x3000;
    }
    static List<Word> words(String sentence){
        List<Word> words=new ArrayList<>();if(sentence==null)return words;
        int start=-1;
        for(int i=0;i<sentence.length();){
            int cp=sentence.codePointAt(i);
            if(whitespace(cp)){
                if(start>=0){words.add(new Word(sentence.substring(start,i),start,i));start=-1;}
            }else if(start<0)start=i;
            i+=Character.charCount(cp);
        }
        if(start>=0)words.add(new Word(sentence.substring(start),start,sentence.length()));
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
