package de.rollo.openreaderremote;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Read-side helpers used without the playback/cache write lock. */
final class SavedReadFiles {
    static boolean hasAudio(File folder,int count){
        if(!folder.isDirectory()||Files.isSymbolicLink(folder.toPath()))return false;
        try(DirectoryStream<Path> files=Files.newDirectoryStream(folder.toPath(),"*.ora")){
            for(Path path:files){
                String name=path.getFileName().toString();
                if(LibraryDownloadStatus.countFiles(new String[]{name},count)>0&&Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return true;
            }
        }catch(IOException|DirectoryIteratorException ignored){}
        return false;
    }
    static final class TextMemo {
        private static final long TEXT_BYTES=4*1024*1024;
        private static final int MAX=512;
        private static final class Item {
            final long size,modified;final String text,scope;final int ordinal;
            Item(File file,String scope,int ordinal,String text){size=file.length();modified=file.lastModified();this.scope=scope;this.ordinal=ordinal;this.text=text;}
            boolean matches(File file,String scope,int ordinal){return file.isFile()&&size==file.length()&&modified==file.lastModified()&&this.scope.equals(scope)&&this.ordinal==ordinal;}
            long bytes(){return text.length()*2L;}
        }
        private final LinkedHashMap<String,Item> entries=new LinkedHashMap<>(64,.75f,true);
        private long bytes;
        private synchronized Item get(File file,String scope,int ordinal){Item old=entries.get(file.getAbsolutePath());return old!=null&&old.matches(file,scope,ordinal)?old:null;}
        synchronized void remember(File file,String scope,int ordinal,String text){
            Item next=new Item(file,scope,ordinal,text),old=entries.put(file.getAbsolutePath(),next);if(old!=null)bytes-=old.bytes();
            bytes+=next.bytes();
            Iterator<Item> items=entries.values().iterator();
            while((bytes>TEXT_BYTES||entries.size()>MAX)&&items.hasNext()){bytes-=items.next().bytes();items.remove();}
        }
        String text(File file,String scope,int ordinal)throws IOException{return text(file,scope,ordinal,true);}
        String header(File file,String scope,int ordinal)throws IOException{return text(file,scope,ordinal,false);}
        private String text(File file,String scope,int ordinal,boolean allowLegacy)throws IOException{
            Item hit=get(file,scope,ordinal);if(hit!=null)return hit.text;
            long length=file.length(),modified=file.lastModified();
            String text=allowLegacy?StoredAudio.readText(file,scope,ordinal):StoredAudio.readTextHeader(file,scope,ordinal);
            if(text!=null&&file.isFile()&&file.length()==length&&file.lastModified()==modified)remember(file,scope,ordinal,text);
            return text;
        }
        synchronized void forget(File file){Item old=entries.remove(file.getAbsolutePath());if(old!=null)bytes-=old.bytes();}
        synchronized void clear(){entries.clear();bytes=0;}
    }
}
