package de.rollo.openreaderremote;

import java.util.ArrayList;

/** Parsing and upgrade selection are independent of Android UI/network. */
final class ReleaseNotesHistory {
    private static final String VERSION="[0-9]{1,6}(\\.[0-9]{1,6}){1,2}";
    final String minimumBridge;
    private final ArrayList<Section> sections=new ArrayList<>();
    static final class Section {
        final String heading,version;
        final StringBuilder notes=new StringBuilder();
        Section(String heading){this.heading=heading;String[] pieces=heading.split("\\s+",2);this.version=pieces.length>0&&validVersion(pieces[0])?pieces[0]:"";}
        String display(){return "v"+heading+"\n"+notes.toString().trim();}
    }
    ReleaseNotesHistory(String contents){
        String[] lines=(contents==null?"":contents).replace("\r","").split("\n",-1);
        String first=lines.length==0?"":lines[0].trim();
        minimumBridge=validVersion(first)?first:"2.22";
        Section current=null;
        for(int i=1;i<lines.length;i++){
            String line=lines[i];
            if(line.startsWith("## ")){
                current=new Section(line.substring(3).trim());sections.add(current);continue;
            }
            if(current!=null)current.notes.append(line.startsWith("- ")?"\u2022 "+line.substring(2):line).append("\n");
        }
    }
    static boolean validVersion(String v){return v!=null&&v.matches(VERSION);}
    static boolean showUpgrade(long seen,long installed,long firstInstall,long lastUpdate){
        return seen<installed&&firstInstall>0&&lastUpdate>firstInstall;
    }
    boolean bridgeNeedsUpdate(String actual){return validVersion(actual)&&BridgeUpdateState.newer(minimumBridge,actual);}
    String all(){
        StringBuilder text=new StringBuilder();
        for(Section s:sections)append(text,s);
        return text.length()==0?"Release notes are unavailable.":text.toString();
    }
    String since(String previous,String installed){
        StringBuilder text=new StringBuilder();boolean known=validVersion(previous);
        for(Section s:sections){
            if(s.version.isEmpty())continue;
            if(validVersion(installed)&&BridgeUpdateState.newer(s.version,installed))continue;
            if(!known){append(text,s);break;}
            if(BridgeUpdateState.newer(s.version,previous))append(text,s);else break;
        }
        // Includes latest section if a version format or previous version was
        // unavailable, e.g. the first update that provides embedded history.
        if(text.length()==0)for(Section s:sections){
            if(s.version.isEmpty()||!validVersion(installed)||!BridgeUpdateState.newer(s.version,installed)){append(text,s);break;}
        }
        return text.length()==0?"Release notes are unavailable.":text.toString();
    }
    private static void append(StringBuilder text,Section s){if(text.length()>0)text.append("\n\n");text.append(s.display());}
}
