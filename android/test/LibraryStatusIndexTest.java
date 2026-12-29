package de.rollo.openreaderremote;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.TimeUnit;

public class LibraryStatusIndexTest {
    private static int n;
    private static void yes(boolean ok){if(!ok)throw new AssertionError("index case "+n);n++;}
    public static void main(String[] args)throws Exception{
        File tmp=Files.createTempDirectory("openreader-index-test").toFile();
        File indexFolder=new File(tmp,"index"),renderDir=new File(tmp,"audio");
        String host=WordTiming.digest("pc"),doc=WordTiming.digest("book"),scope=WordTiming.digest("voice"),sd=WordTiming.digest("sd");
        try{
            yes(renderDir.mkdir());
            File record=new File(renderDir,"0.ora");StoredAudio.atomic(record,new StoredAudio(scope,0,"Synthetic.",new byte[120],null).encode());
            LibraryStatusIndex.Stamp stamp=LibraryStatusIndex.Stamp.capture(renderDir);
            yes(stamp!=null);
            LibraryStatusIndex index=new LibraryStatusIndex(indexFolder);
            LibraryStatusIndex.Entry entry=new LibraryStatusIndex.Entry(scope,1,1,stamp);
            index.write(host,"internal",doc,entry);
            LibraryStatusIndex reopened=new LibraryStatusIndex(indexFolder);
            LibraryStatusIndex.Entry saved=reopened.read(host,"internal",doc);
            yes(saved!=null&&saved.saved==1&&saved.matches(scope,1,LibraryStatusIndex.Stamp.capture(renderDir)));
            yes(reopened.read(host,sd,doc)==null);
            yes(reopened.read(WordTiming.digest("other PC"),"internal",doc)==null);
            yes(reopened.read(host,"internal",WordTiming.digest("other book"))==null);
            yes(!saved.matches(WordTiming.digest("other voice"),1,stamp)&&!saved.matches(scope,2,stamp));
            yes(saved.matches(scope,1,stamp,saved.checkedAt));
            yes(!saved.matches(scope,1,stamp,saved.checkedAt+LibraryStatusIndex.MAX_AGE_MS));
            yes(!saved.matches(scope,1,stamp,saved.checkedAt-1));
            // In-place damage may not affect directory stamps. Bounded validity
            // forces a recheck, and playback/repair verifies actual checksums.
            try(RandomAccessFile corrupt=new RandomAccessFile(record,"rw")){corrupt.seek(20);corrupt.write(0);}
            yes(!new StoredCoverage().valid(record,scope,0,true));
            yes(!saved.matches(scope,1,LibraryStatusIndex.Stamp.capture(renderDir),saved.checkedAt+LibraryStatusIndex.MAX_AGE_MS));
            // An unchanged directory requires only a stat, not reopening the audio.
            // A directory mutation invalidates the cheap summary.
            Files.delete(record.toPath());
            Files.setLastModifiedTime(renderDir.toPath(),FileTime.from(stamp.modified+2_000_000_000L,TimeUnit.NANOSECONDS));
            yes(!saved.matches(scope,1,LibraryStatusIndex.Stamp.capture(renderDir)));
            yes(LibraryStatusIndex.Stamp.capture(new File(tmp,"missing"))==null);
            byte[] bad=entry.encode();bad[bad.length-1]^=1;boolean rejected=false;
            try{LibraryStatusIndex.Entry.decode(bad);}catch(IOException expected){rejected=true;}yes(rejected);
            reopened.invalidate(host,"internal",doc);yes(index.read(host,"internal",doc)==null);
            index.write(host,"internal",doc,entry);index.write(host,sd,doc,entry);
            index.clearLocation("internal");
            yes(index.read(host,"internal",doc)==null&&index.read(host,sd,doc)!=null);
            System.out.println(n+" durable Library index identity, integrity and stamp checks passed");
        }finally{RenderStorageFiles.removeTree(tmp);}
    }
}
