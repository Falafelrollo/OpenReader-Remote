package de.rollo.openreaderremote;
import java.util.Arrays;
import java.util.List;
public class RsvpCursorTest {
    static int checks;
    static void yes(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    public static void main(String[] args){
        String text="The lantern lit the garden.";
        List<RsvpCursor.Word> words=RsvpCursor.words(text);
        yes(words.size()==5,"five whitespace-separated words");
        yes(words.get(1).first==4&&words.get(4).text.equals("garden."),"punctuation and character offsets");
        for(int i=0;i<words.size();i++){
            RsvpCursor c=RsvpCursor.atWord(20,text,words.get(i));
            yes(c.ordinal==20&&c.index(text,words)==i,"save and reopen at actual word");
        }
        RsvpCursor middle=RsvpCursor.atWord(20,text,words.get(2));
        yes(middle.index("Changed text.",RsvpCursor.words("Changed text."))==0,"changed sentence replays");
        yes(RsvpCursor.sentence(20).index(text,words)==0,"audio restarts at same sentence");
        WordTiming timing=WordTiming.create(20,WordTiming.digest(text),Arrays.asList(new WordTiming.Span(4,11,100,250)));
        yes(RsvpCursor.fromAudio(20,new WordTiming.Frame(timing,timing.at(180))).index(text,words)==1,"actual audio word becomes silent cursor");
        yes(RsvpCursor.fromAudio(21,new WordTiming.Frame(timing,timing.at(180))).hash.isEmpty(),"wrong ordinal rejected");
        yes(RsvpCursor.fromAudio(20,null).index(text,words)==0,"unavailable timing safely replays sentence");
        yes(RsvpCursor.words("   ").isEmpty(),"empty text");
        String unicode="A\u00a0\ud83d\ude00\tword";List<RsvpCursor.Word> u=RsvpCursor.words(unicode);
        yes(u.size()==3&&u.get(1).first==2&&u.get(1).end==4,"unicode whitespace and UTF16");
        int[] spaces={9,10,11,12,13,32,0x85,0xa0,0x1680,0x2000,0x2001,0x2002,0x2003,0x2004,0x2005,0x2006,0x2007,0x2008,0x2009,0x200a,0x2028,0x2029,0x202f,0x205f,0x3000};
        for(int cp:spaces){
            String sample="a"+new String(Character.toChars(cp))+"b";
            List<RsvpCursor.Word> split=RsvpCursor.words(sample);
            yes(split.size()==2&&split.get(1).first==sample.length()-1&&split.get(1).text.equals("b"),"Unicode separator "+cp);
        }
        yes(RsvpCursor.words("a\u200bb").size()==1,"zero width space is not Unicode White_Space");
        yes(RsvpCursor.focus("\ud83d\ude00")==0,"surrogate safe focus");
        yes(RsvpCursor.focus("word")==1,"recognition point");
        yes(RsvpCursor.speed(1)==150&&RsvpCursor.speed(9999)==1200&&RsvpCursor.speed(419)==425,"WPM normalization");
        yes(RsvpCursor.adjustSpeed(450,1)==475&&RsvpCursor.adjustSpeed(450,-1)==425,"25 WPM buttons");
        yes(RsvpCursor.adjustSpeed(150,-1)==150&&RsvpCursor.adjustSpeed(1200,1)==1200,"WPM button limits");
        yes(RsvpCursor.adjustSpeed(450,0)==450,"no direction leaves speed alone");
        yes(RsvpCursor.delay(150)==400&&RsvpCursor.delay(1200)==50&&RsvpCursor.delay(600)==100,"speed timer");
        System.out.println(checks+" RSVP cursor and timing checks passed");
    }
}
