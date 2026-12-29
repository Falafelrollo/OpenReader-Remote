package de.rollo.openreaderremote;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.TimeUnit;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Durable last-verified Library summary only. Never used to authorize playback
 * or skip an explicit repair. Records live in app-private internal storage,
 * separately keyed by paired PC, selected volume and document.
 */
final class LibraryStatusIndex {
    private static final int MAGIC=0x4f524c32,MAX_BYTES=4096;
    static final long MAX_AGE_MS=15*60*1000L;
    private final File root;
    LibraryStatusIndex(File root){this.root=root;}
    static final class Stamp {
        final long modified,created;final String fileKey;
        Stamp(long m,long c,String k){modified=m;created=c;fileKey=k;}
        boolean same(Stamp other){return other!=null&&modified==other.modified&&created==other.created&&fileKey.equals(other.fileKey);}
        static Stamp capture(File folder){
            try{
                BasicFileAttributes a=Files.readAttributes(folder.toPath(),BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                if(!a.isDirectory())return null;
                long modified=a.lastModifiedTime().to(TimeUnit.NANOSECONDS),created=a.creationTime().to(TimeUnit.NANOSECONDS);
                Object key=a.fileKey();return modified>0?new Stamp(modified,created,key==null?"":key.toString()):null;
            }catch(Exception e){return null;}
        }
    }
    static final class Entry {
        final String scope;final int saved,total;final Stamp stamp;final long checkedAt;
        Entry(String scope,int saved,int total,Stamp stamp){this(scope,saved,total,stamp,System.currentTimeMillis());}
        Entry(String scope,int saved,int total,Stamp stamp,long checkedAt){
            if(!StoredAudio.validScope(scope)||total<=0||saved<0||saved>total||stamp==null||checkedAt<=0)throw new IllegalArgumentException("Invalid library summary");
            this.scope=scope;this.saved=saved;this.total=total;this.stamp=stamp;this.checkedAt=checkedAt;
        }
        boolean matches(String render,int count,Stamp current){return matches(render,count,current,System.currentTimeMillis());}
        boolean matches(String render,int count,Stamp current,long now){return scope.equals(render)&&total==count&&stamp.same(current)&&now>=checkedAt&&now-checkedAt<MAX_AGE_MS;}
        byte[] encode()throws IOException{
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(DataOutputStream out=new DataOutputStream(data)){
                out.writeInt(MAGIC);out.writeUTF(scope);out.writeInt(saved);out.writeInt(total);out.writeLong(stamp.modified);out.writeLong(stamp.created);out.writeUTF(stamp.fileKey);out.writeLong(checkedAt);
            }
            byte[] raw=data.toByteArray();data.write(StoredAudio.hash(raw));return data.toByteArray();
        }
        static Entry decode(byte[] data)throws IOException{
            if(data.length<32||data.length>MAX_BYTES)throw new IOException("Invalid library index");
            int end=data.length-32;byte[] raw=Arrays.copyOf(data,end);
            if(!MessageDigest.isEqual(StoredAudio.hash(raw),Arrays.copyOfRange(data,end,data.length)))throw new IOException("Damaged library index");
            try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw))){
                if(in.readInt()!=MAGIC)throw new IOException("Unsupported library index");
                Entry e=new Entry(in.readUTF(),in.readInt(),in.readInt(),new Stamp(in.readLong(),in.readLong(),in.readUTF()),in.readLong());
                if(in.read()!=-1)throw new IOException("Invalid trailing data");return e;
            }catch(IllegalArgumentException e){throw new IOException(e);}
        }
    }
    private File location(String location){
        if(!"internal".equals(location)&&!StoredAudio.validScope(location))throw new IllegalArgumentException("Invalid storage identity");
        return new File(root,location);
    }
    private File file(String host,String location,String doc){
        if(!StoredAudio.validScope(host)||!StoredAudio.validScope(doc))throw new IllegalArgumentException("Invalid book identity");
        return new File(new File(location(location),host),doc+".idx");
    }
    Entry read(String host,String location,String doc){
        try{return Entry.decode(StoredAudio.read(file(host,location,doc),MAX_BYTES));}catch(Exception e){return null;}
    }
    void write(String host,String location,String doc,Entry e){
        try{StoredAudio.atomic(file(host,location,doc),e.encode());}catch(Exception ignored){}
    }
    void invalidate(String host,String location,String doc){
        try{Files.deleteIfExists(file(host,location,doc).toPath());}catch(Exception ignored){}
    }
    void clearLocation(String location){try{RenderStorageFiles.removeTree(location(location));}catch(Exception ignored){}}
}
