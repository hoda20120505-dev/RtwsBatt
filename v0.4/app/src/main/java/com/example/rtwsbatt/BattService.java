package com.example.rtwsbatt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

public class BattService extends Service {
    static final String ACTION = "android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT";
    static final String CAT = "android.bluetooth.headset.intent.category.companyid.76";
    static final String X_CMD = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_CMD";
    static final String X_ARGS = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_ARGS";
    static final String X_DEV = "android.bluetooth.device.extra.DEVICE";
    static final String ACL_OFF = "android.bluetooth.device.action.ACL_DISCONNECTED";
    static final String CH = "batt";
    static final int ID = 1;

    int pct = -1;          // -1 = unknown
    SharedPreferences sp;

    void save(boolean conn) {
        SharedPreferences.Editor e = sp.edit().putBoolean("conn", conn);
        if (conn) e.putInt("pct", pct).putString("name", name).putLong("time", System.currentTimeMillis());
        e.apply();
    }
    String name = "";
    String addr = "";

    final BroadcastReceiver vendorRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!"+IPHONEACCEV".equals(i.getStringExtra(X_CMD))) return;
            Object[] args = null;
            try { args = (Object[]) i.getSerializableExtra(X_ARGS); } catch (Exception e) { }
            if (args == null) return;
            // [count, key, value, ...]  key 1 = battery 0-9
            for (int k = 1; k + 1 < args.length; k += 2) {
                if (!String.valueOf(args[k]).equals("1")) continue;
                try {
                    int v = Integer.parseInt(String.valueOf(args[k + 1]));
                    if (v < 0) v = 0;
                    if (v > 9) v = 9;
                    pct = (v + 1) * 10;
                } catch (NumberFormatException e) { return; }
                BluetoothDevice d = i.getParcelableExtra(X_DEV);
                if (d != null) {
                    addr = d.getAddress();
                    try { name = d.getName() == null ? "" : d.getName(); }
                    catch (SecurityException e) { name = ""; }
                }
                save(true);
                update();
            }
        }
    };

    final BroadcastReceiver aclRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice d = i.getParcelableExtra(X_DEV);
            if (d != null && addr.length() > 0 && addr.equals(d.getAddress())) {
                pct = -1;
                save(false);
                update();
            }
        }
    };

    void reg(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, 2); // RECEIVER_EXPORTED
        else registerReceiver(r, f);
    }

    @Override public void onCreate() {
        super.onCreate();
        sp = getSharedPreferences("st", MODE_PRIVATE);
        sp.edit().putBoolean("conn", false).apply();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Battery", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
        IntentFilter f = new IntentFilter(ACTION);
        f.addCategory(CAT);
        reg(vendorRcv, f);
        reg(aclRcv, new IntentFilter(ACL_OFF));
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(ID, n);
        BattWidget.updateAll(this);
    }

    Notification build() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        int icon = pct < 0 ? R.drawable.ic_bq
                : getResources().getIdentifier("ic_b" + pct, "drawable", getPackageName());
        int fl = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) fl |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), fl);
        b.setSmallIcon(icon)
         .setContentTitle(name.length() > 0 ? name : "ワイヤレス端末")
         .setContentText(pct < 0 ? "電池残量は不明です" : "電池 " + pct + "%")
         .setOngoing(true)
         .setContentIntent(pi);
        return b.build();
    }

    void update() {
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(ID, build());
        BattWidget.updateAll(this);
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) { return START_STICKY; }

    @Override public void onDestroy() {
        try { unregisterReceiver(vendorRcv); unregisterReceiver(aclRcv); } catch (Exception e) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
