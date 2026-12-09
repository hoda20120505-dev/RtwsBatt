package com.example.rtwsbatt;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String ACTION = "android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT";
    static final String CAT = "android.bluetooth.headset.intent.category.companyid.76"; // Apple
    static final String X_CMD = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_CMD";
    static final String X_ARGS = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_ARGS";

    TextView tv;
    final StringBuilder log = new StringBuilder();

    final BroadcastReceiver rcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String cmd = i.getStringExtra(X_CMD);
            Object[] args = null;
            try { args = (Object[]) i.getSerializableExtra(X_ARGS); } catch (Exception e) { }
            String line = cmd + " " + (args == null ? "null" : Arrays.toString(args));
            // +IPHONEACCEV: [組の数, キー, 値, キー, 値...]  キー1=電池残量(0-9)
            if (args != null && "+IPHONEACCEV".equals(cmd)) {
                for (int k = 1; k + 1 < args.length; k += 2) {
                    if (String.valueOf(args[k]).equals("1")) {
                        try {
                            int v = Integer.parseInt(String.valueOf(args[k + 1]));
                            line += "  => 電池 " + ((v + 1) * 10) + "%";
                        } catch (NumberFormatException e) { }
                    }
                }
            }
            add(line);
        }
    };

    void add(String s) {
        log.insert(0, new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " " + s + "\n");
        tv.setText(log);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        tv = new TextView(this);
        tv.setTextSize(14);
        tv.setPadding(24, 24, 24, 24);
        sv.addView(tv);
        setContentView(sv);
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, 1);
        }
        add("待機中。イヤホンをケースから出して接続し直してください。");
    }

    @Override protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(ACTION);
        f.addCategory(CAT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rcv, f, 2); // RECEIVER_EXPORTED
        else registerReceiver(rcv, f);
    }

    @Override protected void onPause() {
        super.onPause();
        unregisterReceiver(rcv);
    }
}
