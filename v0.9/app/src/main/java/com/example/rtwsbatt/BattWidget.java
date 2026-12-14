package com.example.rtwsbatt;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.widget.RemoteViews;
import java.util.List;

/** Tap the widget to switch which device it shows (auto -> device 1 -> device 2 -> ... -> auto). */
public class BattWidget extends AppWidgetProvider {
    static final String CYCLE = "com.example.rtwsbatt.CYCLE";

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        updateAll(c);
    }

    @Override public void onDeleted(Context c, int[] ids) {
        SharedPreferences.Editor e = Devs.cfg(c).edit();
        for (int id : ids) e.remove("w" + id);
        e.apply();
    }

    @Override public void onReceive(Context c, Intent i) {
        if (CYCLE.equals(i.getAction())) {
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1);
            if (id >= 0) cycle(c, id);
            return;
        }
        super.onReceive(c, i);
    }

    static void cycle(Context c, int id) {
        List<Devs.Dev> l = Devs.sorted(c);
        String cur = Devs.cfg(c).getString("w" + id, "");
        int pos = 0;                                   // 0 = auto (the earphone shown in the notification)
        if (cur.length() > 0) {
            for (int k = 0; k < l.size(); k++) if (l.get(k).id.equals(cur)) pos = k + 1;
        }
        pos = (pos + 1) % (l.size() + 1);
        Devs.cfg(c).edit().putString("w" + id, pos == 0 ? "" : l.get(pos - 1).id).apply();
        updateAll(c);
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] a = m.getAppWidgetIds(new ComponentName(c, BattWidget.class));
        int[] b = m.getAppWidgetIds(new ComponentName(c, BattWidgetM.class));
        int[] d2 = m.getAppWidgetIds(new ComponentName(c, BattWidgetS.class));
        int[] ids = new int[a.length + b.length + d2.length];
        System.arraycopy(a, 0, ids, 0, a.length);
        System.arraycopy(b, 0, ids, a.length, b.length);
        System.arraycopy(d2, 0, ids, a.length + b.length, d2.length);
        if (ids == null || ids.length == 0) return;
        List<Devs.Dev> l = Devs.sorted(c);
        Devs.Dev prim = Devs.primary(c);
        long now = System.currentTimeMillis();
        for (int id : ids) {
            String sel = Devs.cfg(c).getString("w" + id, "");
            Devs.Dev d = prim;
            int pos = 0;
            if (sel.length() > 0) {
                for (int k = 0; k < l.size(); k++) {
                    if (l.get(k).id.equals(sel)) { d = l.get(k); pos = k + 1; }
                }
            }
            int pct = d == null ? -1 : d.pct;
            boolean conn = d != null && Devs.live(d, now);
            String name = d == null ? "" : d.name;
            RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget);
            rv.setImageViewBitmap(R.id.img, draw(pct, conn, name, pos, l.size() + 1));
            Intent in = new Intent(c, BattWidget.class);
            in.setAction(CYCLE);
            in.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            int fl = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) fl |= PendingIntent.FLAG_IMMUTABLE;
            rv.setOnClickPendingIntent(R.id.img, PendingIntent.getBroadcast(c, id, in, fl));
            m.updateAppWidget(id, rv);
        }
    }

    // scalloped ring: radius wobbles with N bumps; sweep in degrees from 12 o'clock
    static Path wavy(float cx, float cy, float r, float amp, int bumps, float sweep) {
        Path p = new Path();
        boolean first = true;
        for (float deg = 0; deg <= sweep; deg += 1f) {
            double a = Math.toRadians(deg);
            double rr = r + amp * Math.sin(bumps * a);
            double t = a - Math.PI / 2;
            float x = (float) (cx + rr * Math.cos(t));
            float y = (float) (cy + rr * Math.sin(t));
            if (first) { p.moveTo(x, y); first = false; } else p.lineTo(x, y);
        }
        return p;
    }

    static Bitmap draw(int pct, boolean conn, String name, int pos, int count) {
        final int S = 360;
        Bitmap bm = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFE9EEE7);
        cv.drawRoundRect(new RectF(0, 0, S, S), 64, 64, p);

        float cx = S / 2f, cy = S / 2f - 6, r = S * 0.34f, amp = S * 0.018f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(24);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xFFCFDACB);
        cv.drawPath(wavy(cx, cy, r, amp, 12, 360f), p);
        if (pct > 0) {
            int col = pct <= 20 ? 0xFFD32F2F : 0xFF5B7F52;
            if (!conn) col = (col & 0x00FFFFFF) | 0x99000000; // dimmer when not connected
            p.setColor(col);
            cv.drawPath(wavy(cx, cy, r, amp, 12, 360f * pct / 100f), p);
        }

        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(0xFF2F3B2C);
        p.setTextSize(84);
        cv.drawText(pct < 0 ? "--" : pct + "%", cx, cy + 14, p);

        String sub = name != null && name.length() > 0 ? name : "ワイヤレス端末";
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xFF5C6B58);
        float size = 30;
        p.setTextSize(size);
        while (p.measureText(sub) > 160 && size > 14) { size -= 2; p.setTextSize(size); }
        cv.drawText(sub, cx, cy + 56, p);

        // position dots: which device is shown (first dot = auto)
        int n = Math.min(count, 8);
        if (n > 1) {
            float gap = 22f, x0 = cx - gap * (n - 1) / 2f, y = S - 26;
            for (int k = 0; k < n; k++) {
                p.setColor(k == Math.min(pos, n - 1) ? 0xFF5B7F52 : 0xFFB5C2B1);
                cv.drawCircle(x0 + gap * k, y, k == Math.min(pos, n - 1) ? 7 : 5, p);
            }
        }
        return bm;
    }
}
