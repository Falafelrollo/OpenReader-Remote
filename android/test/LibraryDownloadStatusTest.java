package de.rollo.openreaderremote;
public final class LibraryDownloadStatusTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(!LibraryDownloadStatus.EMPTY.stored()&&!LibraryDownloadStatus.EMPTY.partial());
        LibraryDownloadStatus a=new LibraryDownloadStatus(1,1000,"voice","scope");check(a.partial()&&a.label().equals("<1%"));
        LibraryDownloadStatus b=new LibraryDownloadStatus(49,100,"voice","scope");check(b.label().equals("49%")&&!b.stored());
        LibraryDownloadStatus c=new LibraryDownloadStatus(100,100,"voice","scope");check(c.stored()&&c.percent()==100&&!c.partial());
        check(c.same(new LibraryDownloadStatus(100,100,"voice","scope"))&&!c.same(new LibraryDownloadStatus(100,100,"voice","other")));
        check(LibraryDownloadStatus.countFiles(new String[]{"0.ora","0.ora","1.ora","2.ora","03.ora","-1.ora","3.txt","4.ora","pending-a.tmp","complete-0-4"},4)==3);
        check(LibraryDownloadStatus.countFiles(null,5)==0);
        System.out.println("LibraryDownloadStatus tests passed");
    }
}
