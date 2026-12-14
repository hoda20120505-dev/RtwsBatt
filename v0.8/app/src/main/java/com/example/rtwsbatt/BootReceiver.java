package com.example.rtwsbatt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission(
                "android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) return;
        try {
            Intent s = new Intent(c, BattService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s);
            else c.startService(s);
        } catch (Exception e) { }
    }
}
