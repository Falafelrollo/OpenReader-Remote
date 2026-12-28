package de.rollo.openreaderremote;

/** An installation may resume previously authorized work, never a paused queue. */
final class DownloadRecoveryPolicy {
    enum Choice { NONE, QUEUE, JOB }
    static boolean upgrade(long version,long handled,boolean replaced){
        return version>0&&version>handled&&replaced;
    }
    static Choice choose(boolean offline,boolean storageAvailable,boolean activeMatches,boolean activeQueued,boolean queueReady){
        if(offline||!storageAvailable)return Choice.NONE;
        if(activeMatches&&!activeQueued)return Choice.JOB;
        return queueReady?Choice.QUEUE:Choice.NONE;
    }
}
