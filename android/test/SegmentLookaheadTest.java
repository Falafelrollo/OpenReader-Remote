package de.rollo.openreaderremote;
public final class SegmentLookaheadTest {
    private static void is(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        SegmentLookahead b=new SegmentLookahead();byte[] bytes={1,2,3};
        is(b.nextMissing(10,false,-1,50)==10);
        is(b.nextMissing(10,true,11,50)==12);
        b.offer(10,12,bytes);b.offer(10,13,bytes);b.offer(10,14,bytes);b.offer(10,15,bytes);
        is(b.size()==3);is(b.nextMissing(10,true,11,50)==-1);
        b.prune(12);is(b.get(12)==bytes);is(b.nextMissing(12,false,-1,50)==15);
        b.remove(12);is(b.nextMissing(12,false,-1,50)==12);
        b.clear();is(b.nextMissing(49,true,-1,50)==-1);
        b.offer(49,48,bytes);is(b.size()==0);
        System.out.println("SegmentLookahead tests passed");
    }
}
