package de.rollo.openreaderremote;

public class LibraryStatusMemoTest {
    private static int n;
    private static void yes(boolean v){if(!v)throw new AssertionError("Memo check "+n);++n;}
    public static void main(String[] args){
        LibraryStatusMemo memo=new LibraryStatusMemo();String host="host",loc="internal",doc="book";
        LibraryDownloadStatus done=new LibraryDownloadStatus(10,10,"voice","scope");
        yes(memo.get(host,loc,doc)==null);
        long first=memo.revision(host,loc,doc);yes(memo.put(host,loc,doc,first,done));
        yes(memo.get(host,loc,doc).stored());yes(memo.get(host,"sd",doc)==null);yes(memo.get("other",loc,doc)==null);yes(memo.get(host,loc,"next")==null);
        long empty=memo.revision(host,loc,"empty");
        yes(memo.put(host,loc,"empty",empty,LibraryDownloadStatus.EMPTY));yes(memo.get(host,loc,"empty")==LibraryDownloadStatus.EMPTY);
        long mutation=memo.mutation(host,loc,doc);
        memo.modified(host,loc,doc);yes(mutation!=memo.mutation(host,loc,doc));yes(first==memo.revision(host,loc,doc));
        yes(memo.get(host,loc,doc).stored());yes(memo.revision(host,loc,"empty")==empty);
        memo.invalidate(host,loc,doc);yes(memo.get(host,loc,doc)==null);yes(!memo.put(host,loc,doc,first,done));
        yes(memo.get(host,loc,"empty")==LibraryDownloadStatus.EMPTY);yes(memo.put(host,loc,"empty",empty,LibraryDownloadStatus.EMPTY));
        long fresh=memo.revision(host,loc,doc);yes(memo.put(host,loc,doc,fresh,done));yes(memo.get(host,loc,doc).stored());
        yes(memo.put(host,loc,doc,fresh,done,1000));yes(!memo.due(host,loc,doc,1000));
        yes(memo.due(host,loc,doc,1000+LibraryStatusIndex.MAX_AGE_MS));yes(memo.due(host,loc,doc,999));
        memo.clear();yes(memo.get(host,loc,doc)==null&&memo.get(host,loc,"empty")==null);yes(!memo.put(host,loc,doc,fresh,done));
        yes(memo.put(host,loc,doc,memo.revision(host,loc,doc),done));
        System.out.println(n+" verified-status caching, scope and concurrent invalidation checks passed");
    }
}
