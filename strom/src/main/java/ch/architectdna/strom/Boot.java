package ch.architectdna.strom;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart or an update: keep watching the charger if it was switched on. */
public class Boot extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (c.getSharedPreferences("s", Context.MODE_PRIVATE).getBoolean("on", true))
            try { c.startForegroundService(new Intent(c, StromService.class)); } catch (Exception ignored) { }
    }
}
