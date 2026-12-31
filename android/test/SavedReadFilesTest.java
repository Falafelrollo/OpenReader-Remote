package de.rollo.openreaderremote;
import java.io.*;
import java.nio.file.*;

public final class SavedReadFilesTest {
    private static void yes(boolean value){if(!value)throw new AssertionError("saved read helper");}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("openreader-saved-read-test").toFile();
        String scope=WordTiming.digest("synthetic"),other=WordTiming.digest("other");
        try{
            StoredAudio.atomic(new File(root,"junk.ora"),new byte[]{1,2});
            StoredAudio.atomic(new File(root,"999.ora"),new byte[]{1,2});
            yes(!SavedReadFiles.hasAudio(root,2));
            File file=new File(root,"1.ora");
            StoredAudio.atomic(file,new StoredAudio(scope,1,"Hello world",new byte[12000],null).encode());
            yes(SavedReadFiles.hasAudio(root,2));
            SavedReadFiles.TextMemo memo=new SavedReadFiles.TextMemo();
            yes(memo.text(file,scope,1).equals("Hello world"));
            StoredCoverage coverage=new StoredCoverage();
            yes(OfflineResume.canStartExact(1,2,n->coverage.valid(file,scope,n,true)));
            yes(!OfflineResume.canStartExact(0,2,n->coverage.valid(new File(root,n+".ora"),scope,n,true)));
            try(RandomAccessFile damage=new RandomAccessFile(file,"rw")){damage.seek(20);damage.write(0);}
            yes(!OfflineResume.canStartExact(1,2,n->coverage.valid(file,scope,n,true)));
            StoredAudio.atomic(file,new StoredAudio(scope,1,"Hello world",new byte[12000],null).encode());
            try{memo.text(file,other,1);throw new AssertionError("Wrong render");}catch(IOException expected){}
            memo.forget(file);
            StoredAudio.atomic(file,new StoredAudio(scope,1,"New text",new byte[12000],null).encode());
            yes(memo.text(file,scope,1).equals("New text"));
            yes(file.delete());yes(!SavedReadFiles.hasAudio(root,2));
            try{memo.text(file,scope,1);throw new AssertionError("Deleted file");}catch(IOException expected){}
        }finally{RenderStorageFiles.removeTree(root);}
        System.out.println("Bounded directory probe and text memo checks passed");
    }
}
