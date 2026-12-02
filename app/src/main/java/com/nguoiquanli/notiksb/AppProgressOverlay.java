package com.nguoiquanli.notiksb;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;

/** Ordinary progress fallback when the SystemUI hook is absent. */
final class AppProgressOverlay {
    private static final String TAG="NotikSB/app-progress";
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ContentObserver observer=new ContentObserver(main){
        @Override public void onChange(boolean selfChange){update();}
    };
    private final Runnable poll=new Runnable(){@Override public void run(){
        update();main.postDelayed(this,5000);
    }};
    private ProgressHooks.ProgressView view;
    private WindowManager windows;
    AppProgressOverlay(Context context){this.context=context;}
    void start(){
        context.getContentResolver().registerContentObserver(RuleStore.CONFIG_URI,false,observer);
        context.getContentResolver().registerContentObserver(RuleStore.PROGRESS_URI,false,observer);
        context.getContentResolver().registerContentObserver(RuleStore.STATUS_URI,false,observer);
        main.post(poll);
    }
    void update(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(this::update);return;}
        boolean needed=StatusConfig.prefs(context).getBoolean("progress_enabled",false)
                && !RuleStore.isSystemUiActive(context) && Settings.canDrawOverlays(context);
        if(!needed){remove();return;}
        if(view==null){
            windows=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);
            if(windows==null)return;
            view=new ProgressHooks.ProgressView(context,false);
            WindowManager.LayoutParams params=new WindowManager.LayoutParams(-1,-1,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            |WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            |WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                            |WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
                    PixelFormat.TRANSLUCENT);
            params.gravity=Gravity.TOP;params.alpha=0.7f;
            // Keep the window full-screen and translucent at the system bars.
            // The view draws only its configured indicator at the top edge.
            params.setTitle("Notik SB Progress");
            params.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            try{windows.addView(view,params);}catch(RuntimeException error){
                Log.w(TAG,"Application overlay unavailable",error);view=null;return;
            }
        }
        java.util.Map<String,String> config=StatusConfig.read(context);
        view.barHeight=Math.round(StatusConfig.number(config,StatusConfig.HEIGHT,32,24,72)
                *context.getResources().getDisplayMetrics().density);
        view.refresh();
    }
    private void remove(){
        if(view==null)return;
        view.stop();try{windows.removeViewImmediate(view);}catch(RuntimeException ignored){ }
        view=null;
    }
    void stop(){
        main.removeCallbacks(poll);
        context.getContentResolver().unregisterContentObserver(observer);
        remove();
    }
}
