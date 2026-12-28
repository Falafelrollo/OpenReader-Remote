package de.rollo.openreaderremote;

/** Presentation decisions for the desktop reader, never the phone playback session. */
final class RemoteScreenModel {
    static boolean pauseCommand(String source,String playback,String open){
        return !"library".equals(open)&&"live".equals(source)&&("playing".equals(playback)||"preparing".equals(playback));
    }
    static String status(String source,String playback,String open,boolean hasDocument){
        if("library".equals(open))return "Desktop library open";
        if(!hasDocument)return "No reader selected";
        if(!"live".equals(source))return "Saved desktop position";
        if("playing".equals(playback))return "Playing on desktop";
        if("preparing".equals(playback))return "Preparing desktop audio";
        return "Paused on desktop";
    }
    static boolean requestsAllowed(boolean offline,boolean paired,boolean closed){
        return !offline&&paired&&!closed;
    }
    static boolean readerControls(boolean offline,boolean paired,boolean closed,boolean ready,boolean busy,boolean hasDocument){
        return requestsAllowed(offline,paired,closed)&&ready&&!busy&&hasDocument;
    }
    static boolean validProgress(double value){return !Double.isNaN(value)&&!Double.isInfinite(value)&&value>=0&&value<=1;}
}
