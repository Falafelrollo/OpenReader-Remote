package de.rollo.openreaderremote;

public class ReaderScreenPolicyTest {
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);}
    public static void main(String[] args){
        for(int i=-2;i<5;i++)yes(ReaderScreenPolicy.normalize(i)==(i==1||i==2?i:0),"normalize "+i);
        for(int mode=0;mode<3;mode++)for(boolean rsvp:new boolean[]{false,true})
            yes(ReaderScreenPolicy.keepOn(mode,rsvp)==(mode==1||mode==0&&rsvp),"keep "+mode+" "+rsvp);
        for(int i=0;i<4;i++){boolean on=(i&1)!=0,locked=(i&2)!=0;yes(ReaderScreenPolicy.blocked(on,locked)==(i!=1),"screen "+i);}
        ReaderScreenPolicy.Gate gate=new ReaderScreenPolicy.Gate();
        yes(!gate.pause(false,true,true),"normal background playback unaffected");
        yes(!gate.pause(true,true,false),"manual pause not armed");
        yes(!gate.pause(true,false,true),"unlocked playing");
        yes(gate.pause(true,true,true),"lock active playback");
        yes(gate.waiting(),"lock intent saved");
        yes(!gate.pause(true,true,true),"duplicate screen-off");
        yes(!gate.unlock(true,true),"lit but keyguard locked");
        yes(gate.unlock(true,false),"unlocked resume");
        yes(!gate.unlock(true,false),"resume once only");
        yes(gate.pause(true,true,true),"sleep again");
        yes(gate.cancel(),"manual pause or stop cancels");
        yes(!gate.unlock(true,false),"manual pause stays paused");
        yes(gate.pause(true,true,true),"third sleep");
        yes(!gate.unlock(false,false)&&!gate.waiting(),"disabling sleep cancels auto-resume");
        yes(!gate.waiting(),"no pending resume");
        System.out.println("Reader screen mode and lock-resume policy tests passed");
    }
}
