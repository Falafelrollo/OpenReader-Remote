package de.rollo.openreaderremote;

/** RSVP typography is intentionally separate from the scrolling reader. */
final class RsvpStyle {
    static final int MIN_SIZE=24,MAX_SIZE=72,DEFAULT_SIZE=38;
    // Keep original color indices stable for existing installations.
    static final String[] TEXT_COLORS={"Theme default","Soft gray","Warm cream","Amber","Sage green","Muted blue","Dusty rose","Crisp white / black","Signal yellow","Electric cyan","Bright green"};
    static final String[] FOCUS_COLORS={"Theme accent","Vivid red","Signal yellow","Electric cyan","Bright green","Hot magenta"};
    static final String[] BACKGROUNDS={"App theme","Ink black","Pure white"};
    private static final int[] CRISP_DARK={0xFFFFFFFF,0xFFFFE34D,0xFF45EFFF,0xFF65FF75};
    private static final int[] CRISP_LIGHT={0xFF000000,0xFF765600,0xFF005C70,0xFF126526};
    private static final int[] FOCUS_DARK={0,0xFFFF6670,0xFFFFE34D,0xFF45EFFF,0xFF65FF75,0xFFFF83DF};
    private static final int[] FOCUS_LIGHT={0,0xFFB00020,0xFF765600,0xFF005C70,0xFF126526,0xFF9C1678};
    final int size,color,strength,focus,background;
    RsvpStyle(int size,int color,int strength,int focus,int background){
        this.size=Math.max(MIN_SIZE,Math.min(MAX_SIZE,size));this.color=valid(color,TEXT_COLORS.length,0);this.strength=AppearancePalette.textStrength(strength);
        this.focus=valid(focus,FOCUS_COLORS.length,1);this.background=valid(background,BACKGROUNDS.length,0);
    }
    private static int valid(int index,int length,int fallback){return index>=0&&index<length?index:fallback;}
    static RsvpStyle defaults(){return new RsvpStyle(DEFAULT_SIZE,7,100,1,0);}
    static RsvpStyle migrate(int readingSize,int readingColor,int strength){return new RsvpStyle(Math.max(32,readingSize*2),readingColor,strength,1,0);}
    int backgroundOn(AppearancePalette palette){return background==1?0xFF000000:background==2?0xFFFFFFFF:palette.panel;}
    private AppearancePalette textPalette(AppearancePalette palette){return background==1?AppearancePalette.find("black"):background==2?AppearancePalette.find("paper"):palette;}
    int colorOn(AppearancePalette palette){
        AppearancePalette p=textPalette(palette);
        if(color<7)return p.readingColor(color,strength);
        int base=(p.light?CRISP_LIGHT:CRISP_DARK)[color-7],bg=backgroundOn(palette);
        for(int i=100-strength;i>=0;i--){int candidate=AppearancePalette.mix(base,bg,i);if(AppearancePalette.readable(candidate,bg))return candidate;}
        return p.fg;
    }
    int focusOn(AppearancePalette palette){
        AppearancePalette p=textPalette(palette);int bg=backgroundOn(palette);
        int chosen=focus==0?p.accent:(p.light?FOCUS_LIGHT:FOCUS_DARK)[focus];
        return AppearancePalette.readable(chosen,bg)?chosen:p.fg;
    }
}
