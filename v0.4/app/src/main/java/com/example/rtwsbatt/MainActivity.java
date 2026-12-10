package com.example.rtwsbatt;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String ACTION = "android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT";
    static final String CAT = "android.bluetooth.headset.intent.category.companyid.76"; // Apple
    static final String X_CMD = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_CMD";
    static final String X_ARGS = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_ARGS";

    TextView tvPct, tvName, tvStatus, tvTime, tvLog;
    ProgressBar bar;
    SharedPreferences sp;
    final StringBuilder log = new StringBuilder();

    final SharedPreferences.OnSharedPreferenceChangeListener lis =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences s, String k) { refresh(); }
    };

    final BroadcastReceiver rcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String cmd = i.getStringExtra(X_CMD);
            Object[] args = null;
            try { args = (Object[]) i.getSerializableExtra(X_ARGS); } catch (Exception e) { }
            addLog(cmd + " " + (args == null ? "null" : Arrays.toString(args)));
        }
    };

    TextView text(int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("st", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 48, 32, 24);

        tvName = text(18, Color.GRAY, false);
        tvPct = text(72, Color.GRAY, true);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        tvStatus = text(15, Color.GRAY, false);
        tvTime = text(13, Color.GRAY, false);
        tvStatus.setPadding(0, 24, 0, 4);
        tvLog = new TextView(this);
        tvLog.setTextSize(11);
        tvLog.setTextColor(Color.GRAY);
        TextView logTitle = text(12, Color.GRAY, false);
        logTitle.setText("受信ログ");
        logTitle.setPadding(0, 40, 0, 4);

        root.addView(tvName);
        root.addView(tvPct);
        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(tvStatus);
        root.addView(tvTime);
        root.addView(logTitle);
        root.addView(tvLog);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        init();
    }

    void refresh() {
        int pct = sp.getInt("pct", -1);
        boolean conn = sp.getBoolean("conn", false);
        long t = sp.getLong("time", 0);
        String name = sp.getString("name", "");
        if (pct < 0) {
            tvName.setText("データなし");
            tvPct.setText("--");
            tvPct.setTextColor(Color.GRAY);
            bar.setProgress(0);
            tvStatus.setText("イヤホンをケースに入れて、出してください。\n接続すると電池残量が表示されます。");
            tvTime.setText("");
        } else {
            tvName.setText(name.length() > 0 ? name : "ワイヤレス端末");
            tvPct.setText(pct + "%");
            tvPct.setTextColor(pct <= 20 ? Color.rgb(211, 47, 47) : Color.rgb(46, 125, 50));
            bar.setProgress(pct);
            tvStatus.setText(conn ? "接続中" : "最後に受信した値です（今の接続状態は不明）");
            tvTime.setText("最終更新 " + new SimpleDateFormat("M/d HH:mm:ss", Locale.US).format(new Date(t)));
        }
    }

    void addLog(String s) {
        log.insert(0, new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " " + s + "\n");
        tvLog.setText(log);
    }

    void init() {
        ArrayList<String> need = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                != PackageManager.PERMISSION_GRANTED) need.add("android.permission.BLUETOOTH_CONNECT");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) need.add("android.permission.POST_NOTIFICATIONS");
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
        else startSvc();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        startSvc();
    }

    void startSvc() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                != PackageManager.PERMISSION_GRANTED) return;
        Intent i = new Intent(this, BattService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        sp.registerOnSharedPreferenceChangeListener(lis);
        IntentFilter f = new IntentFilter(ACTION);
        f.addCategory(CAT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rcv, f, 2); // RECEIVER_EXPORTED
        else registerReceiver(rcv, f);
    }

    @Override protected void onPause() {
        super.onPause();
        sp.unregisterOnSharedPreferenceChangeListener(lis);
        unregisterReceiver(rcv);
    }
}
