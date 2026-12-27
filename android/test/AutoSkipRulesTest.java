package de.rollo.openreaderremote;
import java.util.*;
public class AutoSkipRulesTest {
    private static int checks=0;
    private static void yes(boolean value,String label){if(!value)throw new AssertionError(label);checks++;}
    public static void main(String[] args){
        yes(AutoSkipRules.suggest("(TL note: An example aside.)").equals("TL note:"),"bracketed label");
        yes(AutoSkipRules.suggest("[Editor : Example]").equals("Editor:"),"space before colon");
        yes(AutoSkipRules.suggest("Chapter 118").equals("Chapter"),"word fallback");
        yes(AutoSkipRules.suggest("\uFF08Name\uFF1A Example\uFF09").equals("Name:"),"unicode bracket and colon");
        yes(AutoSkipRules.matches("\u3010Name\uFF1A Example\u3011","name:"),"unicode square brackets");
        yes(AutoSkipRules.matches("(tl NOTE : An aside.)","TL note:"),"case and bracket normalization");
        yes(AutoSkipRules.matches(" \u00a0[Name : comment]","name:"),"whitespace");
        yes(!AutoSkipRules.matches("He saw TL note: in the book.","TL note:"),"not a substring");
        yes(!AutoSkipRules.matches("TL notes: text","TL note:"),"not similar label");
        yes(!AutoSkipRules.matches("TL note text","TL note:"),"colon required");
        yes(!AutoSkipRules.matches("Name said something.","Name:"),"ordinary prose safe");
        yes(AutoSkipRules.matches("Chapter 123","chapter"),"word boundary");
        yes(!AutoSkipRules.matches("Chapterhouse","chapter"),"word boundary no substring");
        yes(!AutoSkipRules.matches("Chapter_Extra","chapter"),"underscore boundary");
        yes(AutoSkipRules.prefix(" ").isEmpty(),"empty prefix rejected");
        yes(AutoSkipRules.prefix(".*").isEmpty(),"no regex wildcard");
        yes(AutoSkipRules.equivalent("NAME :","name:"),"deduplication canonical");
        yes(AutoSkipRules.suggest("#123").equals("#number"),"marker suggestion");
        yes(AutoSkipRules.prefix("#123").equals("#number"),"manual number canonicalized");
        yes(AutoSkipRules.prefix("#NUMBER").equals("#number"),"manual marker rule");
        yes(AutoSkipRules.equivalent("#123","#number"),"marker deduplication");
        yes(AutoSkipRules.matches(" #456 ","#number"),"standalone marker");
        yes(AutoSkipRules.matches("#789","#123"),"one rule matches all numbers");
        yes(!AutoSkipRules.matches("#123 was written on a wall.","#number"),"prose with leading hash number");
        yes(!AutoSkipRules.matches("Chapter 123","#number"),"chapter titles retained");
        yes(!AutoSkipRules.matches("#topic","#number"),"hashtag retained");
        yes(!AutoSkipRules.matches("Text #123","#number"),"embedded marker retained");
        yes(!AutoSkipRules.matches("#123.5","#number"),"decimal retained");
        yes(!AutoSkipRules.matches("#","#number"),"no digits");
        yes(AutoSkipRules.prefix("#").isEmpty(),"bare hash rejected");
        AutoSkipRules.Window w=new AutoSkipRules.Window();
        Map<Integer,String> text=new TreeMap<>();
        text.put(0,"Beginning");text.put(1,"(TL note: Example)");text.put(2,"[Name : comment]");text.put(3,"Continue the story.");text.put(5,"Name: Another note");text.put(6,"#123");text.put(7,"Chapter 124");
        w.replace(text);List<String> active=Arrays.asList("TL note:","Name:");
        yes(w.skipTo(0,6,active)==0,"keep prose");
        yes(w.skipTo(1,6,active)==3,"skip consecutive matches");
        yes(w.skipTo(2,6,active)==3,"skip from seek");
        yes(w.skipTo(3,6,active)==3,"keep next prose");
        yes(w.skipTo(4,6,active)==4&&!w.has(4),"never skip missing text");
        yes(w.skipTo(5,6,active)==6,"matching tail reaches end");
        yes(w.skipTo(1,6,Collections.emptyList())==1,"disabled rules keep all");
        yes(w.skipTo(6,8,Collections.singletonList("#number"))==7,"skip marker but keep title");
        w.clear();yes(w.skipTo(1,6,active)==1,"new document clears old text");
        System.out.println(checks+" auto-skip rule and window cases passed");
    }
}
