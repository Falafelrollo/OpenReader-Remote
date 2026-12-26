package de.rollo.openreaderremote;
public final class AudioResumeGateTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        AudioResumeGate gate=new AudioResumeGate();
        check(!gate.waitForGain(false));check(!gate.consumeGain());
        check(gate.waitForGain(true));check(gate.isWaiting());
        check(!gate.waitForGain(false));check(gate.isWaiting());
        check(gate.consumeGain());check(!gate.consumeGain());
        check(gate.waitForGain(true));check(gate.cancel());check(!gate.consumeGain());
        check(!gate.cancel());check(!gate.consumeGain());
        System.out.println("AudioResumeGate tests passed");
    }
}
