package de.rollo.openreaderremote;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.ArrayList;

/** A single atomic, integrity-checked audio + text + timing record. */
final class StoredAudio {
    static final int MAGIC=0x4f524131, TEXT_MAGIC=0x4f524132, MAX_AUDIO=3200000, MAX_TEXT=400000;
    final int ordinal; final String scope,text; final byte[] audio; final WordTiming timing;
    StoredAudio(String scope,int n,String text,byte[] audio,WordTiming timing){
        if(!validScope(scope)||n<0||text==null||text.isEmpty()||text.getBytes(StandardCharsets.UTF_8).length>MAX_TEXT||audio==null||audio.length<4||audio.length>MAX_AUDIO)throw new IllegalArgumentException("Invalid stored audio");
        this.scope=scope;ordinal=n;this.text=text;this.audio=audio;this.timing=timing!=null&&timing.ordinal==n&&timing.matches(text)?timing:null;
    }
    static boolean validScope(String scope){return scope!=null&&scope.matches("[a-f0-9]{64}");}
    static byte[] hash(byte[] bytes)throws IOException{try{return MessageDigest.getInstance("SHA-256").digest(bytes);}catch(Exception e){throw new IOException(e);}}
    static void putBytes(DataOutputStream out,byte[] bytes)throws IOException{out.writeInt(bytes.length);out.write(bytes);}
    static byte[] getBytes(DataInputStream in,int max)throws IOException{int len=in.readInt();if(len<0||len>max)throw new IOException("Invalid length");byte[] b=new byte[len];in.readFully(b);return b;}
    byte[] encode()throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(TEXT_MAGIC);out.writeUTF(scope);out.writeInt(ordinal);byte[] words=text.getBytes(StandardCharsets.UTF_8);putBytes(out,words);out.write(textHash(scope,ordinal,words));
            out.writeInt(timing==null?0:timing.spans.size());
            if(timing!=null)for(WordTiming.Span w:timing.spans){out.writeInt(w.first);out.writeInt(w.end);out.writeInt(w.startMs);out.writeInt(w.endMs);}
            putBytes(out,audio);
        }
        byte[] raw=bytes.toByteArray();bytes.write(hash(raw));return bytes.toByteArray();
    }
    static StoredAudio decode(byte[] bytes,String scope,int ordinal)throws IOException{
        if(bytes.length<32||bytes.length>MAX_AUDIO+MAX_TEXT+20000)throw new IOException("Invalid record size");
        int length=bytes.length-32;
        byte[] raw=java.util.Arrays.copyOf(bytes,length);
        if(!MessageDigest.isEqual(hash(raw),java.util.Arrays.copyOfRange(bytes,length,bytes.length)))throw new IOException("Damaged audio record");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw))){
            int magic=in.readInt();if((magic!=MAGIC&&magic!=TEXT_MAGIC)||!scope.equals(in.readUTF())||ordinal!=in.readInt())throw new IOException("Wrong audio identity");
            byte[] words=getBytes(in,MAX_TEXT);
            if(magic==TEXT_MAGIC)checkTextHash(in,scope,ordinal,words);
            String text=new String(words,StandardCharsets.UTF_8);int count=in.readInt();
            if(count<0||count>WordTiming.MAX_WORDS)throw new IOException("Invalid timing");
            ArrayList<WordTiming.Span> spans=new ArrayList<>();
            for(int i=0;i<count;i++)spans.add(new WordTiming.Span(in.readInt(),in.readInt(),in.readInt(),in.readInt()));
            byte[] audio=getBytes(in,MAX_AUDIO);if(in.read()!=-1)throw new IOException("Unexpected trailing data");
            return new StoredAudio(scope,ordinal,text,audio,WordTiming.create(ordinal,WordTiming.digest(text),spans));
        }catch(IllegalArgumentException ex){throw new IOException(ex);}
    }
    private static byte[] textHash(String scope,int ordinal,byte[] words)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){out.writeUTF(scope);out.writeInt(ordinal);putBytes(out,words);}
        return hash(bytes.toByteArray());
    }
    private static void checkTextHash(DataInputStream in,String scope,int ordinal,byte[] words)throws IOException{
        byte[] expected=new byte[32];in.readFully(expected);
        if(!MessageDigest.isEqual(textHash(scope,ordinal,words),expected))throw new IOException("Damaged sentence text");
    }
    /** For reading only; playback and repair still verify the complete audio record. */
    static String readText(File file,String scope,int ordinal)throws IOException{
        String header=readTextHeader(file,scope,ordinal);
        return header!=null?header:decode(read(file,MAX_AUDIO+MAX_TEXT+20000),scope,ordinal).text;
    }
    /** Returns null for a legacy record, whose text is only verified by its complete checksum. */
    static String readTextHeader(File file,String scope,int ordinal)throws IOException{
        if(!file.isFile()||file.length()>MAX_AUDIO+MAX_TEXT+20000)throw new IOException("Saved file unavailable");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            int magic=in.readInt();
            if(magic==TEXT_MAGIC){
                if(!scope.equals(in.readUTF())||ordinal!=in.readInt())throw new IOException("Wrong text identity");
                byte[] words=getBytes(in,MAX_TEXT);checkTextHash(in,scope,ordinal,words);
                if(words.length==0)throw new IOException("Empty sentence");
                return new String(words,StandardCharsets.UTF_8);
            }
            if(magic!=MAGIC)throw new IOException("Wrong audio identity");
        }
        // Old records have only the full checksum. A reader can prefer
        // saved text pages first, then fully verify remaining legacy records.
        return null;
    }
    static byte[] read(File file,int max)throws IOException{
        if(!file.isFile()||file.length()>max)throw new IOException("Saved file unavailable");
        try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("File too large");out.write(b,0,n);}return out.toByteArray();
        }
    }
    static void atomic(File file,byte[] data)throws IOException{
        File parent=file.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Storage unavailable");
        File tmp=File.createTempFile("pending-",".tmp",parent);
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(data);out.getFD().sync();}
            try{Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException unsupported){Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING);}
        }finally{if(tmp.exists())tmp.delete();}
    }
}
