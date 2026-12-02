package com.nguoiquanli.notiksb;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.graphics.PixelFormat;
import android.view.accessibility.AccessibilityEvent;

/** Optional trusted overlay for progress on the lock screen and without SystemUI scope. */
public final class ProgressAccessService extends AccessibilityService {
    private final Handler main=new Handler(Looper.getMainLooper());
    private ProgressHooks.ProgressView progress;
    private WindowManager windows;
    private ContentObserver observer;

    static boolean isEnabled(Context context){
        String enabled=Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(enabled==null)return false;
        String component=new ComponentName(context,ProgressAccessService.class).flattenToString();
        for(String name:enabled.split(":"))if(component.equalsIgnoreCase(name))return true;
        return false;
    }

    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        if(progress!=null)return;
        windows=(WindowManager)getSystemService(WINDOW_SERVICE);
        if(windows==null)return;
        progress=new ProgressHooks.ProgressView(this,true);
        int height=Math.round(220*getResources().getDisplayMetrics().density);
        WindowManager.LayoutParams params=new WindowManager.LayoutParams(-1,height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        |WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        |WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP;params.setTitle("Notik SB Progress Accessibility");
        params.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        try{windows.addView(progress,params);}catch(RuntimeException error){progress=null;return;}
        observer=new ContentObserver(main){@Override public void onChange(boolean selfChange){refresh();}};
        getContentResolver().registerContentObserver(RuleStore.CONFIG_URI,false,observer);
        getContentResolver().registerContentObserver(RuleStore.PROGRESS_URI,false,observer);
        refresh();
    }

    private void refresh(){
        if(progress==null)return;
        java.util.Map<String,String> config=StatusConfig.read(this);
        int nominal=StatusConfig.number(config,StatusConfig.HEIGHT,32,24,72);
        progress.barHeight=Math.round(nominal*getResources().getDisplayMetrics().density);
        progress.refresh();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event){refresh();}
    @Override public void onInterrupt(){ }
    @Override public void onDestroy(){
        if(observer!=null)getContentResolver().unregisterContentObserver(observer);
        if(progress!=null){progress.stop();try{windows.removeViewImmediate(progress);}catch(RuntimeException ignored){}}
        progress=null;super.onDestroy();
    }
}
