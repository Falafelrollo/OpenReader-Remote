package de.rollo.openreaderremote;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class SavedTextWindowTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        String id=WordTiming.digest("book"),scope=WordTiming.digest("render-A"),other=WordTiming.digest("render-B");
        check(SavedTextWindow.sameRender(id,scope,8000,id,scope,8000));
        check(!SavedTextWindow.sameRender(id,scope,8000,id,other,8000)); // different voice/revision
        check(!SavedTextWindow.sameRender(id,scope,8000,WordTiming.digest("other book"),scope,8000));
        check(!SavedTextWindow.sameRender(id,scope,8000,id,scope,7999));
        check(!SavedTextWindow.sameRender(id,"",8000,id,"",8000)); // unknown render never authorizes local-first
        SavedTextWindow.Range middle=new SavedTextWindow.Range(4050,8000,20,100);
        check(middle.start==4030&&middle.end==4130&&middle.contains(4050));
        SavedTextWindow.Range initial=new SavedTextWindow.Range(4050,8000,12,40);
        check(initial.start==4038&&initial.end==4078&&initial.contains(4050));
        check(ReaderTextWindow.edge(25,6,40,initial.start,initial.end-1,8000,1)==ReaderTextWindow.LATER);
        int next=ReaderTextWindow.request(ReaderTextWindow.LATER,initial.end-1,8000);
        SavedTextWindow.Range adjacent=new SavedTextWindow.Range(next,8000,20,100);
        check(adjacent.start<=initial.end&&adjacent.end>initial.end);
        int prev=ReaderTextWindow.request(ReaderTextWindow.EARLIER,initial.start,8000);
        SavedTextWindow.Range earlier=new SavedTextWindow.Range(prev,8000,20,100);
        check(earlier.start<initial.start&&earlier.end>=initial.start);
        check(new SavedTextWindow.Range(0,8000,12,40).start==0);
        SavedTextWindow.Range tail=new SavedTextWindow.Range(7999,8000,12,40);
        check(tail.end==8000&&tail.contains(7999));
        SavedTextWindow.Range max=new SavedTextWindow.Range(Integer.MAX_VALUE-1,Integer.MAX_VALUE,20,100);
        check(max.end==Integer.MAX_VALUE);
        try{new SavedTextWindow.Range(8000,8000,20,100);throw new AssertionError();}catch(IllegalArgumentException expected){}
        File folder=Files.createTempDirectory("openreader-saved-window-test").toFile();
        int[] reads={0},probes={0};
        try{
            int lo=args.length==0?middle.start:0,hi=args.length==0?middle.end:8000;
            for(int n=lo;n<hi;n++){
                byte[] audio=new byte[4096];audio[0]=1;
                Files.write(new File(folder,n+".ora").toPath(),new StoredAudio(scope,n,"Synthetic sentence "+n+".",audio,null).encode());
            }
            SavedReadFiles.TextMemo memo=new SavedReadFiles.TextMemo();
            SavedTextWindow.Record records=n->{reads[0]++;return memo.text(new File(folder,n+".ora"),scope,n);};
            SavedTextWindow.Page pages=n->{probes[0]++;new File(folder,"text-"+n+".json").isFile();return null;};
            long start=System.nanoTime();
            if(args.length>0){
                // Simulate the real previous entry point's 199 existence probes,
                // followed by exactly the same verified record header reads.
                SavedReadFiles.TextMemo baseline=new SavedReadFiles.TextMemo();int previous=0;
                long old=System.nanoTime();
                for(int n=Math.max(0,middle.start-99);n<middle.end;n++){new File(folder,"text-"+n+".json").isFile();previous++;}
                for(int n=middle.start;n<middle.end;n++)baseline.text(new File(folder,n+".ora"),scope,n);
                System.out.printf(Locale.ROOT,"8,000-file synthetic Windows baseline: %d JSON probes, 100 text reads, %.2f ms%n",previous,(System.nanoTime()-old)/1e6);
                start=System.nanoTime();
            }
            TreeMap<Integer,String> full=SavedTextWindow.read(middle,records,pages);
            double elapsed=(System.nanoTime()-start)/1e6;
            check(middle.complete(full)&&reads[0]==100&&probes[0]==0&&full.get(4050).equals("Synthetic sentence 4050."));
            if(args.length>0){
                System.out.printf(Locale.ROOT,"8,000-file synthetic optimized: %d JSON probes, %d text reads, %.2f ms%n",probes[0],reads[0],elapsed);
                List<Double> baselineTimes=new ArrayList<>(),optimizedTimes=new ArrayList<>();
                for(int trial=0;trial<6;trial++){
                    SavedTextWindow.Range sample=new SavedTextWindow.Range(1000+trial*900,8000,20,100);
                    for(int order=0;order<2;order++){
                        boolean baseline=(trial+order)%2==0;
                        SavedReadFiles.TextMemo fresh=new SavedReadFiles.TextMemo();long at=System.nanoTime();
                        if(baseline){
                            for(int n=Math.max(0,sample.start-99);n<sample.end;n++)new File(folder,"text-"+n+".json").isFile();
                            for(int n=sample.start;n<sample.end;n++)fresh.text(new File(folder,n+".ora"),scope,n);
                        }else check(sample.complete(SavedTextWindow.read(sample,n->fresh.header(new File(folder,n+".ora"),scope,n),n->null)));
                        (baseline?baselineTimes:optimizedTimes).add((System.nanoTime()-at)/1e6);
                    }
                }
                Collections.sort(baselineTimes);Collections.sort(optimizedTimes);
                System.out.printf(Locale.ROOT,"Alternating six trials: median baseline %.2f ms, optimized %.2f ms; ranges baseline %.2f-%.2f ms, optimized %.2f-%.2f ms%n",
                    (baselineTimes.get(2)+baselineTimes.get(3))/2,(optimizedTimes.get(2)+optimizedTimes.get(3))/2,
                    baselineTimes.get(0),baselineTimes.get(5),optimizedTimes.get(0),optimizedTimes.get(5));
            }
            reads[0]=probes[0]=0;
            TreeMap<Integer,String> first=SavedTextWindow.read(initial,records,pages);
            check(initial.complete(first)&&reads[0]==40&&probes[0]==0);
            // Missing saved audio must use the exact same-scope cached JSON page
            // in Offline mode, never silently cross to a different voice.
            int missing=4050;
            check(new File(folder,missing+".ora").delete());memo.forget(new File(folder,missing+".ora"));
            TreeMap<Integer,String> localOnly=SavedTextWindow.read(initial,records,null);
            check(!initial.complete(localOnly)&&!localOnly.containsKey(missing));
            TreeMap<Integer,String> offline=SavedTextWindow.read(initial,records,n->{
                probes[0]++;
                Map<Integer,String> page=new TreeMap<>();
                if(n==4010){page.put(missing,"Saved text-only sentence.");page.put(missing+1,"Duplicate cached page text");page.put(8999,"Outside current window");}
                return page;
            });
            check(initial.complete(offline)&&offline.get(missing).equals("Saved text-only sentence."));
            check(offline.get(missing+1).equals("Synthetic sentence "+(missing+1)+".")&&!offline.containsKey(8999));
            TreeMap<Integer,String> partial=SavedTextWindow.read(initial,records,n->null);
            check(!initial.complete(partial)&&partial.size()==39&&!partial.containsKey(missing));
            // An old record has no independent text checksum. Prefer a cached
            // page if present, but require full audio verification if it isn't.
            File old=new File(folder,missing+".ora");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(DataOutputStream out=new DataOutputStream(bytes)){
                out.writeInt(StoredAudio.MAGIC);out.writeUTF(scope);out.writeInt(missing);
                StoredAudio.putBytes(out,"Legacy text".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.writeInt(0);StoredAudio.putBytes(out,new byte[100]);
            }
            byte[] raw=bytes.toByteArray();bytes.write(StoredAudio.hash(raw));Files.write(old.toPath(),bytes.toByteArray());
            check(StoredAudio.readTextHeader(old,scope,missing)==null);
            check(StoredAudio.readText(old,scope,missing).equals("Legacy text"));
            int[] legacyReads={0};
            SavedTextWindow.Record headers=n->memo.header(new File(folder,n+".ora"),scope,n);
            SavedTextWindow.Record legacy=n->{legacyReads[0]++;return memo.text(new File(folder,n+".ora"),scope,n);};
            TreeMap<Integer,String> legacyPage=SavedTextWindow.read(initial,headers,n->Collections.singletonMap(missing,"Saved legacy page"),legacy);
            check(initial.complete(legacyPage)&&legacyReads[0]==0&&legacyPage.get(missing).equals("Saved legacy page"));
            TreeMap<Integer,String> legacyOnly=SavedTextWindow.read(initial,headers,n->null,legacy);
            check(initial.complete(legacyOnly)&&legacyReads[0]==1&&legacyOnly.get(missing).equals("Legacy text"));
            memo.forget(old);
            try(RandomAccessFile damage=new RandomAccessFile(old,"rw")){damage.seek(old.length()-1);int prior=damage.read();damage.seek(old.length()-1);damage.write(prior^0xff);}
            TreeMap<Integer,String> damaged=SavedTextWindow.read(initial,headers,n->null,legacy);
            check(!damaged.containsKey(missing)&&legacyReads[0]==2);
            try{Thread.currentThread().interrupt();SavedTextWindow.read(initial,records,pages);throw new AssertionError();}catch(InterruptedIOException expected){Thread.interrupted();}
        }finally{RenderStorageFiles.removeTree(folder);}
        System.out.println("Saved text window checks passed (8,000 ordinal plan; complete/partial/render/boundary checks)");
    }
}
