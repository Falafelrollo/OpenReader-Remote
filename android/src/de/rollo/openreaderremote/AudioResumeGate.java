package de.rollo.openreaderremote;

// Only a temporary focus loss while actively playing may trigger auto-resume.
final class AudioResumeGate {
    private boolean waiting;
    boolean waitForGain(boolean active){
        if(!active)return false;
        waiting=true;return true;
    }
    boolean isWaiting(){return waiting;}
    boolean consumeGain(){return cancel();}
    boolean cancel(){boolean wasWaiting=waiting;waiting=false;return wasWaiting;}
}
