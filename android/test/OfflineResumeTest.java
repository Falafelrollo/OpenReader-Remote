package de.rollo.openreaderremote;
import java.util.Arrays;
import java.util.Collections;
public final class OfflineResumeTest{
    private static int n;
    private static void eq(int expected,int actual){if(expected!=actual)throw new AssertionError(expected+" != "+actual);n++;}
    public static void main(String[] args){
        eq(91,OfflineResume.choose(91,10,100,Arrays.asList(50,90),x->x==50||x==90));
        eq(0,OfflineResume.choose(0,10,100,Arrays.asList(0,10),x->true));
        eq(10,OfflineResume.choose(-1,10,100,Arrays.asList(0,10,20),x->true));
        eq(50,OfflineResume.choose(-1,10,100,Arrays.asList(0,50,90),x->x!=0&&x!=10));
        eq(50,OfflineResume.choose(-1,10,100,Arrays.asList(90,50,0),x->x!=10));
        eq(0,OfflineResume.choose(-1,10,100,Arrays.asList(0,3),x->x==0));
        eq(10,OfflineResume.choose(-1,10,100,Collections.emptyList(),x->false));
        eq(10,OfflineResume.choose(9999,10,100,Arrays.asList(10),x->true));
        // A saved checkpoint or valid first chapter never enumerates the render.
        eq(91,OfflineResume.chooseLazy(91,10,100,()->{throw new AssertionError("enumerated saved checkpoint");},x->{throw new AssertionError("checked saved gap");}));
        eq(10,OfflineResume.chooseLazy(-1,10,100,()->{throw new AssertionError("enumerated valid chapter");},x->x==10));
        eq(50,OfflineResume.chooseLazy(-1,10,100,()->Arrays.asList(50,90),x->x==50));
        eq(91,OfflineResume.normalStart(91,10,100));
        eq(10,OfflineResume.normalStart(-1,10,100));
        eq(0,OfflineResume.normalStart(-1,-1,100));
        if(!OfflineResume.canStartExact(91,100,x->x==91)||OfflineResume.canStartExact(91,100,x->x==92)||OfflineResume.canStartExact(-1,100,x->{throw new AssertionError("invalid ordinal checked");}))throw new AssertionError("exact saved start");
        System.out.println(n+" offline resume cases passed");
    }
}
