package com.nguoiquanli.notiksb;

import android.app.Notification;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.util.Objects;
import org.json.JSONObject;

final class PinnedSnapshot {
    final String label, title, body, icon;
    final long postedAt;

    PinnedSnapshot(String label, String title, String body, String icon, long postedAt) {
        this.label = label;
        this.title = title;
        this.body = body;
        this.icon = icon;
        this.postedAt = postedAt;
    }

    static PinnedSnapshot capture(Context context, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        Bundle extras = n.extras;
        String title = text(extras == null ? null : extras.getCharSequence(Notification.EXTRA_TITLE));
        String body = text(extras == null ? null : extras.getCharSequence(Notification.EXTRA_TEXT));
        String label = sbn.getPackageName();
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(sbn.getPackageName(), 0);
            label = context.getPackageManager().getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
            try {
                ApplicationInfo info=extras==null?null:extras.getParcelable("android.appInfo",ApplicationInfo.class);
                if(info!=null)label=info.loadLabel(context.getPackageManager()).toString();
            } catch(Throwable ignoredAgain) { }
        }
        try {
            CharSequence substitute = extras == null ? null : extras.getCharSequence("android.substName");
            if (substitute != null && substitute.length() > 0) label = substitute.toString();
        } catch (Exception ignored) { }
        String icon = null;
        try {
            Context appContext = context.createPackageContext(sbn.getPackageName(), 0);
            Drawable drawable = n.getSmallIcon().loadDrawable(appContext);
            if (drawable != null) {
                Bitmap bitmap = Bitmap.createBitmap(56, 56, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bitmap);
                drawable.setBounds(4, 4, 52, 52);
                drawable.draw(canvas);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                icon = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                bitmap.recycle();
            }
        } catch (Throwable ignored) {
            try {
                Drawable drawable=n.getSmallIcon().loadDrawable(context);
                if(drawable!=null) {
                    Bitmap bitmap=Bitmap.createBitmap(56,56,Bitmap.Config.ARGB_8888);
                    Canvas canvas=new Canvas(bitmap);
                    drawable.setBounds(4,4,52,52);drawable.draw(canvas);
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
                    icon=Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
                    bitmap.recycle();
                }
            } catch(Throwable ignoredAgain) { }
        }
        return new PinnedSnapshot(label, title, body, icon, sbn.getPostTime());
    }

    private static String text(CharSequence input) { return input == null ? "" : input.toString(); }

    static PinnedSnapshot load(Context context, Rule rule) {
        String raw = context.getSharedPreferences("notik_snapshots", Context.MODE_PRIVATE)
                .getString(rule.encode(), null);
        if (raw == null) return null;
        try {
            JSONObject j = new JSONObject(raw);
            return new PinnedSnapshot(j.optString("label"), j.optString("title"),
                    j.optString("body"), j.optString("icon", null), j.optLong("time"));
        } catch (Exception ignored) { return null; }
    }

    static void save(Context context, Rule rule, PinnedSnapshot snapshot) {
        PinnedSnapshot old = load(context, rule);
        if (old != null && old.postedAt == snapshot.postedAt
                && Objects.equals(old.label, snapshot.label)
                && Objects.equals(old.title, snapshot.title)
                && Objects.equals(old.body, snapshot.body)
                && Objects.equals(old.icon, snapshot.icon)) return;
        try {
            JSONObject j = new JSONObject();
            j.put("label", snapshot.label);
            j.put("title", snapshot.title);
            j.put("body", snapshot.body);
            j.put("icon", snapshot.icon);
            j.put("time", snapshot.postedAt);
            context.getSharedPreferences("notik_snapshots", Context.MODE_PRIVATE)
                    .edit().putString(rule.encode(), j.toString()).apply();
        } catch (Exception ignored) { }
    }

    static void remove(Context context, Rule rule) {
        context.getSharedPreferences("notik_snapshots", Context.MODE_PRIVATE)
                .edit().remove(rule.encode()).apply();
    }
}
