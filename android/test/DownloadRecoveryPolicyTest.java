package de.rollo.openreaderremote;
public class DownloadRecoveryPolicyTest {
    private static int n;
    private static void yes(boolean yes){if(!yes)throw new AssertionError("check "+n);n++;}
    public static void main(String[] args){
        DownloadRecoveryPolicy.Choice N=DownloadRecoveryPolicy.Choice.NONE,Q=DownloadRecoveryPolicy.Choice.QUEUE,J=DownloadRecoveryPolicy.Choice.JOB;
        yes(DownloadRecoveryPolicy.upgrade(56,55,true));
        yes(DownloadRecoveryPolicy.upgrade(56,0,true));
        yes(!DownloadRecoveryPolicy.upgrade(56,56,true));
        yes(!DownloadRecoveryPolicy.upgrade(56,0,false));
        yes(!DownloadRecoveryPolicy.upgrade(55,56,true));
        for(boolean offline:new boolean[]{false,true})for(boolean storage:new boolean[]{false,true})
        for(boolean active:new boolean[]{false,true})for(boolean queued:new boolean[]{false,true})for(boolean queueReady:new boolean[]{false,true}){
            DownloadRecoveryPolicy.Choice expected=offline||!storage?N:active&&!queued?J:queueReady?Q:N;
            yes(DownloadRecoveryPolicy.choose(offline,storage,active,queued,queueReady)==expected);
        }
        System.out.println(n+" download upgrade recovery checks passed");
    }
}
