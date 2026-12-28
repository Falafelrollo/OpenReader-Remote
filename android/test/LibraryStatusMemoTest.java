package de.rollo.openreaderremote;

public class LibraryStatusMemoTest {
    private static int n;
    private static void yes(boolean v){if(!v)throw new AssertionError("Memo check "+n);++n;}
    public static void main(String[] args){
        LibraryStatusMemo memo=new LibraryStatusMemo();String host="host",loc="internal",doc="book";
        LibraryDownloadStatus done=new LibraryDownloadStatus(10,10,"voice","scope");
        yes(memo.get(host,loc,doc)==null);
        long first=memo.revision();yes(memo.put(host,loc,doc,first,done));
        yes(memo.get(host,loc,doc).stored());yes(memo.get(host,"sd",doc)==null);yes(memo.get("other",loc,doc)==null);yes(memo.get(host,loc,"next")==null);
        yes(memo.put(host,loc,"empty",first,LibraryDownloadStatus.EMPTY));yes(memo.get(host,loc,"empty")==LibraryDownloadStatus.EMPTY);
        memo.invalidate(host,loc,doc);yes(memo.get(host,loc,doc)==null);yes(!memo.put(host,loc,doc,first,done));
        yes(memo.get(host,loc,"empty")==LibraryDownloadStatus.EMPTY);
        long fresh=memo.revision();yes(memo.put(host,loc,doc,fresh,done));yes(memo.get(host,loc,doc).stored());
        memo.clear();yes(memo.get(host,loc,doc)==null&&memo.get(host,loc,"empty")==null);yes(!memo.put(host,loc,doc,fresh,done));
        yes(memo.put(host,loc,doc,memo.revision(),done));
        System.out.println(n+" verified-status caching, scope and invalidation checks passed");
    }
}
