package de.rollo.openreaderremote;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Stable launcher and notification entry point; the player owns all three tabs. */
public class MainActivity extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        startActivity(new Intent(this,PhonePlayerActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
