package de.rollo.openreaderremote;

import java.util.HashSet;

/** Saved-file coverage for one book's actual local render, independent of PC render progress. */
final class LibraryDownloadStatus {
    static final LibraryDownloadStatus EMPTY=new LibraryDownloadStatus(0,0,"","");
    final int saved,total,position;final String voice,scope;final boolean finished;
    LibraryDownloadStatus(int saved,int total,String voice,String scope){
        this(saved,total,voice,scope,-1,false);
    }
    LibraryDownloadStatus(int saved,int total,String voice,String scope,int position,boolean finished){
        this.total=Math.max(0,total);this.saved=Math.max(0,Math.min(this.total,saved));this.voice=voice==null?"":voice;this.scope=scope==null?"":scope;
        this.position=position>=0&&position<this.total?position:-1;this.finished=finished&&this.total>0;
    }
    String readingLabel(){return finished?"Finished":position<0?"":Math.min(99,(int)(100L*position/total))+"% read";}
    boolean stored(){return total>0&&saved==total;}
    boolean partial(){return saved>0&&!stored();}
    int percent(){return total==0?0:(int)((100L*saved)/total);}
    String label(){return saved>0&&percent()==0?"<1%":percent()+"%";}
    boolean same(LibraryDownloadStatus other){return other!=null&&saved==other.saved&&total==other.total&&position==other.position&&finished==other.finished&&voice.equals(other.voice)&&scope.equals(other.scope);}
    static int countFiles(String[] names,int count){
        if(names==null||count<=0)return 0;
        HashSet<Integer> found=new HashSet<>();
        for(String name:names){
            if(name==null||!name.endsWith(".ora"))continue;
            String value=name.substring(0,name.length()-4);
            if(value.isEmpty()||value.length()>10||value.length()>1&&value.charAt(0)=='0')continue;
            boolean digits=true;for(int k=0;k<value.length();k++)if(value.charAt(k)<'0'||value.charAt(k)>'9'){digits=false;break;}
            if(!digits)continue;
            try{int n=Integer.parseInt(value);if(n>=0&&n<count)found.add(n);}catch(NumberFormatException ignored){}
        }
        return found.size();
    }
}
