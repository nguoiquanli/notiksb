package com.nguoiquanli.notiksb;

import android.app.KeyguardManager;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.Gravity;
import android.graphics.PixelFormat;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** SystemUI-owned, noninteractive progress window independent of bar visibility. */
final class ProgressHooks {
    private static final String TAG="NotikSB/progress";
    // The SystemUI process can own a trusted window that screenshot capture
    // does not suppress together with ordinary application overlays.
    private static final int TYPE_SECURE_SYSTEM_OVERLAY=2015;
    private final WeakHashMap<View,ProgressView> installed=new WeakHashMap<>();
    private final WeakHashMap<View,ProgressView> lockHosts=new WeakHashMap<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final XposedModule module;
    private ProgressView persistentView;
    private WindowManager persistentWindow;
    private ContentObserver persistentObserver;
    private View currentBar;
    // SystemUI's own status-bar window state tracks immersive apps even when
    // the detached progress window and PhoneStatusBarView remain visible.
    private volatile boolean barWindowStateKnown;
    private volatile int barWindowState;
    private final Runnable screenshotRecovery=this::recoverProgressWindow;
    private final Runnable windowWatchdog=new Runnable(){@Override public void run(){
        if(persistentView!=null && !persistentView.isAttachedToWindow()){
            try{persistentWindow.removeViewImmediate(persistentView);}catch(Throwable ignored) { }
            persistentView.stop();persistentView=null;
            View bar=currentBar;
            if(bar!=null && bar.isAttachedToWindow()){
                installed.remove(bar);initialize(bar);
            }
        }
        main.postDelayed(this,5000);
    }};
    ProgressHooks(XposedModule module){this.module=module;}
    void install(ClassLoader loader) {
        installStatusBarWindowState(loader);
        try {
            Class<?> type=Class.forName("com.android.systemui.statusbar.phone.PhoneStatusBarView",false,loader);
            Method attach=type.getDeclaredMethod("onAttachedToWindow");
            module.hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                View bar=(View)chain.getThisObject();
                main.post(()->initialize(bar));
                return result;
            });
        } catch(Throwable error){Log.w(TAG,"Status bar progress hook unavailable",error);}
        installLockscreen(loader);
        installScreenshotRecovery(loader);
    }
    private void installStatusBarWindowState(ClassLoader loader) {
        try {
            Class<?> queue=Class.forName("com.android.systemui.statusbar.CommandQueue",false,loader);
            Method setWindowState=queue.getDeclaredMethod("setWindowState",
                    int.class,int.class,int.class);
            module.hook(setWindowState).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{
                        Object result=chain.proceed();
                        int display=(Integer)chain.getArg(0);
                        int window=(Integer)chain.getArg(1);
                        int state=(Integer)chain.getArg(2);
                        if(window==1)main.post(()->{
                            View bar=currentBar;
                            if(bar!=null && bar.getDisplay()!=null
                                    && bar.getDisplay().getDisplayId()!=display)return;
                            barWindowState=state;
                            barWindowStateKnown=true;
                            if(persistentView!=null){
                                persistentView.systemStatusBarVisible=state==0;
                                persistentView.refresh();
                            }
                        });
                        return result;
                    });
        }catch(Throwable error){Log.w(TAG,"Status bar window state unavailable",error);}
    }
    private void installScreenshotRecovery(ClassLoader loader) {
        // One UI can leave an application overlay's surface hidden after a
        // screenshot even though its View remains attached to WindowManager.
        for(String name:new String[]{"com.android.systemui.screenshot.ScreenshotController",
                "com.android.systemui.screenshot.LegacyScreenshotController"})try {
            Class<?> type=Class.forName(name,false,loader);
            for(Method method:type.getDeclaredMethods())if(method.getName().equals("handleScreenshot"))
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain->{
                            Object result=chain.proceed();
                            main.removeCallbacks(screenshotRecovery);
                            main.postDelayed(screenshotRecovery,2500);
                            return result;
                        });
        }catch(Throwable ignored){ }
    }
    private void recoverProgressWindow() {
        ProgressView view=persistentView;
        WindowManager window=persistentWindow;
        if(view==null || window==null)return;
        view.refresh();
        if(view.getVisibility()!=View.VISIBLE)return;
        View bar=currentBar;
        try {
            WindowManager.LayoutParams params=(WindowManager.LayoutParams)view.getLayoutParams();
            if(params.type!=WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)return;
            window.removeViewImmediate(view);
            window.addView(view,params);
            view.refresh();
        }catch(Throwable error){
            Log.w(TAG,"Progress window recovery failed",error);
            try{window.removeViewImmediate(view);}catch(Throwable ignored){ }
            view.stop();persistentView=null;persistentWindow=null;
            if(bar!=null && bar.isAttachedToWindow()){
                installed.remove(bar);initialize(bar);
            }
        }
    }
    private void installLockscreen(ClassLoader loader) {
        try {
            Class<?> type=Class.forName("com.android.systemui.statusbar.phone.KeyguardStatusBarView",false,loader);
            module.hook(type.getDeclaredMethod("onAttachedToWindow"))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                        Object result=chain.proceed();
                        View host=(View)chain.getThisObject();
                        main.post(()->attachLockHost(host));return result;
                    });
        }catch(Throwable ignored){ }
        // One UI's AOD status bar belongs to its FaceWidget plugin. Its battery
        // controller is attached after the plugin supplies the actual View.
        try {
            Class<?> type=Class.forName("com.android.systemui.battery.BatteryMeterViewController",false,loader);
            module.hook(type.getDeclaredMethod("onViewAttached"))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                        Object result=chain.proceed();
                        try {
                            java.lang.reflect.Field field=findField(type,"mView");
                            View battery=(View)field.get(chain.getThisObject());
                            if(battery!=null && "PluginFaceWidgetManager".equals(battery.getTag())){
                                ViewParent parent=battery.getParent();
                                ViewParent container=parent==null?null:parent.getParent();
                                if(container instanceof View)main.post(()->attachLockHost((View)container));
                            }
                        }catch(Throwable ignored){ }
                        return result;
                    });
        }catch(Throwable ignored){ }
    }
    private static java.lang.reflect.Field findField(Class<?> type,String name)throws NoSuchFieldException {
        for(Class<?> current=type;current!=null;current=current.getSuperclass())try {
            java.lang.reflect.Field field=current.getDeclaredField(name);field.setAccessible(true);return field;
        }catch(NoSuchFieldException ignored){ }
        throw new NoSuchFieldException(name);
    }
    private void attachLockHost(View host) {
        View root=host.getRootView();
        if(!(root instanceof ViewGroup)||!root.isAttachedToWindow()||lockHosts.containsKey(root))return;
        ViewGroup group=(ViewGroup)root;
        ProgressView view=new ProgressView(root.getContext(),false,true);
        lockHosts.put(root,view);group.getOverlay().add(view);
        Runnable size=()->{
            int[] origin=new int[2];root.getLocationOnScreen(origin);
            int screenWidth=root.getResources().getDisplayMetrics().widthPixels;
            int screenHeight=root.getResources().getDisplayMetrics().heightPixels;
            view.layout(-origin[0],-origin[1],screenWidth-origin[0],screenHeight-origin[1]);
            Map<String,String> settings=StatusConfig.read(root.getContext());
            int height=StatusConfig.number(settings,StatusConfig.HEIGHT,32,24,72);
            view.barHeight=Math.max(1,Math.round(height*root.getResources().getDisplayMetrics().density));
            view.refresh();
        };
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob)->size.run());size.run();
        ContentObserver observer=new ContentObserver(main){
            @Override public void onChange(boolean selfChange){view.refresh();}
        };
        root.getContext().getContentResolver().registerContentObserver(RuleStore.PROGRESS_URI,false,observer);
        root.getContext().getContentResolver().registerContentObserver(RuleStore.CONFIG_URI,false,observer);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){view.refresh();}
            @Override public void onViewDetachedFromWindow(View v){
                root.getContext().getContentResolver().unregisterContentObserver(observer);
                group.getOverlay().remove(view);view.stop();lockHosts.remove(root);
            }
        });
    }
    private void initialize(View bar) {
        if(!(bar instanceof ViewGroup)||!bar.isAttachedToWindow()||installed.containsKey(bar))return;
        currentBar=bar;
        ProgressView view=persistentView!=null?persistentView:new ProgressView(bar.getContext(),false);
        view.statusBarHost=bar;
        view.systemStatusBarVisible=!barWindowStateKnown || barWindowState==0;
        WindowManager wm=(WindowManager)bar.getContext().getSystemService(Context.WINDOW_SERVICE);
        boolean windowAdded=persistentView!=null;
        if(!windowAdded && wm!=null){
            try {
                WindowManager.LayoutParams params=new WindowManager.LayoutParams(-1,
                        (int)(220*bar.getResources().getDisplayMetrics().density),
                        TYPE_SECURE_SYSTEM_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                |WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                |WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                params.gravity=Gravity.TOP;params.setTitle("Notik SB Progress");
                // Android 12+ rejects touches passing through opaque untrusted overlays.
                params.alpha=0.7f;
                params.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                try {wm.addView(view,params);}
                catch(RuntimeException unavailable){
                    params.type=WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                    wm.addView(view,params);
                }
                windowAdded=true;
                persistentView=view;persistentWindow=wm;
                if(persistentObserver==null){
                    persistentObserver=new ContentObserver(main){
                        @Override public void onChange(boolean selfChange){
                            if(persistentView!=null)persistentView.refresh();
                        }
                    };
                    bar.getContext().getContentResolver().registerContentObserver(
                            RuleStore.PROGRESS_URI,false,persistentObserver);
                    bar.getContext().getContentResolver().registerContentObserver(
                            RuleStore.CONFIG_URI,false,persistentObserver);
                }
                main.removeCallbacks(windowWatchdog);main.postDelayed(windowWatchdog,5000);
            }catch(Throwable error){Log.w(TAG,"Progress window unavailable",error);}
        }
        final boolean independent=windowAdded;
        installed.put(bar,view);
        if(!independent)((ViewGroup)bar).getOverlay().add(view);
        Runnable size=()->{
            Map<String,String> settings=StatusConfig.read(bar.getContext());
            int nominal=StatusConfig.number(settings,StatusConfig.HEIGHT,32,24,72);
            int height=Math.round(nominal*bar.getResources().getDisplayMetrics().density);
            android.view.WindowInsets insets=bar.getRootWindowInsets();
            if(!settings.containsKey(StatusConfig.HEIGHT) && insets!=null){
                int top=insets.getInsetsIgnoringVisibility(
                        android.view.WindowInsets.Type.statusBars()).top;
                if(top>0 && top<height*3)height=top;
            }
            view.barHeight=Math.max(1,height);
            if(!independent)view.layout(0,0,bar.getWidth(),bar.getHeight());view.refresh();};
        bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob)->size.run());
        size.run();
        ContentObserver observer=independent?null:new ContentObserver(main){
            @Override public void onChange(boolean selfChange){view.refresh();}
        };
        if(observer!=null){
            bar.getContext().getContentResolver().registerContentObserver(RuleStore.PROGRESS_URI,false,observer);
            bar.getContext().getContentResolver().registerContentObserver(RuleStore.CONFIG_URI,false,observer);
        }
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){view.refresh();}
            @Override public void onViewDetachedFromWindow(View v){
                if(observer!=null)bar.getContext().getContentResolver().unregisterContentObserver(observer);
                if(!independent){view.stop();((ViewGroup)bar).getOverlay().remove(view);}
                installed.remove(bar);
            }
        });
        view.refresh();
    }
    private static Map<String,String> read(Context context) {
        Map<String,String> result=new HashMap<>();
        try(Cursor cursor=context.getContentResolver().query(RuleStore.PROGRESS_URI,null,null,null,null)) {
            if(cursor!=null)while(cursor.moveToNext())result.put(cursor.getString(0),cursor.getString(1));
        } catch(Throwable error){Log.w(TAG,"Cannot read progress state",error);}
        return result;
    }
    private static long number(Map<String,String> data,String key,long fallback) {
        try{return Long.parseLong(data.get(key));}catch(Exception ignored){return fallback;}
    }
    private static float decimal(Map<String,String> data,String key,float fallback) {
        try{return Float.parseFloat(data.get(key));}catch(Exception ignored){return fallback;}
    }
    static final class ProgressView extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Handler handler=new Handler(Looper.getMainLooper());
        private final Runnable tick=new Runnable(){@Override public void run(){
            if(!eligible() || getVisibility()!=VISIBLE || getAlpha()<0.99f)refresh();
            else{invalidate();handler.postDelayed(this,1000);}
        }};
        private Map<String,String> config=new HashMap<>(),state=new HashMap<>();
        int barHeight=32;
        private View statusBarHost;
        private boolean systemStatusBarVisible=true;
        private boolean wasImmersiveHidden;
        private final boolean accessibilityOwner;
        private final boolean lockOnly;
        ProgressView(Context context,boolean accessibilityOwner){this(context,accessibilityOwner,false);}
        ProgressView(Context context,boolean accessibilityOwner,boolean lockOnly){super(context);
            this.accessibilityOwner=accessibilityOwner;
            this.lockOnly=lockOnly;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void refresh() {
            config=StatusConfig.read(getContext());Map<String,String> next=read(getContext());
            handler.removeCallbacks(tick);
            state=next;
            boolean immersiveHidden=statusBarHost!=null
                    && StatusConfig.bool(config,"progress_hide_fullscreen")
                    && !systemStatusBarVisible;
            if(eligible(next)){
                if(wasImmersiveHidden){
                    animate().cancel();setVisibility(VISIBLE);setAlpha(1f);
                }else if(getVisibility()!=VISIBLE){
                    animate().cancel();setAlpha(0f);setVisibility(VISIBLE);
                    animate().alpha(1f).setDuration(220).start();
                }else if(getAlpha()<1f){
                    animate().cancel();animate().alpha(1f).setDuration(220).start();
                }
                invalidate();handler.postDelayed(tick,1000);
            }else if(immersiveHidden){
                animate().cancel();setAlpha(0f);setVisibility(INVISIBLE);
            }else if(getVisibility()==VISIBLE){
                animate().cancel();animate().alpha(0f).setDuration(420).withEndAction(()->{
                    if(!eligible(state))setVisibility(INVISIBLE);
                }).start();
            }
            wasImmersiveHidden=immersiveHidden;
            // An immersive app can hide the bar without changing notification
            // state. Keep observing until the bar becomes visible again.
            if(statusBarHost!=null && StatusConfig.bool(config,"progress_hide_fullscreen")
                    && next.containsKey("kind")
                    && number(next,"expires",0)>SystemClock.elapsedRealtime()
                    && !eligible(next))handler.postDelayed(tick,1000);
        }
        void stop(){handler.removeCallbacks(tick);animate().cancel();}
        private boolean eligible(){return eligible(state);}
        private boolean eligible(Map<String,String> candidate) {
            if(!StatusConfig.bool(config,"progress_enabled")
                    || "off".equals(style())
                    || !candidate.containsKey("kind"))return false;
            KeyguardManager keyguard=(KeyguardManager)getContext().getSystemService(Context.KEYGUARD_SERVICE);
            boolean locked=keyguard!=null && keyguard.isKeyguardLocked();
            if(lockOnly && !locked)return false;
            // Prefer SystemUI, then the ordinary app overlay. Accessibility is
            // reserved for the lock screen or as a fallback when neither exists.
            if(accessibilityOwner && (RuleStore.isSystemUiActive(getContext())
                    || !locked && android.provider.Settings.canDrawOverlays(getContext())))return false;
            if(!locked && StatusConfig.bool(config,"progress_hide_fullscreen")){
                View bar=statusBarHost;
                if(bar!=null){
                    if(!systemStatusBarVisible || !bar.isAttachedToWindow() || !bar.isShown()
                            || bar.getWindowVisibility()!=VISIBLE || bar.getAlpha()<=0.01f)
                        return false;
                }else if(getRootWindowInsets()!=null
                        && !getRootWindowInsets().isVisible(
                                android.view.WindowInsets.Type.statusBars()))return false;
            }
            if(locked
                    && !StatusConfig.bool(config,"progress_lockscreen"))return false;
            long expiry=number(candidate,"expires",0);
            return expiry>SystemClock.elapsedRealtime();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if(state.isEmpty())return;
            long max=number(state,"max",0);
            if(max<=0)return;
            float position=number(state,"position",0);
            String kind=state.get("kind");
            if("media".equals(kind)||"timer".equals(kind))
                position+=Math.max(0,SystemClock.elapsedRealtime()-number(state,"updated",0))
                        *decimal(state,"speed",0);
            float fraction=Math.max(0f,Math.min(1f,position/max));
            int color=color();
            String style=style();
            int track=StatusConfig.bool(config,"progress_black_track")?Color.BLACK:Color.TRANSPARENT;
            if("circular".equals(style))drawCircle(canvas,fraction,color,track);
            else drawLine(canvas,fraction,color,track);
        }
        private boolean landscape() {
            return getResources().getConfiguration().orientation
                    ==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        }
        private String style() {
            return config.getOrDefault(landscape()?"progress_style_landscape":"progress_style_portrait",
                    config.getOrDefault("progress_style","linear"));
        }
        private int setting(String key,int def,int low,int high) {
            return StatusConfig.number(config,key,def,low,high);
        }
        private int color() {
            String pkg=state.getOrDefault("package","");
            String override=config.get("progress_color_"+pkg);
            String mode=override==null||"default".equals(override)
                    ?config.getOrDefault("progress_color_mode","dynamic"):override;
            if("notification".equals(mode)) {
                int color=(int)number(state,"color",0);
                if(color!=0)return color;
                color=(int)number(state,"icon_color",0);
                if(color!=0)return color;
            }
            if("app_icon".equals(mode)) {
                int color=(int)number(state,"icon_color",0);
                if(color!=0)return color;
            }
            if("custom".equals(mode))try {
                return Color.parseColor(config.getOrDefault("progress_custom_color_"+pkg,
                        config.getOrDefault("progress_custom_color","#6750A4")));
            }catch(Exception ignored){ }
            try{return getContext().getColor(android.R.color.system_accent1_500);}
            catch(Exception ignored){return 0xff6750a4;}
        }
        private int dp(int value){return (int)(value*getResources().getDisplayMetrics().density+.5f);}
        private void drawLine(Canvas canvas,float fraction,int color,int track) {
            float thick=dp(setting("progress_linear_thickness",3,1,40));
            float offsetDp=decimal(config,"progress_linear_offset",0f);
            if(!Float.isFinite(offsetDp))offsetDp=0f;
            float offset=Math.max(-100f,Math.min(100f,offsetDp))
                    *getResources().getDisplayMetrics().density;
            boolean top="top".equals(config.getOrDefault("progress_linear_position","top"));
            float y=(top?0:barHeight-thick)+offset;
            float radius=Boolean.parseBoolean(config.getOrDefault("progress_rounded","true"))?thick/2:0;
            if(track!=Color.TRANSPARENT) {
                paint.setColor(track);canvas.drawRoundRect(new RectF(0,y,getWidth(),y+thick),radius,radius,paint);
            }
            paint.setColor(color);
            canvas.drawRoundRect(new RectF(0,y,getWidth()*fraction,y+thick),radius,radius,paint);
        }
        private void drawCircle(Canvas canvas,float fraction,int color,int track) {
            float size=dp(setting("progress_circle_size",24,8,90));
            float thick=dp(setting("progress_circle_thickness",3,1,30));
            float horizontal=decimal(config,"progress_circle_x",0f);
            if(!Float.isFinite(horizontal))horizontal=0f;
            float x=getWidth()/2f+Math.max(-100f,Math.min(100f,horizontal))
                    *getResources().getDisplayMetrics().density;
            float vertical=decimal(config,"progress_circle_y",0f);
            if(!Float.isFinite(vertical))vertical=0f;
            vertical=Math.max(-100f,Math.min(100f,vertical));
            // Keep the punch-hole center at its native position when the user
            // changes the double status bar height. Only the linear style follows it.
            float y=dp(32)/2f-dp(3)+0.6f*getResources().getDisplayMetrics().density
                    +vertical*getResources().getDisplayMetrics().density;
            float radius=size/2f;
            RectF ring=new RectF(x-radius+thick/2,y-radius+thick/2,
                    x+radius-thick/2,y+radius-thick/2);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(thick);
            paint.setStrokeCap(Boolean.parseBoolean(config.getOrDefault("progress_rounded","true"))
                    ?Paint.Cap.ROUND:Paint.Cap.BUTT);
            if(track!=Color.TRANSPARENT){paint.setColor(track);canvas.drawArc(ring,-90,360,false,paint);}
            paint.setColor(color);canvas.drawArc(ring,-90,360*fraction,false,paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
