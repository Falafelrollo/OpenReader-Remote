package de.rollo.openreaderremote;
public class RsvpStyleTest {
    private static void yes(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        RsvpStyle defaults=RsvpStyle.defaults();yes(defaults.size==38&&defaults.color==0&&defaults.strength==100,"default RSVP style");
        RsvpStyle migrated=RsvpStyle.migrate(19,3,65);yes(migrated.size==38&&migrated.color==3&&migrated.strength==65,"old inherited look preserved");
        RsvpStyle low=new RsvpStyle(0,-1,-1),high=new RsvpStyle(100,999,999);
        yes(low.size==24&&low.color==0&&low.strength==0,"lower bounds");yes(high.size==72&&high.color==0&&high.strength==100,"upper bounds");
        for(AppearancePalette p:AppearancePalette.ALL)yes(migrated.colorOn(p)==p.readingColor(3,65),"palette-specific color");
        System.out.println("RSVP appearance bounds, migration and nine palettes passed");
    }
}
