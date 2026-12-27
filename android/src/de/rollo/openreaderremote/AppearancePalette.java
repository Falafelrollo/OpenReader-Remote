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
        new AppearancePalette("black","OLED charcoal","OpenReaderThemeBlack",0xFF000000,0xFF171717,0xFF2D2D2D,0xFFF3F3F3,0xFFB8B8B8,0xFFF0C674,0xFF171717,0xFFF7D199,0xFF373737,false)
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
    int wordCard(){return mix(panel,accent,16);}
    int wordBorder(){return mix(panel,accent,55);}
    static int readingSize(int size){return Math.max(16,Math.min(28,size));}
    static int radius(boolean compact,int normal){return compact?5:normal;}
}
