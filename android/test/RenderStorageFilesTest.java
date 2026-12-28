package de.rollo.openreaderremote;
import java.io.File;
import java.nio.file.Files;
public final class RenderStorageFilesTest{
    private static int n;
    private static void yes(boolean value){if(!value)throw new AssertionError("case "+n);n++;}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("openreader-render-removal-test").toFile();
        String host=WordTiming.digest("host"),id=WordTiming.digest("book"),otherId=WordTiming.digest("other book"),render=WordTiming.digest("voice"),otherRender=WordTiming.digest("other voice");
        File book=new File(new File(root,host),id),otherBook=new File(new File(root,host),otherId);
        File first=new File(book,render),second=new File(book,otherRender),third=new File(otherBook,render);
        try{
            yes(first.mkdirs()&&second.mkdirs()&&third.mkdirs());
            File metadata=new File(book,"book.json");Files.write(metadata.toPath(),new byte[]{1});
            for(File f:new File[]{first,second,third})Files.write(new File(f,"0.ora").toPath(),new byte[]{2,3});
            yes(!RenderStorageFiles.removeRender(root,host,id,"../"+render));yes(first.exists());
            yes(!RenderStorageFiles.removeRender(root,host,id,WordTiming.digest("missing")));
            yes(RenderStorageFiles.removeRender(root,host,id,render));
            yes(!first.exists()&&second.exists()&&third.exists()&&metadata.exists()&&book.exists());
            yes(RenderStorageFiles.removeRender(root,host,id,otherRender));yes(!second.exists()&&third.exists()&&metadata.exists());
            yes(!RenderStorageFiles.removeRender(root,host,id,render));
        }finally{RenderStorageFiles.removeTree(root);}
        System.out.println(n+" scoped storage deletion checks passed");
    }
}
