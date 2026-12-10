package com.example.rtwsbatt;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {
    static final String ACTION = "android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT";
    static final String CAT = "android.bluetooth.headset.intent.category.companyid.76"; // Apple
    static final String CAT85 = "android.bluetooth.headset.intent.category.companyid.85";
    static final String CAT224 = "android.bluetooth.headset.intent.category.companyid.224";
    static final String X_CMD = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_CMD";
    static final String X_ARGS = "android.bluetooth.headset.extra.VENDOR_SPECIFIC_HEADSET_EVENT_ARGS";

    LinearLayout list;
    CheckBox cbSend, cbRecv;
    EditText etGroup, etName;
    TextView tvLog;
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
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = Devs.st(this);
        SharedPreferences cf = Devs.cfg(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 24);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        TextView t1 = text(16, Color.DKGRAY, true);
        t1.setText("Wi-Fi で共有");
        t1.setPadding(0, 40, 0, 8);
        root.addView(t1);

        cbSend = new CheckBox(this);
        cbSend.setText("この端末の電池と、つないだイヤホンの残量を送る");
        cbSend.setChecked(cf.getBoolean("send", false));
        cbRecv = new CheckBox(this);
        cbRecv.setText("ほかの端末から受け取る");
        cbRecv.setChecked(cf.getBoolean("recv", false));
        etGroup = new EditText(this);
        etGroup.setSingleLine(true);
        etGroup.setHint("グループ名（同じ名前の端末同士で共有）");
        etGroup.setText(cf.getString("group", "home"));
        etName = new EditText(this);
        etName.setSingleLine(true);
        etName.setHint("この端末の名前");
        etName.setText(cf.getString("selfname", Build.MODEL));
        Button pick = new Button(this);
        pick.setText("電池を調べる機器を選ぶ");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickDevices(); }
        });
        Button apply = new Button(this);
        apply.setText("設定を反映");
        apply.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { applyCfg(); }
        });
        TextView note = text(11, Color.GRAY, false);
        note.setText("同じ Wi-Fi につないだ端末同士で使います。暗号化はしていません。");

        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(cbSend);
        root.addView(cbRecv);
        root.addView(etGroup, full);
        root.addView(etName, full);
        root.addView(apply, full);
        root.addView(pick, full);
        root.addView(note);

        TextView t2 = text(12, Color.GRAY, false);
        t2.setText("受信ログ（Bluetooth）");
        t2.setPadding(0, 40, 0, 4);
        root.addView(t2);
        tvLog = text(11, Color.GRAY, false);
        root.addView(tvLog);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        init();
    }

    void applyCfg() {
        String g = Devs.clean(etGroup.getText().toString());
        if (g.length() == 0) g = "home";
        String n = Devs.clean(etName.getText().toString());
        if (n.length() == 0) n = Build.MODEL;
        Devs.cfg(this).edit().putBoolean("send", cbSend.isChecked())
                .putBoolean("recv", cbRecv.isChecked())
                .putString("group", g).putString("selfname", n).apply();
        startSvc();
        Toast.makeText(this, "反映しました", Toast.LENGTH_SHORT).show();
    }

    static String label(String s) {
        if (s.equals("hfp")) return "Bluetooth";
        if (s.equals("sys")) return "Bluetooth（システムの値）";
        if (s.equals("ble")) return "Bluetooth LE";
        if (s.equals("relay")) return "Wi-Fi で受信";
        if (s.equals("peer")) return "Wi-Fi で受信（端末）";
        return "この端末";
    }

    void pickDevices() {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null) { Toast.makeText(this, "Bluetooth が使えません", Toast.LENGTH_SHORT).show(); return; }
            Set<BluetoothDevice> set = ad.getBondedDevices();
            final ArrayList<BluetoothDevice> devs = new ArrayList<BluetoothDevice>(set);
            if (devs.isEmpty()) {
                Toast.makeText(this, "ペアリング済みの機器がありません。先に Bluetooth 設定でペアリングしてください", Toast.LENGTH_LONG).show();
                return;
            }
            String cur = "," + Devs.cfg(this).getString("watch", "") + ",";
            final String[] names = new String[devs.size()];
            final boolean[] on = new boolean[devs.size()];
            for (int i = 0; i < devs.size(); i++) {
                BluetoothDevice d = devs.get(i);
                String n = d.getName() == null ? "(名前なし)" : d.getName();
                String a = d.getAddress();
                names[i] = n + "  " + a.substring(a.length() - 5);
                on[i] = cur.contains("," + a + ",");
            }
            new AlertDialog.Builder(this)
                    .setTitle("電池を調べる機器")
                    .setMultiChoiceItems(names, on, new DialogInterface.OnMultiChoiceClickListener() {
                        @Override public void onClick(DialogInterface dlg, int which, boolean checked) { on[which] = checked; }
                    })
                    .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dlg, int w) {
                            StringBuilder b = new StringBuilder();
                            for (int i = 0; i < devs.size(); i++) {
                                if (on[i]) b.append(devs.get(i).getAddress()).append(',');
                            }
                            Devs.cfg(MainActivity.this).edit().putString("watch", b.toString()).apply();
                            startSvc();
                            Toast.makeText(MainActivity.this, "反映しました", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("キャンセル", null)
                    .show();
        } catch (SecurityException e) {
            Toast.makeText(this, "Bluetooth の許可が必要です", Toast.LENGTH_SHORT).show();
        }
    }

    static int rank(String src) {
        if (src.equals("hfp") || src.equals("sys") || src.equals("ble")) return 0;
        if (src.equals("relay")) return 1;
        if (src.equals("peer")) return 2;
        return 3;
    }

    void refresh() {
        list.removeAllViews();
        List<Devs.Dev> l = Devs.all(this);
        Collections.sort(l, new Comparator<Devs.Dev>() {
            @Override public int compare(Devs.Dev a, Devs.Dev b) {
                int r = rank(a.src) - rank(b.src);
                if (r != 0) return r;
                return a.time < b.time ? 1 : (a.time > b.time ? -1 : 0);
            }
        });
        long now = System.currentTimeMillis();
        if (l.isEmpty()) {
            TextView e = text(15, Color.GRAY, false);
            e.setText("データなし\nイヤホンをケースに入れて、出してください。");
            list.addView(e);
        }
        for (Devs.Dev d : l) {
            boolean live = Devs.live(d, now);
            int col = !live ? Color.GRAY : (d.pct <= 20 ? Color.rgb(211, 47, 47) : Color.rgb(46, 125, 50));

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.setPadding(0, 24, 0, 0);
            TextView n = text(18, Color.DKGRAY, false);
            n.setText(d.name.length() > 0 ? d.name : "ワイヤレス端末");
            TextView p = text(32, col, true);
            p.setText(d.pct < 0 ? "--" : d.pct + "%");
            top.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(p);
            list.addView(top);

            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress(Math.max(d.pct, 0));
            list.addView(bar, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            String sub = label(d.src);
            String state;
            if (d.src.equals("self")) state = d.chg ? "充電中" : "使用中";
            else if (Devs.stale(d, now)) state = "送信元から更新がありません";
            else state = d.conn ? "接続中" : "未接続（最後の値）";
            TextView s = text(12, Color.GRAY, false);
            s.setText(sub + " ・ " + state + "\n更新 "
                    + new SimpleDateFormat("M/d HH:mm:ss", Locale.US).format(new Date(d.time)));
            list.addView(s);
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
        f.addCategory(CAT85);
        f.addCategory(CAT224);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rcv, f, 2); // RECEIVER_EXPORTED
        else registerReceiver(rcv, f);
    }

    @Override protected void onPause() {
        super.onPause();
        sp.unregisterOnSharedPreferenceChangeListener(lis);
        unregisterReceiver(rcv);
    }
}
