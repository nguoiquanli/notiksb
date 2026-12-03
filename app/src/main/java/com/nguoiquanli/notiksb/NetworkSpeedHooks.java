package com.nguoiquanli.notiksb;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.TrafficStats;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Samples Android's traffic counters and draws outside the rearranged system icon rows. */
final class NetworkSpeedHooks {
    private static final String TAG="NotikSB/network";
    private static volatile boolean shadeExpanded;
    static boolean isShadeExpanded(){return shadeExpanded;}
    private static final WeakHashMap<View,SpeedView> visibleSpeedViews=new WeakHashMap<>();
    static float visualCenterOnScreen(View bar){
        SpeedView speed=visibleSpeedViews.get(bar);
        if(speed!=null && speed.getHeight()>0)return speed.visualCenterOnScreen();
        int[] location=new int[2];bar.getLocationOnScreen(location);
        return location[1]+bar.getHeight()/2f;
    }
    private final WeakHashMap<View,SpeedView> installed=new WeakHashMap<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final XposedModule module;
    private boolean shadeOpen;
    private boolean panelExpanded,qsExpanded,stateExpanded,windowExpanded;
    NetworkSpeedHooks(XposedModule module){this.module=module;}
    void install(ClassLoader loader){
        try {
            Class<?> shade=Class.forName("com.android.systemui.shade.ShadeExpansionStateManager",false,loader);
            boolean panel=false;
            for(Method method:shade.getDeclaredMethods())if(method.getName().equals("onPanelExpansionChanged")
                    && method.getParameterTypes().length>=2
                    && method.getParameterTypes()[0]==float.class
                    && method.getParameterTypes()[1]==boolean.class){
                panel=true;
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    Object fraction=chain.getArg(0),expanded=chain.getArg(1);
                    if(fraction instanceof Float && expanded instanceof Boolean)
                        main.post(()->{panelExpanded=(Boolean)expanded && (Float)fraction>0.01f;updateShade();});
                    return result;
                });break;
            }
            for(Method method:shade.getDeclaredMethods())
                if(method.getName().equals("onQsExpansionChanged")
                        && method.getParameterTypes().length==1){
                    module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                        Object result=chain.proceed();Object value=chain.getArg(0);
                        if(value instanceof Boolean)main.post(()->{qsExpanded=(Boolean)value;updateShade();});
                        return result;
                    });break;
                }
            // Samsung variants often dispatch state changes but omit the AOSP
            // expansion callback. CLOSED=0, OPENING=1, OPEN=2.
            for(Method method:shade.getDeclaredMethods())if(method.getName().equals("updateState")
                    && method.getParameterTypes().length==1
                    && method.getParameterTypes()[0]==int.class){
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();Object state=chain.getArg(0);
                    if(state instanceof Integer)main.post(()->{stateExpanded=(Integer)state!=0;updateShade();});
                    return result;
                });break;
            }
        }catch(Throwable error){Log.w(TAG,"Shade expansion hook unavailable",error);}
        for(String name:new String[]{"com.android.systemui.statusbar.phone.NotificationShadeWindowControllerImpl",
                "com.android.systemui.shade.NotificationShadeWindowControllerImpl"})try {
            Class<?> controller=Class.forName(name,false,loader);
            Method expanded=controller.getDeclaredMethod("setPanelExpanded",boolean.class);
            module.hook(expanded).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();Object value=chain.getArg(0);
                if(value instanceof Boolean)main.post(()->{windowExpanded=(Boolean)value;updateShade();});
                return result;
            });
            break;
        } catch(Throwable ignored) { }
        try {
            Class<?> type=Class.forName("com.android.systemui.statusbar.phone.PhoneStatusBarView",false,loader);
            Method attach=type.getDeclaredMethod("onAttachedToWindow");
            module.hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();View bar=(View)chain.getThisObject();
                main.post(()->initialize(bar));return result;
            });
        }catch(Throwable error){Log.w(TAG,"Network speed hook unavailable",error);}
    }
    private void setShade(boolean opened){
        if(shadeOpen==opened)return;shadeOpen=opened;
        shadeExpanded=opened;
        for(SpeedView speed:new java.util.ArrayList<>(installed.values()))speed.setShadeHidden(opened);
    }
    private void updateShade(){setShade(panelExpanded||qsExpanded||stateExpanded||windowExpanded);}
    private void initialize(View bar){
        if(!(bar instanceof ViewGroup)||!bar.isAttachedToWindow()||installed.containsKey(bar))return;
        SpeedView speed=new SpeedView(bar);installed.put(bar,speed);
        visibleSpeedViews.put(bar,speed);speed.setShadeHidden(shadeOpen);
        ((ViewGroup)bar).getOverlay().add(speed);
        Runnable resize=()->{speed.layout(0,0,bar.getWidth(),bar.getHeight());speed.invalidate();};
        bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob)->resize.run());resize.run();
        bar.getViewTreeObserver().addOnPreDrawListener(()->{
            if(bar.isAttachedToWindow())speed.syncAppearance();return true;
        });
        ContentObserver observer=new ContentObserver(main){
            @Override public void onChange(boolean selfChange){speed.reload();}
        };
        bar.getContext().getContentResolver().registerContentObserver(RuleStore.CONFIG_URI,false,observer);
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){speed.reload();}
            public void onViewDetachedFromWindow(View v){
                speed.stop();bar.getContext().getContentResolver().unregisterContentObserver(observer);
                ((ViewGroup)bar).getOverlay().remove(speed);installed.remove(bar);
                visibleSpeedViews.remove(bar);
            }
        });speed.reload();
    }
    private static final class SpeedView extends View {
        private final View bar;
        private final Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Handler main=new Handler(Looper.getMainLooper());
        private Map<String,String> config=new HashMap<>();
        private boolean shadeHidden,shownRequested;private int lastColor=Color.WHITE;
        private long lastAt,rx,tx;private double down,up;
        private final Runnable update=new Runnable(){public void run(){sample();invalidate();schedule();}};
        SpeedView(View bar){super(bar.getContext());this.bar=bar;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setVisibility(INVISIBLE);setAlpha(0f);}
        void setShadeHidden(boolean hidden){shadeHidden=hidden;reload();}
        void syncAppearance(){TextView clock=clock(bar);int now=clock==null?Color.WHITE:clock.getCurrentTextColor();
            if(now!=lastColor){lastColor=now;invalidate();}
            boolean visible=StatusConfig.bool(config,"network_enabled") && !shadeHidden
                    && bar.isShown() && bar.getAlpha()>0.01f && nativeStatusVisible();
            if(shownRequested!=visible){show(visible);
                main.removeCallbacks(update);if(visible){lastAt=0;sample();schedule();}}
            if(visible && shownRequested){
                View icons=iconOwner(bar);
                float nativeAlpha=bar.getAlpha();
                for(View current=icons;current!=null && current!=bar;
                        current=current.getParent() instanceof View?(View)current.getParent():null)
                    nativeAlpha*=current.getAlpha();
                if(Math.abs(getAlpha()-nativeAlpha)>0.03f){animate().cancel();setAlpha(nativeAlpha);}
            }
        }
        void reload(){config=StatusConfig.read(getContext());
            main.removeCallbacks(update);lastAt=0;
            boolean visible=StatusConfig.bool(config,"network_enabled") && !shadeHidden
                    && bar.isShown() && bar.getAlpha()>0.01f && nativeStatusVisible();
            show(visible);
            if(visible){sample();invalidate();schedule();}
        }
        private void show(boolean visible){
            if(shownRequested==visible)return;
            shownRequested=visible;animate().cancel();
            if(visible){setVisibility(VISIBLE);animate().alpha(1f).setDuration(100).start();}
            else animate().alpha(0f).setDuration(65).withEndAction(()->{
                if(!shownRequested)setVisibility(INVISIBLE);
            }).start();
        }
        void stop(){main.removeCallbacks(update);}
        private boolean nativeStatusVisible(){
            TextView nativeClock=clock(bar);
            View nativeIcons=iconOwner(bar);
            // Samsung may hide native children while keeping PhoneStatusBarView visible.
            return nativeIcons!=null?nativeVisible(nativeIcons)
                    :nativeClock==null || nativeVisible(nativeClock);
        }
        private boolean nativeVisible(View view){
            for(View current=view;current!=null && current!=bar;
                    current=current.getParent() instanceof View?(View)current.getParent():null)
                if(current.getVisibility()!=VISIBLE || current.getAlpha()<=0.01f)return false;
            return true;
        }
        private void schedule(){if(!shownRequested)return;
            int interval=StatusConfig.number(config,"network_interval",1000,250,5000);
            PowerManager power=(PowerManager)getContext().getSystemService(Context.POWER_SERVICE);
            if(power!=null && !power.isInteractive())interval=Math.max(interval,5000);
            main.postDelayed(update,interval);
        }
        private void sample(){long now=SystemClock.elapsedRealtime();long currentRx=TrafficStats.getTotalRxBytes();
            long currentTx=TrafficStats.getTotalTxBytes();
            if(lastAt>0 && now>lastAt && currentRx>=rx && currentTx>=tx){
                down=(currentRx-rx)*1000.0/(now-lastAt);up=(currentTx-tx)*1000.0/(now-lastAt);
            }else {down=0;up=0;}
            lastAt=now;rx=currentRx;tx=currentTx;
        }
        private int dp(float size){return Math.round(size*getResources().getDisplayMetrics().density);}
        float visualCenterOnScreen(){
            int[] location=new int[2];getLocationOnScreen(location);
            float size=StatusConfig.number(config,"network_size",10,0,24);
            text.setTextSize(dp(size==0?10:size));
            text.setTypeface(Boolean.parseBoolean(config.getOrDefault("network_bold","false"))
                    ?android.graphics.Typeface.DEFAULT_BOLD:android.graphics.Typeface.DEFAULT);
            android.graphics.Rect ink=new android.graphics.Rect();
            String sample="0.00KB/s";
            text.getTextBounds(sample,0,sample.length(),ink);
            return location[1]+getHeight()/2f-(text.ascent()+text.descent())/2f
                    +(ink.top+ink.bottom)/2f;
        }
        private String value(double bytes){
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
        private View iconOwner(View node){String type=node.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
            String id="";try{id=node.getResources().getResourceEntryName(node.getId()).toLowerCase(java.util.Locale.ROOT);}
            catch(Exception ignored) { }
            if(node instanceof ViewGroup && (id.contains("status_icons")||id.contains("statusicons")
                    ||id.contains("system_icons")||type.contains("statusiconcontainer")))return node;
            if(node instanceof ViewGroup)for(int i=0;i<((ViewGroup)node).getChildCount();i++){
                View found=iconOwner(((ViewGroup)node).getChildAt(i));if(found!=null)return found;
            }return null;
        }
        private TextView clock(View node){
            if(node instanceof TextView && node.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("clock"))return (TextView)node;
            if(node instanceof ViewGroup)for(int i=0;i<((ViewGroup)node).getChildCount();i++){
                TextView found=clock(((ViewGroup)node).getChildAt(i));if(found!=null)return found;
            }return null;
        }
        private float leftEdge(View node){
            if(node.getVisibility()!=VISIBLE || node.getWidth()==0)return Float.MAX_VALUE;
            if(node instanceof ViewGroup && ((ViewGroup)node).getChildCount()>0){
                float min=Float.MAX_VALUE;for(int i=0;i<((ViewGroup)node).getChildCount();i++)
                    min=Math.min(min,leftEdge(((ViewGroup)node).getChildAt(i)));
                if(min!=Float.MAX_VALUE)return min;
            }
            int[] a=new int[2],b=new int[2];node.getLocationOnScreen(a);bar.getLocationOnScreen(b);
            return a[0]-b[0];
        }
        private float directionWidth(String marker,String speed,boolean arrows){
            float width=text.measureText(speed);if(!arrows)return width;
            float previous=text.getTextSize();
            int markerSize=StatusConfig.number(config,"network_marker_size",0,0,32);
            if(markerSize>0)text.setTextSize(dp(markerSize));
            float extra=text.measureText(marker)+dp(StatusConfig.number(config,"network_marker_gap",2,0,24));
            text.setTextSize(previous);return width+extra;
        }
        private void drawDirection(Canvas canvas,String marker,String speed,float right,float y,boolean arrows){
            if(!arrows){canvas.drawText(speed,right-text.measureText(speed),y,text);return;}
            float previous=text.getTextSize();
            int markerSize=StatusConfig.number(config,"network_marker_size",0,0,32);
            if(markerSize>0)text.setTextSize(dp(markerSize));
            float markerWidth=text.measureText(marker);
            canvas.drawText(marker,right-markerWidth,y,text);
            text.setTextSize(previous);
            float speedRight=right-markerWidth
                    -dp(StatusConfig.number(config,"network_marker_gap",2,0,24));
            canvas.drawText(speed,speedRight-text.measureText(speed),y,text);
        }
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);
            if(getVisibility()!=VISIBLE)return;
            TextView clock=clock(bar);text.setColor(clock==null?Color.WHITE:clock.getCurrentTextColor());
            View icons=bar instanceof ViewGroup?iconOwner(bar):null;
            float anchor=icons==null?getWidth()-dp(72):leftEdge(icons);
            if(anchor==Float.MAX_VALUE)anchor=getWidth()-dp(72);
            float padding=StatusConfig.number(config,"network_padding",8,-8,32);
            anchor=Math.max(dp(72),anchor-dp(padding));
            float size=StatusConfig.number(config,"network_size",10,0,24);
            text.setTextSize(dp(size==0?10:size));text.setTypeface(
                    Boolean.parseBoolean(config.getOrDefault("network_bold","false"))
                            ?android.graphics.Typeface.DEFAULT_BOLD:android.graphics.Typeface.DEFAULT);
            String[] symbols={"↑","↓"};String marker=config.getOrDefault("network_marker","arrow");
            if("triangle".equals(marker))symbols=new String[]{"▲","▼"};
            if("outline".equals(marker))symbols=new String[]{"△","▽"};
            if("outline_arrow".equals(marker))symbols=new String[]{"⇧","⇩"};
            if("dashed".equals(marker))symbols=new String[]{"⇡","⇣"};
            if("chevron".equals(marker))symbols=new String[]{"⌃","⌄"};
            if("both".equals(marker))symbols=new String[]{"↕","↕"};
            if("ascii".equals(marker))symbols=new String[]{"^","v"};
            if("block".equals(marker))symbols=new String[]{"⬆","⬇"};
            boolean arrows=Boolean.parseBoolean(config.getOrDefault("network_arrows","true"));
            String upText=value(up),downText=value(down);
            String layout=config.getOrDefault("network_layout","vertical");
            float center=getHeight()/2f,baseline=(text.ascent()+text.descent())/2f;
            if("horizontal".equals(layout)){
                drawDirection(canvas,symbols[1],downText,anchor,center-baseline,arrows);
                drawDirection(canvas,symbols[0],upText,
                        anchor-directionWidth(symbols[1],downText,arrows)-dp(10),center-baseline,arrows);
            }else if("active".equals(layout)){
                String active=up>=down?upText:downText;
                drawDirection(canvas,up>=down?symbols[0]:symbols[1],active,anchor,center-baseline,arrows);
            }else {
                float spacing=dp(StatusConfig.number(config,"network_line_gap",0,-8,16));
                float line=text.getTextSize()+spacing;
                drawDirection(canvas,symbols[0],upText,anchor,center-line/2-baseline,arrows);
                drawDirection(canvas,symbols[1],downText,anchor,center+line/2-baseline,arrows);
            }
        }
    }
}

