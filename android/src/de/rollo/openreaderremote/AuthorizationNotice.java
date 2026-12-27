package de.rollo.openreaderremote;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;

/** Only verified missing/upgrade_required statuses produce an authorization warning. */
final class AuthorizationNotice {
    final String status;
    final boolean playbackAuthorized;
    final ArrayList<String> missingScopes;
    AuthorizationNotice(String status,boolean playbackAuthorized,Collection<String> scopes){
        this.status="ready".equals(status)||"missing".equals(status)||"upgrade_required".equals(status)?status:"unknown";
        this.playbackAuthorized=playbackAuthorized;
        LinkedHashSet<String> unique=new LinkedHashSet<>();
        if(scopes!=null)for(String scope:scopes){
            if(scope!=null&&scope.matches("[a-z][a-z0-9_.:-]{0,79}"))unique.add(scope);
            if(unique.size()>=20)break;
        }
        missingScopes=new ArrayList<>(unique);
    }
    boolean actionRequired(){return "missing".equals(status)||"upgrade_required".equals(status);}
    String warning(){
        if(!actionRequired())return "";
        StringBuilder text=new StringBuilder("missing".equals(status)?"OpenReader authorization is missing or incomplete.":"Additional OpenReader authorization is required.");
        if(!missingScopes.isEmpty()){
            ArrayList<String> descriptions=new ArrayList<>();
            for(String scope:missingScopes)descriptions.add("documents:write".equals(scope)?"documents:write (book voice changes)":scope);
            text.append("\nMissing permission").append(descriptions.size()==1?": ":"s: ").append(String.join(", ",descriptions)).append(".");
        }else if("upgrade_required".equals(status))text.append("\nBook voice changes require documents:write.");
        text.append(playbackAuthorized?"\nExisting phone playback remains authorized.":"\nPhone playback may be unavailable until authorization is renewed.");
        text.append("\nOn your PC, open the OpenReader Remote manager and choose Authorize. Review and approve the requested permissions in the browser.");
        return text.toString();
    }
}
