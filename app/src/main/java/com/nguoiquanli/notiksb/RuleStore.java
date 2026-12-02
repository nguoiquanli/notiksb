package com.nguoiquanli.notiksb;

import android.content.Context;
import android.database.Cursor;
import java.util.HashSet;
import java.util.Set;

final class RuleStore {
    static final String AUTHORITY = "com.nguoiquanli.notiksb.rules";
    static final android.net.Uri URI = android.net.Uri.parse("content://" + AUTHORITY + "/selected");
    static final android.net.Uri EXPAND_URI = android.net.Uri.parse("content://" + AUTHORITY + "/expanded");
    static final android.net.Uri STATUS_URI = android.net.Uri.parse("content://" + AUTHORITY + "/systemui-started");
    static final android.net.Uri CONFIG_URI = android.net.Uri.parse("content://" + AUTHORITY + "/statusbar");
    static final android.net.Uri PROGRESS_URI = android.net.Uri.parse("content://" + AUTHORITY + "/progress");
    private static final String PREFS = "selected_notifications";
    private static final String KEY = "rules";
    private static final String EXPAND_KEY = "expanded_rules";
    private RuleStore() { }

    static boolean isSystemUiActive(Context context) {
        try(Cursor cursor=context.getContentResolver().query(STATUS_URI,null,null,null,null)) {
            if(cursor==null || !cursor.moveToFirst())return false;
            long age=android.os.SystemClock.elapsedRealtime()-cursor.getLong(0);
            return age>=0 && age<=15000;
        }catch(Exception ignored){return false;}
    }

    static Set<Rule> load(Context context) {
        return load(context, false);
    }

    static Set<Rule> load(Context context, boolean expanded) {
        Set<Rule> result = new HashSet<>();
        for (String encoded : context.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(expanded ? EXPAND_KEY : KEY, new HashSet<>())) {
            try { result.add(Rule.parse(encoded)); } catch (Exception ignored) { }
        }
        return result;
    }

    static void save(Context context, Set<Rule> rules) {
        save(context, rules, false);
    }

    static void save(Context context, Set<Rule> rules, boolean expanded) {
        Set<String> encoded = new HashSet<>();
        for (Rule rule : rules) encoded.add(rule.encode());
        boolean success = context.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(expanded ? EXPAND_KEY : KEY, encoded).commit();
        if (!success) throw new IllegalStateException("Cannot save selection");
        context.getContentResolver().notifyChange(expanded ? EXPAND_URI : URI, null);
    }
}
