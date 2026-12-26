package de.rollo.openreaderremote;
public final class PlaybackClockTest {
    private static void eq(int got,int expected){if(Math.abs(got-expected)>4)throw new AssertionError(got+" != "+expected);}
    public static void main(String[] args){
        PlaybackClock c=new PlaybackClock();int last=0;
        // Correct media clock at 1.4x: never multiply speed twice.
        for(int i=0;i<=40;i++)last=c.observe(490*i,350L*i,1.4f,true);
        eq(last,19600);if(c.elapsedClock())throw new AssertionError("Double speed");
        // Elapsed clock at 1.4x: apply speed to measured deltas, including calibration window.
        c.reset();for(int i=0;i<=40;i++)last=c.observe(350*i,350L*i,1.4f,true);
        eq(last,19600);if(!c.elapsedClock())throw new AssertionError("Elapsed clock not detected");
        // A 10s pause and unchanged raw position must not add anything.
        eq(c.observe(14000,24000,1.4f,false),19600);
        eq(c.observe(14000,24350,1.4f,true),19600);
        eq(c.observe(14350,24700,1.4f,true),20090);
        // Change speed without resetting the accumulated position.
        for(int i=1;i<=12;i++)last=c.observe(14350+350*i,24700+350L*i,1.8f,true);
        eq(last,27650);
        c.reset();for(int i=0;i<=40;i++)last=c.observe(280*i,350L*i,.8f,true);
        eq(last,11200);
        c.reset();for(int i=0;i<=40;i++)last=c.observe(350*i,350L*i,.8f,true);
        eq(last,11200);
        System.out.println("Playback clock: 1.4x media and elapsed, pause, speed change and .8x passed.");
    }
}
