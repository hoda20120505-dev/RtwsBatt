package com.example.rtwsbatt;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Device list stored in SharedPreferences "st" (key "devs"). */
final class Devs {
    static final class Dev {
        String id = "", name = "";
        String src = "hfp";   // hfp = Bluetooth (Apple AT command), sys = Bluetooth (read from the OS),
                              // ble = Bluetooth LE Battery Service, relay = earphone via Wi-Fi,
                              // peer = other device's own battery via Wi-Fi, self = this device
        int pct = -1;
        boolean conn, chg;
        long time, seen;
    }

    static final String KEY = "devs";

    static SharedPreferences st(Context c) { return c.getSharedPreferences("st", Context.MODE_PRIVATE); }
    static SharedPreferences cfg(Context c) { return c.getSharedPreferences("cfg", Context.MODE_PRIVATE); }

    static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('|', ' ').trim();
    }

    static String selfId(Context c) {
        SharedPreferences p = cfg(c);
        String id = p.getString("id", null);
        if (id == null) {
            id = UUID.randomUUID().toString().substring(0, 8);
            p.edit().putString("id", id).apply();
        }
        return id;
    }

    static synchronized List<Dev> all(Context c) {
        List<Dev> l = new ArrayList<Dev>();
        String s = st(c).getString(KEY, "");
        for (String line : s.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 8) continue;
            try {
                Dev d = new Dev();
                d.id = f[0]; d.name = f[1]; d.src = f[2];
                d.pct = Integer.parseInt(f[3]);
                d.conn = f[4].equals("1"); d.chg = f[5].equals("1");
                d.time = Long.parseLong(f[6]); d.seen = Long.parseLong(f[7]);
                l.add(d);
            } catch (Exception e) { }
        }
        return l;
    }

    static synchronized Dev get(Context c, String id) {
        for (Dev d : all(c)) if (d.id.equals(id)) return d;
        return null;
    }

    static synchronized void put(Context c, Dev n) {
        List<Dev> l = all(c);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).id.equals(n.id)) { l.set(i, n); found = true; }
        }
        if (!found) l.add(n);
        save(c, l);
    }

    static synchronized void setConn(Context c, String id, boolean conn) {
        List<Dev> l = all(c);
        for (Dev d : l) if (d.id.equals(id)) d.conn = conn;
        save(c, l);
    }

    static synchronized void allHfpDisconnected(Context c) {
        List<Dev> l = all(c);
        for (Dev d : l) if (isLocal(d.src)) d.conn = false;
        save(c, l);
    }

    static void save(Context c, List<Dev> l) {
        StringBuilder b = new StringBuilder();
        for (Dev d : l) {
            b.append(d.id).append('\t').append(clean(d.name)).append('\t').append(d.src).append('\t')
             .append(d.pct).append('\t').append(d.conn ? 1 : 0).append('\t').append(d.chg ? 1 : 0).append('\t')
             .append(d.time).append('\t').append(d.seen).append('\n');
        }
        st(c).edit().putString(KEY, b.toString()).apply();
    }

    static int rank(String src) {
        if (isLocal(src)) return 0;
        if (src.equals("relay")) return 1;
        if (src.equals("peer")) return 2;
        return 3;
    }

    /** Same order as the list in the app: earphones first, then other devices, then this device. */
    static List<Dev> sorted(Context c) {
        List<Dev> l = all(c);
        Collections.sort(l, new Comparator<Dev>() {
            @Override public int compare(Dev a, Dev b) {
                int r = rank(a.src) - rank(b.src);
                if (r != 0) return r;
                return a.time < b.time ? 1 : (a.time > b.time ? -1 : 0);
            }
        });
        return l;
    }

    static boolean isLocal(String src) { return src.equals("hfp") || src.equals("sys") || src.equals("ble"); }

    static boolean stale(Dev d, long now) {
        return (d.src.equals("relay") || d.src.equals("peer")) && now - d.seen > 180000L;
    }

    static boolean live(Dev d, long now) { return d.conn && !stale(d, now); }

    /** The earphone shown in the notification and widget. */
    static Dev primary(Context c) {
        long now = System.currentTimeMillis();
        Dev best = null;
        for (Dev d : all(c)) {
            if (d.src.equals("self") || d.src.equals("peer")) continue;
            if (best == null || better(d, best, now)) best = d;
        }
        return best;
    }

    static boolean better(Dev a, Dev b, long now) {
        boolean la = live(a, now), lb = live(b, now);
        if (la != lb) return la;
        boolean ha = isLocal(a.src), hb = isLocal(b.src);
        if (ha != hb) return ha;
        return a.time > b.time;
    }
}
