package com.nguoiquanli.notiksb;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.util.Log;
import java.util.HashMap;
import java.util.Map;

final class StatusConfig {
    static final String BRIGHTNESS = "brightness", DUAL = "dual_enabled", LEFT = "left", RIGHT = "right";
    static final String LEFT_REVERSE = "left_reverse", RIGHT_REVERSE = "right_reverse";
    static final String FORMAT = "format", TEXT_SIZE = "text_size", NOTIF_COUNT = "notif_count";
    static final String ICON_SIZE = "icon_size", ICON_GAP = "icon_gap", ROW_GAP = "row_gap";
    static final String BOTTOM_INSET = "bottom_inset";
    static final String HEIGHT = "height", RIGHT_ICONS = "right_icons";
    static final String LEFT_PADDING="left_padding", RIGHT_PADDING="right_padding";
    static final String CLOCK_MODE="clock_mode", CLOCK_12H="clock_12h", CLOCK_SECONDS="clock_seconds";
    static final String CLOCK_BOLD="clock_bold", CLOCK_SIZE="clock_size", CLOCK_CUSTOM="clock_custom";
    static final String DATE_POSITION="date_position", DATE_STYLE="date_style", DATE_CUSTOM="date_custom";
    static final String DATE_BOLD="date_bold", DATE_SIZE="date_size", DATE_GAP="date_gap";
    static final String BATTERY_WIDTH = "battery_width", BATTERY_HEIGHT = "battery_height";
    static final String INDICATOR_SIZE = "right_indicator_size";
    static SharedPreferences prefs(Context c) { return c.createDeviceProtectedStorageContext().getSharedPreferences("statusbar", 0); }
    static Map<String,String> read(Context c) {
        Map<String,String> result = new HashMap<>();
        try (Cursor cursor = c.getContentResolver().query(RuleStore.CONFIG_URI, null, null, null, null)) {
            if (cursor != null) while (cursor.moveToNext()) result.put(cursor.getString(0), cursor.getString(1));
        } catch (Throwable error) { Log.e("NotikSB/status","Cannot read settings from provider",error); }
        return result;
    }
    static boolean bool(Map<String,String> m, String key) {
        if ((LEFT.equals(key)||RIGHT.equals(key)) && m.containsKey(DUAL)
                && !Boolean.parseBoolean(m.get(DUAL))) return false;
        return Boolean.parseBoolean(m.getOrDefault(key, "false"));
    }
    static int number(Map<String,String> m, String key, int def, int low, int high) {
        try { return Math.max(low, Math.min(high, Integer.parseInt(m.get(key)))); }
        catch (Exception ignored) { return def; }
    }
    static String restartSignature(Context context) {
        SharedPreferences p=prefs(context);
        boolean left=p.getBoolean(LEFT,false),right=p.getBoolean(RIGHT,false);
        boolean dual=p.getBoolean(DUAL,left||right);
        return dual+"|"+left+"|"+right+"|"
                +p.getBoolean(LEFT_REVERSE,false)+"|"+p.getBoolean(RIGHT_REVERSE,false)+"|"
                +storedNumber(p,ROW_GAP,0,0,16)+"|"
                +storedNumber(p,BOTTOM_INSET,0,0,12)+"|"
                +storedNumber(p,HEIGHT,35,24,72)+"|"
                +p.getBoolean("right_battery",true);
    }
    private static int storedNumber(SharedPreferences p,String key,int fallback,int low,int high) {
        try{return Math.max(low,Math.min(high,Integer.parseInt(p.getString(key,""+fallback))));}
        catch(RuntimeException ignored){return fallback;}
    }
}
