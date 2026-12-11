package com.nguoiquanli.notiksb;

import android.content.Context;
import android.util.Log;
import android.view.WindowManager;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.Map;

/** Change the status bar window/inset, not merely the size of its child rows. */
final class StatusBarHeightHooks {
    private static final String TAG="NotikSB/status";
    private static final ThreadLocal<Boolean> reading=new ThreadLocal<>();
    private StatusBarHeightHooks() { }
    static void install(XposedModule module,ClassLoader loader,boolean systemUi,java.util.function.Supplier<Context> context) {
        try {
            Class<?> utils=Class.forName("com.android.internal.policy.SystemBarUtils",false,loader);
            for(Method method:utils.getDeclaredMethods()) {
                if(!method.getName().startsWith("getStatusBarHeight") || method.getReturnType()!=int.class)continue;
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    int original=(Integer)chain.proceed();
                    Context c=context.get();
                    if(c==null && chain.getArgs().size()>0 && chain.getArg(0) instanceof Context)c=(Context)chain.getArg(0);
                    return desired(c,original);
                });
            }
        } catch(ReflectiveOperationException error) { Log.w(TAG,"SystemBarUtils height unavailable",error); }
        if(!systemUi)return;
        boolean installed=false;
        for(String name:new String[]{"com.android.systemui.statusbar.window.StatusBarWindowControllerImpl",
                "com.android.systemui.statusbar.window.StatusBarWindowController",
                "com.android.systemui.statusbar.phone.StatusBarWindowController"}) {
            try {
                Class<?> controller=Class.forName(name,false,loader);
                for(Method method:controller.getDeclaredMethods()) {
                    if(!method.getName().equals("getBarLayoutParamsForRotation")
                            || method.getReturnType()!=WindowManager.LayoutParams.class)continue;
                    module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        WindowManager.LayoutParams lp=(WindowManager.LayoutParams)chain.proceed();
                        Context c=context.get();
                        if(lp!=null && lp.height>0)lp.height=desired(c,lp.height);
                        return lp;
                    });
                    installed=true;
                }
                if(installed)break;
            } catch(ReflectiveOperationException ignored) { }
        }
        if(!installed)Log.w(TAG,"StatusBarWindowController height unavailable");
    }
    private static int desired(Context context,int nativeHeight) {
        if(context==null)return nativeHeight;
        if(Boolean.TRUE.equals(reading.get()))return nativeHeight;
        Map<String,String> settings;
        reading.set(true);
        try { settings=StatusConfig.read(context); }
        finally { reading.remove(); }
        if(!StatusConfig.bool(settings,StatusConfig.LEFT) && !StatusConfig.bool(settings,StatusConfig.RIGHT))return nativeHeight;
        int dp=StatusConfig.number(settings,StatusConfig.HEIGHT,35,24,72);
        int px=(int)(dp*context.getResources().getDisplayMetrics().density+.5f);
        return Math.max(nativeHeight,px);
    }
}
