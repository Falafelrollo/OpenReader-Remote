package de.rollo.openreaderremote;
import java.util.Arrays;
import java.util.Collections;
final class PronunciationRefreshPlanTest {
    public static void main(String[] args) {
        String token="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",scope=WordTiming.digest("render");
        PronunciationRefreshPlan p=new PronunciationRefreshPlan();
        p.add(token,scope,PronunciationRefreshPlan.REVISION,12,6,Arrays.asList(1,3));
        reject(()->p.add(token,WordTiming.digest("different"),PronunciationRefreshPlan.REVISION,12,-1,Arrays.asList(7)));
        reject(()->p.add(token,scope,PronunciationRefreshPlan.REVISION,12,-1,Arrays.asList(3)));
        reject(()->p.add(token,scope,PronunciationRefreshPlan.REVISION,12,-1,Arrays.asList(12)));
        reject(()->p.add(token,scope,PronunciationRefreshPlan.REVISION,12,6,Arrays.asList(7)));
        reject(()->p.ordinals());
        p.add(token,scope,PronunciationRefreshPlan.REVISION,12,-1,Arrays.asList(7));
        if(!p.complete||!p.ordinals().equals(Arrays.asList(1,3,7)))throw new AssertionError();
        reject(()->p.add(token,scope,PronunciationRefreshPlan.REVISION,12,-1,Collections.emptyList()));
        System.out.println("PronunciationRefreshPlan checks passed");
    }
    static void reject(Runnable r){try{r.run();throw new AssertionError("invalid input accepted");}catch(IllegalArgumentException|IllegalStateException expected){}}
}
