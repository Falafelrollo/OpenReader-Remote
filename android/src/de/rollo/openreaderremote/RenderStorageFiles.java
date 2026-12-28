package de.rollo.openreaderremote;

import java.io.File;
import java.nio.file.Files;

/** Delete only a specific app-owned render directory, never its parent or neighboring renders. */
final class RenderStorageFiles {
    static boolean removeRender(File root,String host,String book,String render){
        if(root==null||!StoredAudio.validScope(host)||!StoredAudio.validScope(book)||!StoredAudio.validScope(render))return false;
        try{
            File expected=root.getCanonicalFile();
            File hostRaw=new File(expected,host),bookRaw=new File(hostRaw,book),renderRaw=new File(bookRaw,render);
            if(Files.isSymbolicLink(hostRaw.toPath())||Files.isSymbolicLink(bookRaw.toPath())||Files.isSymbolicLink(renderRaw.toPath()))return false;
            File hostFolder=hostRaw.getCanonicalFile(),bookFolder=bookRaw.getCanonicalFile(),target=renderRaw.getCanonicalFile();
            if(!expected.equals(hostFolder.getParentFile())||!host.equals(hostFolder.getName())||
                !hostFolder.equals(bookFolder.getParentFile())||!book.equals(bookFolder.getName())||
                !bookFolder.equals(target.getParentFile())||!render.equals(target.getName())||!target.isDirectory())return false;
            return removeTree(target);
        }catch(Exception e){return false;}
    }
    static boolean removeTree(File f){
        if(Files.isSymbolicLink(f.toPath()))return f.delete(); // delete the link, never its referent
        if(!f.exists())return true;
        boolean ok=true;File[] children=f.listFiles();
        if(f.isDirectory()&&children==null)return false;
        if(children!=null)for(File child:children)ok=removeTree(child)&&ok;
        return f.delete()&&ok;
    }
}
