package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.List;

/** Ordered, duplicate-free book queue within one paired PC and storage location. */
final class DownloadQueue {
    static final int MAX=200;
    static final class Item {
        final String doc,title;final boolean refresh;
        Item(String doc,String title){this(doc,title,false);}
        Item(String doc,String title,boolean refresh){
            if(doc==null||!doc.matches("[a-f0-9]{64}")||title==null||title.isEmpty())throw new IllegalArgumentException("Invalid queued book");
            this.doc=doc;this.title=title.length()>512?title.substring(0,512):title;this.refresh=refresh;
        }
        @Override public boolean equals(Object other){return other instanceof Item&&doc.equals(((Item)other).doc)&&title.equals(((Item)other).title)&&refresh==((Item)other).refresh;}
        @Override public int hashCode(){return doc.hashCode();}
    }
    private final ArrayList<Item> items=new ArrayList<>();
    DownloadQueue(List<Item> list){if(list!=null)for(Item i:list)append(i);}
    boolean append(Item item){if(item==null||items.size()>=MAX||index(item.doc)>=0)return false;items.add(item);return true;}
    void prepend(Item item){if(item==null)return;int n=index(item.doc);if(n>=0)items.remove(n);if(items.size()<MAX)items.add(0,item);}
    int index(String doc){for(int i=0;i<items.size();i++)if(items.get(i).doc.equals(doc))return i;return -1;}
    boolean remove(String doc){int i=index(doc);if(i<0)return false;items.remove(i);return true;}
    void clearExcept(String active){items.removeIf(i->!i.doc.equals(active));}
    Item first(){return items.isEmpty()?null:items.get(0);}
    ArrayList<Item> list(){return new ArrayList<>(items);}
    int size(){return items.size();}
    static boolean shouldAdvance(boolean success,boolean cancelled,boolean paused){return success&&!cancelled&&!paused;}
}
