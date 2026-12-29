package de.rollo.openreaderremote;

/** Startup dialogs must wait until an actual foreground window has focus. */
final class LaunchDialogGate {
    private boolean pending=true;
    boolean take(boolean resumed,boolean focused,boolean finishing){
        if(!pending||!resumed||!focused||finishing)return false;
        pending=false;return true;
    }
}
