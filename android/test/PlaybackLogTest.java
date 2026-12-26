package de.rollo.openreaderremote;
public final class PlaybackLogTest {
    private static void is(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        String log="";
        for(int i=0;i<1000;i++)log=PlaybackLog.append(log,"entry "+i+"\n");
        is(log.startsWith("entry 0\n"));
        for(int i=1000;i<3000;i++)log=PlaybackLog.append(log,"entry "+i+"\n");
        is(log.length()<=PlaybackLog.MAX_CHARS);
        is(log.startsWith("entry "));
        is(!log.contains("entry 0\n"));
        is(log.endsWith("entry 2999\n"));
        is(PlaybackLog.append("","new event\n").equals("new event\n"));
        System.out.println("PlaybackLog retention tests passed");
    }
}
