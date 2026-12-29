package de.rollo.openreaderremote;

final class FloatingReaderPolicy {
    static int opacity(int value){return Math.max(35,Math.min(100,value));}
    static int background(int rgb,int percent){return (Math.round(opacity(percent)*255f/100f)<<24)|(rgb&0x00ffffff);}
    static int clamp(int value,int available,int extent){return Math.max(0,Math.min(value,Math.max(0,available-extent)));}
    static boolean visible(boolean wanted,boolean playerForeground,boolean screenOn,boolean locked,boolean hasBook,boolean finished){
        return wanted&&!playerForeground&&screenOn&&!locked&&hasBook&&!finished;
    }
    static boolean isDrag(float dx,float dy,int slop){return dx*dx+dy*dy>slop*slop;}
}
