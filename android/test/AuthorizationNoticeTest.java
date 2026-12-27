package de.rollo.openreaderremote;
import java.util.Arrays;
import java.util.Collections;
public final class AuthorizationNoticeTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        AuthorizationNotice ready=new AuthorizationNotice("ready",true,Collections.emptyList());
        check(!ready.actionRequired()&&ready.warning().isEmpty());
        AuthorizationNotice upgrade=new AuthorizationNotice("upgrade_required",true,Arrays.asList("documents:write","documents:write","bad\nmessage"));
        check(upgrade.actionRequired()&&upgrade.missingScopes.size()==1);
        check(upgrade.warning().contains("documents:write")&&upgrade.warning().contains("book voice changes"));
        check(upgrade.warning().contains("playback remains authorized")&&upgrade.warning().contains("choose Authorize")&&upgrade.warning().contains("approve"));
        AuthorizationNotice missing=new AuthorizationNotice("missing",false,Arrays.asList("documents:read","audio:generate"));
        check(missing.actionRequired()&&missing.warning().contains("Phone playback may be unavailable"));
        check(missing.warning().contains("Missing permissions:")&&!missing.warning().contains("remains authorized"));
        check(!new AuthorizationNotice("unknown",false,Collections.emptyList()).actionRequired());
        check(!new AuthorizationNotice("unexpected",false,Arrays.asList("documents:write")).actionRequired());
        check(new AuthorizationNotice("upgrade_required",true,Collections.emptyList()).warning().contains("documents:write"));
        System.out.println("AuthorizationNoticeTest passed");
    }
}
