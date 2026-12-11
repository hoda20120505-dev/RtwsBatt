package com.example.rtwsbatt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BattService extends Service {
    static final String ACTION = "android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT";
    static final String CAT = "android.bluetooth.headset.intent.category.companyid.76";   // Apple
    static final String CAT85 = "android.bluetooth.headset.intent.category.companyid.85";   // Plantronics
    static final String CAT224 = "android.bluetooth.headset.intent.category.companyid.224"; // Google
    static final String X_CMD = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_CMD";
    static final String X_ARGS = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_ARGS";
    static final String X_DEV = "android.bluetooth.device.extra.DEVICE";
    static final String ACL_OFF = "android.bluetooth.device.action.ACL_DISCONNECTED";
    static final String ACL_ON = "android.bluetooth.device.action.ACL_CONNECTED";
    static final String CH = "batt";
    static final int ID = 1;
    static final int PORT = 48731;

    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService ex = Executors.newSingleThreadExecutor();
    volatile DatagramSocket rxSock;
    Thread rxThread;

    String selfId = "";
    volatile String selfName = "";
    volatile String group = "home";
    volatile boolean sendOn = false;
    BleReader ble;
    int tick = 0;
    Intent lastBat;
    int lastPct = -2;
    boolean lastChg;

    // ---------- Bluetooth earphone (HFP) ----------
    final BroadcastReceiver vendorRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!"+IPHONEACCEV".equals(i.getStringExtra(X_CMD))) return;
            Object[] args = null;
            try { args = (Object[]) i.getSerializableExtra(X_ARGS); } catch (Exception e) { }
            if (args == null) return;
            for (int k = 1; k + 1 < args.length; k += 2) {
                if (!String.valueOf(args[k]).equals("1")) continue;
                int v;
                try { v = Integer.parseInt(String.valueOf(args[k + 1])); }
                catch (NumberFormatException e) { return; }
                if (v < 0) v = 0;
                if (v > 9) v = 9;
                Devs.Dev d = new Devs.Dev();
                d.src = "hfp";
                d.pct = (v + 1) * 10;
                d.conn = true;
                d.time = d.seen = System.currentTimeMillis();
                BluetoothDevice bd = i.getParcelableExtra(X_DEV);
                d.id = "hfp";
                if (bd != null) {
                    d.id = bd.getAddress();
                    try { d.name = bd.getName() == null ? "" : bd.getName(); }
                    catch (SecurityException e) { d.name = ""; }
                }
                Devs.put(BattService.this, d);
                if (sendOn) send(d);
                update();
            }
        }
    };

    final BroadcastReceiver aclRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice bd = i.getParcelableExtra(X_DEV);
            if (bd == null) return;
            Devs.Dev d = Devs.get(BattService.this, bd.getAddress());
            if (d == null || !Devs.isLocal(d.src)) return;
            d.conn = false;
            Devs.put(BattService.this, d);
            if (sendOn) send(d);
            update();
        }
    };


    // ---------- Other Bluetooth devices chosen in the app ----------
    final BroadcastReceiver aclOnRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice bd = i.getParcelableExtra(X_DEV);
            if (bd == null || !selected().contains(bd.getAddress())) return;
            h.postDelayed(new Runnable() {
                @Override public void run() { pollSys(true); }
            }, 4000);
        }
    };

    List<String> selected() {
        List<String> l = new ArrayList<String>();
        for (String a : Devs.cfg(this).getString("watch", "").split(",")) {
            if (a.length() > 0) l.add(a);
        }
        return l;
    }

    // Battery level the OS already knows (hidden API; may be unavailable on some versions)
    static int sysLevel(BluetoothDevice d) {
        try {
            Object r = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d);
            return r instanceof Integer ? ((Integer) r).intValue() : -1;
        } catch (Throwable t) { return -1; }
    }

    void pollSys(boolean allowBle) {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) return;
            for (String a : selected()) {
                try {
                    BluetoothDevice d = ad.getRemoteDevice(a);
                    int lv = sysLevel(d);
                    if (lv >= 0 && lv <= 100) putLocal(d, lv, "sys");
                    else if (allowBle && ble != null) ble.enqueue(a);
                } catch (Exception e) { }
            }
        } catch (Exception e) { }
    }

    void putLocal(BluetoothDevice bd, int pct, String src) {
        Devs.Dev o = Devs.get(this, bd.getAddress());
        if (o != null && o.pct == pct && o.conn && o.src.equals(src)) return;
        Devs.Dev d = new Devs.Dev();
        d.id = bd.getAddress();
        try { d.name = bd.getName() == null ? "" : bd.getName(); }
        catch (SecurityException e) { d.name = ""; }
        d.src = src; d.pct = pct; d.conn = true;
        d.time = d.seen = System.currentTimeMillis();
        Devs.put(this, d);
        if (sendOn) send(d);
        update();
    }

    // ---------- This device's own battery ----------
    final BroadcastReceiver batRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { onBattery(i, false); }
    };

    void onBattery(Intent i, boolean force) {
        lastBat = i;
        int lv = i.getIntExtra("level", -1), sc = i.getIntExtra("scale", 100);
        if (lv < 0 || sc <= 0) return;
        Devs.Dev d = new Devs.Dev();
        d.id = selfId; d.name = selfName; d.src = "self";
        d.pct = lv * 100 / sc; d.conn = true;
        d.chg = i.getIntExtra("plugged", 0) != 0;
        d.time = d.seen = System.currentTimeMillis();
        if (!force && d.pct == lastPct && d.chg == lastChg) return;
        lastPct = d.pct; lastChg = d.chg;
        Devs.put(this, d);
        if (sendOn) send(d);
    }

    // ---------- Wi-Fi relay ----------
    void send(Devs.Dev d) {
        final String s = "RTWSB1|" + group + "|" + selfId + "|" + d.id + "|" + Devs.clean(d.name) + "|"
                + d.pct + "|" + (d.conn ? 1 : 0) + "|" + (d.chg ? 1 : 0) + "|" + d.time;
        try {
            ex.execute(new Runnable() {
                @Override public void run() {
                    DatagramSocket sk = null;
                    try {
                        byte[] b = s.getBytes("UTF-8");
                        sk = new DatagramSocket();
                        sk.setBroadcast(true);
                        for (InetAddress a : targets()) sk.send(new DatagramPacket(b, b.length, a, PORT));
                    } catch (Exception e) {
                    } finally { if (sk != null) sk.close(); }
                }
            });
        } catch (Exception e) { }
    }

    List<InetAddress> targets() {
        List<InetAddress> t = new ArrayList<InetAddress>();
        try {
            WifiManager w = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            DhcpInfo di = w.getDhcpInfo();
            if (di != null && di.netmask != 0) {
                int bc = (di.ipAddress & di.netmask) | ~di.netmask;
                byte[] q = new byte[4];
                for (int k = 0; k < 4; k++) q[k] = (byte) ((bc >> (k * 8)) & 0xFF);
                t.add(InetAddress.getByAddress(q));
            }
            t.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception e) { }
        return t;
    }

    void sendAll() {
        for (Devs.Dev d : Devs.all(this)) {
            if (Devs.isLocal(d.src) || d.src.equals("self")) send(d);
        }
    }

    void startRx() {
        rxThread = new Thread(new Runnable() {
            @Override public void run() {
                DatagramSocket s = null;
                try {
                    s = new DatagramSocket(null);
                    s.setReuseAddress(true);
                    s.bind(new InetSocketAddress(PORT));
                    rxSock = s;
                    byte[] buf = new byte[1024];
                    while (!s.isClosed()) {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        s.receive(p);
                        handle(new String(p.getData(), 0, p.getLength(), "UTF-8"));
                    }
                } catch (Exception e) {
                } finally { if (s != null) s.close(); }
            }
        });
        rxThread.start();
    }

    void stopRx() {
        DatagramSocket s = rxSock;
        rxSock = null;
        if (s != null) s.close();
        rxThread = null;
    }

    // RTWSB1|group|origin|devId|name|pct|conn|chg|time
    void handle(String s) {
        String[] f = s.split("\\|", -1);
        if (f.length < 9 || !f[0].equals("RTWSB1") || !f[1].equals(group) || f[2].equals(selfId)) return;
        try {
            Devs.Dev d = new Devs.Dev();
            d.id = f[3]; d.name = f[4];
            d.src = f[3].equals(f[2]) ? "peer" : "relay";
            d.pct = Integer.parseInt(f[5]);
            d.conn = f[6].equals("1"); d.chg = f[7].equals("1");
            d.time = Long.parseLong(f[8]);
            d.seen = System.currentTimeMillis();
            Devs.Dev old = Devs.get(this, d.id);
            if (old != null && Devs.isLocal(old.src) && d.seen - old.seen < 600000L) return;
            Devs.put(this, d);
            update();
        } catch (Exception e) { }
    }

    final Runnable hb = new Runnable() {
        @Override public void run() {
            if (sendOn) sendAll();
            pollSys(++tick % 5 == 0);
            BattWidget.updateAll(BattService.this);
            h.postDelayed(this, 60000);
        }
    };

    // ---------- Service ----------
    void loadCfg() {
        SharedPreferences cf = Devs.cfg(this);
        sendOn = cf.getBoolean("send", false);
        group = cf.getString("group", "home");
        selfName = cf.getString("selfname", Build.MODEL);
    }

    Intent reg(BroadcastReceiver r, IntentFilter f, int flags) {
        if (Build.VERSION.SDK_INT >= 33) return registerReceiver(r, f, flags);
        return registerReceiver(r, f);
    }

    @Override public void onCreate() {
        super.onCreate();
        selfId = Devs.selfId(this);
        loadCfg();
        Devs.allHfpDisconnected(this);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Battery", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
        IntentFilter f = new IntentFilter(ACTION);
        f.addCategory(CAT);
        f.addCategory(CAT85);
        f.addCategory(CAT224);
        reg(vendorRcv, f, 2);                       // RECEIVER_EXPORTED
        reg(aclRcv, new IntentFilter(ACL_OFF), 2);
        reg(aclOnRcv, new IntentFilter(ACL_ON), 2);
        ble = new BleReader(this, new BleReader.Cb() {
            @Override public void onLevel(BluetoothDevice d, int pct) { putLocal(d, pct, "ble"); }
        });
        Intent st = reg(batRcv, new IntentFilter(Intent.ACTION_BATTERY_CHANGED), 4); // NOT_EXPORTED
        if (st != null) onBattery(st, true);
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(ID, n);
        BattWidget.updateAll(this);
        h.postDelayed(hb, 60000);
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        loadCfg();
        stopRx();
        if (Devs.cfg(this).getBoolean("recv", false)) startRx();
        if (lastBat != null) onBattery(lastBat, true);
        if (sendOn) sendAll();
        pollSys(true);
        update();
        return START_STICKY;
    }

    Notification build() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        Devs.Dev p = Devs.primary(this);
        boolean live = p != null && Devs.live(p, System.currentTimeMillis());
        int pct = live ? p.pct : -1;
        int icon = R.drawable.ic_bq;
        if (pct >= 0) {
            int ip = ((pct + 5) / 10) * 10;
            if (ip < 10) ip = 10;
            if (ip > 100) ip = 100;
            int id = getResources().getIdentifier("ic_b" + ip, "drawable", getPackageName());
            if (id != 0) icon = id;
        }
        int fl = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) fl |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), fl);
        String title = p != null && p.name.length() > 0 ? p.name : "ワイヤレス端末";
        String text = pct < 0 ? "電池残量は不明です"
                : "電池 " + pct + "%" + (p.src.equals("relay") ? "（Wi-Fi 経由）" : "");
        b.setSmallIcon(icon).setContentTitle(title).setContentText(text)
         .setOngoing(true).setContentIntent(pi);
        return b.build();
    }

    void update() {
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(ID, build());
        BattWidget.updateAll(this);
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(vendorRcv); } catch (Exception e) { }
        try { unregisterReceiver(aclRcv); } catch (Exception e) { }
        try { unregisterReceiver(batRcv); } catch (Exception e) { }
        try { unregisterReceiver(aclOnRcv); } catch (Exception e) { }
        if (ble != null) ble.stop();
        stopRx();
        h.removeCallbacks(hb);
        ex.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
