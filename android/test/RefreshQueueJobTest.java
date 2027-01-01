package de.rollo.openreaderremote;
import java.util.*;

public final class RefreshQueueJobTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static String repeat(char c,int n){char[] a=new char[n];Arrays.fill(a,c);return new String(a);}
    static final class Fake implements RefreshQueueJob.Source,RefreshQueueJob.Control {
        boolean allow=true,empty=false,fail=false,stopWait=false;int previews=0,stopAfter=-1,stopScan=-1,waits=0;
        final Set<Integer> deferred=new HashSet<>();final List<Integer> attempts=new ArrayList<>();
        final List<Integer> rendered=new ArrayList<>();final List<String> progress=new ArrayList<>();
        public void preview(PronunciationRefreshPlan plan){
            previews++;
            plan.add(repeat('t',32),repeat('a',64),PronunciationRefreshPlan.REVISION,8,plan.offset==0?4:-1,
                empty?Collections.emptyList():plan.offset==0?Arrays.asList(0,3):Collections.singletonList(7));
            if(previews==stopScan)allow=false;
        }
        public RefreshQueueJob.Render render(PronunciationRefreshPlan plan,int n)throws Exception{
            attempts.add(n);if(deferred.contains(n))return RefreshQueueJob.Render.DEFERRED;
            if(fail&&n==3)throw new java.io.IOException("bad response");
            rendered.add(n);if(rendered.size()==stopAfter)allow=false;return n!=3?RefreshQueueJob.Render.PHONE:RefreshQueueJob.Render.PC_ONLY;
        }
        public boolean proceed(){return allow;}
        public void awaitPlayback(int done,int total,int phone){waits++;if(stopWait)allow=false;else deferred.clear();}
        public void progress(boolean scanning,int done,int total,int phone){progress.add((scanning?"scan":"refresh")+":"+done+"/"+total+":"+phone);}
    }
    public static void main(String[] args)throws Exception{
        Fake complete=new Fake();RefreshQueueJob.Result r=RefreshQueueJob.run(complete,complete);
        check(r.complete&&r.done==3&&r.total==3&&r.phone==2);
        check(complete.rendered.equals(Arrays.asList(0,3,7)));
        check(complete.progress.equals(Arrays.asList("scan:0/0:0","scan:4/8:0","scan:8/8:0","refresh:0/3:0","refresh:1/3:1","refresh:2/3:1","refresh:3/3:2")));
        Fake paused=new Fake();paused.stopAfter=1;r=RefreshQueueJob.run(paused,paused);
        check(!r.complete&&r.done==1&&r.total==3&&paused.rendered.equals(Collections.singletonList(0)));
        Fake lastPaused=new Fake();lastPaused.stopAfter=3;r=RefreshQueueJob.run(lastPaused,lastPaused);
        check(!r.complete&&r.done==3&&r.total==3);
        Fake scanPaused=new Fake();scanPaused.stopScan=1;r=RefreshQueueJob.run(scanPaused,scanPaused);
        check(!r.complete&&scanPaused.rendered.isEmpty()&&scanPaused.previews==1);
        Fake empty=new Fake();empty.empty=true;r=RefreshQueueJob.run(empty,empty);
        check(r.complete&&r.total==0&&empty.rendered.isEmpty());
        Fake blocked=new Fake();blocked.allow=false;r=RefreshQueueJob.run(blocked,blocked);
        check(!r.complete&&blocked.previews==0&&blocked.rendered.isEmpty());
        Fake concurrent=new Fake();concurrent.deferred.add(0);concurrent.deferred.add(3);
        r=RefreshQueueJob.run(concurrent,concurrent);
        check(r.complete&&r.done==3&&r.phone==2&&concurrent.waits==1);
        check(concurrent.rendered.equals(Arrays.asList(7,0,3)));
        check(concurrent.attempts.equals(Arrays.asList(0,3,7,0,3,0,3)));
        check(concurrent.progress.contains("refresh:1/3:1")&&concurrent.progress.contains("refresh:3/3:2"));
        Fake pausedWhileWaiting=new Fake();pausedWhileWaiting.deferred.add(0);pausedWhileWaiting.deferred.add(3);pausedWhileWaiting.stopWait=true;
        r=RefreshQueueJob.run(pausedWhileWaiting,pausedWhileWaiting);
        check(!r.complete&&r.done==1&&r.total==3&&pausedWhileWaiting.waits==1);
        check(pausedWhileWaiting.rendered.equals(Collections.singletonList(7)));
        Fake failure=new Fake();failure.fail=true;try{RefreshQueueJob.run(failure,failure);throw new AssertionError();}catch(java.io.IOException expected){check(failure.rendered.equals(Collections.singletonList(0)));}
        check(RefreshQueueJob.percent(1,3)==33&&RefreshQueueJob.percent(7,8)==87&&RefreshQueueJob.percent(8,8)==100&&RefreshQueueJob.percent(0,0)==0&&RefreshQueueJob.percent(10,8)==100);
        check(!RefreshQueueJob.waitForPc(504,"Pronunciation correction took too long. Retry this sentence; existing audio was kept."));
        check(RefreshQueueJob.waitForPc(504,"Gateway Timeout")&&RefreshQueueJob.waitForPc(503,"OpenReader is unavailable."));
        check(!RefreshQueueJob.waitForPc(502,"Corrected audio or timings failed verification; original kept."));
        System.out.println("Background refresh queue tests passed");
    }
}
