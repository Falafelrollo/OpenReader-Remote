package de.rollo.openreaderremote;
import java.util.Arrays;
public final class DownloadQueueTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static DownloadQueue.Item book(char ch){char[] id=new char[64];Arrays.fill(id,ch);return new DownloadQueue.Item(new String(id),"Book "+ch);}
    public static void main(String[] args){
        DownloadQueue.Item a=book('a'),b=book('b'),c=book('c');
        DownloadQueue q=new DownloadQueue(Arrays.asList(a,b,a));check(q.size()==2&&q.first().equals(a));
        check(!q.append(a)&&q.append(c)&&q.index(c.doc)==2);
        DownloadQueue.Item refresh=new DownloadQueue.Item(a.doc,a.title,true);
        check(!a.equals(refresh)&&refresh.refresh&&!a.refresh);
        check(!q.append(refresh)); // no simultaneous actions on the same book
        DownloadQueue mixed=new DownloadQueue(Arrays.asList(refresh,b,c));
        check(mixed.first().refresh&&mixed.remove(a.doc)&&!mixed.first().refresh);
        mixed.prepend(refresh);check(mixed.list().get(0).refresh);
        q.prepend(b);check(q.first().equals(b)&&q.size()==3);
        check(q.remove(b.doc)&&q.first().equals(a));
        q.clearExcept(c.doc);check(q.size()==1&&q.first().equals(c));
        q.clearExcept("");check(q.first()==null);
        check(new DownloadQueue(Arrays.asList(a,c)).list().equals(Arrays.asList(a,c)));
        try{new DownloadQueue.Item("not-a-doc","Bad");throw new AssertionError();}catch(IllegalArgumentException expected){}
        for(boolean success:new boolean[]{false,true})for(boolean cancelled:new boolean[]{false,true})for(boolean paused:new boolean[]{false,true})
            check(DownloadQueue.shouldAdvance(success,cancelled,paused)==(success&&!cancelled&&!paused));
        System.out.println("DownloadQueue tests passed");
    }
}
