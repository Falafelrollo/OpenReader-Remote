package de.rollo.openreaderremote;
import java.util.*;

public class LibraryFoldersTest {
    private static int n;
    private static void yes(boolean v){if(!v)throw new AssertionError("Folder check "+n);++n;}
    private static String id(int n){return String.format(Locale.ROOT,"%032x",n);}
    private static String doc(int n){return String.format(Locale.ROOT,"%064x",n);}
    public static void main(String[] args){
        LibraryFolders f=new LibraryFolders();String first=id(1),second=id(2);
        yes(f.last().equals("")&&f.list().isEmpty());yes(f.create(first,"  Archive  "));yes(f.label(first).equals("Archive"));
        yes(!f.create(second,"archive"));yes(!f.create("bad","Another"));yes(!f.create(second," \n "));yes(f.create(second,"Winter"));
        yes(!f.rename(first,"WINTER"));yes(f.rename(first,"Archive 2"));yes(f.label(first).equals("Archive 2"));
        yes(f.open(first));yes(f.last().equals(first));yes(!f.open(id(3)));yes(f.last().equals(first));
        yes(f.move(Arrays.asList(doc(1),doc(2)),first));yes(f.assigned(first)==2&&f.folder(doc(1)).equals(first));
        yes(f.move(Arrays.asList(doc(2),doc(3)),second));yes(f.assigned(first)==1&&f.assigned(second)==2);
        yes(!f.move(Arrays.asList(doc(1),"invalid"),second));yes(f.folder(doc(1)).equals(first));
        yes(!f.move(Collections.singletonList(doc(1)),id(9)));yes(f.folder(doc(1)).equals(first));
        yes(f.move(Collections.singletonList(doc(2)),LibraryFolders.ROOT));yes(f.folder(doc(2)).equals(""));
        yes(f.move(Arrays.asList(doc(4),doc(4),doc(5)),first));yes(f.assigned(first)==3);
        // Given a library response in PC order, unfiled order stays intact and
        // folder entries are naturally sorted, including when a page omits books.
        String[] ids={doc(5),doc(2),doc(4),doc(3),doc(1),doc(6)};
        String[] titles={"Archive Part 10","Other B","Archive Part 2","Winter Part 1","Archive Part 001","Other A"};
        yes(f.visible(ids,titles,"","",false).equals(Arrays.asList(1,5)));
        yes(f.visible(ids,titles,first,"",false).equals(Arrays.asList(4,2,0)));
        yes(f.visible(ids,titles,first,"part 10",false).equals(Arrays.asList(0)));
        yes(f.visible(ids,titles,"","archive",false).equals(Arrays.asList(4,2,0)));
        yes(f.visible(ids,titles,second,"",false).equals(Arrays.asList(3)));
        yes(f.visible(ids,titles,first,"",true).equals(Arrays.asList(0,1,2,3,4,5)));
        yes(f.visible(new String[]{doc(1)},new String[]{"Archive Part 001"},first,"",false).equals(Arrays.asList(0)));
        // A normal reopening follows the current book, including a different
        // folder, root, or saved-only/partial response. Search and explicit
        // navigation retain browse history; opening does not mutate it.
        yes(f.last().equals(first));
        yes(f.openingFolder(ids,3,true).equals(second));
        yes(f.openingFolder(ids,1,true).equals(LibraryFolders.ROOT));
        yes(f.openingFolder(ids,-1,true).equals(first));
        yes(f.openingFolder(ids,ids.length,true).equals(first));
        yes(f.openingFolder(new String[]{"invalid"},0,true).equals(first));
        yes(f.openingFolder(ids,3,false).equals(first));
        yes(f.last().equals(first));
        String[] partial={doc(3)};
        yes(f.openingFolder(partial,PlayerScreenModel.currentBook(partial,doc(1)),true).equals(first));
        yes(f.openingFolder(partial,0,true).equals(second));
        yes(f.focusRow(ids,0,f.visible(ids,titles,first,"",false),Collections.emptyList())==2); // natural sorted index
        yes(f.focusRow(ids,1,f.visible(ids,titles,"","",false),f.list())==2); // folders precede unfiled books
        yes(f.focusRow(ids,3,f.visible(ids,titles,"","",false),f.list())==1); // explicit root focuses containing folder
        yes(f.focusRow(ids,3,f.visible(ids,titles,first,"",false),Collections.emptyList())==-1); // other folder remains where opened
        yes(f.focusRow(ids,3,f.visible(ids,titles,first,"",true),Collections.emptyList())==3); // global server search
        yes(f.focusRow(ids,-1,f.visible(ids,titles,"","",false),f.list())==-1);
        yes(f.assigned(first)==3); // no pruning when offline or partial
        LibraryFolders copy=f.copy();yes(copy.remove(first));yes(copy.last().equals("")&&copy.folder(doc(1)).equals(""));
        yes(f.folder(doc(1)).equals(first)&&f.last().equals(first));yes(f.assigned(second)==1);
        yes(copy.assigned(second)==1&&copy.folder(doc(3)).equals(second));
        yes(!copy.remove("")&&!copy.rename("","Empty"));
        yes(copy.open(second));yes(copy.last().equals(second));yes(copy.remove(second));yes(copy.last().equals(""));
        yes(copy.assignments().isEmpty());
        yes(LibraryFolders.natural("Part 2","Part 10")<0);yes(LibraryFolders.natural("Part 0002","Part 0010")<0);
        yes(LibraryFolders.natural("Part 9999999999999999999","Part 10000000000000000000")<0);
        yes(LibraryFolders.natural("Part 2 - Chapter 10","Part 02 - Chapter 2")>0);
        yes(LibraryFolders.natural("Book 1","book 1")==0);
        List<String> sort=new ArrayList<>(Arrays.asList("Part 20","Part 100","Part 3","Part 1","Part 010","Part 2"));
        sort.sort(LibraryFolders::natural);yes(sort.equals(Arrays.asList("Part 1","Part 2","Part 3","Part 010","Part 20","Part 100")));
        for(String a:sort)for(String b:sort)yes(Integer.signum(LibraryFolders.natural(a,b))==-Integer.signum(LibraryFolders.natural(b,a)));
        System.out.println(n+" virtual folder, bulk assignment, last-folder, offline and numeric ordering checks passed");
    }
}
