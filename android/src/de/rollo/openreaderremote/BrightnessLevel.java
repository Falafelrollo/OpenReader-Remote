package de.rollo.openreaderremote;

/** Avoid zero (which could leave the screen unreadable). Negative input uses Android's preference. */
final class BrightnessLevel {
    static final int SYSTEM=-1,MIN=1,MAX=100;
    static int normalize(int percent){return percent<0?SYSTEM:Math.max(MIN,Math.min(MAX,percent));}
    static float windowValue(int percent){int p=normalize(percent);return p==SYSTEM?-1f:p/100f;}
    // Zzz uses the existing lowest readable window value, never writes the saved preference.
    static float windowValue(int percent,boolean sleep){return windowValue(sleep?MIN:percent);}
}
