package de.rollo.openreaderremote;

/** Final book state must survive the asynchronous PC checkpoint acknowledgement. */
final class PlaybackCompletion {
    static String pausedStatus(boolean finished,boolean waitingForFocus){
        return finished?"Finished":waitingForFocus?"Paused for other audio; will resume":"Paused";
    }
    static int acknowledgedOrdinal(boolean finished,int count,int pcOrdinal){
        return finished?Math.max(0,count-1):pcOrdinal;
    }
}
