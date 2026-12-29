package de.rollo.openreaderremote;

/** Mutually exclusive screen behavior and opt-in session-local resume intent. */
final class ReaderScreenPolicy {
    static final int SYSTEM=0,KEEP_ON=1,SLEEP=2;
    static int normalize(int mode){return mode==KEEP_ON||mode==SLEEP?mode:SYSTEM;}
    static boolean keepOn(int mode,boolean runningRsvp){return mode==KEEP_ON||(mode!=SLEEP&&runningRsvp);}
    static boolean blocked(boolean interactive,boolean keyguard){return !interactive||keyguard;}
    static final class Gate {
        private boolean waiting;
        boolean waiting(){return waiting;}
        boolean pause(boolean sleep,boolean blocked,boolean requested){
            if(!sleep||!blocked||!requested||waiting)return false;
            waiting=true;return true;
        }
        boolean unlock(boolean sleep,boolean blocked){
            if(!sleep){cancel();return false;}
            if(blocked)return false;
            return cancel();
        }
        boolean cancel(){boolean previous=waiting;waiting=false;return previous;}
    }
}
