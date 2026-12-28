package de.rollo.openreaderremote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Android's own package-replaced broadcast permits continuing a user-started transfer. */
public final class DownloadUpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(intent!=null&&Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))DownloadRecovery.tryStart(context,true);
    }
}
