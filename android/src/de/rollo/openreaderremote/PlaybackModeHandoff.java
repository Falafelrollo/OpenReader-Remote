package de.rollo.openreaderremote;

/** Select transport without replacing a decoder or moving its media position. */
final class PlaybackModeHandoff {
    final boolean localTransport,deferredOnline,restartPending,resumeRequested;
    private PlaybackModeHandoff(boolean local,boolean deferred,boolean restart,boolean resume){
        localTransport=local;deferredOnline=deferred;restartPending=restart;resumeRequested=resume;
    }
    static PlaybackModeHandoff choose(boolean explicitOffline,boolean active,boolean pausedDecoder,boolean hasRender,boolean resumePending){
        boolean preserve=hasRender&&(active||pausedDecoder);
        // Return online at the first unsaved sentence, not in the middle of
        // an already decoded sentence or a verified buffered render.
        return new PlaybackModeHandoff(explicitOffline||preserve,!explicitOffline&&preserve,
            active&&!hasRender,!active&&resumePending);
    }
    static boolean acceptResponse(int request,int current,boolean sameTransport,boolean listening){
        return request==current&&sameTransport&&listening;
    }
}
