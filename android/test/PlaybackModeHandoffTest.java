package de.rollo.openreaderremote;

public final class PlaybackModeHandoffTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        int n=0;
        for(boolean offline:new boolean[]{false,true})for(boolean active:new boolean[]{false,true})
        for(boolean paused:new boolean[]{false,true})for(boolean render:new boolean[]{false,true})
        for(boolean resume:new boolean[]{false,true}){
            PlaybackModeHandoff h=PlaybackModeHandoff.choose(offline,active,paused,render,resume);
            check(h.localTransport==(offline||render&&(active||paused)));
            check(h.deferredOnline==(!offline&&render&&(active||paused)));
            check(h.restartPending==(active&&!render));
            check(h.resumeRequested==(!active&&resume));
            if(active&&render)check(!h.restartPending&&h.localTransport);
            if(!active&&!resume)check(!h.resumeRequested);
            n++;
        }
        check(PlaybackModeHandoff.acceptResponse(3,3,true,true));
        check(!PlaybackModeHandoff.acceptResponse(3,3,false,true));
        check(!PlaybackModeHandoff.acceptResponse(2,3,true,true));
        check(!PlaybackModeHandoff.acceptResponse(3,3,true,false));
        System.out.println("PlaybackModeHandoff: "+n+" handoff combinations and stale reply checks passed");
    }
}
