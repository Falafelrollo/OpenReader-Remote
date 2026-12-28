package de.rollo.openreaderremote;

public final class RemoteScreenModelTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(RemoteScreenModel.pauseCommand("live","playing","reader"));
        check(RemoteScreenModel.pauseCommand("live","preparing","reader"));
        check(!RemoteScreenModel.pauseCommand("live","paused","reader"));
        check(!RemoteScreenModel.pauseCommand("saved","playing","reader"));
        check(!RemoteScreenModel.pauseCommand("live","playing","library"));
        check(!RemoteScreenModel.pauseCommand(null,null,null));
        check(RemoteScreenModel.status("live","playing","reader",true).equals("Playing on desktop"));
        check(RemoteScreenModel.status("live","preparing","reader",true).equals("Preparing desktop audio"));
        check(RemoteScreenModel.status("live","paused","reader",true).equals("Paused on desktop"));
        check(RemoteScreenModel.status("saved","playing","reader",true).equals("Saved desktop position"));
        check(RemoteScreenModel.status("live","playing","library",true).equals("Desktop library open"));
        check(RemoteScreenModel.status("live","playing","reader",false).equals("No reader selected"));
        check(RemoteScreenModel.requestsAllowed(false,true,false));
        check(!RemoteScreenModel.requestsAllowed(true,true,false));
        check(!RemoteScreenModel.requestsAllowed(false,false,false));
        check(!RemoteScreenModel.requestsAllowed(false,true,true));
        check(RemoteScreenModel.readerControls(false,true,false,true,false,true));
        check(!RemoteScreenModel.readerControls(true,true,false,true,false,true));
        check(!RemoteScreenModel.readerControls(false,true,false,false,false,true));
        check(!RemoteScreenModel.readerControls(false,true,false,true,true,true));
        check(!RemoteScreenModel.readerControls(false,true,false,true,false,false));
        check(RemoteScreenModel.validProgress(0)&&RemoteScreenModel.validProgress(1)&&RemoteScreenModel.validProgress(.5));
        check(!RemoteScreenModel.validProgress(-1)&&!RemoteScreenModel.validProgress(1.1));
        check(!RemoteScreenModel.validProgress(Double.NaN)&&!RemoteScreenModel.validProgress(Double.POSITIVE_INFINITY));
        System.out.println("RemoteScreenModelTest passed (24 decisions)");
    }
}
