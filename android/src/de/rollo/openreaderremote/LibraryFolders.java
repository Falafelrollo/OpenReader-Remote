package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;

/** Phone-only virtual organization. Document IDs never become filesystem paths. */
final class LibraryFolders {
    static final String ROOT="";
    static final int MAX_FOLDERS=200,MAX_BOOKS=10000,MAX_NAME=80;
    static final class Folder {
        final String id,name;
        Folder(String id,String name){this.id=id;this.name=name;}
    }
    private final LinkedHashMap<String,String> folders=new LinkedHashMap<>();
    private final LinkedHashMap<String,String> membership=new LinkedHashMap<>();
    private String last=ROOT;
    static boolean validId(String id){return id!=null&&id.matches("[a-f0-9]{32}");}
    static boolean validDoc(String id){return id!=null&&id.matches("[a-f0-9]{64}");}
    static String name(String text){
        String n=text==null?"":text.trim();
        if(n.isEmpty()||n.length()>MAX_NAME)return "";
        for(int i=0;i<n.length();i++)if(Character.isISOControl(n.charAt(i)))return "";
        return n;
    }
    boolean exists(String id){return ROOT.equals(id)||folders.containsKey(id);}
    String label(String id){return ROOT.equals(id)?"Library":folders.getOrDefault(id,"");}
    boolean availableName(String value,String except){
        String n=name(value);if(n.isEmpty())return false;
        for(Map.Entry<String,String> e:folders.entrySet())if(!e.getKey().equals(except)&&e.getValue().equalsIgnoreCase(n))return false;
        return true;
    }
    boolean create(String id,String value){
        if(!validId(id)||folders.containsKey(id)||folders.size()>=MAX_FOLDERS||!availableName(value,null))return false;
        folders.put(id,name(value));return true;
    }
    boolean rename(String id,String value){
        if(!folders.containsKey(id)||!availableName(value,id))return false;
        folders.put(id,name(value));return true;
    }
    boolean remove(String id){
        if(!folders.containsKey(id))return false;
        folders.remove(id);membership.entrySet().removeIf(e->id.equals(e.getValue()));
        if(id.equals(last))last=ROOT;return true;
    }
    String folder(String doc){String id=membership.get(doc);return folders.containsKey(id)?id:ROOT;}
    int assigned(String id){int n=0;for(String f:membership.values())if(f.equals(id))n++;return n;}
    boolean move(Collection<String> ids,String destination){
        if(ids==null||!exists(destination))return false;
        LinkedHashMap<String,String> next=new LinkedHashMap<>(membership);
        for(String doc:ids){if(!validDoc(doc))return false;if(ROOT.equals(destination))next.remove(doc);else next.put(doc,destination);}
        if(next.size()>MAX_BOOKS)return false;
        membership.clear();membership.putAll(next);return true;
    }
    String last(){return exists(last)?last:ROOT;}
    boolean open(String id){if(!exists(id))return false;last=id;return true;}
    /** A normal Library open follows the currently available book, not stale browsing history.
        Partial/offline omissions and explicit navigation retain the remembered folder. */
    String openingFolder(String[] ids,int selected,boolean followCurrent){
        return followCurrent&&ids!=null&&selected>=0&&selected<ids.length&&validDoc(ids[selected])?folder(ids[selected]):last();
    }
    int focusRow(String[] ids,int selected,List<Integer> books,List<Folder> folderRows){
        if(ids==null||selected<0||selected>=ids.length)return -1;
        int at=books.indexOf(selected);
        if(at>=0)return folderRows.size()+at;
        // An explicitly opened root can show the current book's containing folder.
        String assigned=folder(ids[selected]);
        for(int i=0;i<folderRows.size();i++)if(assigned.equals(folderRows.get(i).id))return i;
        return -1;
    }
    ArrayList<Folder> list(){
        ArrayList<Folder> out=new ArrayList<>();for(Map.Entry<String,String> e:folders.entrySet())out.add(new Folder(e.getKey(),e.getValue()));
        out.sort((a,b)->natural(a.name,b.name));return out;
    }
    /** Root is unfiled books unless searching; a folder only shows its own
     * available books. Server search results stay global and transient. */
    ArrayList<Integer> visible(String[] ids,String[] titles,String active,String query,boolean serverSearch){
        ArrayList<Integer> out=new ArrayList<>();String folder=exists(active)?active:ROOT;
        boolean root=ROOT.equals(folder),searching=query!=null&&!query.trim().isEmpty();
        for(int i=0;i<Math.min(ids.length,titles.length);i++){
            String member=folder(ids[i]);
            boolean allowed=serverSearch||(!root&&folder.equals(member))||(root&&(searching||ROOT.equals(member)));
            if(allowed&&PlayerScreenModel.matchesBook(titles[i],query))out.add(i);
        }
        if(!serverSearch&&(!root||searching))out.sort((a,b)->natural(titles[a],titles[b]));
        return out;
    }
    LinkedHashMap<String,String> assignments(){return new LinkedHashMap<>(membership);}
    LibraryFolders copy(){
        LibraryFolders c=new LibraryFolders();c.folders.putAll(folders);c.membership.putAll(membership);c.last=last;return c;
    }
    private static boolean digit(char c){return c>='0'&&c<='9';}
    /** Natural numeric order without parsing to an integer, even for long digit runs. */
    static int natural(String x,String y){
        String a=(x==null?"":x).toLowerCase(Locale.ROOT),b=(y==null?"":y).toLowerCase(Locale.ROOT);
        int i=0,j=0;
        while(i<a.length()&&j<b.length()){
            char ca=a.charAt(i),cb=b.charAt(j);
            if(digit(ca)&&digit(cb)){
                int e=i,f=j;while(e<a.length()&&digit(a.charAt(e)))e++;while(f<b.length()&&digit(b.charAt(f)))f++;
                int u=i,v=j;while(u<e-1&&a.charAt(u)=='0')u++;while(v<f-1&&b.charAt(v)=='0')v++;
                int c=Integer.compare(e-u,f-v);if(c!=0)return c;
                for(int k=0;k<e-u;k++){c=Character.compare(a.charAt(u+k),b.charAt(v+k));if(c!=0)return c;}
                // Equal numeric values compare subsequent text first.
                i=e;j=f;continue;
            }
            int c=Character.compare(ca,cb);if(c!=0)return c;i++;j++;
        }
        int end=Integer.compare(a.length()-i,b.length()-j);if(end!=0)return end;
        return a.compareTo(b); // deterministic tie for different leading zero counts
    }
}
