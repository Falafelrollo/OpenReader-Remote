package de.rollo.openreaderremote;

public class ReaderScreenPolicyTest {
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);}
    public static void main(String[] args){
        for(int i=-2;i<5;i++)yes(ReaderScreenPolicy.normalize(i)==(i==1?1:0),"normalize "+i);
        for(int mode=0;mode<2;mode++)for(boolean rsvp:new boolean[]{false,true})for(boolean sleep:new boolean[]{false,true})
            yes(ReaderScreenPolicy.keepOn(mode,rsvp,sleep)==(!sleep&&(mode==1||rsvp)),"keep "+mode+" "+rsvp+" "+sleep);
        for(int i=0;i<4;i++){boolean on=(i&1)!=0,locked=(i&2)!=0;yes(ReaderScreenPolicy.blocked(on,locked)==(i!=1),"screen "+i);}
        ReaderScreenPolicy.Timer t=new ReaderScreenPolicy.Timer();
        yes(t.update(500000,true,true)==ReaderScreenPolicy.NONE,"normal playback unaffected");
        t.start(5000,5,false);
        yes(t.enabled()&&t.counting()&&t.remaining(5000)==5,"arm");
        yes(t.update(10000,true,true)==ReaderScreenPolicy.NONE,"screen off before deadline keeps playing");
        yes(t.update(295000,true,true)==ReaderScreenPolicy.NONE,"locked audio continues");
        yes(t.update(305000,true,true)==ReaderScreenPolicy.PAUSE&&t.waiting(),"expiry while locked pauses");
        yes(t.update(310000,true,false)==ReaderScreenPolicy.NONE,"lit keyguard not unlock");
        yes(t.update(350000,false,false)==ReaderScreenPolicy.RESUME&&t.counting(),"unlock restarts and resumes");
        yes(t.update(355000,false,true)==ReaderScreenPolicy.NONE,"only resumes once");
        yes(t.update(360000,true,true)==ReaderScreenPolicy.NONE,"screen off again");
        yes(t.update(500000,false,true)==ReaderScreenPolicy.NONE,"unlock before end resets countdown");
        yes(t.update(655000,false,true)==ReaderScreenPolicy.NONE,"original deadline ignored");
        yes(t.update(800000,false,true)==ReaderScreenPolicy.PAUSE&&t.waiting(),"expiry while screen still on");
        yes(t.update(805000,false,false)==ReaderScreenPolicy.NONE,"no spurious immediate resume");
        yes(t.update(810000,true,false)==ReaderScreenPolicy.NONE,"wait for unlock");
        yes(t.update(850000,false,false)==ReaderScreenPolicy.RESUME&&t.counting(),"next unlock restarts");
        yes(t.suspend(),"manual pause suspends");
        yes(t.update(1500000,true,false)==ReaderScreenPolicy.NONE&&t.suspended(),"manual pause remains");
        yes(t.update(1505000,false,false)==ReaderScreenPolicy.NONE,"unlock cannot resume manual pause");
        t.restart(1510000,false);
        yes(t.counting()&&t.remaining(1510000)==5,"manual play restarts timer");
        t.duration(1515000,15,false);
        yes(t.remaining(1515000)==15,"duration change resets running timer");
        yes(t.cancel()&&!t.enabled(),"tap off");
        yes(t.update(4999995,true,true)==ReaderScreenPolicy.NONE,"cancelled countdown cannot fire");
        yes(ReaderScreenPolicy.minutes(0)==5&&ReaderScreenPolicy.minutes(999)==120,"duration range");
        for(int i=1;i<=24;i++){int mins=ReaderScreenPolicy.fromMinuteIndex(i);yes(mins==i*5&&ReaderScreenPolicy.minuteIndex(mins)==i,"picker "+i);}
        for(int i=-20;i<=160;i++){int mins=ReaderScreenPolicy.minutes(i);yes(mins>=5&&mins<=120&&mins%5==0,"normalize legacy duration "+i);}
        yes(ReaderScreenPolicy.minutes(7)==5&&ReaderScreenPolicy.minutes(8)==10,"nearest five-minute legacy migration");
        for(int i=5;i<=30;i++){
            float normal=i/10f, slower=Math.max(5,i-2)/10f;
            yes(Math.abs(ReaderScreenPolicy.playbackSpeed(normal,true,true)-slower)<.0001f,"sleep slowdown "+i);
            yes(ReaderScreenPolicy.playbackSpeed(normal,false,true)==normal,"normal restored "+i);
            yes(ReaderScreenPolicy.playbackSpeed(normal,true,false)==normal,"optional slowdown disabled "+i);
        }
        yes(ReaderScreenPolicy.playbackSpeed(1.4f,true,true)==1.2f,"usual 1.4x to 1.2x");
        yes(ReaderScreenPolicy.playbackSpeed(1.4f,false,true)==1.4f,"toggle off returns normal");
        yes(ReaderScreenPolicy.playbackSpeed(1.5f,true,true)==1.3f,"speed adjusted while sleeping");
        yes(ReaderScreenPolicy.canToggleSleep(true,true,false,true),"finished book allows cancelling an enabled mode");
        yes(!ReaderScreenPolicy.canToggleSleep(true,true,false,false),"finished book cannot enable a new mode");
        yes(!ReaderScreenPolicy.canToggleSleep(false,false,false,true),"requires selected book");
        yes(!ReaderScreenPolicy.canToggleSleep(true,false,true,true),"voice change guard");
        t.start(1000,5,false);t.cancel();yes(!t.enabled()&&t.update(500000,false,false)==ReaderScreenPolicy.NONE,"completion cancels timer and dimming");
        System.out.println("Reader sleep countdown, screen wake reset and manual pause policy tests passed");
    }
}
