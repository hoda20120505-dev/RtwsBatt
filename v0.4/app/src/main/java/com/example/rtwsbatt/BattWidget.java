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

public class BattWidget extends AppWidgetProvider {

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        updateAll(c);
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, BattWidget.class));
        if (ids == null || ids.length == 0) return;
        SharedPreferences sp = c.getSharedPreferences("st", Context.MODE_PRIVATE);
        int pct = sp.getInt("pct", -1);
        boolean conn = sp.getBoolean("conn", false);
        String name = sp.getString("name", "");
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget);
        rv.setImageViewBitmap(R.id.img, draw(pct, conn, name));
        int fl = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) fl |= PendingIntent.FLAG_IMMUTABLE;
        rv.setOnClickPendingIntent(R.id.img,
                PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), fl));
        m.updateAppWidget(ids, rv);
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

    static Bitmap draw(int pct, boolean conn, String name) {
        final int S = 360;
        Bitmap bm = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFE9EEE7);
        cv.drawRoundRect(new RectF(0, 0, S, S), 64, 64, p);

        float cx = S / 2f, cy = S / 2f, r = S * 0.36f, amp = S * 0.018f;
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
        p.setTextSize(88);
        cv.drawText(pct < 0 ? "--" : pct + "%", cx, cy + 14, p);

        String sub = name != null && name.length() > 0 ? name : "ワイヤレス端末";
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xFF5C6B58);
        float size = 30;
        p.setTextSize(size);
        while (p.measureText(sub) > 170 && size > 14) { size -= 2; p.setTextSize(size); }
        cv.drawText(sub, cx, cy + 58, p);
        return bm;
    }
}
