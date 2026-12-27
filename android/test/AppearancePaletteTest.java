package de.rollo.openreaderremote;
public class AppearancePaletteTest {
    private static int n;
    private static void yes(boolean condition,String message){if(!condition)throw new AssertionError(message);n++;}
    private static double channel(int c){double v=c/255.0;return v<=0.04045?v/12.92:Math.pow((v+0.055)/1.055,2.4);}
    private static double luminance(int color){return 0.2126*channel((color>>16)&255)+0.7152*channel((color>>8)&255)+0.0722*channel(color&255);}
    private static void contrast(int a,int b,String label){double x=luminance(a),y=luminance(b);yes((Math.max(x,y)+0.05)/(Math.min(x,y)+0.05)>=4.5,label);}
    public static void main(String[] args){
        yes(AppearancePalette.find(null)==AppearancePalette.ALL[0],"missing theme defaults");
        yes(AppearancePalette.find("unknown")==AppearancePalette.ALL[0],"invalid theme defaults");
        yes(AppearancePalette.ALL[0].bg==0xFF0C1318&&AppearancePalette.ALL[0].accent==0xFF46DBB3,"original colors retained");
        for(AppearancePalette p:AppearancePalette.ALL){
            yes(AppearancePalette.find(p.key)==p&&AppearancePalette.ALL[AppearancePalette.index(p.key)]==p,"theme lookup");
            contrast(p.fg,p.bg,p.key+" main text");contrast(p.fg,p.panel,p.key+" card text");contrast(p.fg,p.inset,p.key+" inset text");
            contrast(p.muted,p.bg,p.key+" muted background");contrast(p.muted,p.panel,p.key+" muted card");
            contrast(p.fg,p.wordCard(),p.key+" softly tinted sentence");contrast(p.accent,p.wordCard(),p.key+" word marker contrast");yes(p.wordCard()!=p.panel&&p.wordCard()!=p.accent,p.key+" subtle active tint");
            yes(p.readingColor(0,100)==p.fg,p.key+" default text unchanged");
            yes(p.readingColor(0,0)!=p.readingColor(0,100),p.key+" dimmer text available");
            for(int color=0;color<AppearancePalette.TEXT_COLORS.length;color++){
                for(int strength=0;strength<=100;strength++){
                    int actual=p.readingColor(color,strength);
                    contrast(actual,p.panel,p.key+" reading text");contrast(actual,p.wordCard(),p.key+" active reading text");
                }
            }
            contrast(p.accent,p.bg,p.key+" accent background");contrast(p.accent,p.panel,p.key+" accent panel");contrast(p.onAccent,p.accent,p.key+" active text");contrast(p.warning,p.panel,p.key+" warning");
        }
        yes(AppearancePalette.textColorIndex(-1)==0&&AppearancePalette.textColorIndex(999)==0&&AppearancePalette.textStrength(-1)==0&&AppearancePalette.textStrength(999)==100,"text preferences normalized");
        yes(AppearancePalette.readingSize(0)==16&&AppearancePalette.readingSize(99)==28&&AppearancePalette.readingSize(19)==19,"font clamp");
        yes(AppearancePalette.radius(false,14)==14&&AppearancePalette.radius(true,14)==5,"corner radius");
        System.out.println(n+" appearance palette and contrast checks passed");
    }
}
