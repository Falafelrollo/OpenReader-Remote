package de.rollo.openreaderremote;

public final class TabSwipeGestureTest {
    private static int cases;
    private static void yes(boolean value){if(!value)throw new AssertionError("case "+cases);cases++;}
    public static void main(String[] args){
        TabSwipeGesture g=new TabSwipeGesture(68,8);
        g.down(0,200,100,0,true);yes(!g.move(160,105,50));yes(g.move(110,110,120));yes(g.finish(0,90,110,180,true)==2);
        g.down(2,100,100,0,true);yes(g.move(180,105,100));yes(g.finish(2,200,108,160,true)==0);
        g.down(1,200,100,0,true);yes(!g.move(100,100,120));yes(g.finish(1,100,100,150,true)==-1);
        // Read-along, controls and screen edges must be rejected before capture.
        g.down(0,200,100,0,false);yes(!g.move(100,100,80));yes(g.finish(0,100,100,100,true)==-1);
        // Vertical scroll stays vertical even if the finger subsequently moves horizontally.
        g.down(0,200,100,0,true);yes(!g.move(197,119,50));yes(!g.move(90,119,100));yes(g.finish(0,80,119,150,true)==-1);
        g.down(2,100,100,0,true);yes(!g.move(176,160,50));yes(g.finish(2,176,160,100,true)==-1);
        g.down(0,200,100,0,true);yes(!g.move(199,99,20));yes(g.finish(0,199,99,40,true)==-1);
        g.down(0,200,100,0,true);yes(!g.move(300,101,80));yes(g.finish(0,300,101,100,true)==-1);
        g.down(0,200,100,0,true);yes(!g.move(90,100,550));yes(g.finish(0,90,100,600,true)==-1);
        // Multi-touch or leaving the page vetoes a captured gesture; the child stays canceled.
        g.down(0,200,100,0,true);yes(g.move(90,100,150));g.invalidate();yes(g.captured());yes(g.finish(0,90,100,200,true)==-1);
        g.down(0,200,100,0,true);yes(g.move(90,100,150));yes(g.finish(0,90,100,200,false)==-1);
        g.down(0,200,100,0,true);yes(g.move(90,100,150));yes(g.finish(2,90,100,200,true)==-1);
        g.down(0,200,100,0,true);yes(g.move(90,100,150));yes(g.finish(0,190,100,200,true)==-1);
        g.down(0,200,100,0,true);yes(g.move(90,100,150));g.reset();yes(!g.captured());
        System.out.println(cases+" tab swipe direction, cancellation and control checks passed");
    }
}
