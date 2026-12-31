package de.rollo.openreaderremote;

/** Single-finger, deliberate horizontal navigation between Player and Options. */
final class TabSwipeGesture {
    static final int NONE=-1, PLAYER=0, OPTIONS=2;
    private final float threshold,slop;
    private int from=NONE;
    private float x,y;
    private long started;
    private boolean eligible,captured;
    TabSwipeGesture(float threshold,float slop){this.threshold=threshold;this.slop=slop;}
    void down(int tab,float x,float y,long time,boolean allowed){
        reset();from=tab;this.x=x;this.y=y;started=time;
        eligible=allowed&&(tab==PLAYER||tab==OPTIONS);
    }
    boolean captured(){return captured;}
    private int target(float dx,float dy){
        if(Math.abs(dx)<threshold||Math.abs(dx)<Math.abs(dy)*1.5f)return NONE;
        return from==PLAYER&&dx<0?OPTIONS:from==OPTIONS&&dx>0?PLAYER:NONE;
    }
    boolean move(float atX,float atY,long now){
        if(captured)return true;
        if(!eligible)return false;
        float dx=atX-x,dy=atY-y;
        // Once vertical scrolling or a long press has begun, don't reinterpret it.
        if(now-started>500||Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){eligible=false;return false;}
        captured=target(dx,dy)!=NONE;
        return captured;
    }
    void invalidate(){eligible=false;}
    int finish(int tab,float atX,float atY,long now,boolean allowed){
        int result=captured&&eligible&&allowed&&tab==from&&now-started<=900?target(atX-x,atY-y):NONE;
        reset();return result;
    }
    void reset(){from=NONE;eligible=false;captured=false;}
}
