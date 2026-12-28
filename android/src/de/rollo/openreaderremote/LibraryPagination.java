package de.rollo.openreaderremote;
import java.nio.charset.StandardCharsets;
import java.util.*;
// A pure paging loop keeps the network/UI adapter small and testable on
// the JVM. Preserve partial-list status on old bridges, broken cursors,
// a later-page network error, or the defensive page/item caps.
final class LibraryPagination {
    static final int MAX_PAGES=25,MAX_ITEMS=5000,MAX_CURSOR_BYTES=1024;
    interface Fetch<T> {Page<T> get(String cursor)throws Exception;}
    interface Identity<T> {String id(T item);}
    interface Allowed {boolean get();}
    static final class Page<T> {
        final List<T> data;final boolean more;final String nextCursor;
        Page(List<T> data,boolean more,String nextCursor){this.data=data;this.more=more||nextCursor!=null;this.nextCursor=nextCursor;}
    }
    static final class Result<T> {
        final List<T> data;final boolean more;final String nextCursor;
        Result(List<T> data,boolean more,String nextCursor){this.data=data;this.more=more;this.nextCursor=nextCursor;}
    }
    static boolean validCursor(String cursor){
        if(cursor==null||cursor.isEmpty()||!cursor.equals(cursor.trim())||cursor.getBytes(StandardCharsets.UTF_8).length>MAX_CURSOR_BYTES)return false;
        for(int i=0;i<cursor.length();){
            int cp=cursor.codePointAt(i),type=Character.getType(cp);i+=Character.charCount(cp);
            if(type==Character.CONTROL||type==Character.FORMAT||type==Character.SURROGATE||
                type==Character.PRIVATE_USE||type==Character.UNASSIGNED||type==Character.LINE_SEPARATOR||type==Character.PARAGRAPH_SEPARATOR||
                (type==Character.SPACE_SEPARATOR&&cp!=' '))return false;
        }
        return true;
    }
    static <T> Result<T> collect(Page<T> first,Fetch<T> fetch,Identity<T> identity)throws Exception{return collect(first,fetch,identity,()->true);}
    static <T> Result<T> collect(Page<T> first,Fetch<T> fetch,Identity<T> identity,Allowed allowed)throws Exception{
        ArrayList<T> out=new ArrayList<>();HashSet<String> ids=new HashSet<>(),cursors=new HashSet<>();
        Page<T> page=first;int pages=0;
        while(page!=null){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException("Library loading cancelled");
            ++pages;
            for(T item:page.data){
                String id=identity.id(item);
                if(id==null||!ids.add(id))continue;
                if(out.size()>=MAX_ITEMS)return new Result<>(out,true,null);
                out.add(item);
            }
            if(!page.more)return new Result<>(out,false,null);
            String next=page.nextCursor;
            if(!validCursor(next)||!cursors.add(next))return new Result<>(out,true,null);
            if(pages>=MAX_PAGES||out.size()>=MAX_ITEMS||!allowed.get())return new Result<>(out,true,next);
            try{page=fetch.get(next);}
            catch(Exception e){
                if(e instanceof InterruptedException||Thread.currentThread().isInterrupted())throw e;
                return new Result<>(out,true,next);
            }
        }
        return new Result<>(out,true,null);
    }
}
