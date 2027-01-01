package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Literal anchored prefixes and explicit standalone marker rules. */
final class AutoSkipRules {
    static final int MAX_PREFIX=80,MAX_RULES=100;
    static final String NUMBER_MARKER="#number",SEPARATOR="#separator";
    private static final Pattern SYMBOLS=Pattern.compile("[\\p{P}\\p{S}][\\p{P}\\p{S}\\s\\p{Z}]*");
    static boolean isSeparator(String text){return text!=null&&SYMBOLS.matcher(text.replaceAll("[\\s\\p{Z}]+"," ").trim()).matches();}
    private static final Pattern MARKER=Pattern.compile("#[0-9]+");
    static boolean isNumberMarker(String text){return text!=null&&MARKER.matcher(text.replaceAll("[\\s\\p{Z}]+"," ").trim()).matches();}
    private static final Pattern LABEL=Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N}\\s_.\\-'\u2019]{0,47}:");
    private static final Pattern WORD=Pattern.compile("^[\\p{L}\\p{N}]+(?:[-_][\\p{L}\\p{N}]+)*");
    static String normalize(String text){
        if(text==null)return "";
        String s=text.replace('\uFF1A',':').replaceAll("[\\s\\p{Z}]+"," ").trim();
        while(!s.isEmpty()&&"([{\uFF08\u3010\u3014\uFF3B\uFF5B".indexOf(s.charAt(0))>=0)s=s.substring(1).trim();
        return s.replaceAll("\\s*:\\s*",":");
    }
    static String prefix(String text){
        String p=normalize(text);
        if(NUMBER_MARKER.equalsIgnoreCase(p)||isNumberMarker(text))return NUMBER_MARKER;
        if(SEPARATOR.equalsIgnoreCase(p))return SEPARATOR;
        if(p.length()>MAX_PREFIX||p.isEmpty()||!Character.isLetterOrDigit(p.codePointAt(0)))return "";
        return p;
    }
    static String suggest(String text){
        if(isNumberMarker(text))return NUMBER_MARKER;
        if(isSeparator(text))return SEPARATOR;
        String s=normalize(text);
        Matcher label=LABEL.matcher(s);
        if(label.find())return label.group();
        Matcher word=WORD.matcher(s);
        return word.find()?prefix(word.group()):"";
    }
    static boolean equivalent(String a,String b){return prefix(a).equalsIgnoreCase(prefix(b));}
    static boolean matches(String text,String rule){
        String p=prefix(rule).toLowerCase(Locale.ROOT);
        if(NUMBER_MARKER.equals(p))return isNumberMarker(text);
        if(SEPARATOR.equals(p))return isSeparator(text);
        if(p.isEmpty())return false;
        String t=normalize(text).toLowerCase(Locale.ROOT);
        if(!t.startsWith(p))return false;
        if(t.length()==p.length()||p.endsWith(":"))return true;
        int next=t.codePointAt(p.length());
        return !Character.isLetterOrDigit(next)&&next!='_';
    }
    static boolean matchesAny(String text,Collection<String> rules){
        for(String rule:rules)if(matches(text,rule))return true;
        return false;
    }
    /** Extend an explicit label rule only through a proven, fully delimited note.
     * A missing or mismatched closing delimiter never excludes continuation text.
     * The old literal sentence rules remain independent of this optional extension.
     */
    private static final String OPEN="([{\uFF08\u3010\u3014\uFF3B\uFF5B", CLOSE=")]}\uFF09\u3011\u3015\uFF3D\uFF5D";
    private static final int MAX_BLOCK_ROWS=100,MAX_BLOCK_CHARS=65536;
    private static final Pattern NOTE_TRAILER=Pattern.compile("[\\s\\p{Z}.!?\u2026]*");
    private static boolean noteStart(String text,Collection<String> rules){
        if(text==null)return false;
        int n=0;
        while(n<text.length()&&(Character.isWhitespace(text.charAt(n))||Character.isSpaceChar(text.charAt(n))))n++;
        if(n==text.length()||OPEN.indexOf(text.charAt(n))<0)return false;
        for(String rule:rules)if(prefix(rule).endsWith(":")&&matches(text,rule))return true;
        return false;
    }
    private static final class Block {
        final int last;final boolean pending;
        Block(int last,boolean pending){this.last=last;this.pending=pending;}
    }
    private static Block block(TreeMap<Integer,String> text,int start,int count){
        StringBuilder stack=new StringBuilder();int chars=0;
        for(int ordinal=start;ordinal<count&&ordinal-start<MAX_BLOCK_ROWS;ordinal++){
            String row=text.get(ordinal);
            if(row==null)return new Block(start,true);
            if(row.length()>MAX_BLOCK_CHARS-chars)return new Block(start,false);
            chars+=row.length();
            for(int i=0;i<row.length();i++){
                char ch=row.charAt(i);int opened=OPEN.indexOf(ch),closed=CLOSE.indexOf(ch);
                if(opened>=0)stack.append(CLOSE.charAt(opened));
                else if(closed>=0){
                    if(stack.length()==0||stack.charAt(stack.length()-1)!=ch)return new Block(start,false);
                    stack.setLength(stack.length()-1);
                    if(stack.length()==0){
                        // If story text follows on the closing sentence, keep that
                        // entire sentence rather than losing part of the prose.
                        return new Block(Math.max(start,ordinal-(NOTE_TRAILER.matcher(row.substring(i+1)).matches()?0:1)),false);
                    }
                }
            }
        }
        return new Block(start,false);
    }
    static Set<Integer> matchingOrdinals(TreeMap<Integer,String> text,int count,Collection<String> rules){
        Set<Integer> result=new HashSet<>();
        if(rules.isEmpty())return result;
        for(Map.Entry<Integer,String> row:text.entrySet()){
            int n=row.getKey();if(n<0||n>=count)continue;
            if(matchesAny(row.getValue(),rules))result.add(n);
            if(!noteStart(row.getValue(),rules))continue;
            Block block=block(text,n,count);
            for(int i=n+1;i<=block.last;i++)result.add(i);
        }
        return result;
    }
    /** One bounded text window, separate from audio. Missing text is never skipped. */
    static final class Window {
        private final TreeMap<Integer,String> text=new TreeMap<>();
        private ArrayList<String> classifiedRules;private int classifiedCount=-1;
        private Set<Integer> skipped=new HashSet<>();
        void replace(Map<Integer,String> rows){clear();text.putAll(rows);}
        void clear(){text.clear();classifiedRules=null;skipped.clear();}
        boolean has(int ordinal){return text.containsKey(ordinal);}
        boolean needsBlockLookahead(int ordinal,int count,Collection<String> rules){
            return noteStart(text.get(ordinal),rules)&&block(text,ordinal,count).pending;
        }
        boolean skipped(int ordinal,int count,Collection<String> rules){
            if(classifiedRules==null||classifiedCount!=count||!classifiedRules.equals(new ArrayList<>(rules))){
                skipped=matchingOrdinals(text,count,rules);classifiedRules=new ArrayList<>(rules);classifiedCount=count;
            }
            return skipped.contains(ordinal);
        }
        int skipTo(int start,int count,Collection<String> rules){
            int n=start;
            while(n<count&&text.containsKey(n)&&skipped(n,count,rules)){
                // Stop at a new unresolved opener so playback requests its wider page.
                if(n>start&&needsBlockLookahead(n,count,rules))break;
                n++;
            }
            return n;
        }
    }
}
