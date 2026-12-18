package pl.dom.klima;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts history logging and the off timer after the phone reboots. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) {
            TrackerService.start(c);
            OffTimer.restore(c);
        }
    }
}
