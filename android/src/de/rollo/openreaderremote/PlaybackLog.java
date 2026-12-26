package de.rollo.openreaderremote;

// Local diagnostic history: discard oldest whole lines rather than losing recent evidence.
final class PlaybackLog {
    static final String PREFS="playback_diagnostics", EVENTS="events";
    static final int MAX_CHARS=12000;
    static String trim(String log){
        if(log.length()<=MAX_CHARS)return log;
        int offset=log.length()-MAX_CHARS;
        if(log.charAt(offset-1)=='\n')return log.substring(offset);
        int newline=log.indexOf('\n',offset);
        return newline>=0&&newline<log.length()-1?log.substring(newline+1):log.substring(offset);
    }
    static String append(String old,String line){return trim(old+line);}
}
