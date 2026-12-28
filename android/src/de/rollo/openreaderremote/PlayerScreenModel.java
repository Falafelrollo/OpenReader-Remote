package de.rollo.openreaderremote;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Presentation-only helpers. Do not modify the original title used by playback. */
final class PlayerScreenModel {
    static final class BookTitle {
        final String title,subtitle;
        BookTitle(String title,String subtitle){this.title=title;this.subtitle=subtitle;}
    }
    static BookTitle title(String raw){
        String value=raw==null?"":raw.trim();
        String lower=value.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".epub")||lower.endsWith(".mobi")||lower.endsWith(".azw3")||lower.endsWith(".pdf")||lower.endsWith(".txt"))value=value.substring(0,value.lastIndexOf('.')).trim();
        if(value.isEmpty())return new BookTitle("No book selected","");
        int split=value.toLowerCase(Locale.ROOT).indexOf(" - part ");
        if(split>0){
            String rest=value.substring(split+3);
            int range=rest.lastIndexOf(" (");
            if(range>=0&&rest.endsWith(")")){
                String number=rest.substring(range+2,rest.length()-1);
                if(number.matches("[0-9]+-[0-9]+")){
                    try{String[] ends=number.split("-");rest=rest.substring(0,range)+"  \u00b7  Chapters "+Integer.parseInt(ends[0])+"-"+Integer.parseInt(ends[1]);}catch(NumberFormatException ignored){}
                }
            }
            return new BookTitle(value.substring(0,split),rest);
        }
        return new BookTitle(value,"");
    }
    static int previewLines(boolean wide,int screenHeightDp){return wide?(screenHeightDp>=400?3:2):4;}
    static int previewHeight(int lines,int lineHeight,int finalLine,int padding){
        return Math.max(1,Math.max(0,lines-1)*lineHeight+finalLine+padding);
    }
    /** Keep the full spoken line(s) in view, with the smallest necessary movement. */
    static int followPreview(int scroll,int viewport,int content,int top,int bottom){
        int max=Math.max(0,content-viewport);
        int next=Math.max(0,Math.min(max,scroll));
        if(viewport<=0||top<0||bottom<=top)return next;
        if(top<next||bottom-top>viewport)next=top;
        else if(bottom>next+viewport)next=bottom-viewport;
        return Math.max(0,Math.min(max,next));
    }
    static int progress(int ordinal,int count){return count<=0?0:(int)Math.round(10000d*Math.max(0,Math.min((long)count,(long)ordinal+1))/count);}
    static float iconGroupTop(float height,float icon,float gap,float text){return Math.max(0,(height-icon-gap-text)/2f);}
    static int currentBook(String[] ids,String id){if(ids==null||id==null||id.isEmpty())return -1;for(int i=0;i<ids.length;i++)if(id.equals(ids[i]))return i;return -1;}
    static final class Preview {
        private String id="";private int count;private final TreeMap<Integer,String> rows=new TreeMap<>();
        boolean matches(String id,int count){return this.id.equals(id)&&this.count==count;}
        void reset(String id,int count){this.id=id;this.count=count;rows.clear();}
        void replace(String id,int count,Map<Integer,String> values){
            if(!matches(id,count)||values.size()>100)return;
            rows.clear();for(Map.Entry<Integer,String> e:values.entrySet())if(e.getKey()>=0&&e.getKey()<count&&e.getValue()!=null)rows.put(e.getKey(),e.getValue());
        }
        String get(int ordinal){return rows.get(ordinal);}
    }
}
