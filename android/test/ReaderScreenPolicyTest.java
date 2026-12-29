package de.rollo.openreaderremote;

public class ReaderScreenPolicyTest {
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);}
    public static void main(String[] args){
        for(int i=-2;i<5;i++)yes(ReaderScreenPolicy.normalize(i)==(i==1?1:0),"normalize "+i);
        for(int mode=0;mode<2;mode++)for(boolean rsvp:new boolean[]{false,true})for(boolean sleep:new boolean[]{false,true})
            yes(ReaderScreenPolicy.keepOn(mode,rsvp,sleep)==(!sleep&&(mode==1||rsvp)),"keep "+mode+" "+rsvp+" "+sleep);
        for(int i=0;i<4;i++){boolean on=(i&1)!=0,locked=(i&2)!=0;yes(ReaderScreenPolicy.blocked(on,locked)==(i!=1),"screen "+i);}
        ReaderScreenPolicy.Timer t=new ReaderScreenPolicy.Timer();
        yes(t.update(100000,true,true)==ReaderScreenPolicy.NONE,"normal playback unaffected");
        t.start(1000,1,false);
        yes(t.enabled()&&t.counting()&&t.remaining(1000)==1,"arm");
        yes(t.update(2000,true,true)==ReaderScreenPolicy.NONE,"screen off before deadline keeps playing");
        yes(t.update(59000,true,true)==ReaderScreenPolicy.NONE,"locked audio continues");
        yes(t.update(61000,true,true)==ReaderScreenPolicy.PAUSE&&t.waiting(),"expiry while locked pauses");
        yes(t.update(62000,true,false)==ReaderScreenPolicy.NONE,"lit keyguard not unlock");
        yes(t.update(70000,false,false)==ReaderScreenPolicy.RESUME&&t.counting(),"unlock restarts and resumes");
        yes(t.update(71000,false,true)==ReaderScreenPolicy.NONE,"only resumes once");
        yes(t.update(72000,true,true)==ReaderScreenPolicy.NONE,"screen off again");
        yes(t.update(100000,false,true)==ReaderScreenPolicy.NONE,"unlock before end resets countdown");
        yes(t.update(131000,false,true)==ReaderScreenPolicy.NONE,"original deadline ignored");
        yes(t.update(160000,false,true)==ReaderScreenPolicy.PAUSE&&t.waiting(),"expiry while screen still on");
        yes(t.update(161000,false,false)==ReaderScreenPolicy.NONE,"no spurious immediate resume");
        yes(t.update(162000,true,false)==ReaderScreenPolicy.NONE,"wait for unlock");
        yes(t.update(170000,false,false)==ReaderScreenPolicy.RESUME&&t.counting(),"next unlock restarts");
        yes(t.suspend(),"manual pause suspends");
        yes(t.update(300000,true,false)==ReaderScreenPolicy.NONE&&t.suspended(),"manual pause remains");
        yes(t.update(301000,false,false)==ReaderScreenPolicy.NONE,"unlock cannot resume manual pause");
        t.restart(302000,false);
        yes(t.counting()&&t.remaining(302000)==1,"manual play restarts timer");
        t.duration(303000,3,false);
        yes(t.remaining(303000)==3,"duration change resets running timer");
        yes(t.cancel()&&!t.enabled(),"tap off");
        yes(t.update(999999,true,true)==ReaderScreenPolicy.NONE,"cancelled countdown cannot fire");
        yes(ReaderScreenPolicy.minutes(0)==1&&ReaderScreenPolicy.minutes(999)==120,"duration range");
        System.out.println("Reader sleep countdown, screen wake reset and manual pause policy tests passed");
    }
}
