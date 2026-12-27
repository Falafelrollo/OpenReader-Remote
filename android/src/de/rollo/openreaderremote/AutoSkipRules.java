package de.rollo.openreaderremote;

import java.util.Collection;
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
    /** One bounded text window, separate from audio. Missing text is never skipped. */
    static final class Window {
        private final TreeMap<Integer,String> text=new TreeMap<>();
        void replace(Map<Integer,String> rows){text.clear();text.putAll(rows);}
        void clear(){text.clear();}
        boolean has(int ordinal){return text.containsKey(ordinal);}
        int skipTo(int start,int count,Collection<String> rules){
            int n=start;
            while(n<count&&text.containsKey(n)&&matchesAny(text.get(n),rules))n++;
            return n;
        }
    }
}
