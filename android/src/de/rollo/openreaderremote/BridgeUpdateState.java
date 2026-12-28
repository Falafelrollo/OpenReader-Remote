package de.rollo.openreaderremote;

/** Status returned by the authenticated, PC-hosted update manager. */
final class BridgeUpdateState {
    final boolean managed,online;
    final String version,state,available,message;
    BridgeUpdateState(boolean managed,boolean online,String version,String state,String available,String message){
        this.managed=managed;this.online=online;this.version=version==null?"":version;
        this.state=state==null?"":state;this.available=available==null?"":available;this.message=message==null?"":message;
    }
    boolean busy(){return "checking".equals(state)||"waiting".equals(state)||"installing".equals(state);}
    boolean canCheck(){return managed&&online&&!busy();}
    boolean canInstall(){return managed&&online&&"available".equals(state)&&newer(available,version);}
    boolean completed(String requestedVersion){
        return managed&&online&&"complete".equals(state)&&version.matches("[0-9]{1,6}(\\.[0-9]{1,6}){1,2}")
            &&(requestedVersion==null||requestedVersion.isEmpty()||requestedVersion.equals(version));
    }
    static boolean newer(String candidate,String current){
        if(candidate==null||current==null||
            !candidate.matches("[0-9]{1,6}(\\.[0-9]{1,6}){1,2}")||
            !current.matches("[0-9]{1,6}(\\.[0-9]{1,6}){1,2}"))return false;
        String[] a=candidate.split("\\."),b=current.split("\\.");
        for(int i=0;i<Math.max(a.length,b.length);i++){
            int av=i<a.length?Integer.parseInt(a[i]):0,bv=i<b.length?Integer.parseInt(b[i]):0;
            if(av!=bv)return av>bv;
        }
        return false;
    }
}
