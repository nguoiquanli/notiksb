package com.nguoiquanli.notiksb;

import android.content.Context;
import android.database.ContentObserver;
import android.net.TrafficStats;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.style.RelativeSizeSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Formats traffic in Samsung's own NetspeedView so SystemUI controls tint and visibility. */
final class NetworkSpeedHooks {
    private static final String TAG="NotikSB/network";
    private final XposedModule module;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final WeakHashMap<View,NativeSpeed> views=new WeakHashMap<>();
    private final WeakHashMap<Object,Boolean> controllers=new WeakHashMap<>();
    private volatile Map<String,String> config=java.util.Collections.emptyMap();
    private volatile boolean disabled;
    private boolean observing;

    NetworkSpeedHooks(XposedModule module){this.module=module;}

    void install(ClassLoader loader){
        try {
            Class<?> app=Class.forName("com.android.systemui.SystemUIApplication",false,loader);
            Method ready=app.getDeclaredMethod("onCreate");
            module.hook(ready).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{Object result=chain.proceed();Context context=(Context)chain.getThisObject();
                        main.post(()->safe(()->{
                            config=StatusConfig.read(context);
                            if(!observing){
                                observing=true;
                                context.getContentResolver().registerContentObserver(RuleStore.CONFIG_URI,false,
                                        new ContentObserver(main){@Override public void onChange(boolean selfChange){
                                            safe(()->{
                                                boolean old=StatusConfig.bool(config,"network_enabled");
                                                config=StatusConfig.read(context);
                                                if(old!=StatusConfig.bool(config,"network_enabled"))
                                                    for(Object controller:new ArrayList<>(controllers.keySet()))
                                                        refreshController(controller);
                                                for(NativeSpeed active:new ArrayList<>(views.values()))active.reload();
                                            });
                                        }});
                            }
                            for(Object controller:new ArrayList<>(controllers.keySet()))refreshController(controller);
                        }));return result;});
        }catch(Throwable error){Log.w(TAG,"SystemUI ready callback unavailable",error);}
        // SystemUI creates and positions this view only while its own feature flag is enabled.
        try {
            Class<?> rune=Class.forName("com.android.systemui.BasicRune",false,loader);
            Field flag=rune.getDeclaredField("STATUS_REAL_TIME_NETWORK_SPEED");
            flag.setAccessible(true);
            module.hookClassInitializer(rune).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{Object result=chain.proceed();
                        try{flag.setBoolean(null,true);}catch(Throwable error){disabled=true;
                            Log.w(TAG,"Cannot enable native network view",error);}
                        return result;});
        }catch(Throwable error){Log.w(TAG,"Native network feature flag unavailable",error);}
        try {
            Class<?> settings=Class.forName("com.android.systemui.util.SettingsHelper",false,loader);
            Method enabled=settings.getDeclaredMethod("isShowNetworkSpeedInStatusBar");
            module.hook(enabled).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{
                        return !disabled && StatusConfig.bool(config,"network_enabled")?true:chain.proceed();
                    });
        }catch(Throwable error){Log.w(TAG,"Native network setting unavailable",error);}
        try {
            Class<?> view=Class.forName("com.android.systemui.statusbar.policy.NetspeedView",false,loader);
            Method inflate=view.getDeclaredMethod("onFinishInflate");
            module.hook(inflate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{
                        Object result=chain.proceed();
                        View nativeView=(View)chain.getThisObject();
                        main.post(()->safe(()->attach(nativeView)));return result;
                    });
            Method update=view.getDeclaredMethod("update",java.util.Observable.class,Object.class);
            module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{
                        if(disabled || !StatusConfig.bool(config,"network_enabled"))return chain.proceed();
                        View nativeView=(View)chain.getThisObject();
                        main.post(()->safe(()->{NativeSpeed speed=views.get(nativeView);
                            if(speed!=null)speed.render();}));
                        return null;
                    });
        }catch(Throwable error){Log.w(TAG,"NetspeedView unavailable",error);}
        try {
            Class<?> controller=Class.forName("com.android.systemui.statusbar.policy.NetspeedViewController",false,loader);
            Method attached=controller.getDeclaredMethod("onViewAttached");
            module.hook(attached).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{Object result=chain.proceed();Object instance=chain.getThisObject();
                        main.post(()->safe(()->controllers.put(instance,true)));
                        return result;});
            Method detached=controller.getDeclaredMethod("onViewDetached");
            module.hook(detached).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain->{controllers.remove(chain.getThisObject());return chain.proceed();});
        }catch(Throwable error){Log.w(TAG,"NetspeedViewController unavailable",error);}
    }

    private static Field field(Class<?> type,String name)throws NoSuchFieldException{
        for(Class<?> c=type;c!=null;c=c.getSuperclass())try {
            Field f=c.getDeclaredField(name);f.setAccessible(true);return f;
        }catch(NoSuchFieldException ignored){ }
        throw new NoSuchFieldException(name);
    }
    private void safe(Runnable action){
        if(disabled)return;
        try{action.run();}catch(Throwable error){
            disabled=true;Log.e(TAG,"Native network integration disabled after failure",error);
            for(NativeSpeed speed:new ArrayList<>(views.values()))speed.stop();
        }
    }
    private void refreshController(Object controller){
        try {
            Object observer=field(controller.getClass(),"mSettingObserver").get(controller);
            if(observer!=null){Method changed=observer.getClass().getDeclaredMethod("onChanged",android.net.Uri.class);
                changed.setAccessible(true);changed.invoke(observer,(Object)null);}
        }catch(Throwable ignored){ }
    }
    private void attach(View view){
        if(views.containsKey(view))return;
        try {
            TextView content=(TextView)field(view.getClass(),"mContentView").get(view);
            if(content==null)return;
            NativeSpeed speed=new NativeSpeed(view,content);views.put(view,speed);
            view.getViewTreeObserver().addOnPreDrawListener(()->{
                if(view.isAttachedToWindow())safe(speed::alignWithIcons);
                return true;
            });
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                @Override public void onViewAttachedToWindow(View v){safe(speed::reload);}
                @Override public void onViewDetachedFromWindow(View v){safe(speed::stop);}
            });
            config=StatusConfig.read(view.getContext());speed.reload();
        }catch(Throwable error){Log.w(TAG,"Cannot bind native network text",error);}
    }

    private final class NativeSpeed {
        private final View view;
        private final TextView text;
        private final float originalTextPx;
        private final android.graphics.Typeface originalTypeface;
        private final int originalPaddingEnd;
        private String styledFor;
        private long lastAt,rx,tx;
        private double down,up;
        private final Runnable tick=new Runnable(){@Override public void run(){safe(()->{
            if(!view.isAttachedToWindow() || !StatusConfig.bool(config,"network_enabled"))return;
            sample();render();schedule();
        });}};
        NativeSpeed(View view,TextView text){this.view=view;this.text=text;
            originalTextPx=text.getTextSize();originalTypeface=text.getTypeface();
            originalPaddingEnd=text.getPaddingEnd();}
        void alignWithIcons(){
            if(!StatusConfig.bool(config,"network_enabled") || view.getVisibility()!=View.VISIBLE
                    || text.getWidth()==0 || view.getWidth()==0)return;
            View bar=view;
            while(bar!=null && !bar.getClass().getName().contains("PhoneStatusBarView"))
                bar=bar.getParent() instanceof View?(View)bar.getParent():null;
            if(bar==null)return;
            View icons=findIconGroup(bar);
            if(icons==null || icons.getWidth()==0 || icons.getVisibility()!=View.VISIBLE)return;
            int[] iconXY=new int[2],textXY=new int[2];
            icons.getLocationOnScreen(iconXY);text.getLocationOnScreen(textXY);
            int gap=dp(StatusConfig.number(config,"network_padding",8,-8,32));
            float textRight=textXY[0]+text.getWidth()-text.getPaddingEnd();
            float delta=iconXY[0]-gap-textRight;
            // Never move the native view across the camera cutout into the other half.
            int[] barXY=new int[2];bar.getLocationOnScreen(barXY);
            float center=barXY[0]+bar.getWidth()/2f;
            if(textRight<center && iconXY[0]>center)return;
            if(Math.abs(delta)>dp(120))return;
            float target=view.getTranslationX()+delta;
            if(Math.abs(target-view.getTranslationX())>=0.5f){
                for(View parent=view.getParent() instanceof View?(View)view.getParent():null;
                        parent!=null && parent!=bar;
                        parent=parent.getParent() instanceof View?(View)parent.getParent():null)
                    if(parent instanceof ViewGroup){((ViewGroup)parent).setClipChildren(false);
                        ((ViewGroup)parent).setClipToPadding(false);}
                view.setTranslationX(target);
            }
        }
        View findIconGroup(View node){
            if(!(node instanceof ViewGroup))return null;
            for(int i=0;i<((ViewGroup)node).getChildCount();i++){
                View child=((ViewGroup)node).getChildAt(i);
                String id="";
                try{id=child.getResources().getResourceEntryName(child.getId());}
                catch(Throwable ignored){ }
                if(id.equals("statusIcons") || id.equals("statusicons") || id.equals("status_icons")
                        || id.equals("system_icons"))return child;
                View nested=findIconGroup(child);if(nested!=null)return nested;
            }
            return null;
        }
        void stop(){main.removeCallbacks(tick);}
        void reload(){stop();lastAt=0;styledFor=null;
            if(StatusConfig.bool(config,"network_enabled") && view.isAttachedToWindow()){
                sample();render();schedule();
            }
        }
        void schedule(){int interval=StatusConfig.number(config,"network_interval",1000,250,5000);
            main.postDelayed(tick,interval);
        }
        void sample(){long now=SystemClock.elapsedRealtime();long a=TrafficStats.getTotalRxBytes();
            long b=TrafficStats.getTotalTxBytes();
            if(lastAt>0 && now>lastAt && a>=rx && b>=tx){
                down=(a-rx)*1000.0/(now-lastAt);up=(b-tx)*1000.0/(now-lastAt);
            }else{down=0;up=0;}
            lastAt=now;rx=a;tx=b;
        }
        int dp(int value){return Math.round(value*view.getResources().getDisplayMetrics().density);}
        String value(double bytes){
            String unit=config.getOrDefault("network_unit","bytes_1024");
            boolean bits=unit.startsWith("bits");int base=unit.endsWith("1024")?1024:1000;
            double amount=Math.max(0,bytes)*(bits?8:1);
            int threshold=StatusConfig.number(config,"network_threshold",0,0,100000);
            if(amount<threshold*base)amount=0;
            String[] suffix=bits?(base==1024?new String[]{"b","Kib","Mib","Gib"}:
                    new String[]{"b","Kb","Mb","Gb"}):new String[]{"B","KB","MB","GB"};
            int index=0;while(amount>=base && index<3){amount/=base;index++;}
            String number=amount>=100?String.format(java.util.Locale.ROOT,"%.0f",amount):
                    amount>=10?String.format(java.util.Locale.ROOT,"%.1f",amount):
                    String.format(java.util.Locale.ROOT,"%.2f",amount);
            return number+suffix[index]+(Boolean.parseBoolean(config.getOrDefault("network_per_second","true"))?"/s":"");
        }
        CharSequence direction(String marker,String speed){
            if(!Boolean.parseBoolean(config.getOrDefault("network_arrows","true")))return speed;
            int gap=StatusConfig.number(config,"network_marker_gap",2,0,24);
            SpannableStringBuilder result=new SpannableStringBuilder(speed).append(" ".repeat(Math.max(1,gap/2+1)));
            int start=result.length();result.append(marker);
            int markerSize=StatusConfig.number(config,"network_marker_size",0,0,32);
            int size=StatusConfig.number(config,"network_size",10,0,24);
            if(markerSize>0)result.setSpan(new RelativeSizeSpan(markerSize/(float)(size==0?10:size)),
                    start,result.length(),0);
            return result;
        }
        void render(){if(!StatusConfig.bool(config,"network_enabled"))return;
            String[] symbols={"↑","↓"};String marker=config.getOrDefault("network_marker","arrow");
            if("triangle".equals(marker))symbols=new String[]{"▲","▼"};
            if("outline".equals(marker))symbols=new String[]{"△","▽"};
            if("outline_arrow".equals(marker))symbols=new String[]{"⇧","⇩"};
            if("dashed".equals(marker))symbols=new String[]{"⇡","⇣"};
            if("chevron".equals(marker))symbols=new String[]{"⌃","⌄"};
            if("both".equals(marker))symbols=new String[]{"↕","↕"};
            if("ascii".equals(marker))symbols=new String[]{"^","v"};
            if("block".equals(marker))symbols=new String[]{"⬆","⬇"};
            String layout=config.getOrDefault("network_layout","vertical");
            SpannableStringBuilder content=new SpannableStringBuilder();
            if("active".equals(layout))content.append(direction(up>=down?symbols[0]:symbols[1],value(Math.max(up,down))));
            else if("horizontal".equals(layout)){
                content.append(direction(symbols[0],value(up))).append("  ")
                        .append(direction(symbols[1],value(down)));
            }else{
                content.append(direction(symbols[0],value(up))).append('\n')
                        .append(direction(symbols[1],value(down)));
            }
            String style=config.get("network_size")+":"+config.get("network_bold")+":"
                    +config.get("network_line_gap")+":"
                    +config.get("network_marker_size");
            boolean changedStyle=!style.equals(styledFor);
            if(changedStyle){
                styledFor=style;
                int size=StatusConfig.number(config,"network_size",10,0,24);
                text.setTextSize(size==0?android.util.TypedValue.COMPLEX_UNIT_PX:
                        android.util.TypedValue.COMPLEX_UNIT_SP,size==0?originalTextPx:size);
                text.setTypeface(Boolean.parseBoolean(config.getOrDefault("network_bold","false"))
                        ?android.graphics.Typeface.DEFAULT_BOLD:originalTypeface);
                text.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                text.setLineSpacing(dp(StatusConfig.number(config,"network_line_gap",0,-8,16)),1f);
                if(text.getPaddingEnd()!=originalPaddingEnd)
                    text.setPaddingRelative(text.getPaddingStart(),text.getPaddingTop(),
                            originalPaddingEnd,text.getPaddingBottom());
            }
            if(changedStyle || !android.text.TextUtils.equals(text.getText(),content)){
                text.setText(content);
                try{field(view.getClass(),"mContentUpdated").setBoolean(view,true);}catch(Throwable ignored){ }
            }
        }
    }
}
