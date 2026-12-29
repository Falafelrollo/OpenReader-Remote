package de.rollo.openreaderremote;
public class BrightnessLevelTest {
    private static void yes(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args){
        yes(BrightnessLevel.normalize(-1)==-1&&BrightnessLevel.normalize(-42)==-1,"system fallback");
        yes(BrightnessLevel.windowValue(-1)==-1f,"system brightness uses window default");
        yes(BrightnessLevel.normalize(0)==1&&BrightnessLevel.windowValue(0)==0.01f,"never black");
        yes(BrightnessLevel.windowValue(1)==0.01f,"minimum usable");
        yes(BrightnessLevel.windowValue(40)==0.4f,"mid brightness");
        yes(BrightnessLevel.windowValue(100)==1f&&BrightnessLevel.windowValue(999)==1f,"maximum clamp");
        for(int p=1;p<=100;p++)yes(BrightnessLevel.windowValue(p)>0f&&BrightnessLevel.windowValue(p)<=1f,"valid brightness");
        for(int p=-1;p<=100;p++){
            yes(BrightnessLevel.windowValue(p,true)==BrightnessLevel.windowValue(BrightnessLevel.MIN),"sleep dims "+p);
            yes(BrightnessLevel.windowValue(p,false)==BrightnessLevel.windowValue(p),"normal restored "+p);
        }
        yes(BrightnessLevel.windowValue(-1,false)==-1f,"system default restored after sleep");
        System.out.println("Brightness level and sleep override tests passed");
    }
}
