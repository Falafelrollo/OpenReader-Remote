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
        yes(PlayerScreenModel.previewHeight(4,24,22,0)==94);
        yes(PlayerScreenModel.previewHeight(2,24,22,4)==50);
        yes(PlayerScreenModel.followPreview(0,80,240,40,60)==0);
        yes(PlayerScreenModel.followPreview(0,80,240,80,100)==20);
        yes(PlayerScreenModel.followPreview(20,80,240,100,120)==40);
        yes(PlayerScreenModel.followPreview(40,80,240,100,120)==40);
        yes(PlayerScreenModel.followPreview(40,80,240,-1,-1)==40);
        yes(PlayerScreenModel.followPreview(40,80,240,0,20)==0);
        yes(PlayerScreenModel.followPreview(160,80,240,220,240)==160);
        yes(PlayerScreenModel.followPreview(160,80,100,0,20)==0);
        yes(PlayerScreenModel.followPreview(0,80,240,60,160)==60);
        // Verify every ordinary line remains fully visible across rotations,
        // forward playback and reverse seeks, including the final line.
        for(int viewport:new int[]{40,60,80,100,126})for(int start:new int[]{0,20,130,200,360}){
            int scroll=start;
            for(int direction:new int[]{1,-1})for(int i=0;i<20;i++){
                int line=direction==1?i:19-i,top=line*20,bottom=top+20;
                scroll=PlayerScreenModel.followPreview(scroll,viewport,400,top,bottom);
                yes(scroll>=0&&scroll<=400-viewport&&top>=scroll&&bottom<=scroll+viewport);
            }
        }
        yes(PlayerScreenModel.matchesBook("Example - Part 004.epub","PART example"));
        yes(!PlayerScreenModel.matchesBook("Example - Part 004.epub","part 005"));
        yes(PlayerScreenModel.matchesBook("Example","   "));
        yes(PlayerScreenModel.matchesBook("Example - Part 004.epub","part     004"));
        yes(PlayerScreenModel.nextPart("Example - Part 004 (0301-0400).epub",new String[]{"Other - Part 005.epub","Example - Part 005 (0401-0500).epub"})==1);
        yes(PlayerScreenModel.nextPart("Example - Part 004.epub",new String[]{"Example - Part 005.epub","Example - Part 005.txt"})==-1);
        yes(PlayerScreenModel.nextPart("Example",new String[]{"Example - Part 005.epub"})==-1);
        yes(PlayerScreenModel.nextPart("Example - Part 004.epub",new String[]{"Example - Part 006.epub"})==-1);
        System.out.println(n+" player presentation and cache checks passed");
    }
}
