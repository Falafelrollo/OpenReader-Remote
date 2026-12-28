package de.rollo.openreaderremote;
public final class PlaybackCompletionTest{
    private static void yes(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        yes(PlaybackCompletion.pausedStatus(true,false).equals("Finished"));
        yes(PlaybackCompletion.pausedStatus(true,true).equals("Finished"));
        yes(PlaybackCompletion.pausedStatus(false,false).equals("Paused"));
        yes(PlaybackCompletion.pausedStatus(false,true).contains("will resume"));
        yes(PlaybackCompletion.acknowledgedOrdinal(true,100,98)==99);
        yes(PlaybackCompletion.acknowledgedOrdinal(true,0,0)==0);
        yes(PlaybackCompletion.acknowledgedOrdinal(false,100,18)==18);
        System.out.println("7 book completion checkpoint cases passed");
    }
}
