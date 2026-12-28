package de.rollo.openreaderremote;
import java.io.IOException;
import java.util.*;

public final class LibraryPaginationTest {
    private static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    private static List<String> range(int start,int count){
        ArrayList<String> data=new ArrayList<>();for(int i=start;i<start+count;i++)data.add("id-"+i);return data;
    }
    private static LibraryPagination.Page<String> page(int start,int count,boolean more,String cursor){
        return new LibraryPagination.Page<>(range(start,count),more,cursor);
    }
    public static void main(String[] args)throws Exception{
        int[] calls={0};
        LibraryPagination.Result<String> r=LibraryPagination.collect(page(0,200,true,"cursor-a"),cursor->{
            calls[0]++;
            if(cursor.equals("cursor-a"))return page(199,200,true,"cursor-b");
            check(cursor.equals("cursor-b"),"unexpected cursor");
            return page(399,17,false,null);
        },id->id);
        check(r.data.size()==416&&!r.more&&calls[0]==2,"more than 200; deduplicate overlap");
        calls[0]=0;
        r=LibraryPagination.collect(page(0,200,true,null),cursor->{calls[0]++;throw new AssertionError("legacy bridge must not page");},id->id);
        check(r.data.size()==200&&r.more&&calls[0]==0&&r.nextCursor==null,"legacy more preserved");
        r=LibraryPagination.collect(page(0,200,true,"again"),cursor->{calls[0]++;return page(200,200,true,"again");},id->id);
        check(r.data.size()==400&&r.more&&calls[0]==1&&r.nextCursor==null,"repeated cursor guard");
        calls[0]=0;
        r=LibraryPagination.collect(page(0,200,true,"c-0"),cursor->{int i=++calls[0];return page(i*200,200,true,"c-"+i);},id->id);
        check(r.data.size()==5000&&r.more&&calls[0]==24&&r.nextCursor.equals("c-24"),"page/item caps");
        r=LibraryPagination.collect(page(0,5001,false,null),cursor->{throw new AssertionError();},id->id);
        check(r.data.size()==5000&&r.more,"oversized first page bounded");
        r=LibraryPagination.collect(page(0,200,true,"network"),cursor->{throw new IOException("dropped");},id->id);
        check(r.data.size()==200&&r.more&&r.nextCursor.equals("network"),"later-page error retains partial results");
        calls[0]=0;
        r=LibraryPagination.collect(page(0,10,true,"bad\ncursor"),cursor->{calls[0]++;throw new AssertionError();},id->id);
        check(r.data.size()==10&&r.more&&calls[0]==0,"invalid cursor not used");
        check(LibraryPagination.validCursor("opaque+_=/next&sort=author#fragment"),"opaque delimiters accepted for encoded transport");
        check(!LibraryPagination.validCursor(" leading")&&!LibraryPagination.validCursor("\u0000")&&
            !LibraryPagination.validCursor(new String(new char[1025]).replace('\0','x')),"cursor validation");
        calls[0]=0;final boolean[] online={true};
        r=LibraryPagination.collect(page(0,200,true,"mode-switch"),cursor->{calls[0]++;online[0]=false;return page(200,100,true,"must-not-fetch");},id->id,()->online[0]);
        check(r.data.size()==300&&r.more&&calls[0]==1,"offline switch stops the next page");
        try{
            LibraryPagination.collect(page(0,200,true,"interrupt"),cursor->{throw new InterruptedException();},id->id);
            throw new AssertionError("cancellation must propagate");
        }catch(InterruptedException expected){}
        System.out.println("LibraryPagination tests passed");
    }
}
