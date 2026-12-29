package de.rollo.openreaderremote;
public final class LaunchDialogGateTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        LaunchDialogGate gate=new LaunchDialogGate();
        check(!gate.take(false,false,false));
        check(!gate.take(true,false,false));
        check(!gate.take(false,true,false));
        check(!gate.take(true,true,true));
        check(gate.take(true,true,false));
        check(!gate.take(true,true,false));
        System.out.println("Startup dialogs wait for resumed, focused window and show once");
    }
}
