package de.rollo.openreaderremote;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class StoredAudioTest {
    private static int checks;
    private static void ok(boolean b){if(!b)throw new AssertionError("check "+checks);checks++;}
    private static void reject(byte[] bytes,String scope,int n)throws Exception{
        try{StoredAudio.decode(bytes,scope,n);throw new AssertionError("accepted invalid stored record");}catch(IOException expected){checks++;}
    }
    public static void main(String[] args)throws Exception{
        String scope=WordTiming.digest("pc-book-voice-model"),other=WordTiming.digest("edited-book-voice");
        String text="Hello \\u03b1 world.";
        byte[] mp3=new byte[16384];new Random(19).nextBytes(mp3);
        WordTiming timing=WordTiming.create(7,WordTiming.digest(text),Arrays.asList(new WordTiming.Span(0,5,10,200),new WordTiming.Span(6,7,230,380),new WordTiming.Span(8,14,410,890)));
        StoredAudio a=new StoredAudio(scope,7,text,mp3,timing);byte[] encoded=a.encode();
        File dir=Files.createTempDirectory("openreader-stored-audio-test").toFile();File f=new File(dir,"7.ora");
        try{
            StoredAudio.atomic(f,encoded);
            // New reader of the actual file, with no network or session token.
            StoredAudio b=StoredAudio.decode(StoredAudio.read(f,StoredAudio.MAX_AUDIO+StoredAudio.MAX_TEXT+20000),scope,7);
            ok(Arrays.equals(mp3,b.audio));ok(b.text.equals(text));ok(b.timing.matches(text));ok(b.timing.at(300).first==6);
            ok(StoredAudio.readText(f,scope,7).equals(text));
            byte[] damagedText=encoded.clone();damagedText[4+2+64+4+4]^=1;StoredAudio.atomic(f,damagedText);
            try{StoredAudio.readText(f,scope,7);throw new AssertionError("Corrupt text accepted");}catch(IOException expected){checks++;}
            byte[] damagedAudio=encoded.clone();damagedAudio[damagedAudio.length-40]^=1;StoredAudio.atomic(f,damagedAudio);
            ok(StoredAudio.readText(f,scope,7).equals(text));reject(damagedAudio,scope,7); // text display cannot authorize audio
            ByteArrayOutputStream oldBytes=new ByteArrayOutputStream();
            try(DataOutputStream old=new DataOutputStream(oldBytes)){
                old.writeInt(StoredAudio.MAGIC);old.writeUTF(scope);old.writeInt(7);
                StoredAudio.putBytes(old,text.getBytes(java.nio.charset.StandardCharsets.UTF_8));old.writeInt(0);StoredAudio.putBytes(old,mp3);
            }
            byte[] oldRecord=oldBytes.toByteArray();oldBytes.write(StoredAudio.hash(oldRecord));
            StoredAudio.atomic(f,oldBytes.toByteArray());
            ok(StoredAudio.readText(f,scope,7).equals(text));
            ok(Arrays.equals(StoredAudio.decode(oldBytes.toByteArray(),scope,7).audio,mp3));
            StoredAudio.atomic(f,encoded);
            for(double speed:new double[]{0.5,1,1.4,2,3}){
                ok(b.timing.at((int)Math.round(300/speed*speed)).first==6);
            }
            reject(encoded,other,7);reject(encoded,scope,8);
            for(int i:new int[]{0,5,20,encoded.length/2,encoded.length-1}){byte[] corrupt=encoded.clone();corrupt[i]^=1;reject(corrupt,scope,7);}
            reject(Arrays.copyOf(encoded,encoded.length-1),scope,7);reject(Arrays.copyOf(encoded,30),scope,7);
            StoredAudio without=new StoredAudio(scope,7,"Different.",mp3,timing);ok(without.timing==null);
            StoredAudio.atomic(f,without.encode());StoredAudio reread=StoredAudio.decode(StoredAudio.read(f,StoredAudio.MAX_AUDIO+StoredAudio.MAX_TEXT+20000),scope,7);
            ok(reread.text.equals("Different."));ok(reread.timing==null);ok(dir.list().length==1);
        }finally{Files.deleteIfExists(f.toPath());Files.deleteIfExists(dir.toPath());}
        System.out.println("StoredAudio checks: "+checks);
    }
}
