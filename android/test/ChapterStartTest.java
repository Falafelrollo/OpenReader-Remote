package de.rollo.openreaderremote;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
public class ChapterStartTest {
    private static ChapterStart.Entry e(String t,int n){return new ChapterStart.Entry(t,n);}
    private static void expect(int expected,int pc,int saved,int count,List<ChapterStart.Entry> chapters){
        int actual=ChapterStart.choose(pc,saved,count,chapters);
        if(expected!=actual)throw new AssertionError("Expected "+expected+" got "+actual);
    }
    public static void main(String[] args){
        List<ChapterStart.Entry> chapters=Arrays.asList(e("Intro Page",0),e("Volume 4",108),e("Chapter 302 – Opening",109),e("Chapter 303",187));
        expect(109,0,-1,1000,chapters);
        expect(109,30,-1,1000,chapters);
        expect(109,108,-1,1000,chapters);
        expect(150,150,-1,1000,chapters);
        expect(0,150,0,1000,chapters);
        expect(433,0,433,1000,chapters);
        expect(109,0,9999,1000,chapters);
        expect(109,0,-1,1000,Arrays.asList(e("Chapter 303",187),e("Chapter 302",109),e("Intro Page",0)));
        expect(12,0,-1,100,Arrays.asList(e("Introduction",0),e("Title Page",8),e("Volume 1",10),e("The storm",12)));
        expect(20,0,-1,100,Arrays.asList(e("Prologue",0),e("Kapitel 1",20)));
        expect(0,0,-1,100,Arrays.asList(e("First story",0),e("Second story",15)));
        expect(17,17,-1,100,Collections.emptyList());
        expect(0,0,-1,100,Arrays.asList(e("Chapter 1",100),e("Chapter 2",-1)));
        expect(9,0,-1,100,Arrays.asList(e("Intro",0),e("Chapter I",9)));
        expect(0,0,-1,100,Arrays.asList(e("Intro Page",0),e("Volume 1",5)));
        System.out.println("15 first chapter and resume cases passed");
    }
}
