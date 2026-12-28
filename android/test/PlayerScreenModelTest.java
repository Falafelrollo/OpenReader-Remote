package de.rollo.openreaderremote;
import java.util.*;
public class PlayerScreenModelTest {
    private static int n;
    private static void yes(boolean value){if(!value)throw new AssertionError("Check "+n);++n;}
    public static void main(String[] args){
        PlayerScreenModel.BookTitle a=PlayerScreenModel.title("Example - Part 004 (0301-0400).epub");
        yes(a.title.equals("Example"));yes(a.subtitle.startsWith("Part 004"));yes(a.subtitle.contains("\u00b7"));yes(a.subtitle.endsWith("Chapters 301-400"));
        yes(PlayerScreenModel.title("Ordinary.EPUB").title.equals("Ordinary"));yes(PlayerScreenModel.title("A Book").title.equals("A Book"));yes(PlayerScreenModel.title("").title.equals("No book selected"));
        yes(PlayerScreenModel.progress(49,100)==5000);yes(PlayerScreenModel.progress(99,100)==10000);yes(PlayerScreenModel.progress(-1,100)==0);yes(PlayerScreenModel.progress(Integer.MAX_VALUE,100)==10000);yes(PlayerScreenModel.progress(0,0)==0);
        PlayerScreenModel.Preview p=new PlayerScreenModel.Preview();p.reset("a",12);Map<Integer,String> map=new TreeMap<>();map.put(1,"One");map.put(2,"Two");map.put(12,"out of range");
        p.replace("a",12,map);yes("One".equals(p.get(1)));yes(p.get(12)==null);yes(p.get(3)==null);
        p.reset("b",12);p.replace("a",12,map);yes(p.get(1)==null);p.replace("b",11,map);yes(p.get(1)==null);p.replace("b",12,map);yes("Two".equals(p.get(2)));
        yes(PlayerScreenModel.currentBook(new String[]{"a","b","c"},"b")==1);yes(PlayerScreenModel.currentBook(new String[]{"a","b","c"},"c")==2);yes(PlayerScreenModel.currentBook(new String[]{"a","b","c"},"x")==-1);yes(PlayerScreenModel.currentBook(new String[]{"","b"},"")==-1);yes(PlayerScreenModel.currentBook(new String[]{null,"b"},"b")==1);yes(PlayerScreenModel.currentBook(null,"b")==-1);
        // Current-book selection relies on stable IDs, not matching filenames or list order.
        yes(PlayerScreenModel.currentBook(new String[]{"c","b","a"},"a")==2);
        for(float density:new float[]{1f,1.5f,2f,3f})for(float height:new float[]{58,64})for(float font:new float[]{12,15,20,25}){
            float h=height*density,icon=24*density,gap=5*density,text=font*density;
            float top=PlayerScreenModel.iconGroupTop(h,icon,gap,text);
            yes(Math.abs(top-(h-(top+icon+gap+text)))<0.001f);
        }
        yes(PlayerScreenModel.iconGroupTop(10,24,5,15)==0);
        yes(PlayerScreenModel.previewLines(false,320)==4);
        yes(PlayerScreenModel.previewLines(false,800)==4);
        yes(PlayerScreenModel.previewLines(true,320)==2);
        yes(PlayerScreenModel.previewLines(true,399)==2);
        yes(PlayerScreenModel.previewLines(true,400)==3);
        System.out.println(n+" player presentation and cache checks passed");
    }
}
