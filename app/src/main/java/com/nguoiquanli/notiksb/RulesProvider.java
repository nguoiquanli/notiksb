package com.nguoiquanli.notiksb;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.content.Context;

public final class RulesProvider extends ContentProvider {
    public boolean onCreate() { return true; }

    public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        if (RuleStore.STATUS_URI.equals(uri)) {
            android.content.SharedPreferences prefs=runtime();
            MatrixCursor data=new MatrixCursor(new String[]{"last_seen"});
            data.addRow(new Object[]{prefs.getLong("scope_last_seen_elapsed",0)});
            data.setNotificationUri(getContext().getContentResolver(),uri);
            return data;
        }
        if(RuleStore.PROGRESS_URI.equals(uri)) {
            MatrixCursor data=new MatrixCursor(new String[]{"key","value"});
            for(java.util.Map.Entry<String,?> e:getContext().createDeviceProtectedStorageContext()
                    .getSharedPreferences("notik_progress_runtime",Context.MODE_PRIVATE)
                    .getAll().entrySet())
                data.addRow(new Object[]{e.getKey(),String.valueOf(e.getValue())});
            data.setNotificationUri(getContext().getContentResolver(),uri);
            return data;
        }
        if (RuleStore.CONFIG_URI.equals(uri)) {
            MatrixCursor data = new MatrixCursor(new String[]{"key", "value"});
            for (java.util.Map.Entry<String, ?> e : StatusConfig.prefs(getContext()).getAll().entrySet())
                data.addRow(new Object[]{e.getKey(), String.valueOf(e.getValue())});
            data.setNotificationUri(getContext().getContentResolver(), uri);
            return data;
        }
        if (!RuleStore.URI.equals(uri) && !RuleStore.EXPAND_URI.equals(uri))
            throw new IllegalArgumentException("Unknown URI");
        MatrixCursor cursor = new MatrixCursor(new String[]{"u", "p", "m", "i", "t", "c"});
        for (Rule rule : RuleStore.load(getContext(), RuleStore.EXPAND_URI.equals(uri))) {
            cursor.addRow(new Object[]{rule.userId, rule.pkg, rule.mask, rule.id, rule.tag, rule.channel});
        }
        cursor.setNotificationUri(getContext().getContentResolver(), uri);
        return cursor;
    }

    public String getType(Uri uri) { return "vnd.android.cursor.dir/vnd.notik.rule"; }
    public Uri insert(Uri uri, ContentValues values) {
        if (!RuleStore.STATUS_URI.equals(uri)) throw new UnsupportedOperationException();
        if (!"com.android.systemui".equals(getCallingPackage()))
            throw new SecurityException("Only System UI may report its start");
        synchronized (RulesProvider.class) {
            android.content.SharedPreferences prefs = runtime();
            if(values!=null && values.containsKey("heartbeat")) {
                prefs.edit().putLong("scope_last_seen_elapsed",android.os.SystemClock.elapsedRealtime()).apply();
                getContext().getContentResolver().notifyChange(RuleStore.STATUS_URI,null);
                return RuleStore.STATUS_URI;
            }
            long next = prefs.getLong("systemui_generation", 0) + 1;
            if (!prefs.edit().putLong("systemui_generation", next)
                    .putString("restart_baseline",StatusConfig.restartSignature(getContext()))
                    .putLong("systemui_started_at",System.currentTimeMillis()).commit())
                throw new IllegalStateException("Cannot record System UI start");
        }
        getContext().getContentResolver().notifyChange(RuleStore.STATUS_URI, null);
        return RuleStore.STATUS_URI;
    }
    public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
    private android.content.SharedPreferences runtime(){
        return getContext().createDeviceProtectedStorageContext()
                .getSharedPreferences("notik_runtime",Context.MODE_PRIVATE);
    }
}
