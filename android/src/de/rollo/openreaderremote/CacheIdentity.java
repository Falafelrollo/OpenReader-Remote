package de.rollo.openreaderremote;

/** Connection credentials and local cache roots are separate. Reuse requires an explicit same-PC decision. */
final class CacheIdentity {
    static String raw(String base,String key){return WordTiming.digest(base.replaceAll("/+$","")+"\n"+key);}
    static String resolve(String raw,String remembered){return StoredAudio.validScope(remembered)?remembered:raw;}
    static boolean sameBridge(String known,String incoming){return StoredAudio.validScope(known)&&known.equals(incoming);}
    static String chosen(String incoming,String existing,String previous,boolean samePc,String previousBridge,String incomingBridge,String existingBridge){
        if(!StoredAudio.validScope(incoming))throw new IllegalArgumentException("Invalid connection identity");
        if(samePc){
            if(!StoredAudio.validScope(previous)||!sameBridge(previousBridge,incomingBridge))throw new IllegalArgumentException("PC identity could not be verified");
            return previous;
        }
        // A new PC may reuse a historically known root only when its authenticated
        // identity matches; otherwise keep a completely separate credential root.
        String old=resolve(incoming,existing);
        if(!old.equals(previous)&&sameBridge(existingBridge,incomingBridge))return old;
        return incoming;
    }
}
