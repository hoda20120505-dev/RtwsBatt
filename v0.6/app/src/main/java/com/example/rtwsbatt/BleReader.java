package com.example.rtwsbatt;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.LinkedList;
import java.util.UUID;

/** Reads the standard BLE Battery Level (service 0x180F, characteristic 0x2A19), one device at a time. */
class BleReader {
    interface Cb { void onLevel(BluetoothDevice d, int pct); }

    static final UUID BAS = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    static final UUID LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");

    final Context ctx;
    final Cb cb;
    final Handler h = new Handler(Looper.getMainLooper());
    final LinkedList<String> q = new LinkedList<String>();
    boolean busy;
    BluetoothGatt gatt;
    BluetoothDevice cur;

    BleReader(Context c, Cb cb) { this.ctx = c; this.cb = cb; }

    final Runnable timeout = new Runnable() { @Override public void run() { finish(); } };
    final Runnable nextRun = new Runnable() { @Override public void run() { next(); } };

    void enqueue(String addr) {
        if (Build.VERSION.SDK_INT < 18) return;
        if (!q.contains(addr)) q.add(addr);
        next();
    }

    void next() {
        if (busy || q.isEmpty()) return;
        busy = true;
        String a = q.poll();
        try {
            cur = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(a);
            gatt = Build.VERSION.SDK_INT >= 23
                    ? cur.connectGatt(ctx, false, gcb, 2)   // TRANSPORT_LE
                    : cur.connectGatt(ctx, false, gcb);
            h.postDelayed(timeout, 20000);
        } catch (Exception e) { finish(); }
    }

    void finish() {
        h.removeCallbacks(timeout);
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception e) { }
            gatt = null;
        }
        busy = false;
        h.postDelayed(nextRun, 1000);
    }

    void stop() {
        q.clear();
        h.removeCallbacks(timeout);
        h.removeCallbacks(nextRun);
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception e) { }
            gatt = null;
        }
        busy = false;
    }

    final BluetoothGattCallback gcb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(final BluetoothGatt g, int status, int newState) {
            if (newState == 2) {            // STATE_CONNECTED
                g.discoverServices();
            } else if (newState == 0) {     // STATE_DISCONNECTED
                h.post(new Runnable() { @Override public void run() { finish(); } });
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService s = g.getService(BAS);
            BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(LEVEL);
            if (c == null || !g.readCharacteristic(c)) {
                h.post(new Runnable() { @Override public void run() { finish(); } });
            }
        }

        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            final BluetoothDevice d = cur;
            byte[] v = c.getValue();
            final int pct = (status == 0 && v != null && v.length > 0) ? (v[0] & 0xFF) : -1;
            h.post(new Runnable() {
                @Override public void run() {
                    if (pct >= 0 && pct <= 100 && d != null) cb.onLevel(d, pct);
                    finish();
                }
            });
        }
    };
}
