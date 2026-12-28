package de.rollo.openreaderremote;

public final class BridgeUpdateStateTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(BridgeUpdateState.newer("2.22","2.21"));
        check(BridgeUpdateState.newer("2.100","2.99"));
        check(BridgeUpdateState.newer("3.0","2.999"));
        check(!BridgeUpdateState.newer("2.22","2.22.0"));
        check(!BridgeUpdateState.newer("2.21","2.22"));
        check(!BridgeUpdateState.newer("https://malicious","2.22"));
        try {
            BridgeUpdateState available=new BridgeUpdateState(true,true,"2.21","available","2.22","");
            check(available.canInstall()&&available.canCheck()&&!available.busy());
            for(String s:new String[]{"checking","waiting","installing"}){
                BridgeUpdateState busy=new BridgeUpdateState(true,true,"2.21",s,"2.22","");
                check(busy.busy()&&!busy.canInstall()&&!busy.canCheck());
            }
            check(!new BridgeUpdateState(false,true,"2.21","available","2.22","").canInstall());
            check(!new BridgeUpdateState(true,false,"2.21","available","2.22","").canInstall());
            check(!new BridgeUpdateState(true,true,"2.21","available","2.20","").canInstall());
            check(new BridgeUpdateState(true,true,"2.22","error","2.23","").canCheck());
            check(!new BridgeUpdateState(true,true,"2.22","error","2.23","").canInstall());
            // Opening is one automatic check, not an automatic install.
            BridgeUpdateState.OpeningCheck fresh=new BridgeUpdateState.OpeningCheck();
            check(fresh.begin(available));check(!fresh.begin(available));
            check(fresh.waiting()&&!fresh.canOfferInstall(available));
            BridgeUpdateState checking=new BridgeUpdateState(true,true,"2.21","checking","","Checking");
            fresh.observe(checking,false,false,false);  // synthetic POST acknowledgement
            fresh.observe(available,true,false,false);  // stale prior cached response
            check(fresh.waiting()&&!fresh.canOfferInstall(available));
            fresh.observe(checking,true,false,false);
            fresh.observe(available,true,false,false);
            check(fresh.confirmed()&&fresh.canOfferInstall(available));
            BridgeUpdateState.OpeningCheck none=new BridgeUpdateState.OpeningCheck();
            BridgeUpdateState ready=new BridgeUpdateState(true,true,"2.21","idle","","Bridge is ready.");
            BridgeUpdateState current=new BridgeUpdateState(true,true,"2.21","idle","","Bridge is up to date.");
            check(none.begin(ready));none.observe(current,true,false,false);
            check(none.confirmed()&&!none.canOfferInstall(current));
            BridgeUpdateState.OpeningCheck pending=new BridgeUpdateState.OpeningCheck();
            check(pending.begin(available));pending.observe(available,true,true,false);
            check(pending.waiting()&&!pending.canOfferInstall(available)); // no POST acknowledgement yet
            pending.observe(checking,false,true,false);
            pending.observe(available,true,true,true);
            check(pending.waiting()&&!pending.canOfferInstall(available));
            pending.observe(available,true,true,false);
            check(pending.canOfferInstall(available));
            BridgeUpdateState.OpeningCheck timeout=new BridgeUpdateState.OpeningCheck();
            check(timeout.begin(available));timeout.timeout();
            check(timeout.timedOut()&&!timeout.canOfferInstall(available));
            BridgeUpdateState.OpeningCheck active=new BridgeUpdateState.OpeningCheck();
            check(!active.begin(checking));active.observe(available,true,false,false);
            check(active.canOfferInstall(available));
            BridgeUpdateState.OpeningCheck offline=new BridgeUpdateState.OpeningCheck();
            check(!offline.begin(new BridgeUpdateState(true,false,"2.21","idle","","")));
            check(!offline.canOfferInstall(available));
            BridgeUpdateState complete=new BridgeUpdateState(true,true,"2.44","complete","","Verified");
            check(complete.completed("2.44")&&complete.completed("")&&!complete.canInstall());
            check(!complete.completed("2.45"));
            check(!new BridgeUpdateState(false,true,"2.44","complete","","").completed("2.44"));
            check(!new BridgeUpdateState(true,false,"2.44","complete","","").completed("2.44"));
            check(!new BridgeUpdateState(true,true,"","complete","","").completed(""));
            for(String s:new String[]{"available","idle","checking","waiting","installing","error"})
                check(!new BridgeUpdateState(true,true,"2.44",s,"2.45","").completed("2.44"));
        }catch(Exception e){throw new AssertionError(e);}
        System.out.println("BridgeUpdateStateTest passed");
    }
}
