package de.rollo.openreaderremote;
import java.util.*;
import java.io.IOException;

public final class DownloadPronunciationJobTest {
    static String repeat(char c,int n){char[] a=new char[n];Arrays.fill(a,c);return new String(a);}
    static final String SCOPE=repeat('a',64);
    static void check(boolean b){if(!b)throw new AssertionError();}
    static final class Fake implements DownloadPronunciationJob.Source,DownloadPronunciationJob.Control{
        int pages,stopPage=-1,stopRender=-1;
        boolean allowed=true,unsupported=false,wrongScope=false,unsupportedLater=false;
        Set<Integer> saved=new HashSet<>();
        List<Integer> corrected=new ArrayList<>();
        List<String> progress=new ArrayList<>();
        public boolean preview(PronunciationRefreshPlan p){
            if(unsupported||unsupportedLater&&pages>0)return false;
            p.add(repeat('t',32),wrongScope?repeat('b',64):SCOPE,PronunciationRefreshPlan.REVISION,8,pages==0?4:-1,pages==0?Arrays.asList(0,3):Collections.singletonList(7));
            if(++pages==stopPage)allowed=false;
            return true;
        }
        public boolean missing(int n){return !saved.contains(n);}
        public void correct(PronunciationRefreshPlan p,int n){corrected.add(n);if(corrected.size()==stopRender)allowed=false;}
        public boolean proceed(){return allowed;}
        public void progress(boolean scan,int done,int total){progress.add(scan+":"+done+"/"+total);}
    }
    public static void main(String[] args)throws Exception{
        Fake f=new Fake();check(DownloadPronunciationJob.run(f,f,SCOPE,8,0,8)==DownloadPronunciationJob.Result.COMPLETE);
        check(f.corrected.equals(Arrays.asList(0,3,7)));
        Fake partial=new Fake();partial.saved.add(3);check(DownloadPronunciationJob.run(partial,partial,SCOPE,8,2,8)==DownloadPronunciationJob.Result.COMPLETE);
        check(partial.corrected.equals(Collections.singletonList(7)));
        Fake emptyRange=new Fake();check(DownloadPronunciationJob.run(emptyRange,emptyRange,SCOPE,8,1,2)==DownloadPronunciationJob.Result.COMPLETE&&emptyRange.corrected.isEmpty());
        Fake stop=new Fake();stop.stopRender=1;check(DownloadPronunciationJob.run(stop,stop,SCOPE,8,0,8)==DownloadPronunciationJob.Result.PAUSED&&stop.corrected.size()==1);
        Fake stopLast=new Fake();stopLast.stopRender=3;check(DownloadPronunciationJob.run(stopLast,stopLast,SCOPE,8,0,8)==DownloadPronunciationJob.Result.PAUSED);
        Fake stopScan=new Fake();stopScan.stopPage=1;check(DownloadPronunciationJob.run(stopScan,stopScan,SCOPE,8,0,8)==DownloadPronunciationJob.Result.PAUSED&&stopScan.corrected.isEmpty());
        Fake old=new Fake();old.unsupported=true;check(DownloadPronunciationJob.run(old,old,SCOPE,8,0,8)==DownloadPronunciationJob.Result.UNSUPPORTED&&old.corrected.isEmpty());
        Fake mismatch=new Fake();mismatch.wrongScope=true;try{DownloadPronunciationJob.run(mismatch,mismatch,SCOPE,8,0,8);throw new AssertionError();}catch(IOException e){check(mismatch.corrected.isEmpty());}
        Fake changed=new Fake();changed.unsupportedLater=true;try{DownloadPronunciationJob.run(changed,changed,SCOPE,8,0,8);throw new AssertionError();}catch(IOException e){check(changed.corrected.isEmpty());}
        check(DownloadPronunciationJob.unsupported(404,"")&&DownloadPronunciationJob.unsupported(405,"")&&DownloadPronunciationJob.unsupported(409,"Selective refresh requires compatible local Kokoro Desktop support."));
        check(!DownloadPronunciationJob.unsupported(409,"Book or voice changed during preview")&&!DownloadPronunciationJob.unsupported(503,"offline"));
        System.out.println("Automatic pronunciation preflight for missing download clips passed");
    }
}
