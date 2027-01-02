package de.rollo.openreaderremote;

/** Status returned by the authenticated, PC-hosted update manager. */
final class BridgeUpdateState {
    final boolean managed,online,statusKnown,requestKnown,requestPending;
    final String version,state,available,message;
    BridgeUpdateState(boolean managed,boolean online,String version,String state,String available,String message){
        this(managed,online,version,state,available,message,true);
    }
    BridgeUpdateState(boolean managed,boolean online,String version,String state,String available,String message,boolean statusKnown){
        this(managed,online,version,state,available,message,statusKnown,true,false);
    }
    BridgeUpdateState(boolean managed,boolean online,String version,String state,String available,String message,boolean statusKnown,boolean requestKnown,boolean requestPending){
        this.managed=managed;this.online=online;this.statusKnown=statusKnown;this.requestKnown=requestKnown;this.requestPending=requestPending;this.version=version==null?"":version;
        this.state=state==null?"":state;this.available=available==null?"":available;this.message=message==null?"":message;
    }
    boolean busy(){return requestPending||"checking".equals(state)||"waiting".equals(state)||"installing".equals(state);}
    boolean canCheck(){return statusKnown&&requestKnown&&managed&&online&&!busy();}
    boolean canInstall(){return statusKnown&&requestKnown&&managed&&online&&!busy()&&"available".equals(state)&&newer(available,version);}
    boolean completed(String requestedVersion){
        return statusKnown&&requestKnown&&!requestPending&&managed&&online&&"complete".equals(state)&&version.matches("[0-9]{1,6}(\\.[0-9]{1,6}){1,2}")
            &&(requestedVersion==null||requestedVersion.isEmpty()||requestedVersion.equals(version));
    }
    /**
     * A check POST is acknowledged before the PC manager consumes it.
     * Never offer a cached release while waiting for the fresh check result.
     */
    static final class OpeningCheck {
        private BridgeUpdateState baseline;
        private boolean started,waiting,sawChecking,confirmed,timedOut,submitted,acknowledged;
        boolean begin(BridgeUpdateState s){
            if(started)return false;
            started=true;baseline=s;
            if(s.canCheck()){waiting=true;submitted=true;return true;}
            if(s.statusKnown&&s.requestKnown&&s.managed&&s.online&&("checking".equals(s.state)||s.requestPending)){
                waiting=true;sawChecking="checking".equals(s.state);acknowledged=s.requestPending;
            }
            return false;
        }
        void observe(BridgeUpdateState s,boolean authoritative,boolean pendingKnown,boolean pending){
            if(!waiting||!s.statusKnown||!s.requestKnown||!s.managed||!s.online)return;
            if(!authoritative){
                if(submitted&&"checking".equals(s.state))acknowledged=true;
                return;
            }
            if("checking".equals(s.state)){sawChecking=true;return;}
            if(s.busy()||pendingKnown&&pending)return;
            // A GET may still show the exact state from before the POST.
            // New managers may also report an explicit pending-request flag.
            boolean changed=baseline!=null&&(!baseline.state.equals(s.state)||!baseline.available.equals(s.available)||!baseline.version.equals(s.version)||!baseline.message.equals(s.message));
            if(sawChecking||changed||acknowledged&&pendingKnown&&!pending){
                waiting=false;confirmed=true;
            }
        }
        void timeout(){if(waiting){waiting=false;timedOut=true;}}
        boolean waiting(){return waiting;}
        boolean timedOut(){return timedOut;}
        boolean canOfferInstall(BridgeUpdateState s){return confirmed&&!waiting&&s!=null&&s.canInstall();}
        boolean confirmed(){return confirmed;}
        boolean started(){return started;}
        boolean sawChecking(){return sawChecking;}
    }
    /** Bound repeated GET probes for an unreadable or legacy false manager reply.
     * Successful status resets the budget. This never approves a mutation. */
    static final class ManagerProbe {
        private int failures;
        boolean shouldRetry(BridgeUpdateState s){
            if(s.statusKnown&&s.requestKnown&&s.managed){failures=0;return false;}
            if(failures<3)failures++;
            return failures<3;
        }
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
