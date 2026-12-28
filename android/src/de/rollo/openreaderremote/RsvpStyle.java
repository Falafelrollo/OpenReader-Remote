package de.rollo.openreaderremote;

/** RSVP typography is intentionally separate from the scrolling reader. */
final class RsvpStyle {
    static final int MIN_SIZE=24,MAX_SIZE=72,DEFAULT_SIZE=38;
    final int size,color,strength;
    RsvpStyle(int size,int color,int strength){
        this.size=Math.max(MIN_SIZE,Math.min(MAX_SIZE,size));this.color=AppearancePalette.textColorIndex(color);this.strength=AppearancePalette.textStrength(strength);
    }
    static RsvpStyle defaults(){return new RsvpStyle(DEFAULT_SIZE,0,100);}
    static RsvpStyle migrate(int readingSize,int readingColor,int strength){return new RsvpStyle(Math.max(32,readingSize*2),readingColor,strength);}
    int colorOn(AppearancePalette palette){return palette.readingColor(color,strength);}
}
