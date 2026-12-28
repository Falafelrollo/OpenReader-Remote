package de.rollo.openreaderremote;
import java.util.Arrays;
import java.util.Collections;
public class WordTimingTest{
    private static int n;
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);n++;}
    public static void main(String[] args){
        String sentence="Hello, world.";
        WordTiming.Span a=new WordTiming.Span(0,6,75,425),b=new WordTiming.Span(7,13,475,925);
        WordTiming t=WordTiming.create(3,WordTiming.digest(sentence),Arrays.asList(a,b));
        yes(t!=null&&t.matches(sentence),"exact sentence and spans");
        yes(!t.matches("Hello, different world."),"different text must not highlight");
        yes(t.at(0)==null&&t.at(74)==null&&t.at(75)==a&&t.at(424)==a,"first word starts and ends");
        yes(t.at(425)==null&&t.at(474)==null&&t.at(475)==b&&t.at(924)==b&&t.at(925)==null,"word gap and last boundary");
        // Media time is already speed-adjusted by MediaPlayer. No speed multiplier belongs here.
        for(float speed:new float[]{.5f,.8f,1f,1.4f,2f,3f})yes(t.at(Math.round((500f/speed)*speed))==b,"same media position at "+speed+"x");
        yes(t.at(100)==a&&t.at(600)==b&&t.at(100)==a,"seek backward/pause uses actual decoder position");
        yes(WordTiming.create(3,WordTiming.digest(sentence),Arrays.asList(b,a))==null,"unsorted timings rejected");
        yes(WordTiming.create(3,"bad",Arrays.asList(a,b))==null,"invalid text digest");
        yes(WordTiming.create(3,WordTiming.digest(sentence),Collections.emptyList())==null,"missing timing fallback");
        WordTiming invalid=WordTiming.create(3,WordTiming.digest(sentence),Collections.singletonList(new WordTiming.Span(0,99,10,20)));
        yes(invalid!=null&&!invalid.matches(sentence),"out-of-bounds offset rejected");
        String astral="A\ud83d\ude00";
        WordTiming split=WordTiming.create(3,WordTiming.digest(astral),Collections.singletonList(new WordTiming.Span(1,2,10,20)));
        yes(split!=null&&!split.matches(astral),"UTF-16 surrogate split rejected");
        WordTiming whole=WordTiming.create(3,WordTiming.digest(astral),Collections.singletonList(new WordTiming.Span(1,3,10,20)));
        yes(whole!=null&&whole.matches(astral),"complete UTF-16 span accepted");
        WordTiming.Marker marker=new WordTiming.Marker();
        yes(marker.resolve(3,sentence,new WordTiming.Frame(t,a))==a,"matching preview first word");
        yes(marker.resolve(3,sentence,new WordTiming.Frame(t,b))==b,"matching preview moves to next word");
        yes(marker.resolve(3,sentence,new WordTiming.Frame(t,null))==null,"gap clears preview");
        yes(marker.resolve(4,sentence,new WordTiming.Frame(t,a))==null,"same text but wrong ordinal");
        yes(marker.resolve(3,"Wrong sentence",new WordTiming.Frame(t,a))==null,"mismatched preview text");
        yes(marker.resolve(3,sentence,new WordTiming.Frame(t,b))==b,"valid text restored");
        yes(marker.resolve(3,sentence,null)==null,"no active frame clears preview");
        System.out.println(n+" word timing checks passed");
    }
}
