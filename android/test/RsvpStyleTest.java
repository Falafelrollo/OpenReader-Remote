package de.rollo.openreaderremote;
public class RsvpStyleTest {
    private static int checks;
    private static void yes(boolean value,String label){if(!value)throw new AssertionError(label);checks++;}
    public static void main(String[] args){
        RsvpStyle defaults=RsvpStyle.defaults();yes(defaults.size==38&&defaults.color==7&&defaults.strength==100&&defaults.focus==1&&defaults.background==0,"crisper default RSVP style");
        RsvpStyle migrated=RsvpStyle.migrate(19,3,65);yes(migrated.size==38&&migrated.color==3&&migrated.strength==65&&migrated.focus==1,"old text retained with red focus");
        RsvpStyle low=new RsvpStyle(0,-1,-1,-1,-1),high=new RsvpStyle(100,999,999,999,999);
        yes(low.size==24&&low.color==0&&low.strength==0&&low.focus==1&&low.background==0,"lower bounds");
        yes(high.size==72&&high.color==0&&high.strength==100&&high.focus==1&&high.background==0,"upper bounds");
        for(AppearancePalette p:AppearancePalette.ALL){
            yes(migrated.colorOn(p)==p.readingColor(3,65),"palette-specific color");
            for(int bg=0;bg<RsvpStyle.BACKGROUNDS.length;bg++){
                for(int color=0;color<RsvpStyle.TEXT_COLORS.length;color++){
                    for(int amount=0;amount<=100;amount++){
                        RsvpStyle s=new RsvpStyle(38,color,amount,1,bg);
                        yes(AppearancePalette.readable(s.colorOn(p),s.backgroundOn(p)),p.key+" text contrast "+bg+" "+color+" "+amount);
                    }
                }
                for(int focus=0;focus<RsvpStyle.FOCUS_COLORS.length;focus++){
                    RsvpStyle s=new RsvpStyle(38,7,100,focus,bg);
                    yes(AppearancePalette.readable(s.focusOn(p),s.backgroundOn(p)),p.key+" focus contrast "+bg+" "+focus);
                }
            }
        }
        yes(new RsvpStyle(38,7,100,1,1).colorOn(AppearancePalette.ALL[3])==0xFFFFFFFF,"white on black");
        yes(new RsvpStyle(38,7,100,1,2).colorOn(AppearancePalette.ALL[0])==0xFF000000,"black on white");
        System.out.println(checks+" RSVP appearance and contrast checks passed");
    }
}
