package com.nguoiquanli.notiksb;

import android.content.Context;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Installs on the existing status bar; missing OEM views leave the original layout intact. */
final class StatusBarHooks {
    private static final String TAG = "NotikSB/status";
    private final XposedModule module;
    private final WeakHashMap<View, Gesture> gestures = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> layouts = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> leftLayouts = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> rightLayouts = new WeakHashMap<>();
    private final WeakHashMap<View, View[]> rightOwners = new WeakHashMap<>();
    private final WeakHashMap<View, Long> nextLeftAttempt = new WeakHashMap<>();
    private final WeakHashMap<View, Long> nextRightAttempt = new WeakHashMap<>();
    private final WeakHashMap<View, View[]> nativeLeftOwners = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> nativeWidths = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> nativeCounts = new WeakHashMap<>();
    private final WeakHashMap<View,Boolean> adjustedMediaIcons = new WeakHashMap<>();
    private final WeakHashMap<View,ViewGroup> ongoingChipHosts = new WeakHashMap<>();
    private final WeakHashMap<TextView,android.graphics.Typeface> clockFaces = new WeakHashMap<>();
    private final WeakHashMap<View,SamsungBatteryArtwork> batteryArtworks = new WeakHashMap<>();
    private final WeakHashMap<View,Boolean> scaledIndicators = new WeakHashMap<>();
    private final WeakHashMap<View,Boolean> batteryCleanupRegistered = new WeakHashMap<>();
    private final ThreadLocal<Boolean> writingClock = ThreadLocal.withInitial(() -> false);
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Map<String,String> config = java.util.Collections.emptyMap();
    private boolean observing;
    private long lastTap;
    private long lastTapDown;
    StatusBarHooks(XposedModule module) { this.module = module; }

    void install(ClassLoader loader) {
        hookGardenPadding(loader);
        hookNativeIconLimit(loader);
        try {
            Class<?> bar = Class.forName("com.android.systemui.statusbar.phone.PhoneStatusBarView", false, loader);
            Method attach = bar.getDeclaredMethod("onAttachedToWindow");
            module.hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                main.post(() -> initialize(view));
                return result;
            });
        } catch (ReflectiveOperationException error) { Log.w(TAG, "No PhoneStatusBarView attach hook", error); }
        try {
            Class<?> bar = Class.forName("com.android.systemui.statusbar.phone.PhoneStatusBarView", false, loader);
            Method touch = bar.getDeclaredMethod("onTouchEvent", MotionEvent.class);
            module.hook(touch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                MotionEvent event = (MotionEvent) chain.getArg(0);
                if(doubleTap(view,event))return true;
                if (StatusConfig.bool(config, StatusConfig.BRIGHTNESS))gesture(view).touch(event);
                return chain.proceed();
            });
        } catch (ReflectiveOperationException error) { Log.w(TAG, "No status bar touch hook", error); }
        // A missing OEM shade window must not disable the status bar's own touch hook.
        try {
                Class<?> shade = Class.forName("com.android.systemui.shade.NotificationShadeWindowView", false, loader);
                Method dispatch = shade.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
                module.hook(dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    View view = (View) chain.getThisObject();
                    MotionEvent event = (MotionEvent) chain.getArg(0);
                    int barHeight = view.getResources().getIdentifier("status_bar_height", "dimen", "android");
                    int height = barHeight == 0 ? (int)(32 * view.getResources().getDisplayMetrics().density) : view.getResources().getDimensionPixelSize(barHeight);
                    if(event.getY()<=height && doubleTap(view,event))return true;
                    if (StatusConfig.bool(config, StatusConfig.BRIGHTNESS))gesture(view).touch(event, height);
                    return chain.proceed();
                });
        } catch (ReflectiveOperationException ignored) { }
    }
    private boolean doubleTap(View view,MotionEvent event) {
        if(!StatusConfig.bool(config,"gesture_double_tap")
                || event.getActionMasked()!=MotionEvent.ACTION_DOWN)return false;
        if(lastTapDown==event.getDownTime())return false;
        lastTapDown=event.getDownTime();
        long now=android.os.SystemClock.uptimeMillis();
        boolean second=now-lastTap>=40 && now-lastTap<=300;
        lastTap=second?0:now;
        if(!second)return false;
        try {
            android.os.PowerManager power=(android.os.PowerManager)view.getContext()
                    .getSystemService(Context.POWER_SERVICE);
            Method sleep=android.os.PowerManager.class.getMethod("goToSleep",long.class);
            sleep.invoke(power,now);
            return true;
        } catch(Throwable error){Log.w(TAG,"Double tap sleep unavailable",error);return false;}
    }
    private void hookGardenPadding(ClassLoader loader) {
        String[] algorithms={"IndicatorGardenAlgorithmCenterCutout",
                "IndicatorGardenAlgorithmNoCutout","IndicatorGardenAlgorithmSidelingCenterCutout"};
        for(String algorithm:algorithms) {
            try {
                Class<?> cls=Class.forName("com.android.systemui.statusbar.phone."+algorithm,false,loader);
                for(String side:new String[]{"Left","Right"}) {
                    Method method=cls.getDeclaredMethod("calculate"+side+"Padding");
                    String key=side.equals("Left")?StatusConfig.LEFT_PADDING:StatusConfig.RIGHT_PADDING;
                    module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                        Object original=chain.proceed();
                        if(config.isEmpty()) {
                            try {
                                Class<?> thread=Class.forName("android.app.ActivityThread");
                                Object app=thread.getDeclaredMethod("currentApplication").invoke(null);
                                if(app instanceof Context)refresh((Context)app);
                            } catch(Throwable ignored) { }
                        }
                        if(!config.containsKey(key))return original;
                        int value=StatusConfig.number(config,key,20,0,64);
                        try {
                            java.lang.reflect.Field properties=field(chain.getThisObject().getClass(),"inputProperties");
                            Object input=properties.get(chain.getThisObject());
                            java.lang.reflect.Field density=field(input.getClass(),"density");
                            return Math.round(value*density.getFloat(input));
                        } catch(Throwable ignored) {return original;}
                    });
                }
            } catch(ReflectiveOperationException ignored) { }
        }
    }
    private static java.lang.reflect.Field field(Class<?> type,String name) throws NoSuchFieldException {
        for(Class<?> c=type;c!=null;c=c.getSuperclass()) {
            try {java.lang.reflect.Field f=c.getDeclaredField(name);f.setAccessible(true);return f;}
            catch(NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }
    private void initialize(View bar) {
        if (!bar.isAttachedToWindow()) return;
        refresh(bar.getContext());
        if (!observing) {
            observing = true;
            bar.getContext().getContentResolver().registerContentObserver(RuleStore.CONFIG_URI, false,
                    new ContentObserver(main) { @Override public void onChange(boolean selfChange) {
                        refresh(bar.getContext());
                    } });
        }
        if (layouts.put(bar, true) != null) return;
        int requested=StatusConfig.number(config,StatusConfig.HEIGHT,35,24,72);
        if(StatusConfig.bool(config,StatusConfig.LEFT)||StatusConfig.bool(config,StatusConfig.RIGHT))
            bar.setMinimumHeight(dp(bar.getContext(),requested));
        android.view.ViewTreeObserver.OnPreDrawListener ready=new android.view.ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                if(!bar.isAttachedToWindow())return true;
                for(java.util.Map.Entry<View,View[]> entry:
                        new java.util.ArrayList<>(nativeLeftOwners.entrySet())) {
                    View[] owner=entry.getValue();
                    View icon=entry.getKey();
                    if(icon!=null && owner[0]==bar && (!icon.isAttachedToWindow()
                            || !owner[1].isAttachedToWindow())){
                        nativeLeftOwners.remove(icon);
                        leftLayouts.remove(bar);
                    }
                }
                View[] right=rightOwners.get(bar);
                if(right!=null && (!right[0].isAttachedToWindow()
                        || !right[1].isAttachedToWindow())){
                    rightOwners.remove(bar);rightLayouts.remove(bar);
                }
                long now=android.os.SystemClock.uptimeMillis();
                if(StatusConfig.bool(config,StatusConfig.LEFT) && !leftLayouts.containsKey(bar)
                        && now>=nextLeftAttempt.getOrDefault(bar,0L)){
                    nextLeftAttempt.put(bar,now+250);
                    retryLeft(bar);
                }
                if(StatusConfig.bool(config,StatusConfig.RIGHT) && !rightLayouts.containsKey(bar)
                        && now>=nextRightAttempt.getOrDefault(bar,0L)){
                    nextRightAttempt.put(bar,now+250);
                    if(layoutRight(bar))rightLayouts.put(bar,true);
                }
                return true;
            }
        };
        bar.getViewTreeObserver().addOnPreDrawListener(ready);
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View view){}
            @Override public void onViewDetachedFromWindow(View view){
                if(bar.getViewTreeObserver().isAlive())
                    bar.getViewTreeObserver().removeOnPreDrawListener(ready);
                layouts.remove(bar);leftLayouts.remove(bar);rightLayouts.remove(bar);
                rightOwners.remove(bar);
                nextLeftAttempt.remove(bar);nextRightAttempt.remove(bar);
                for(java.util.Map.Entry<View,View[]> entry:
                        new java.util.ArrayList<>(nativeLeftOwners.entrySet()))
                    if(entry.getValue()[0]==bar){
                        nativeLeftOwners.remove(entry.getKey());
                    }
                ongoingChipHosts.remove(bar);
            }
        });
        if (StatusConfig.bool(config, StatusConfig.LEFT)) retryLeft(bar);
        if (StatusConfig.bool(config, StatusConfig.RIGHT) && layoutRight(bar))rightLayouts.put(bar,true);
    }
    private void retryLeft(View bar) {
        if(!bar.isAttachedToWindow() || leftLayouts.containsKey(bar))return;
        if(bar.getWidth()>0 && bar.getHeight()>0 && layoutLeft(bar))leftLayouts.put(bar,true);
    }
    private void refresh(Context context) {
        config = StatusConfig.read(context);
        main.post(()->{
            nativeWidths.clear();nativeCounts.clear();
            nextLeftAttempt.clear();nextRightAttempt.clear();
            for(View view:new java.util.ArrayList<>(layouts.keySet()))
                if(view.isAttachedToWindow()){
                    if(StatusConfig.bool(config,StatusConfig.LEFT)||StatusConfig.bool(config,StatusConfig.RIGHT))
                        view.setMinimumHeight(dp(view.getContext(),StatusConfig.number(config,StatusConfig.HEIGHT,35,24,72)));
                    view.requestLayout();
                    if(StatusConfig.bool(config,StatusConfig.LEFT))retryLeft(view);
                    if(StatusConfig.bool(config,StatusConfig.RIGHT)
                            && !rightLayouts.containsKey(view) && layoutRight(view))
                        rightLayouts.put(view,true);
                }
            for(View[] owner:new java.util.ArrayList<>(nativeLeftOwners.values())){
                if(owner[1].isAttachedToWindow())renderClock((TextView)owner[1]);
            }
        });
    }
    private Gesture gesture(View view) {
        Gesture g = gestures.get(view);
        if (g == null) { g = new Gesture(view); gestures.put(view,g); }
        return g;
    }
    private static String name(View v) {
        try { return v.getId() == View.NO_ID ? "" : v.getResources().getResourceEntryName(v.getId()).toLowerCase(); }
        catch (Exception ignored) { return ""; }
    }
    private static View find(View v, String... names) {
        String id = name(v), type = v.getClass().getSimpleName().toLowerCase();
        for (String n : names) if (id.contains(n) || type.contains(n)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i=0; i<group.getChildCount();i++) {
                View result = find(group.getChildAt(i), names);
                if (result != null) return result;
            }
        }
        return null;
    }
    private static View findVisible(View v,String... names) {
        if(v.getVisibility()!=View.VISIBLE)return null;
        String id=name(v),type=v.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        for(String n:names)if((id.contains(n)||type.contains(n)) && v.getWidth()>0 && v.isShown())return v;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++) {
            View match=findVisible(((ViewGroup)v).getChildAt(i),names);
            if(match!=null)return match;
        }
        return null;
    }
    private static TextView findClock(View v) {
        return findClock(v,true);
    }
    private static TextView findClock(View v,boolean visibleOnly) {
        String id=name(v), type=v.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        if(v instanceof TextView && (!visibleOnly || v.getVisibility()==View.VISIBLE)
                && (id.contains("clock") || type.contains("clock"))) return (TextView)v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) {
                TextView found=findClock(group.getChildAt(i),visibleOnly); if(found!=null)return found;
            }
        }
        return null;
    }
    private static void detach(View v) { if (v.getParent() instanceof ViewGroup) ((ViewGroup)v.getParent()).removeView(v); }
    private int dp(Context c,int value) { return (int)(value*c.getResources().getDisplayMetrics().density+.5f); }
    private boolean layoutLeft(View bar) {
        final TextView clock=findClock(bar);
        View icons=findVisible(bar,"notificationiconcontainer");
        if(icons==null)icons=findVisible(bar,"notification_icon_area","start_side_notif");
        if(icons==null)icons=find(bar,"notificationiconcontainer");
        if(clock==null || icons==null || icons==clock) {
            if(bar.getWidth()>0)Log.w(TAG,"Left layout: native clock or icons missing");return false;
        }
        final View iconGroup=icons;
        final int offset=dp(bar.getContext(),8+StatusConfig.number(config,StatusConfig.ROW_GAP,0,0,16)/2);
        final int bottomInset=bottomInset(bar);
        final int direction=StatusConfig.bool(config,StatusConfig.LEFT_REVERSE)?-1:1;
        allowOverflow(clock,bar);allowOverflow(iconGroup,bar);
        boolean populated=hasVisibleNotificationIcon(iconGroup);
        float clockTarget=populated
                ?leftRowTranslation(bar,clock,-direction*offset-bottomInset)
                :leftRowTranslation(bar,clock,-bottomInset,clockLineCenter(clock));
        clock.setTranslationY(clockTarget);
        iconGroup.setTranslationY(leftRowTranslation(bar,iconGroup,direction*offset-bottomInset));
        nativeLeftOwners.put(iconGroup,new View[]{bar,clock});
        iconGroup.setAlpha(1f);
        bar.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                if(!bar.isAttachedToWindow() || !clock.isAttachedToWindow()
                        || !iconGroup.isAttachedToWindow()){
                    if(bar.getViewTreeObserver().isAlive())
                        bar.getViewTreeObserver().removeOnPreDrawListener(this);
                    nativeLeftOwners.remove(iconGroup);
                    leftLayouts.remove(bar);
                    return true;
                }
                boolean hasIcons=hasVisibleNotificationIcon(iconGroup);
                float target=hasIcons
                        ?leftRowTranslation(bar,clock,-direction*offset-bottomInset)
                        :leftRowTranslation(bar,clock,-bottomInset,clockLineCenter(clock));
                if(Math.abs(clock.getTranslationY()-target)>0.5f)
                    clock.setTranslationY(target);
                float iconTarget=leftRowTranslation(bar,iconGroup,direction*offset-bottomInset);
                if(Math.abs(iconGroup.getTranslationY()-iconTarget)>0.5f)
                    iconGroup.setTranslationY(iconTarget);
                prepareNativeIconOwner(iconGroup,bar,clock);
                if(iconGroup instanceof ViewGroup && iconGroup.getClass().getName().contains("NotificationIconContainer"))
                    styleNativeIcons((ViewGroup)iconGroup);
                alignOngoingChip(bar);
                return true;
            }
        });
        prepareNativeIconOwner(iconGroup,bar,clock);
        clock.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) { }
            @Override public void afterTextChanged(android.text.Editable editable) {
                if(!writingClock.get())renderClock(clock);
            }
        });
        final CharSequence[] rendered={null};
        clock.getViewTreeObserver().addOnPreDrawListener(()->{
            if(clock.isAttachedToWindow() && (clock.getText()!=rendered[0]
                    || clock.getTypeface()!=null && clock.getTypeface().getWeight()!=400)) {
                renderClock(clock);
                rendered[0]=clock.getText();
            }
            return true;
        });
        Runnable ticker=new Runnable() {
            @Override public void run() {
                if(!clock.isAttachedToWindow())return;
                renderClock(clock);
                main.postDelayed(this,1000);
            }
        };
        clock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {main.post(ticker);}
            @Override public void onViewDetachedFromWindow(View view) {main.removeCallbacks(ticker);}
        });
        main.post(ticker);
        return true;
    }
    private static boolean hasVisibleNotificationIcon(View view){
        if(view.getVisibility()!=View.VISIBLE || view.getAlpha()<0.01f)return false;
        if(view.getClass().getName().contains("StatusBarIconView"))
            return view.getWidth()>0 && view.getScaleX()>0.01f;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)
                if(hasVisibleNotificationIcon(group.getChildAt(i)))return true;
        }
        return false;
    }
    private static float leftRowTranslation(View bar,View child,float desiredOffset){
        return leftRowTranslation(bar,child,desiredOffset,child.getHeight()/2f);
    }
    private static float clockLineCenter(TextView clock){
        if(clock.getLayout()==null || clock.getLayout().getLineCount()==0)
            return clock.getHeight()/2f;
        android.graphics.Rect bounds=new android.graphics.Rect();
        clock.getLineBounds(0,bounds);
        return (bounds.top+bounds.bottom)/2f;
    }
    private static float leftRowTranslation(View bar,View child,float desiredOffset,float localCenter){
        float nativeCenter=localCenter;
        for(View current=child;current!=bar;){
            android.view.ViewParent parent=current.getParent();
            if(!(parent instanceof View))return child.getTranslationY();
            nativeCenter+=current.getTop()+current.getTranslationY()-((View)parent).getScrollY();
            current=(View)parent;
        }
        nativeCenter-=child.getTranslationY();
        return bar.getHeight()/2f+desiredOffset-nativeCenter;
    }
    private static ViewGroup findOngoingChip(View node){
        if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            // One UI inflates this media/ongoing chip from
            // sec_ongoing_activity_chip.xml, outside NotificationIconContainer.
            if(node.getClass().getName().equals(
                    "com.android.systemui.statusbar.phone.TouchInterceptFrameLayout"))
                for(int i=0;i<group.getChildCount();i++)
                    if(group.getChildAt(i).getClass().getName().equals(
                            "androidx.recyclerview.widget.RecyclerView"))return group;
            for(int i=0;i<group.getChildCount();i++){
                ViewGroup result=findOngoingChip(group.getChildAt(i));
                if(result!=null)return result;
            }
        }
        return null;
    }
    private void alignOngoingChip(View bar){
        ViewGroup host=ongoingChipHosts.get(bar);
        if(host==null || !host.isAttachedToWindow()){
            host=findOngoingChip(bar);
            if(host!=null)ongoingChipHosts.put(bar,host);
        }
        if(host!=null && host.isShown() && host.getChildCount()>0
                && host.getChildAt(0) instanceof ViewGroup){
            ViewGroup list=(ViewGroup)host.getChildAt(0);
            for(int i=0;i<list.getChildCount();i++){
                View item=list.getChildAt(i);
                if(item.isShown() && item.getHeight()>0 && item.getAlpha()>0.01f){
                    centerOngoingChip(bar,host,item);
                    break;
                }
            }
        }
        // One UI also includes an independent primary chip. It may display
        // media even while the Samsung capsule has a different active item.
        View primary=findVisible(bar,"ongoing_activity_chip_primary");
        if(primary==null)return;
        View background=findVisible(primary,"chipbackgroundcontainer");
        if(background!=null && background.getAlpha()>0.01f)
            centerOngoingChip(bar,primary,background);
    }
    private void centerOngoingChip(View bar,View host,View chip){
        int[] position=new int[2],barPosition=new int[2];
        chip.getLocationOnScreen(position);
        bar.getLocationOnScreen(barPosition);
        float center=position[1]+chip.getHeight()*chip.getScaleY()/2f;
        float barCenter=barPosition[1]+bar.getHeight()/2f;
        float correction=barCenter-center;
        if(Math.abs(correction)>1.5f)host.setTranslationY(host.getTranslationY()+correction);
    }
    private void hookNativeIconLimit(ClassLoader loader) {
        try {
            Class<?> vm=Class.forName("com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconContainerStatusBarViewModel",false,loader);
            for(java.lang.reflect.Constructor<?> constructor:vm.getDeclaredConstructors())
                module.hook(constructor).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    try {
                        if(StatusConfig.bool(config,StatusConfig.LEFT)) {
                            int selected=StatusConfig.number(config,StatusConfig.NOTIF_COUNT,0,0,100);
                            field(vm,"maxIcons").setInt(chain.getThisObject(),
                                    selected==0?Integer.MAX_VALUE:selected);
                        }
                    }
                    catch(Throwable ignored) { }
                    return result;
                });
            for(Method method:vm.getDeclaredMethods())if(method.getName().startsWith("getMaxIcons")
                    && method.getParameterTypes().length==0 && method.getReturnType()==int.class)
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    if(!StatusConfig.bool(config,StatusConfig.LEFT))return chain.proceed();
                    int selected=StatusConfig.number(config,StatusConfig.NOTIF_COUNT,0,0,100);
                    return selected==0?Integer.MAX_VALUE:selected;
                });
        } catch(Throwable ignored) { }
        try {
            Class<?> type=Class.forName("com.android.systemui.statusbar.phone.NotificationIconContainer",false,loader);
            for(Method method:type.getDeclaredMethods())if(method.getName().equals("shouldForceOverflow")) {
                Class<?>[] args=method.getParameterTypes();
                if(args.length!=3 && args.length!=4)continue;
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    if(!StatusConfig.bool(config,StatusConfig.LEFT))return chain.proceed();
                    int selected=StatusConfig.number(config,StatusConfig.NOTIF_COUNT,0,0,100);
                    if(selected==0)return false;
                    Object index=chain.getArg(0);
                    return index instanceof Integer && (Integer)index>=selected;
                });
            }
            for(Method method:type.getDeclaredMethods())if(method.getName().equals("isOverflowing")
                    && method.getReturnType()==boolean.class)
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    if(StatusConfig.bool(config,StatusConfig.LEFT))return false;
                    return chain.proceed();
                });
            for(Method method:type.getDeclaredMethods())if(method.getName().equals("getMaxVisibleIcons")
                    && method.getReturnType()==int.class)
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    if(!StatusConfig.bool(config,StatusConfig.LEFT))return chain.proceed();
                    int selected=StatusConfig.number(config,StatusConfig.NOTIF_COUNT,0,0,100);
                    return selected==0?Integer.MAX_VALUE:selected;
                });
            for(Method method:type.getDeclaredMethods())if(method.getName().equals("calculateIconXTranslations")
                    && method.getParameterTypes().length==0) {
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    View owner=(View)chain.getThisObject();
                    View[] parts=nativeLeftOwners.get(owner);
                    if(parts!=null && parts[0].isAttachedToWindow())prepareNativeIconOwner(owner,parts[0],parts[1],true);
                    return chain.proceed();
                });
                break;
            }
            // Keep the OEM icon owner and its visibility/overflow decisions. Only adjust
            // the rendered children after SystemUI has applied its own icon states.
            for(Method method:type.getDeclaredMethods())if(method.getName().equals("applyIconStates")
                    && method.getParameterTypes().length==0) {
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    View owner=(View)chain.getThisObject();
                    if(nativeLeftOwners.containsKey(owner) && StatusConfig.bool(config,StatusConfig.LEFT))
                        styleNativeIcons((ViewGroup)owner);
                    return result;
                });
                break;
            }
        } catch(Throwable error){Log.w(TAG,"Native icon limit hook unavailable",error);}
    }
    private void styleNativeIcons(ViewGroup owner) {
        int size=StatusConfig.number(config,StatusConfig.ICON_SIZE,14,8,40);
        int gap=StatusConfig.number(config,StatusConfig.ICON_GAP,2,0,32);
        float target=dp(owner.getContext(),size), spacing=dp(owner.getContext(),gap);
        float cursor=Float.NaN;
        for(int i=0;i<owner.getChildCount();i++) {
            View icon=owner.getChildAt(i);
            if(icon.getVisibility()!=View.VISIBLE || icon.getWidth()<=0)continue;
            float scale=target/icon.getWidth();
            // The native IconState still governs dot, tint, and animation. Scaling
            // the child retains its real StatusBarIconView and drawable.
            icon.setPivotX(0f);
            icon.setPivotY(icon.getHeight()/2f);
            if(Math.abs(icon.getScaleX()-scale)>0.001f)icon.setScaleX(scale);
            if(Math.abs(icon.getScaleY()-scale)>0.001f)icon.setScaleY(scale);
            boolean media=hasMediaSession(icon);
            // Media artwork is taller than the other notification glyphs. Its
            // center belongs to the status bar, independent of the icon row.
            if(media){
                View[] parts=nativeLeftOwners.get(owner);
                if(parts!=null && parts[0].getHeight()>0)
                    icon.setTranslationY(leftRowTranslation(parts[0],icon,-bottomInset(parts[0])));
                adjustedMediaIcons.put(icon,true);
            }
            else if(adjustedMediaIcons.remove(icon)!=null)icon.setTranslationY(0f);
            if(Float.isNaN(cursor))cursor=icon.getLeft()+icon.getTranslationX();
            else if(Math.abs(icon.getTranslationX()-(cursor-icon.getLeft()))>0.5f)
                icon.setTranslationX(cursor-icon.getLeft());
            cursor+=target+spacing;
        }
    }
    private static boolean hasMediaSession(View icon){
        try{
            Object value=field(icon.getClass(),"mNotification").get(icon);
            if(value instanceof android.service.notification.StatusBarNotification){
                android.app.Notification notification=
                        ((android.service.notification.StatusBarNotification)value).getNotification();
                return notification.extras!=null && notification.extras.containsKey(
                        android.app.Notification.EXTRA_MEDIA_SESSION);
            }
        }catch(Throwable ignored){ }
        return false;
    }
    private void prepareNativeIconOwner(View owner,View bar,View clock) {
        prepareNativeIconOwner(owner,bar,clock,false);
    }
    private void prepareNativeIconOwner(View owner,View bar,View clock,boolean force) {
        int x=baseLeft(clock,bar),origin=baseLeft(owner,bar);
        if(x==Integer.MIN_VALUE||origin==Integer.MIN_VALUE||bar.getWidth()<=0)return;
        View right=find(bar,"statusicons","system_icons");
        int rightX=right==null?Integer.MIN_VALUE:baseLeft(right,bar);
        int available=(rightX>x?rightX:bar.getWidth())-x-dp(bar.getContext(),12);
        int minimum=bar.getWidth()*3/5;
        int width=Math.min(bar.getWidth()-x,
                Math.max(owner.getWidth(),Math.max(minimum,Math.min(available,bar.getWidth()*2/3))));
        if(width<=0)return;
        float shift=x-origin;
        if(owner.getTranslationX()!=shift)owner.setTranslationX(shift);
        int count=owner instanceof ViewGroup?((ViewGroup)owner).getChildCount():12;
        if(!force && width==nativeWidths.getOrDefault(owner,-1)
                && count==nativeCounts.getOrDefault(owner,-1))return;
        try {
            Class<?> type=owner.getClass();
            for(Class<?> c=type;c!=null;c=c.getSuperclass())try {
                java.lang.reflect.Field limit=c.getDeclaredField("mMaxStaticIcons");
                int configured=StatusConfig.number(config,StatusConfig.NOTIF_COUNT,0,0,100);
                limit.setAccessible(true);limit.setInt(owner,configured==0?Math.max(12,count):configured);break;
            }catch(NoSuchFieldException ignored) { }
            Method actual=type.getMethod("setActualLayoutWidth",int.class);
            actual.invoke(owner,width);
            try {type.getMethod("setActualPaddingStart",float.class).invoke(owner,0f);
                type.getMethod("setActualPaddingEnd",float.class).invoke(owner,0f);
            } catch(NoSuchMethodException ignored) { }
            if(owner instanceof ViewGroup){((ViewGroup)owner).setClipChildren(false);
                ((ViewGroup)owner).setClipToPadding(false);}
            nativeWidths.put(owner,width);nativeCounts.put(owner,count);
        } catch(Throwable ignored) { }
    }
    private void renderClock(TextView clock) {
        Map<String,String> values=config;
        String mode=values.getOrDefault(StatusConfig.CLOCK_MODE,
                values.containsKey(StatusConfig.FORMAT)?"custom":"on");
        java.util.Calendar now=java.util.Calendar.getInstance();
        java.util.Locale locale=java.util.Locale.getDefault();
        String time="";
        if(!"off".equals(mode)) {
            String pattern;
            if("custom".equals(mode))pattern=values.getOrDefault(StatusConfig.CLOCK_CUSTOM,
                    values.getOrDefault(StatusConfig.FORMAT,"HH:mm"));
            else pattern=StatusConfig.bool(values,StatusConfig.CLOCK_12H)
                    ?(StatusConfig.bool(values,StatusConfig.CLOCK_SECONDS)?"hh:mm:ss a":"hh:mm a")
                    :(StatusConfig.bool(values,StatusConfig.CLOCK_SECONDS)?"HH:mm:ss":"HH:mm");
            time=StatusDateFormat.format(pattern,now,locale);
        }
        String position=values.getOrDefault(StatusConfig.DATE_POSITION,"off");
        String date="";
        if(!"off".equals(position)) {
            String style=values.getOrDefault(StatusConfig.DATE_STYLE,"EE dd/MM");
            if("custom".equals(style))style=values.getOrDefault(StatusConfig.DATE_CUSTOM,"EE dd/MM");
            date=StatusDateFormat.format(style,now,locale);
        }
        String text;
        int clockStart,dateStart;
        String separator=time.isEmpty()||date.isEmpty()?"":"\u200B";
        if("left".equals(position) && !date.isEmpty()) {
            text=date+separator+time;dateStart=0;clockStart=date.length()+separator.length();
        } else {
            text=time+separator+date;
            clockStart=0;dateStart=time.length()+separator.length();
        }
        android.text.SpannableString span=new android.text.SpannableString(text);
        if(!separator.isEmpty()){
            int start="left".equals(position)?date.length():time.length();
            int gap=dp(clock,StatusConfig.number(values,StatusConfig.DATE_GAP,6,0,40));
            span.setSpan(new android.text.style.ReplacementSpan(){
                @Override public int getSize(android.graphics.Paint paint,CharSequence source,
                        int start,int end,android.graphics.Paint.FontMetricsInt metrics){return gap;}
                @Override public void draw(android.graphics.Canvas canvas,CharSequence source,
                        int start,int end,float x,int top,int y,int bottom,android.graphics.Paint paint){ }
            },start,start+1,33);
        }
        if(!time.isEmpty()) {
            int end=Math.min(text.length(),clockStart+time.length());
            span.setSpan(new android.text.style.AbsoluteSizeSpan(sp(clock,StatusConfig.number(values,StatusConfig.CLOCK_SIZE,12,8,32))),
                    clockStart,end,33);
            if(StatusConfig.bool(values,StatusConfig.CLOCK_BOLD))
                span.setSpan(new android.text.style.TypefaceSpan(android.graphics.Typeface.create(
                        clock.getTypeface(),550,false)),clockStart,end,33);
        }
        if(!date.isEmpty()) {
            int end=Math.min(text.length(),dateStart+date.length());
            span.setSpan(new android.text.style.AbsoluteSizeSpan(sp(clock,StatusConfig.number(values,StatusConfig.DATE_SIZE,11,8,32))),
                    dateStart,end,33);
            if(StatusConfig.bool(values,StatusConfig.DATE_BOLD))
                span.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),dateStart,end,33);
        }
        if(writingClock.get())return;
        writingClock.set(true);
        try {
            clock.setSingleLine(true);
            android.graphics.Typeface original=clockFaces.get(clock);
            if(original==null){original=clock.getTypeface();clockFaces.put(clock,original);}
            clock.setTypeface(android.graphics.Typeface.create(original,400,false));
            clock.setText(span);
            clock.setContentDescription(text);
        } finally {writingClock.set(false);}
    }
    private static int sp(View view,int value) {
        return (int)(value*view.getResources().getDisplayMetrics().scaledDensity+0.5f);
    }
    private static int dp(View view,int value) {
        return (int)(value*view.getResources().getDisplayMetrics().density+0.5f);
    }
    private static String iconSlot(View child) {
        String description=(child.getClass().getName()+" "+name(child)+" "+child.getContentDescription())
                .toLowerCase(java.util.Locale.ROOT);
        try { Object slot=child.getClass().getMethod("getSlot").invoke(child);
            if(slot!=null)description+=" "+slot.toString().toLowerCase(java.util.Locale.ROOT); }
        catch(Throwable ignored) { }
        if(description.contains("ims") || description.contains("volte")
                || description.contains("vowifi") || description.contains("hdvoice"))return "ims";
        if(description.contains("wifi") || description.contains("wi-fi"))return "wifi";
        if(description.contains("mobile") || description.contains("signal") || description.contains("cellular"))return "mobile";
        if(description.contains("airplane") || description.contains("flight"))return "airplane";
        if(description.contains("bluetooth"))return "bluetooth";
        if(description.contains("alarm"))return "alarm";
        if(description.contains("volume") || description.contains("vibrate")
                || description.contains("ringer") || description.contains("mute"))return "volume";
        if(description.contains("nfc"))return "nfc";
        if(description.contains("data_saver") || description.contains("datasaver"))return "data_saver";
        if(description.contains("location") || description.contains("gps"))return "location";
        if(description.contains("mode") || description.contains("routine"))return "modes";
        if(description.contains("device_care") || description.contains("performance_profile"))return "device_care";
        if(description.contains("hotspot") || description.contains("tether"))return "hotspot";
        if(description.contains("vpn"))return "vpn";
        return "other";
    }
    private static boolean isAncestor(View ancestor, View child) {
        for (android.view.ViewParent p=child.getParent();p!=null;p=p.getParent()) if(p==ancestor)return true;
        return false;
    }
    private static void allowOverflow(View child,View bar) {
        for(android.view.ViewParent p=child.getParent();p instanceof ViewGroup;p=p.getParent()) {
            ViewGroup group=(ViewGroup)p;
            group.setClipChildren(false);
            group.setClipToPadding(false);
            if(group==bar)break;
        }
    }
    private static int baseLeft(View view,View ancestor) {
        int x=0;
        for(View current=view;current!=ancestor;) {
            x+=current.getLeft();
            if(!(current.getParent() instanceof View))return Integer.MIN_VALUE;
            current=(View)current.getParent();
        }
        return x;
    }
    private boolean layoutRight(View bar) {
        View icons=find(bar,"statusicons");
        if(icons==null) icons=find(bar,"system_icons");
        View battery=findBattery(bar);
        if (icons==null || battery==null || icons==battery || !(battery.getParent() instanceof ViewGroup)) {
            return false;
        }
        // On Samsung the battery often belongs to the system icon group. Moving that view
        // removes it from the owner's update path. Preserve ownership and move it visually.
        if (isAncestor(icons,battery) || isAncestor(battery,icons)) {
            return layoutNestedRight(bar,icons,battery);
        }
        try {
            int row=dp(bar.getContext(),8+StatusConfig.number(config,StatusConfig.ROW_GAP,0,0,16)/2);
            int direction=StatusConfig.bool(config,StatusConfig.RIGHT_REVERSE)?-1:1;
            allowOverflow(icons,bar);
            allowOverflow(battery,bar);
            if(icons instanceof ViewGroup) {
                ViewGroup group=(ViewGroup)icons;
                group.setClipChildren(false);group.setClipToPadding(false);
                icons.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob) -> {
                    positionRightChildren(bar,group,battery,row,direction);
                });
                group.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                    @Override public boolean onPreDraw(){
                        if(!bar.isAttachedToWindow() || !group.isAttachedToWindow()
                                || !battery.isAttachedToWindow()){
                            if(group.getViewTreeObserver().isAlive())
                                group.getViewTreeObserver().removeOnPreDrawListener(this);
                            return true;
                        }
                        positionRightChildren(bar,group,battery,row,direction);
                        return true;
                    }
                });
                positionRightChildren(bar,group,battery,row,direction);
            }
            battery.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob)->scaleBattery(bar,battery));
            bar.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                @Override public boolean onPreDraw(){
                    if(!bar.isAttachedToWindow() || !battery.isAttachedToWindow()){
                        if(bar.getViewTreeObserver().isAlive())
                            bar.getViewTreeObserver().removeOnPreDrawListener(this);
                        return true;
                    }
                    scaleBattery(bar,battery);
                    return true;
                }
            });
            scaleBattery(bar,battery);
            rightOwners.put(bar,new View[]{icons,battery});
            return true;
        } catch (Throwable e) {
            Log.e(TAG,"Right layout failed",e);
            return false;
        }
    }
    private boolean rightEnabled(String key, boolean defaultValue) {
        return Boolean.parseBoolean(config.getOrDefault(key,Boolean.toString(defaultValue)));
    }
    private static View findBattery(View bar) {
        View nativeBattery=find(bar,"battery_meter","batterymeterview");
        if(nativeBattery==null) return null;
        // One UI 9 renders the battery with Compose alongside a hidden legacy
        // BatteryMeterView. The latter is still present but is not what users see.
        if(Build.VERSION.SDK_INT>=36 && nativeBattery.getParent() instanceof ViewGroup) {
            ViewGroup parent=(ViewGroup)nativeBattery.getParent();
            for(int i=0;i<parent.getChildCount();i++) {
                View sibling=parent.getChildAt(i);
                if(sibling!=nativeBattery && sibling.getVisibility()==View.VISIBLE
                        && sibling.getClass().getName().contains("Compose")) return sibling;
            }
        }
        return nativeBattery;
    }
    // Return the painted edge, since the resized Samsung battery is drawn in
    // the bar overlay and can extend left of its original BatteryMeterView.
    float batteryLeft(View bar) {
        View battery=findBattery(bar);
        if(battery==null || !battery.isAttachedToWindow()
                || battery.getVisibility()!=View.VISIBLE || battery.getWidth()<=0)
            return Float.MAX_VALUE;
        SamsungBatteryArtwork artwork=batteryArtworks.get(battery);
        if(artwork!=null && battery.getAlpha()<=0.01f && !artwork.getBounds().isEmpty())
            return artwork.getBounds().left;
        if(battery.getAlpha()<=0.01f)return Float.MAX_VALUE;
        int[] batteryPosition=new int[2],barPosition=new int[2];
        battery.getLocationOnScreen(batteryPosition);
        bar.getLocationOnScreen(barPosition);
        return batteryPosition[0]-barPosition[0];
    }
    private boolean layoutNestedRight(View bar, View icons, View battery) {
        try {
            int row=dp(bar.getContext(),8+StatusConfig.number(config,StatusConfig.ROW_GAP,0,0,16)/2);
            int direction=StatusConfig.bool(config,StatusConfig.RIGHT_REVERSE)?-1:1;
            icons.setClipToOutline(false);
            if(icons instanceof ViewGroup) {
                ((ViewGroup)icons).setClipChildren(false);
                ((ViewGroup)icons).setClipToPadding(false);
            }
            allowOverflow(icons,bar);
            icons.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob) -> {
                if (!bar.isAttachedToWindow()) return;
                if(icons instanceof ViewGroup) positionRightChildren(bar,(ViewGroup)icons,battery,row,direction);
            });
            if(icons instanceof ViewGroup)((ViewGroup)icons).getViewTreeObserver().addOnPreDrawListener(
                    new android.view.ViewTreeObserver.OnPreDrawListener(){
                @Override public boolean onPreDraw(){
                    if(!bar.isAttachedToWindow() || !icons.isAttachedToWindow()
                            || !battery.isAttachedToWindow()){
                        if(icons.getViewTreeObserver().isAlive())
                            icons.getViewTreeObserver().removeOnPreDrawListener(this);
                        return true;
                    }
                    positionRightChildren(bar,(ViewGroup)icons,battery,row,direction);
                    return true;
                }
            });
            if(icons instanceof ViewGroup) positionRightChildren(bar,(ViewGroup)icons,battery,row,direction);
            bar.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                @Override public boolean onPreDraw(){
                    if(!bar.isAttachedToWindow() || !battery.isAttachedToWindow()){
                        if(bar.getViewTreeObserver().isAlive())
                            bar.getViewTreeObserver().removeOnPreDrawListener(this);
                        return true;
                    }
                    scaleBattery(bar,battery);
                    return true;
                }
            });
            scaleBattery(bar,battery);
            rightOwners.put(bar,new View[]{icons,battery});
            return true;
        } catch(Throwable error) { Log.e(TAG,"Nested right layout failed",error);return false; }
    }
    private void scaleBattery(View bar,View battery){
        if(battery.getWidth()<=0 || battery.getHeight()<=0)return;
        int width=StatusConfig.number(config,StatusConfig.BATTERY_WIDTH,24,12,80);
        int height=StatusConfig.number(config,StatusConfig.BATTERY_HEIGHT,14,8,30);
        if(battery.getScaleX()!=1f)battery.setScaleX(1f);
        if(battery.getScaleY()!=1f)battery.setScaleY(1f);
        SamsungBatteryArtwork artwork=batteryArtworks.get(battery);
        if(!batteryCleanupRegistered.containsKey(battery)){
            batteryCleanupRegistered.put(battery,true);
            battery.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                @Override public void onViewAttachedToWindow(View view){ }
                @Override public void onViewDetachedFromWindow(View view){
                    SamsungBatteryArtwork old=batteryArtworks.remove(battery);
                    if(old!=null){bar.getOverlay().remove(old);old.restore();}
                    battery.setAlpha(1f);
                }
            });
        }
        // Some builds put every system icon in a single ComposeView. Never blank that host.
        boolean sharedCompose=battery.getClass().getName().contains("Compose")
                && battery.getWidth()>dp(bar.getContext(),64);
        if(width==24 && height==14 || battery.getVisibility()!=View.VISIBLE
                || !battery.isAttachedToWindow()
                || !bar.isAttachedToWindow() || sharedCompose){
            if(battery.getAlpha()!=1f)battery.setAlpha(1f);
            if(artwork!=null){bar.getOverlay().remove(artwork);artwork.restore();batteryArtworks.remove(battery);}
            return;
        }
        android.app.KeyguardManager keyguard=(android.app.KeyguardManager)bar.getContext()
                .getSystemService(Context.KEYGUARD_SERVICE);
        boolean locked=keyguard!=null && keyguard.isKeyguardLocked();
        if(locked){
            if(artwork!=null){bar.getOverlay().remove(artwork);artwork.restore();batteryArtworks.remove(battery);}
            if(battery.getAlpha()!=0f)battery.setAlpha(0f);
            return;
        }
        if(artwork==null){
            artwork=SamsungBatteryArtwork.from(findSamsungDrawable(bar));
            if(artwork==null)return;
            batteryArtworks.put(battery,artwork);
            bar.getOverlay().add(artwork);
        }
        float visibility=bar.getAlpha();
        for(View parent=battery.getParent() instanceof View?(View)battery.getParent():null;
                parent!=null && parent!=bar;
                parent=parent.getParent() instanceof View?(View)parent.getParent():null){
            if(parent.getVisibility()!=View.VISIBLE){visibility=0f;break;}
            visibility*=parent.getAlpha();
        }
        if(!bar.isShown() || NetworkSpeedHooks.isShadeExpanded())visibility=0f;
        TextView clock=findClock(bar);
        if(clock!=null && clock.getVisibility()!=View.VISIBLE)visibility=0f;
        artwork.setAppearance(Math.round(255*visibility),clock==null?0xffffffff:clock.getCurrentTextColor());
        int[] batteryLocation=new int[2],barLocation=new int[2];
        battery.getLocationOnScreen(batteryLocation);
        bar.getLocationOnScreen(barLocation);
        int w=dp(bar.getContext(),width),h=dp(bar.getContext(),height);
        int right=batteryLocation[0]-barLocation[0]+battery.getWidth();
        int center=batteryLocation[1]-barLocation[1]+battery.getHeight()/2;
        android.graphics.Rect bounds=artwork.getBounds();
        if(bounds.left!=right-w || bounds.top!=center-h/2 || bounds.right!=right
                || bounds.bottom!=center+(h+1)/2)
            artwork.setBounds(right-w,center-h/2,right,center+(h+1)/2);
        artwork.refresh();
        if(battery.getAlpha()!=0f)battery.setAlpha(0f);
    }

    private int bottomInset(View bar){
        return dp(bar.getContext(),StatusConfig.number(config,StatusConfig.BOTTOM_INSET,0,0,12));
    }

    private static android.graphics.drawable.Drawable findSamsungDrawable(View bar){
        View nativeBattery=find(bar,"battery_meter","batterymeterview");
        if(nativeBattery==null)return null;
        for(Class<?> type=nativeBattery.getClass();type!=null;type=type.getSuperclass())
            for(java.lang.reflect.Field field:type.getDeclaredFields()){
                if(!android.graphics.drawable.Drawable.class.isAssignableFrom(field.getType()))continue;
                try{
                    field.setAccessible(true);
                    Object value=field.get(nativeBattery);
                    if(value instanceof android.graphics.drawable.Drawable
                            && value.getClass().getName().contains("SamsungBatteryMeterDrawable"))
                        return (android.graphics.drawable.Drawable)value;
                }catch(Throwable ignored){ }
            }
        return null;
    }

    private void positionRightChildren(View bar,ViewGroup group,View battery,int row,int direction) {
        scaleBattery(bar,battery);
        float indicatorScale=StatusConfig.number(config,StatusConfig.INDICATOR_SIZE,100,50,200)/100f;
        int batteryWidth=batteryArtworks.containsKey(battery)
                ?dp(bar.getContext(),StatusConfig.number(config,StatusConfig.BATTERY_WIDTH,24,12,80))
                :Math.max(1,battery.getWidth());
        java.util.ArrayList<View> items=new java.util.ArrayList<>();
        collectStatusItems(group,battery,items);
        if(items.isEmpty()) {
            for(int i=0;i<group.getChildCount();i++) {
                View child=group.getChildAt(i);
                if(child.getVisibility()==View.VISIBLE && child.getWidth()>0
                        && (child==battery || child.getAlpha()>0.01f))items.add(child);
            }
        }
        View batteryItem=null;
        for(View item:items)if(item==battery || isAncestor(item,battery)){batteryItem=item;break;}
        if(batteryItem!=null){items.remove(batteryItem);items.add(batteryItem);}
        int anchor=group.getWidth()-group.getPaddingRight();
        if(battery.getVisibility()==View.VISIBLE) {
            int x=baseLeft(battery,bar),groupX=baseLeft(group,bar);
            if(x!=Integer.MIN_VALUE && groupX!=Integer.MIN_VALUE)
                anchor=x-groupX+occupiedBounds(battery)[1];
        }
        int totalUpper=0,totalLower=0;
        for(View item:items) {
            int[] bounds=occupiedBounds(item);
            int width=Math.max(1,bounds[1]-bounds[0]);
            boolean isBattery=item==battery || isAncestor(item,battery);
            if(isBattery && batteryArtworks.containsKey(battery))width=batteryWidth;
            else if(!isBattery){
                scaleIndicator(item,indicatorScale);
                width=Math.max(1,Math.round(width*indicatorScale));
            }
            if(rightEnabled("right_"+(isBattery?"battery":iconSlot(item)),isBattery))totalLower+=width;
            else totalUpper+=width;
        }
        if(batteryItem==null && battery.getVisibility()==View.VISIBLE) {
            if(rightEnabled("right_battery",true))totalLower+=batteryWidth;
            else totalUpper+=batteryWidth;
        }
        boolean oneRow=totalUpper==0 || totalLower==0;
        int batteryGap=dp(bar.getContext(),8);
        boolean batteryDown=rightEnabled("right_battery",true);
        boolean gapNeeded=false;
        for(View item:items)if(item!=batteryItem
                && rightEnabled("right_"+iconSlot(item),false)==batteryDown)gapNeeded=true;
        if(gapNeeded) {
            if(batteryDown)totalLower+=batteryGap;else totalUpper+=batteryGap;
        }
        int upper=anchor-totalUpper,lower=anchor-totalLower;
        for(View item:items) {
            int origin=baseLeft(item,group);
            if(origin==Integer.MIN_VALUE)continue;
            int[] bounds=occupiedBounds(item);
            int nativeWidth=Math.max(1,bounds[1]-bounds[0]);
            boolean isBattery=item==battery || isAncestor(item,battery);
            int width=isBattery && batteryArtworks.containsKey(battery)?batteryWidth:
                    isBattery?nativeWidth:Math.max(1,Math.round(nativeWidth*indicatorScale));
            boolean down=rightEnabled("right_"+(isBattery?"battery":iconSlot(item)),isBattery);
            if(isBattery && gapNeeded){if(down)lower+=batteryGap;else upper+=batteryGap;}
            int x=down?lower:upper;
            float shift=x-origin-bounds[0]*(isBattery?1f:indicatorScale)
                    +(isBattery?width-nativeWidth:0);
            float y=oneRow?leftRowTranslation(bar,item,-bottomInset(bar))
                    :(down?1:-1)*direction*row-bottomInset(bar);
            if(item.getTranslationX()!=shift)item.setTranslationX(shift);
            if(item.getTranslationY()!=y)item.setTranslationY(y);
            if(down)lower+=width;else upper+=width;
        }
        if(batteryItem==null && battery.getVisibility()==View.VISIBLE){
            float y=oneRow?leftRowTranslation(bar,battery,-bottomInset(bar))
                    :(batteryDown?1:-1)*direction*row-bottomInset(bar);
            if(battery.getTranslationY()!=y)battery.setTranslationY(y);
        }
    }
    private void scaleIndicator(View item,float scale){
        if(scale==1f){
            if(scaledIndicators.remove(item)!=null){item.setScaleX(1f);item.setScaleY(1f);}
            return;
        }
        item.setPivotX(0f);item.setPivotY(item.getHeight()/2f);
        if(item.getScaleX()>0.01f && Math.abs(item.getScaleX()-scale)>0.001f)item.setScaleX(scale);
        if(item.getScaleY()>0.01f && Math.abs(item.getScaleY()-scale)>0.001f)item.setScaleY(scale);
        scaledIndicators.put(item,true);
    }
    private static void collectStatusItems(ViewGroup group,View battery,java.util.List<View> result) {
        for(int i=0;i<group.getChildCount();i++) {
            View child=group.getChildAt(i);
            if(child.getVisibility()!=View.VISIBLE || child.getWidth()<=0
                    || (child!=battery && child.getAlpha()<=0.01f))continue;
            String type=child.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
            String id=name(child);
            if(child==battery || type.contains("statusbariconview") || type.contains("statusbarwifiview")
                    || type.contains("statusbarmobileview") || type.contains("modernstatusbar")
                    || type.contains("compose") || id.contains("wifi") || id.contains("mobile")) {
                result.add(child);
            } else if(child instanceof ViewGroup)collectStatusItems((ViewGroup)child,battery,result);
        }
    }
    private static int[] occupiedBounds(View root) {
        int[] result={Integer.MAX_VALUE,Integer.MIN_VALUE};
        collectBounds(root,0,result);
        return result[0]==Integer.MAX_VALUE?new int[]{0,root.getWidth()}:result;
    }
    private static void collectBounds(View view,int offset,int[] result) {
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view instanceof ViewGroup && ((ViewGroup)view).getChildCount()>0) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                View child=group.getChildAt(i);
                if(child.getWidth()>0)collectBounds(child,offset+child.getLeft(),result);
            }
        } else if(view.getWidth()>0) {
            result[0]=Math.min(result[0],offset);
            result[1]=Math.max(result[1],offset+view.getWidth());
        }
    }
    private final class Gesture {
        final View view; float startX,startY; boolean tracking,active; int slop;
        Gesture(View view) { this.view=view; slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop(); }
        boolean touch(MotionEvent e) { return touch(e,Integer.MAX_VALUE); }
        boolean touch(MotionEvent e,int topHeight) {
            if(e==null)return false;
            switch(e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX=e.getRawX();startY=e.getRawY();active=false;
                    tracking=e.getY()<=topHeight;return false;
                case MotionEvent.ACTION_MOVE:
                    if(!tracking)return false;
                    float dx=Math.abs(e.getRawX()-startX), dy=Math.abs(e.getRawY()-startY);
                    if(!active && (dx<Math.max(slop*4,dp(view.getContext(),24))
                            || dy>slop*1.5f))return false;
                    if(dy>slop*2){tracking=false;active=false;return false;}
                    active=true; setBrightness(e,false);return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if(!tracking)return false;
                    tracking=false;
                    if(!active)return false;
                    if(e.getActionMasked()==MotionEvent.ACTION_UP)setBrightness(e,true);
                    active=false;return true;
            }
            return false;
        }
        void setBrightness(MotionEvent e,boolean persist) {
            try {
                DisplayManager dm=(DisplayManager)view.getContext().getSystemService(Context.DISPLAY_SERVICE);
                Display display=view.getDisplay(); if(dm==null || display==null)return;
                Object info=Display.class.getMethod("getBrightnessInfo").invoke(display);
                float min=info.getClass().getField("brightnessMinimum").getFloat(info);
                float max=info.getClass().getField("brightnessMaximum").getFloat(info);
                float x=Math.max(0,Math.min(1,e.getRawX()/view.getResources().getDisplayMetrics().widthPixels));
                float linear=(float)Math.pow(x,2.2), value=min+(max-min)*linear;
                String method=persist?"setBrightness":"setTemporaryBrightness";
                DisplayManager.class.getMethod(method,int.class,float.class).invoke(dm,display.getDisplayId(),value);
            }catch(Throwable ignored) { }
        }
    }
}

