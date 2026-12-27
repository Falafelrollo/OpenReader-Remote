package de.rollo.openreaderremote;
import java.util.Map;
import java.util.TreeMap;
public class ReaderTextWindowTest{
    private static int n;
    private static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);n++;}
    private static TreeMap<Integer,String> rows(int first,int last){TreeMap<Integer,String> r=new TreeMap<>();for(int i=first;i<=last;i++)r.put(i,"Example sentence "+i);return r;}
    public static void main(String[] args){
        yes(ReaderTextWindow.edge(1,8,100,80,179,900,-1)==-1,"near earlier edge");
        yes(ReaderTextWindow.edge(89,8,100,80,179,900,1)==1,"near later edge");
        yes(ReaderTextWindow.edge(30,8,100,80,179,900,1)==0,"middle no request");
        yes(ReaderTextWindow.edge(0,6,100,0,99,900,-1)==0,"start of book no earlier request");
        yes(ReaderTextWindow.edge(95,5,100,800,899,900,1)==0,"end of book no later request");
        yes(ReaderTextWindow.edge(100,1,100,800,899,900,1)==0,"footer isn't a sentence");
        yes(ReaderTextWindow.edge(0,4,8,80,87,900,-1)==-1,"both edges scroll direction earlier");
        yes(ReaderTextWindow.edge(0,4,8,80,87,900,1)==1,"both edges scroll direction later");
        yes(ReaderTextWindow.request(-1,5,900)==0&&ReaderTextWindow.request(-1,100,900)==40,"earlier window overlaps");
        yes(ReaderTextWindow.request(1,200,900)==216&&ReaderTextWindow.request(1,895,900)==899,"later window overlaps");
        yes(ReaderTextWindow.request(-1,0,900)==-1&&ReaderTextWindow.request(1,899,900)==-1,"book boundaries");
        TreeMap<Integer,String> old=rows(100,199),earlier=rows(20,119),later=rows(195,294);
        TreeMap<Integer,String> m=ReaderTextWindow.merge(old,earlier,-1,105,110);
        yes(m.firstKey()==20&&m.lastKey()==199&&m.size()==180&&m.containsKey(105),"prepend preserves visible anchor and deduplicates");
        m=ReaderTextWindow.merge(old,later,1,190,195);
        yes(m.firstKey()==100&&m.lastKey()==294&&m.size()==195&&m.containsKey(190),"append preserves visible anchor");
        m=ReaderTextWindow.merge(rows(100,499),rows(495,594),1,480,490);
        yes(m.size()==400&&m.lastKey()==594&&m.containsKey(480)&&m.containsKey(490),"append evicts distant earlier text");
        m=ReaderTextWindow.merge(rows(100,499),rows(20,119),-1,110,120);
        yes(m.size()==400&&m.firstKey()==20&&m.containsKey(110)&&m.containsKey(120),"prepend evicts distant later text");
        m=ReaderTextWindow.merge(rows(100,499),rows(495,594),1,100,110);
        yes(m.size()==400&&m.firstKey()==100&&m.containsKey(110),"direction reversal preserves old edge");
        m=ReaderTextWindow.merge(old,rows(600,699),0,620,625);
        yes(m.size()==100&&m.firstKey()==600&&!m.containsKey(100),"far seek replaces disconnected window");
        yes(!ReaderTextWindow.extendsEdge(old,1,199)&&ReaderTextWindow.extendsEdge(later,1,199),"detect duplicate response");
        yes(!ReaderTextWindow.extendsEdge(old,-1,100)&&ReaderTextWindow.extendsEdge(earlier,-1,100),"detect earlier progress");
        yes(ReaderTextWindow.visible(3,2,4)&&!ReaderTextWindow.visible(7,2,4),"visible highlight test");
        System.out.println(n+" continuous reading window checks passed");
    }
}
