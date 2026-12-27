package de.rollo.openreaderremote;
public final class ChapterIndexTest {
    private static void equal(int actual,int expected){if(actual!=expected)throw new AssertionError(actual+" != "+expected);}
    public static void main(String[] args){
        int[] starts={0,108,109,187,264};
        equal(ChapterIndex.current(starts,0),0);
        equal(ChapterIndex.current(starts,108),1);
        equal(ChapterIndex.current(starts,109),2);
        equal(ChapterIndex.current(starts,186),2);
        equal(ChapterIndex.current(starts,187),3);
        equal(ChapterIndex.current(starts,9000),4);
        equal(ChapterIndex.current(new int[]{10,20},5),-1);
        equal(ChapterIndex.current(new int[]{-1,10,10,20},10),2);
        equal(ChapterIndex.current(new int[]{30,-1,10,20},25),3);
        equal(ChapterIndex.current(new int[0],0),-1);
        equal(ChapterIndex.current(null,10),-1);
        equal(ChapterIndex.current(starts,-1),-1);
        System.out.println("12 current chapter cases passed");
    }
}
