package de.rollo.openreaderremote;
public final class DownloadRangeTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        DownloadRange c=DownloadRange.chapter(5,9,10);check(c.start==5&&c.end==10&&c.total()==5);
        check(c.percent(2)==40&&c.percent(5)==100&&c.percent(9)==100&&c.percent(-1)==0);
        check(DownloadRange.chapter(9,9,10).total()==1);
        for(int[] r:new int[][]{{0,0,10},{-1,4,10},{5,11,10}})try{new DownloadRange(r[0],r[1],r[2]);throw new AssertionError();}catch(IllegalArgumentException expected){}
        try{DownloadRange.chapter(8,10,10);throw new AssertionError();}catch(IllegalArgumentException expected){}
        System.out.println("DownloadRange tests passed");
    }
}
