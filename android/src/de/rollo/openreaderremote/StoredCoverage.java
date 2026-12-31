package de.rollo.openreaderremote;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Validate actual records, not just filenames. Avoid rehashing unchanged files on every library refresh. */
final class StoredCoverage {
    private static final int MAX_STAMPS=64000;
    private static final class Stamp {
        final long size,modified,checked;final boolean valid;final String scope;final int ordinal;
        Stamp(File f,String scope,int ordinal,boolean valid){this(f.length(),f.lastModified(),scope,ordinal,valid);}
        Stamp(long size,long modified,String scope,int ordinal,boolean valid){this.size=size;this.modified=modified;this.scope=scope;this.ordinal=ordinal;this.valid=valid;checked=System.nanoTime();}
        boolean matches(File f,String render,int n){return f.isFile()&&size==f.length()&&modified==f.lastModified()&&scope.equals(render)&&ordinal==n;}
    }
    private final Map<String,Stamp> stamps=new LinkedHashMap<String,Stamp>(128,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Stamp> e){return size()>MAX_STAMPS;}
    };
    void forget(File file){synchronized(stamps){stamps.remove(file.getAbsolutePath());}}
    void written(File file,String render,int ordinal){synchronized(stamps){stamps.put(file.getAbsolutePath(),new Stamp(file,render,ordinal,true));}}
    void clear(){synchronized(stamps){stamps.clear();}}
    boolean valid(File file,String render,int ordinal,boolean force){
        if(!file.isFile()||!StoredAudio.validScope(render)||ordinal<0)return false;
        String key=file.getAbsolutePath();
        if(!force){synchronized(stamps){Stamp hit=stamps.get(key);if(hit!=null&&System.nanoTime()-hit.checked<900_000_000_000L&&hit.matches(file,render,ordinal))return hit.valid;}}
        Stamp before=new Stamp(file,render,ordinal,false);
        boolean ok=false;
        try{StoredAudio.decode(StoredAudio.read(file,StoredAudio.MAX_AUDIO+StoredAudio.MAX_TEXT+20000),render,ordinal);ok=true;}catch(Exception ignored){}
        if(!before.matches(file,render,ordinal)){forget(file);return false;} // changed during the scan
        synchronized(stamps){if(before.matches(file,render,ordinal))stamps.put(key,new Stamp(before.size,before.modified,render,ordinal,ok));}
        return ok;
    }
    static ArrayList<Integer> ordinals(File folder,int count){
        ArrayList<Integer> result=new ArrayList<>();String[] list=folder.list();
        if(list==null||count<=0)return result;
        for(String name:list){
            if(name==null||!name.endsWith(".ora"))continue;
            String value=name.substring(0,name.length()-4);
            if(value.isEmpty()||value.length()>10||value.length()>1&&value.charAt(0)=='0')continue;
            boolean digits=true;for(int k=0;k<value.length();k++)if(value.charAt(k)<'0'||value.charAt(k)>'9'){digits=false;break;}
            if(!digits)continue;
            try{int n=Integer.parseInt(value);if(n>=0&&n<count)result.add(n);}catch(NumberFormatException ignored){}
        }
        Collections.sort(result);return result;
    }
    int count(File folder,String render,int count){return count(folder,render,count,()->false);}
    // A canceled library scan is not a partial verified count.
    int count(File folder,String render,int count,BooleanSupplier cancelled){
        if(cancelled.getAsBoolean())return -1;
        int saved=0;for(int n:ordinals(folder,count)){
            if(cancelled.getAsBoolean())return -1;
            if(valid(new File(folder,n+".ora"),render,n,false))saved++;
        }
        return cancelled.getAsBoolean()?-1:saved;
    }
    boolean complete(File folder,String render,int start,int end){
        if(start<0||end<=start||!new File(folder,"complete-"+start+"-"+end).isFile())return false;
        // A completion marker is only a hint; force a checksum verification
        // before any explicit download is skipped as already complete.
        for(int n=start;n<end;n++)if(!valid(new File(folder,n+".ora"),render,n,true))return false;
        return true;
    }
}
