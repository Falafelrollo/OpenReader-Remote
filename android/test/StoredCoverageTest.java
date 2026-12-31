package de.rollo.openreaderremote;
import java.io.File;
import java.nio.file.Files;
public final class StoredCoverageTest{
    private static int n;
    private static void yes(boolean value){if(!value)throw new AssertionError("case "+n);n++;}
    private static byte[] record(String scope,int ordinal)throws Exception{return new StoredAudio(scope,ordinal,"A synthetic sentence.",new byte[120],null).encode();}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("openreader-coverage-test").toFile();
        String scope=WordTiming.digest("render"),other=WordTiming.digest("different");
        StoredCoverage v=new StoredCoverage();
        File a=new File(dir,"0.ora"),b=new File(dir,"1.ora"),flag=new File(dir,"complete-0-2"),wrong=new File(dir,"2.ora"),fake=new File(dir,"3.ora");
        try{
            byte[] good=record(scope,0),bad=good.clone();bad[bad.length-1]^=1;
            StoredAudio.atomic(a,good);StoredAudio.atomic(b,bad);StoredAudio.atomic(wrong,record(other,2));yes(fake.mkdir());StoredAudio.atomic(flag,new byte[]{1});
            yes(v.count(dir,scope,4)==1);
            java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
            yes(v.count(dir,scope,4,()->checks.incrementAndGet()>2)==-1);
            yes(v.count(dir,scope,4,()->true)==-1);yes(v.count(dir,scope,4)==1);yes(!v.complete(dir,scope,0,2));yes(a.isFile()&&b.isFile());
            StoredAudio.atomic(b,record(scope,1));v.written(b,scope,1);yes(v.count(dir,scope,4)==2);yes(v.complete(dir,scope,0,2));
            long stamp=a.lastModified();StoredAudio.atomic(a,bad);a.setLastModified(stamp);
            yes(!v.complete(dir,scope,0,2));yes(a.isFile());yes(v.count(dir,scope,4)==1);
            StoredAudio.atomic(a,good);v.written(a,scope,0);yes(v.complete(dir,scope,0,2));yes(v.count(dir,scope,4)==2);
            yes(!v.valid(a,other,0,true));yes(v.valid(a,scope,0,true));
        }finally{for(File f:new File[]{a,b,flag,wrong,fake})Files.deleteIfExists(f.toPath());Files.deleteIfExists(dir.toPath());}
        System.out.println(n+" saved coverage and repair checks passed");
    }
}
