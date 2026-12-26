package de.rollo.openreaderremote;

/** Maps a decoder clock to unscaled source-audio time without counting buffering or pauses. */
final class PlaybackClock {
    private int previousRaw=-1,mode=0;
    private long previousWall,windowWall;
    private double media,windowRaw;
    private float priorSpeed=1f;
    private boolean previousRunning;
    void reset(){previousRaw=-1;previousWall=0;windowWall=0;windowRaw=0;media=0;mode=0;priorSpeed=1f;previousRunning=false;}
    int observe(int raw,long wall,float speed,boolean running){
        raw=Math.max(0,raw);speed=Math.max(.5f,Math.min(3f,speed));
        if(previousRaw<0){previousRaw=raw;previousWall=wall;priorSpeed=speed;previousRunning=running;media=raw;return output();}
        long dt=Math.max(0,wall-previousWall);int delta=raw-previousRaw;
        previousRaw=raw;previousWall=wall;
        if(Math.abs(speed-priorSpeed)>.025f){mode=0;windowWall=0;windowRaw=0;priorSpeed=speed;}
        // Decoder position already includes speed on standard Android implementations.
        // On devices reporting elapsed position, detect the near-1x slope and integrate
        // only actual decoder progress at the selected rate. No wall-clock time is added.
        if(delta>=0){
            media+=delta*(mode==2?speed:1d);
            if(running&&previousRunning&&dt>0&&dt<1600&&Math.abs(speed-1f)>=.15f&&mode==0){
                windowWall+=dt;windowRaw+=delta;
                if(windowWall>=2500){
                    double ratio=windowRaw/windowWall;
                    double wallError=Math.abs(ratio-1d),mediaError=Math.abs(ratio-speed);
                    if(wallError<=.13&&wallError+.08<mediaError){
                        mode=2;media+=windowRaw*(speed-1d);
                    }else if(mediaError<=.16&&mediaError+.06<wallError)mode=1;
                    windowWall=0;windowRaw=0;
                }
            }else if(!running||!previousRunning||dt>=1600){windowWall=0;windowRaw=0;}
        }else if(delta<-1000){
            // A new MediaPlayer is reset by the service; a large backward jump within
            // this player is a discontinuity, not elapsed listening time.
            mode=0;windowWall=0;windowRaw=0;
        }
        previousRunning=running;
        return output();
    }
    private int output(){return (int)Math.max(0,Math.min(Integer.MAX_VALUE,Math.round(media)));}
    boolean elapsedClock(){return mode==2;}
}
