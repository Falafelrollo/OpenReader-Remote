package de.rollo.openreaderremote;
public class ReaderFollowModeTest {
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);}
    public static void main(String[] args){
        yes(ReaderFollowMode.shouldAlign(true,true,false,5,0,10),"pin even visible sentence");
        yes(!ReaderFollowMode.shouldAlign(true,false,false,5,0,10),"natural keeps visible text");
        yes(ReaderFollowMode.shouldAlign(true,false,false,9,0,10),"natural near bottom");
        yes(ReaderFollowMode.shouldAlign(true,false,true,5,0,10),"forced seek");
        yes(!ReaderFollowMode.shouldAlign(false,true,true,5,0,10),"browse never auto-aligns");
        yes(!ReaderFollowMode.shouldAlign(true,true,true,-1,0,10),"unloaded sentence waits");
        yes(ReaderFollowMode.offset(true,true,72)==0,"pin top");
        yes(ReaderFollowMode.offset(false,true,72)==72,"browse retains ordinary offset");
        yes(ReaderFollowMode.offset(true,false,24)==24,"natural landscape");
        yes(ReaderFollowMode.spacerHeight(true,true,460)==460,"can align final sentence");
        yes(ReaderFollowMode.spacerHeight(false,true,460)==0,"no trailing blank during browse");
        yes(ReaderFollowMode.spacerHeight(true,false,460)==0,"no extra space in natural mode");
        System.out.println("Read-along follow mode tests passed");
    }
}
