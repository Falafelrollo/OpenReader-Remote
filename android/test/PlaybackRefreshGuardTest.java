package de.rollo.openreaderremote;

public final class PlaybackRefreshGuardTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(PlaybackRefreshGuard.held(true,false,false));
        check(PlaybackRefreshGuard.held(true,true,true));
        check(PlaybackRefreshGuard.held(false,true,false));
        check(!PlaybackRefreshGuard.held(false,true,true)); // parked decoder stays immutable
        check(!PlaybackRefreshGuard.held(false,false,false));
        PlaybackRefreshGuard gate=new PlaybackRefreshGuard();
        gate.window("host","internal","doc","scope",8,true);
        for(int i=8;i<=12;i++)check(gate.blocked("host","internal","doc","scope",i));
        check(!gate.blocked("host","internal","doc","scope",7));
        check(!gate.blocked("host","internal","doc","scope",13));
        check(!gate.blocked("other","internal","doc","scope",8));
        check(!gate.blocked("host","sd","doc","scope",8));
        check(!gate.blocked("host","internal","other","scope",8));
        check(!gate.blocked("host","internal","doc","old-scope",8));
        PlaybackRefreshGuard.Lease late=gate.load("host","internal","doc","scope",12);
        gate.window("host","internal","doc","scope",20,true);
        check(gate.blocked("host","internal","doc","scope",12)); // canceled seek's loader still running
        check(!gate.blocked("host","internal","doc","scope",8));
        check(gate.blocked("host","internal","doc","scope",20));
        gate.window("host","internal","other","",0,true); // loading scope unknown
        check(gate.blocked("host","internal","other","scope-A",3));
        check(gate.blocked("host","internal","other","scope-B",3));
        check(!gate.blocked("other","internal","other","scope-A",3));
        gate.window("host","internal","other","scope-B",0,false);
        check(!gate.blocked("host","internal","other","scope-B",3));
        check(gate.blocked("host","internal","doc","scope",12)); // stop leaves in-flight lease
        late.close();
        check(!gate.blocked("host","internal","doc","scope",12));
        try(PlaybackRefreshGuard.Lease a=gate.load("host","internal","doc","scope",10);
            PlaybackRefreshGuard.Lease b=gate.load("host","internal","doc","scope",10)){
            a.close();check(gate.blocked("host","internal","doc","scope",10));
        }
        check(!gate.blocked("host","internal","doc","scope",10));
        gate.window("host","internal","doc","scope",Integer.MAX_VALUE-1,true);
        check(gate.blocked("host","internal","doc","scope",Integer.MAX_VALUE));
        System.out.println("Playback refresh guard tests passed");
    }
}
