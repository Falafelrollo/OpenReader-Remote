package de.rollo.openreaderremote;

/** Coordinated, readable palettes; no arbitrary low-contrast color combinations. */
final class AppearancePalette {
    final String key,label,theme;
    final int bg,panel,inset,fg,muted,accent,onAccent,warning,border;
    final boolean light;
    private AppearancePalette(String key,String label,String theme,int bg,int panel,int inset,int fg,int muted,int accent,int onAccent,int warning,int border,boolean light){
        this.key=key;this.label=label;this.theme=theme;this.bg=bg;this.panel=panel;this.inset=inset;this.fg=fg;this.muted=muted;this.accent=accent;this.onAccent=onAccent;this.warning=warning;this.border=border;this.light=light;
    }
    static final AppearancePalette[] ALL={
        new AppearancePalette("mint","Original mint","OpenReaderTheme",0xFF0C1318,0xFF1A272F,0xFF2A3943,0xFFECF5F3,0xFF98B0B2,0xFF46DBB3,0xFF0C1318,0xFFFFD38C,0xFF30444C,false),
        new AppearancePalette("blue","Midnight blue","OpenReaderThemeBlue",0xFF101827,0xFF1C2A40,0xFF2D405B,0xFFEEF4FF,0xFFA5B8D3,0xFF85B9FF,0xFF101827,0xFFFFDA9D,0xFF3D5270,false),
        new AppearancePalette("violet","Dusk violet","OpenReaderThemeViolet",0xFF18121E,0xFF2B2038,0xFF41314F,0xFFF8F0FF,0xFFC0AED1,0xFFDBB0FF,0xFF18121E,0xFFFFD7A0,0xFF534069,false),
        new AppearancePalette("paper","Warm paper","OpenReaderThemePaper",0xFFF5EFE4,0xFFFFF9EE,0xFFE2D6C1,0xFF30291F,0xFF645745,0xFF785020,0xFFFFF9EE,0xFF8C460A,0xFFCDBB9E,true),
        new AppearancePalette("black","OLED charcoal","OpenReaderThemeBlack",0xFF000000,0xFF171717,0xFF2D2D2D,0xFFF3F3F3,0xFFB8B8B8,0xFFF0C674,0xFF171717,0xFFF7D199,0xFF373737,false),
        new AppearancePalette("amber","Candlelight amber","OpenReaderThemeAmber",0xFF1B1410,0xFF2C2017,0xFF413125,0xFFDCC09B,0xFFC3A783,0xFFE7B76E,0xFF1B1410,0xFFF5C78B,0xFF64482C,false),
        new AppearancePalette("forest","Forest moss","OpenReaderThemeForest",0xFF111B17,0xFF1D2B23,0xFF2D4135,0xFFC8D6B6,0xFFA8BBA1,0xFFA7C78B,0xFF111B17,0xFFF0CD8D,0xFF3B5946,false),
        new AppearancePalette("rose","Dusty rose","OpenReaderThemeRose",0xFF21151A,0xFF34232C,0xFF49313D,0xFFDBC2CA,0xFFC4A5B0,0xFFDE9DAD,0xFF21151A,0xFFF1C494,0xFF624351,false),
        new AppearancePalette("slate","Soft slate","OpenReaderThemeSlate",0xFF191D20,0xFF262D32,0xFF364147,0xFFC5CED2,0xFFAAB8BF,0xFFA4C1CD,0xFF191D20,0xFFEBCB9A,0xFF455963,false)
    };
    static AppearancePalette find(String key){for(AppearancePalette p:ALL)if(p.key.equals(key))return p;return ALL[0];}
    static int index(String key){for(int i=0;i<ALL.length;i++)if(ALL[i].key.equals(key))return i;return 0;}
    private static int mix(int a,int b,int percent){
        int inverse=100-percent;
        int red=(((a>>16)&255)*inverse+((b>>16)&255)*percent+50)/100;
        int green=(((a>>8)&255)*inverse+((b>>8)&255)*percent+50)/100;
        int blue=((a&255)*inverse+(b&255)*percent+50)/100;
        return 0xff000000|(red<<16)|(green<<8)|blue;
    }
    static final String[] TEXT_COLORS={"Theme default","Soft gray","Warm cream","Amber","Sage green","Muted blue","Dusty rose"};
    private static final int[] DARK_TEXT={0,0xFFC5C8CC,0xFFE0CDAA,0xFFDAB171,0xFFB8C6A7,0xFFB6C7E0,0xFFDAB6BE};
    private static final int[] LIGHT_TEXT={0,0xFF42484E,0xFF59462E,0xFF795017,0xFF3D573B,0xFF364D70,0xFF734455};
    static int textColorIndex(int index){return index>=0&&index<TEXT_COLORS.length?index:0;}
    static int textStrength(int strength){return Math.max(0,Math.min(100,strength));}
    private static double channel(int c){double v=c/255.0;return v<=0.04045?v/12.92:Math.pow((v+0.055)/1.055,2.4);}
    private static double luminance(int color){return 0.2126*channel((color>>16)&255)+0.7152*channel((color>>8)&255)+0.0722*channel(color&255);}
    private static boolean readable(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+0.05)/(Math.min(x,y)+0.05)>=4.5;}
    private boolean readableOnCards(int color){return readable(color,panel)&&readable(color,wordCard());}
    // Blend toward the card rather than changing the whole screen; keep at least 4.5:1 on both card states.
    int readingColor(int index,int strength){
        index=textColorIndex(index);int base=index==0?fg:(light?LIGHT_TEXT[index]:DARK_TEXT[index]);
        if(!readableOnCards(base)){
            for(int i=1;i<=100;i++){int adjusted=mix(base,fg,i);if(readableOnCards(adjusted)){base=adjusted;break;}}
        }
        int limit=100-textStrength(strength);
        for(int i=limit;i>=0;i--){int candidate=mix(base,panel,i);if(readableOnCards(candidate))return candidate;}
        return fg;
    }
    int wordCard(){return mix(panel,accent,16);}
    int wordBorder(){return mix(panel,accent,55);}
    static int readingSize(int size){return Math.max(16,Math.min(28,size));}
    static int radius(boolean compact,int normal){return compact?5:normal;}
}
